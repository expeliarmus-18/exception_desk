// Browser → Spring's public /api namespace only. No Groq or internal service secret here.
export const API_BASE = (import.meta.env?.VITE_API_BASE_URL || '').replace(/\/$/, '');
export class ApiError extends Error {
  constructor(status, message, ambiguous=false) {
    super(message); this.name='ApiError'; this.status=status; this.ambiguous=ambiguous;
  }
}
export function getSession() {
  try {
    const value=JSON.parse(sessionStorage.getItem('exceptiondesk.session') || 'null');
    return value?.token && value?.user?.id ? value : null;
  } catch { return null; }
}
export function saveSession(value) {
  try {
    if (value) sessionStorage.setItem('exceptiondesk.session', JSON.stringify(value));
    else sessionStorage.removeItem('exceptiondesk.session');
  } catch { /* in-memory session still works */ }
}
export async function request(path, {token, method='GET', body, key, timeout=15000, signal, onUnauthorized}={}) {
  if (!path.startsWith('/api/')) throw new Error('Only public Spring API routes are supported.');
  const controller=new AbortController();
  const abort=()=>controller.abort();
  if (signal?.aborted) controller.abort();
  signal?.addEventListener('abort',abort,{once:true});
  const timer=setTimeout(abort,timeout);
  try {
    const headers={Accept:'application/json'};
    if (token) headers.Authorization='Bearer '+token;
    if (body!==undefined) headers['Content-Type']='application/json';
    if (key) headers['Idempotency-Key']=key;
    const response=await fetch(API_BASE+path,{method,headers,signal:controller.signal,
      ...(body!==undefined? {body:JSON.stringify(body)} : {}),cache:'no-store'});
    const raw=await response.text();
    let data=null;
    try { data=raw ? JSON.parse(raw) : null; } catch { data=raw; }
    if (!response.ok) {
      if (response.status===401 && token) onUnauthorized?.(token);
      const detail=typeof data==='object' && data ? data.detail || data.title : null;
      const message=(detail && typeof detail==='string') ? detail : 'Request failed (HTTP '+response.status+').';
      const validating=Array.isArray(data?.errors) ? data.errors.map(e => e.field+': '+e.message).join('; ') : '';
      const ambiguous=response.status>=500 || (response.status===409 && /progress|running|retry the same key/i.test(message));
      throw new ApiError(response.status, message+(validating ? ' '+validating : ''), ambiguous);
    }
    if (path !== '/api/health' && (!data || typeof data!=='object')) throw new ApiError(0,'Unexpected server response.',method==='POST');
    return data;
  } catch (error) {
    if (error instanceof ApiError) throw error;
    const message=error.name==='AbortError' ? 'Request timed out or was interrupted.' : 'Cannot reach ExceptionDesk. Check that Spring Boot is running.';
    throw new ApiError(0,message,method==='POST');
  } finally {
    clearTimeout(timer); signal?.removeEventListener('abort',abort);
  }
}
// Per-actor, per-route pending request; retain exact key AND payload when a POST
// may have reached the server. No automatic replay, especially no new-key retry.
const memory = new Map();
const pendingKey=(actor,path)=>'exceptiondesk.pending.'+actor+':'+path;
export function newKey() { return globalThis.crypto?.randomUUID?.() || 'ed-'+Date.now()+'-'+Math.random().toString(36).slice(2); }
export function getPending(actor,path) {
  const name=pendingKey(actor,path);
  try { return JSON.parse(sessionStorage.getItem(name)||'null') || memory.get(name) || null; }
  catch { return memory.get(name)||null; }
}
function setPending(actor,path,value) {
  const name=pendingKey(actor,path);
  if(value) memory.set(name,value); else memory.delete(name);
  try { if(value) sessionStorage.setItem(name,JSON.stringify(value)); else sessionStorage.removeItem(name); } catch {}
}
export async function mutate(api, actor, path, body, options={}) {
  const prior=getPending(actor,path);
  if(prior && !options.retry && JSON.stringify(prior.body)!==JSON.stringify(body)) {
    throw new ApiError(409,'A previous request has an uncertain outcome. Retry that exact request first.',true);
  }
  const pending=prior || { key:newKey(),body };
  setPending(actor,path,pending);
  try {
    const data=await api(path,{method:'POST', body:pending.body, key:pending.key,timeout:path.endsWith('/investigate')?130000:20000});
    setPending(actor,path,null);
    return {data,request:pending};
  } catch(error) {
    // 401 may follow an uncertain operation; keep its key for same-user relogin.
    if (!error.ambiguous && error.status!==401) setPending(actor,path,null);
    throw error;
  }
}
