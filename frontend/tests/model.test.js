import test from 'node:test';
import assert from 'node:assert/strict';
import { allowedActions,workflowPayload,actionMessage } from '../src/model.js';
import { getPending,mutate,request,ApiError,saveSession,getSession } from '../src/api.js';

const user={id:'analyst-id',role:'ANALYST'};
const manager={id:'manager-id',role:'MANAGER'};
const admin={id:'admin-id',role:'ADMIN'};
const c={id:'case-id',version:4,status:'OPEN',assignedTo:user.id};
const latest={id:'attempt-id',caseId:c.id,status:'SUCCEEDED',approval:null};

test('only the assigned analyst can investigate eligible cases',()=>{
  for(const status of ['OPEN','INVESTIGATION_FAILED','REJECTED']) {
    assert.equal(allowedActions(user,{...c,status}).investigate,true);
    assert.equal(allowedActions(user,{...c,status,assignedTo:'other'}).investigate,false);
  }
  assert.equal(allowedActions(user,{...c,status:'INVESTIGATING'}).investigate,false);
  assert.equal(allowedActions(manager,c).investigate,false);
});
test('manager assigns only in eligible states and admin never mutates',()=>{
  assert.equal(allowedActions(manager,c).assign,true);
  assert.equal(allowedActions(manager,{...c,status:'INVESTIGATING'}).assign,false);
  assert.deepEqual(allowedActions(admin,c,latest),{assign:false,investigate:false,submit:false,decide:false});
});
test('submit/decision need the current successful attempt and proper state/role',()=>{
  assert.equal(allowedActions(user,{...c,status:'RECOMMENDATION_READY'},latest).submit,true);
  assert.equal(allowedActions(user,{...c,status:'RECOMMENDATION_READY'},{...latest,caseId:'different'}).submit,false);
  assert.equal(allowedActions(manager,{...c,status:'PENDING_APPROVAL'},latest).decide,true);
  assert.equal(allowedActions(manager,{...c,status:'PENDING_APPROVAL'},{...latest,approval:{decision:'APPROVED'}}).decide,false);
  assert.equal(allowedActions(admin,{...c,status:'PENDING_APPROVAL'},latest).decide,false);
});
test('payloads use current version and exact public API field names',()=>{
  assert.deepEqual(workflowPayload('investigate',c),{expectedVersion:4});
  assert.deepEqual(workflowPayload('assign',c,{analystId:'a'}),{expectedVersion:4,analystId:'a'});
  assert.deepEqual(workflowPayload('submit',c,{investigationId:'i'}),{expectedVersion:4,investigationId:'i'});
  assert.deepEqual(workflowPayload('approve',c,{investigationId:'i',reason:'  Reviewed  '}),{expectedVersion:4,investigationId:'i',reason:'Reviewed'});
  assert.throws(()=>workflowPayload('reject',c,{investigationId:'i',reason:' '}));
  assert.throws(()=>workflowPayload('investigate',{version:null}));
});
test('HTTP 200 failed workflow result is not a successful recommendation',()=>{
  const result=actionMessage('investigate',{caseData:{status:'INVESTIGATION_FAILED'},investigation:{errorCode:'AI_TIMEOUT'}});
  assert.equal(result.type,'error');assert.match(result.text,/AI_TIMEOUT/);
});
test('ambiguous POST preserves the identical original key and body; explicit retry only',async()=>{
  const path='/api/cases/a/investigate', body={expectedVersion:4}, seen=[];
  const api=async(p,options)=>{seen.push(options);if(seen.length===1) throw new ApiError(0,'timeout',true);return {id:'x'};};
  await assert.rejects(mutate(api,'actor-one',path,body));
  const pending=getPending('actor-one',path);
  assert.deepEqual(pending.body,body);
  assert.equal(getPending('actor-two',path),null);
  await assert.rejects(mutate(api,'actor-one',path,{expectedVersion:5}),/uncertain outcome/);
  assert.equal(seen.length,1);
  const done=await mutate(api,'actor-one',path,{expectedVersion:5},{retry:true});
  assert.equal(seen[0].key,seen[1].key);assert.deepEqual(seen[0].body,seen[1].body);
  assert.equal(done.data.id,'x');assert.equal(getPending('actor-one',path),null);
});
test('terminal conflict clears pending key; a deliberate later action uses a new key',async()=>{
  const path='/api/cases/b/assign', keys=[];
  const api=async(p,o)=>{keys.push(o.key);if(keys.length===1)throw new ApiError(409,'Case version changed');return {id:'updated'};};
  await assert.rejects(mutate(api,'actor-one',path,{expectedVersion:1,analystId:'a'}));
  assert.equal(getPending('actor-one',path),null);
  await mutate(api,'actor-one',path,{expectedVersion:2,analystId:'a'});
  assert.notEqual(keys[0],keys[1]);
});
test('client attaches correct auth/idempotency header and serializes request',async()=>{
  const original=globalThis.fetch;
  globalThis.fetch=async(url,o)=>{
    assert.equal(url,'/api/cases/a/investigate');
    assert.equal(o.headers.Authorization,'Bearer fake-jwt');
    assert.equal(o.headers['Idempotency-Key'],'key-1');
    assert.equal(o.body,'{"expectedVersion":4}');
    return new Response('{"caseData":{}}',{status:200});
  };
  try { assert.deepEqual(await request('/api/cases/a/investigate',{token:'fake-jwt',method:'POST',key:'key-1',body:{expectedVersion:4}}),{caseData:{}}); }
  finally {globalThis.fetch=original;}
});
test('client reports 401 and refuses internal APIs',async()=>{
  const original=globalThis.fetch;let unauthorized=false;
  globalThis.fetch=async()=>new Response('{"detail":"Unauthorized"}',{status:401});
  try {
    await assert.rejects(request('/api/auth/me',{token:'old',onUnauthorized:t=>{unauthorized=t==='old';}}),/Unauthorized/);
    assert.equal(unauthorized,true);
    await assert.rejects(request('/internal/v1/investigations'),/public Spring API/);
  }finally{globalThis.fetch=original;}
});
test('sessionStorage stores only tab session and clears it on logout',()=>{
  const fake=new Map();globalThis.sessionStorage={getItem:k=>fake.get(k),setItem:(k,v)=>fake.set(k,v),removeItem:k=>fake.delete(k)};
  try { const session={token:'test',user};saveSession(session);assert.deepEqual(getSession(),session);saveSession(null);assert.equal(getSession(),null); }
  finally {delete globalThis.sessionStorage;}
});
