import { useCallback, useEffect, useRef, useState } from 'react';
import { getSession, request, saveSession } from './api.js';
import { label } from './model.js';
import { useLock } from './hooks.js';
import { Notice, Loading } from './components/ui.jsx';
import { Cases, CreateCase } from './views/Cases.jsx';
import { CaseDetail } from './views/CaseDetail.jsx';
import { Orders, OrderDetail, Users } from './views/Orders.jsx';

function Brand() {
  return <div className="brand"><span className="brand-mark" aria-hidden="true"><span/><span/><span/></span><span>Exception<span className="brand-accent">Desk</span><small>Operations workspace</small></span></div>;
}
function Login({onLogin,sessionMessage}) {
  const [email,setEmail]=useState('analyst@exceptiondesk.local');
  const [password,setPassword]=useState('');
  const [show,setShow]=useState(false);
  const [error,setError]=useState('');
  const {busy,run}=useLock();
  async function submit(e) {
    e.preventDefault();setError('');
    await run(async()=>{
      try {
        const data=await request('/api/auth/login',{method:'POST',body:{email:email.trim(),password}});
        if(!data.accessToken||!data.user?.id) throw new Error('Unexpected login response.');
        setPassword('');
        onLogin({token:data.accessToken,user:data.user});
      } catch(e){setError(e.message);}
    });
  }
  return <main className="login-layout">
    <section className="login-brand-side"><Brand/><div className="login-intro"><span className="login-kicker">Business exception management</span><h1>Resolve exceptions<br/>with evidence.</h1><p>Investigate order issues, retrieve applicable policies, and route evidence-backed recommendations to a human manager.</p>
      <div className="login-process"><div><span className="login-step">1</span><div><strong>Investigate</strong><small>Order and shipment records</small></div></div><div><span className="login-step">2</span><div><strong>Recommend</strong><small>Grounded policy evidence</small></div></div><div><span className="login-step">3</span><div><strong>Review</strong><small>Human approval and audit trail</small></div></div></div>
    </div><div className="login-foot">ExceptionDesk · Internal operations</div></section>
    <section className="login-form-side"><div className="login-form-wrap">
      <div className="mobile-brand"><Brand/></div><h2>Sign in</h2><p className="muted">Use your configured ExceptionDesk account.</p>
      <Notice type="info">{sessionMessage}</Notice><Notice>{error}</Notice>
      <div className="role-options" aria-label="Choose demo account email">{['ANALYST','MANAGER','ADMIN'].map(role=><button type="button" key={role} className={email===role.toLowerCase()+'@exceptiondesk.local'?'selected':''} onClick={()=>{setEmail(role.toLowerCase()+'@exceptiondesk.local');setPassword('');}} disabled={busy}>{label(role)}</button>)}</div>
      <form className="form-stack" onSubmit={submit}>
        <label>Email<input type="email" required autoComplete="username" value={email} onChange={e=>setEmail(e.target.value)} disabled={busy}/></label>
        <div className="form-field"><label htmlFor="login-password">Password</label><div className="password-wrap"><input id="login-password" type={show?'text':'password'} required autoComplete="current-password" value={password} onChange={e=>setPassword(e.target.value)} disabled={busy}/><button type="button" className="password-toggle" onClick={()=>setShow(v=>!v)} aria-label={show?'Hide password':'Show password'}>{show?'Hide':'Show'}</button></div></div>
        <button className="button primary full login-submit" disabled={busy||!password}>{busy?<><span className="spinner"/>Signing in…</>:'Sign in →'}</button>
      </form><p className="login-help">Role shortcuts fill the email only. Use the demo passwords you configured in Spring Boot.</p>
    </div></section>
  </main>;
}
function Workspace({session,api,onLogout}) {
  const [screen,setScreen]=useState({view:'cases'});
  const [create,setCreate]=useState(null);
  const {user}=session;
  const select=(view,id)=>{setScreen({view,id});window.scrollTo(0,0);};
  const newCase=(orderId)=>setCreate({orderId});
  const active=screen.view==='case'?'cases':screen.view==='order'?'orders':screen.view;
  const nav=[['cases','▤','Cases'],['orders','▣','Orders'],...(user.role==='ADMIN'?[['users','♙','Users']]:[])];
  return <div className="workspace">
    <aside className="sidebar"><Brand/><div className="nav-label">Workspace</div><nav aria-label="Main navigation">{nav.map(([view,icon,text])=><button key={view} type="button" aria-current={active===view?'page':undefined} className={'nav-item '+(active===view?'nav-active':'')} onClick={()=>select(view)}><span className="nav-icon" aria-hidden="true">{icon}</span>{text}</button>)}</nav>
      <div className="sidebar-bottom"><div className="profile"><span className="avatar">{user.email?.slice(0,1).toUpperCase()}</span><div><strong>{label(user.role)}</strong><small title={user.email}>{user.email}</small></div></div><button className="logout" onClick={onLogout}>Sign out <span aria-hidden="true">↗</span></button></div>
    </aside>
    <div className="workspace-body"><header className="topbar"><div className="breadcrumb"><span>Workspace</span><span aria-hidden="true">/</span><strong>{active==='cases'?'Exception cases':active==='orders'?'Orders':'Users'}</strong></div><span className="role-chip topbar-role">{label(user.role)}</span><button className="mobile-signout button small secondary" onClick={onLogout}>Sign out</button></header>
      <main className="workspace-content">
        {screen.view==='cases'&&<Cases api={api} user={user} onOpen={id=>select('case',id)} onCreate={newCase}/>}
        {screen.view==='case'&&<CaseDetail key={screen.id} api={api} user={user} id={screen.id} onBack={()=>select('cases')} onOrder={id=>select('order',id)}/>}
        {screen.view==='orders'&&<Orders api={api} onOpen={id=>select('order',id)}/>}
        {screen.view==='order'&&<OrderDetail key={screen.id} api={api} user={user} id={screen.id} onBack={()=>select('orders')} onCreate={newCase}/>}
        {screen.view==='users'&&user.role==='ADMIN'&&<Users api={api}/>}
      </main>
    </div>
    {create&&user.role==='ANALYST'&&<CreateCase api={api} user={user} initialOrder={create.orderId} onClose={()=>setCreate(null)} onCreated={id=>{setCreate(null);select('case',id);}}/>}
  </div>;
}
export default function App() {
  const [session,setSession]=useState(getSession);
  const tokenRef=useRef(session?.token);
  const [checking,setChecking]=useState(Boolean(session));
  const [message,setMessage]=useState('');
  const update=useCallback(value=>{
    tokenRef.current=value?.token;
    saveSession(value);setSession(value);
  },[]);
  const unauthorized=useCallback(token=>{
    if(tokenRef.current!==token) return;
    update(null);setChecking(false);setMessage('Your session has expired or is no longer authorized. Sign in again.');
  },[update]);
  const api=useCallback((path,options={})=>request(path,{...options,token:session?.token,onUnauthorized:unauthorized}),[session?.token,unauthorized]);
  useEffect(()=>{
    if(!session?.token) return;
    const controller=new AbortController();
    const token=session.token;
    // Startup/check on token changes. Server, not JWT parsing, supplies live user role.
    setChecking(true);
    request('/api/auth/me',{token,onUnauthorized:unauthorized,signal:controller.signal}).then(user=>{
      if(!controller.signal.aborted&&tokenRef.current===token) {
        update({token,user});setChecking(false);
      }
    }).catch(error=>{
      if(!controller.signal.aborted&&tokenRef.current===token) {
        update(null);setChecking(false);setMessage(error.message);
      }
    });
    return ()=>controller.abort();
  },[session?.token,unauthorized,update]);
  if(checking&&session) return <main className="session-loading"><Loading text="Checking session…"/></main>;
  if(!session) return <Login sessionMessage={message} onLogin={value=>{setMessage('');setChecking(true);update(value);}}/>;
  return <Workspace key={session.user.id} api={api} session={session} onLogout={()=>{update(null);setMessage('');setChecking(false);}}/>;
}
