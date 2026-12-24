import { useState } from 'react';
import { allowedActions, workflowPayload, actionMessage, label, shortId, caseRef, date } from '../model.js';
import { getPending, mutate } from '../api.js';
import { useResource, useLock } from '../hooks.js';
import { Status, Notice, Empty, Loading, PageHeader, Pagination, Refresh, Field, ListText, Modal } from '../components/ui.jsx';

const ACTIONS=['assign','investigate','submit','approve','reject'];
function stable(value) {
  if(Array.isArray(value)) return value.map(stable);
  if(value&&typeof value==='object') return Object.fromEntries(Object.keys(value).sort().map(k=>[k,stable(value[k])]));
  return value;
}

export function CaseDetail({api,user,id,onBack,onOrder}) {
  const path='/api/cases/'+id;
  const [tab,setTab]=useState('overview');
  const [message,setMessage]=useState(null);
  const [dialog,setDialog]=useState(null);
  const [last,setLast]=useState(null);
  const [activeAction,setActiveAction]=useState('');
  const {busy,run}=useLock();
  const resource=useResource(async signal=>{
    const [c,history]=await Promise.all([api(path,{signal}),api(path+'/investigations?page=0&size=20',{signal})]);
    const order=await api('/api/orders/'+c.orderId,{signal});
    return {c,history,order};
  },[api,id]);
  const c=resource.data?.c;
  const latest=resource.data?.history?.items?.[0];
  const order=resource.data?.order?.order;
  const actions=allowedActions(user,c,latest);
  const pending=ACTIONS.find(action=>getPending(user.id,path+'/'+action));
  const blocked=busy||resource.loading||Boolean(resource.error)||Boolean(pending);

  async function doAction(action,fields={},retry=false) {
    await run(async()=>{
      setMessage(null);setActiveAction(action);
      try {
        const route=path+'/'+action;
        const body=retry ? getPending(user.id,route)?.body : workflowPayload(action,c,fields);
        if(!body) throw new Error('No previous request is available.');
        const result=await mutate(api,user.id,route,body,{retry});
        if(action==='investigate') setLast({ ...result,route });
        setMessage(actionMessage(action,result.data));
        setDialog(null);
        setTab('overview');
      } catch(error) {
        setMessage({type:'error',text:error.message+(error.ambiguous?' The original request key is saved; retry the same request, not a new investigation.':'')});
        // Close the dialog when the server might already have processed the action.
        if(error.ambiguous) setDialog(null);
      } finally {
        resource.refresh();setActiveAction('');
      }
    });
  }
  async function replay() {
    if(!last) return;
    await run(async()=>{
      setActiveAction('replay');setMessage(null);
      try {
        const response=await api(last.route,{method:'POST',key:last.request.key,body:last.request.body,timeout:130000});
        const same=JSON.stringify(stable(response))===JSON.stringify(stable(last.data));
        setMessage({type:same?'success':'error',text:same?'Idempotency verified: the same key and body returned the exact saved response. No new investigation was created.':'Replay returned a different response. Review the investigation history.'});
      } catch(error){setMessage({type:'error',text:'Replay check: '+error.message});}
      finally { resource.refresh();setActiveAction(''); }
    });
  }
  return <>
    <button className="back-link" onClick={onBack} disabled={busy}>‹ Back to cases</button>
    <PageHeader title={c?caseRef(c.id):'Case detail'} description={c?label(c.category)+' · '+(order?.orderNumber||shortId(c.orderId)):shortId(id)}
      actions={<Refresh onClick={resource.refresh} disabled={busy||resource.loading}/>}/>
    <Notice>{resource.error}</Notice>
    {message&&<Notice type={message.type}>{message.text}</Notice>}
    {pending&&<div className="notice notice-warning pending-notice"><div><strong>Previous request needs confirmation</strong><p>{label(pending)} may already have been processed. Retry with the original key and body to recover its saved outcome.</p></div>
      <button className="button secondary" disabled={busy||resource.loading} onClick={()=>doAction(pending,{},true)}>Retry same request</button></div>}
    {busy&&<div className="notice notice-info"><span className="spinner"/><span>{activeAction==='investigate'?'Investigation request in progress. The AI service may take up to 90 seconds on its default configuration.':activeAction==='replay'?'Checking the saved idempotent response…':'Saving changes…'}</span></div>}
    {resource.loading&&!c?<Loading/>:c&&<>
      <div className="case-top panel content-panel">
        <div className="section-heading"><div className="eyebrow">{order?.orderNumber||'Order '+shortId(c.orderId)}</div><Status value={c.status}/></div>
        <h2 className="case-title">{c.description}</h2>
        <div className="field-grid case-meta"><Field label="Assigned analyst">{c.assignedTo===user.id?'You':c.assignedTo?<span title={c.assignedTo}>{shortId(c.assignedTo)}</span>:'Unassigned'}</Field><Field label="Created">{date(c.createdAt)}</Field><Field label="Updated">{date(c.updatedAt)}</Field><Field label="Version">{c.version}</Field></div>
        <button className="text-link" onClick={()=>onOrder(c.orderId)} disabled={busy}>View linked order →</button>
      </div>
      <div className="tabs" role="tablist" aria-label="Case details">{[['overview','Overview'],['history','Investigation history'],['audit','Audit trail']].map(([key,name])=><button key={key} type="button" role="tab" aria-selected={tab===key} className={tab===key?'tab active':'tab'} onClick={()=>setTab(key)}>{name}</button>)}</div>
      {tab==='overview'&&<div className="detail-layout">
        <div className="detail-main">
          {latest?<Investigation investigation={latest}/>:<section className="panel content-panel"><h2>Investigation</h2><Empty title="No investigation yet" text={c.assignedTo?'The assigned analyst can start an AI investigation.':'A manager must assign an analyst before investigation.'}/></section>}
        </div>
        <aside className="detail-side">
          <section className="panel content-panel actions-panel">
            <h2>Workflow actions</h2>
            <p className="muted">{user.role==='ADMIN'?'Your role can review cases but cannot change their workflow.':'Available actions depend on the current status and your role.'}</p>
            {actions.assign&&<button className="button primary full" disabled={blocked} onClick={()=>setDialog('assign')}>{c.assignedTo?'Reassign analyst':'Assign analyst'}</button>}
            {actions.investigate&&<button className="button primary full" disabled={blocked} onClick={()=>doAction('investigate')}>{c.status==='OPEN'?'Start AI investigation':'Start a new investigation'}</button>}
            {actions.submit&&<button className="button primary full" disabled={blocked} onClick={()=>setDialog('submit')}>Submit for approval</button>}
            {actions.decide&&<><button className="button primary full" disabled={blocked} onClick={()=>setDialog('approve')}>Approve recommendation</button><button className="button danger-outline full" disabled={blocked} onClick={()=>setDialog('reject')}>Reject recommendation</button></>}
            {!Object.values(actions).some(Boolean)&&<div className="subtle-card">
              {c.status==='INVESTIGATING'?'An investigation is running. Refresh to check its status.':c.status==='RESOLVED'?'This case is resolved.':!c.assignedTo?'Awaiting manager assignment.':c.status==='PENDING_APPROVAL'?'Awaiting manager decision.':'No actions are available for your role at this stage.'}
            </div>}
            {last&&<div className="replay-action"><button className="button secondary full" onClick={replay} disabled={busy||Boolean(pending)}>Verify replay</button><p className="muted">Check the last investigation without creating another attempt.</p></div>}
          </section>
          <section className="panel content-panel"><h2>Workflow</h2><WorkflowSteps c={c}/></section>
        </aside>
      </div>}
      {tab==='history'&&<History api={api} path={path} revision={resource.data}/>}
      {tab==='audit'&&<Audit api={api} path={path} revision={resource.data}/>}
      {dialog==='assign'&&<AssignDialog api={api} user={user} current={c} busy={busy} onClose={()=>setDialog(null)} onSubmit={fields=>doAction('assign',fields)}/>}
      {['approve','reject','submit'].includes(dialog)&&<DecisionDialog type={dialog} latest={latest} busy={busy} onClose={()=>setDialog(null)} onSubmit={fields=>doAction(dialog,fields)}/>}
    </>}
  </>;
}
function WorkflowSteps({c}) {
  const stages=['OPEN','INVESTIGATING','RECOMMENDATION_READY','PENDING_APPROVAL','RESOLVED'];
  const index=stages.indexOf(c.status);
  const exceptional=['INVESTIGATION_FAILED','REJECTED'].includes(c.status);
  return <ol className="workflow-steps">{stages.map((s,i)=><li key={s} className={index===i?'current':index>i?'done':''}><span className="step-dot">{index>i?'✓':i+1}</span><span>{label(s)}</span></li>)}{exceptional&&<li className="exception"><span className="step-dot">!</span><span>{label(c.status)}</span></li>}</ol>;
}
function AssignDialog({api,current,busy,onClose,onSubmit}) {
  const [page,setPage]=useState(0);
  const [analyst,setAnalyst]=useState('');
  const resource=useResource(signal=>api('/api/assignees?page='+page+'&size=20',{signal}),[api,page]);
  const available=resource.data?.items||[];
  return <Modal title={current.assignedTo?'Reassign case':'Assign case'} subtitle="Choose an active analyst to investigate this case." onClose={onClose} busy={busy}>
    <form className="form-stack" onSubmit={e=>{e.preventDefault();if(analyst)onSubmit({analystId:analyst});}}>
      <Notice>{resource.error}</Notice>{resource.loading?<Loading/>:<label>Analyst<select aria-label="Analyst" required value={analyst} onChange={e=>setAnalyst(e.target.value)} disabled={busy}>
        <option value="">Select an analyst</option>{analyst&&!available.some(a=>a.id===analyst)&&<option value={analyst}>Selected analyst · {shortId(analyst)}</option>}
        {available.map(a=><option key={a.id} value={a.id} disabled={a.id===current.assignedTo}>{a.email}{a.id===current.assignedTo?' (currently assigned)':''}</option>)}</select></label>}
      {resource.data?.totalPages>1&&<Pagination data={resource.data} page={page} setPage={setPage} loading={busy||resource.loading}/>}
      <div className="dialog-footer"><button type="button" className="button secondary" disabled={busy} onClick={onClose}>Cancel</button><button className="button primary" disabled={busy||resource.loading||!analyst||analyst===current.assignedTo}>{busy?'Saving…':'Assign analyst'}</button></div>
    </form>
  </Modal>;
}
function DecisionDialog({type,latest,busy,onClose,onSubmit}) {
  const [reason,setReason]=useState('');
  const submit=type==='submit';
  const title=submit?'Submit recommendation':type==='approve'?'Approve recommendation':'Reject recommendation';
  return <Modal title={title} subtitle={'Investigation attempt '+(latest?.attempt??'—')} onClose={onClose} busy={busy}>
    <form className="form-stack" onSubmit={e=>{e.preventDefault();onSubmit({investigationId:latest.id,reason});}}>
      <div className="subtle-card"><strong>{label(latest?.recommendation?.action)}</strong><p>{latest?.recommendation?.summary||latest?.recommendation?.reason}</p></div>
      {submit?<p className="muted">The manager will review the recommendation and its evidence. Submission does not execute any order or refund action.</p>:
        <label>Decision reason<textarea aria-label="Decision reason" required maxLength={1000} rows={4} value={reason} onChange={e=>setReason(e.target.value)} disabled={busy} placeholder="Record why you are making this decision."/><span className="input-help">{reason.length}/1000 characters</span></label>}
      <div className="dialog-footer"><button className="button secondary" type="button" onClick={onClose} disabled={busy}>Cancel</button><button className={'button '+(type==='reject'?'danger':'primary')} disabled={busy||!latest||(!submit&&!reason.trim())}>{busy?'Saving…':title}</button></div>
    </form>
  </Modal>;
}
function Investigation({investigation:i}) {
  const e=i.evidence||{}, rec=i.recommendation;
  const facts=e.facts||[], policies=e.policies||[], trace=e.trace||[];
  const citedFacts=new Set(rec?.evidence_ids||[]), citedPolicies=new Set(rec?.policy_chunk_ids||[]);
  return <>
    <section className="panel content-panel recommendation">
      <div className="section-heading"><div><h2>Investigation #{i.attempt}</h2><p className="muted">{i.provider} · {e.model||'Model not recorded'} · {date(i.startedAt)}</p></div><Status value={i.status}/></div>
      {i.status==='RUNNING'?<Loading text="Investigation is running; refresh to check the saved result."/>:i.status==='FAILED'?<Notice>Attempt failed: <strong>{i.errorCode||'Unknown error'}</strong>. Start a new attempt after resolving the issue.</Notice>:rec?
        <><div className="recommendation-box"><div className="eyebrow">Recommended next step</div><h3>{label(rec.action)}</h3><p>{rec.summary||rec.reason}</p>{rec.rationale&&<p>{rec.rationale}</p>}<div className="recommendation-footer"><span className="role-chip">{rec.source||i.provider}</span>{e.requires_human_approval&&<span className="status status-amber"><span className="status-dot"/>Human approval required</span>}</div></div>
          {i.provider==='LOCAL_WORKFLOW_MOCK'&&<Notice type="warning">Historical local workflow fixture — not a real AI investigation.</Notice>}
          {!!e.guardrail_reasons?.length&&<div className="subsection"><h3>Guardrail reasons</h3><ListText values={e.guardrail_reasons}/></div>}
          <div className="subsection"><h3>Missing information</h3><ListText values={rec.missing_information||e.missing_information}/></div></>:<Empty title="No recommendation recorded"/>}
      {i.approval&&<div className="decision-box"><div className="section-heading"><h3>Manager decision</h3><Status value={i.approval.decision}/></div><p>{i.approval.reason}</p><p className="muted">{date(i.approval.decidedAt)} · {shortId(i.approval.decidedBy)}</p></div>}
    </section>
    {trace.length>0&&<section className="panel content-panel"><div className="section-heading"><h2>Agent execution</h2><span className="role-chip">{e.llm_calls??0} LLM {e.llm_calls===1?'call':'calls'}</span></div>
      <div className="agent-list">{trace.map((step,index)=><div className="agent-step" key={step.agent}><span className="agent-number">{index+1}</span><div><strong>{label(step.agent)}</strong><div className="muted">{step.llm_calls} LLM {step.llm_calls===1?'call':'calls'} · {(Number(step.duration_ms)/1000).toFixed(2)} s</div></div><Status value={step.status}/></div>)}</div>
      {e.classification&&<div className="subtle-card"><strong>Inferred category: {label(e.classification.category)}</strong><p>{e.classification.summary}</p></div>}
    </section>}
    {(facts.length>0||e.findings?.length>0)&&<section className="panel content-panel"><div className="section-heading"><h2>Supporting evidence</h2><span className="role-chip">{facts.length} facts</span></div>
      <p className="muted">{e.snapshot_origin==='SPRING_AUTHORIZED_ORDER'?'Case-scoped order data from Spring Boot.':label(e.snapshot_source)}</p>
      {!!e.findings?.length&&<ListText values={e.findings}/>}
      <div className="evidence-list">{facts.map(f=><article className={'evidence-card '+(citedFacts.has(f.evidence_id)?'cited':'')} key={f.evidence_id}><div className="section-heading"><strong>{f.evidence_id} · {label(f.tool)}</strong>{citedFacts.has(f.evidence_id)&&<span className="citation-tag">Cited</span>}</div><p>{f.summary}</p><code className="source-id">Source: {f.source_id}</code></article>)}</div>
    </section>}
    {policies.length>0&&<section className="panel content-panel"><div className="section-heading"><h2>Retrieved policies</h2><span className="role-chip">{policies.length} {policies.length===1?'passage':'passages'}</span></div>
      <div className="policy-list">{policies.map(p=><details key={p.chunk_id} className={'policy-card '+(citedPolicies.has(p.chunk_id)?'cited':'')}><summary><div><strong>{p.title}</strong><small>{p.policy_code} · v{p.policy_version} · Passage {p.chunk_index+1}</small></div>{citedPolicies.has(p.chunk_id)&&<span className="citation-tag">Cited</span>}</summary><div className="policy-body"><p className="policy-text">{p.text}</p><div className="policy-scores"><span>Cosine {Number(p.cosine_score).toFixed(3)}</span><span>BM25 {Number(p.bm25_score).toFixed(2)}</span><span>RRF {Number(p.rrf_score).toFixed(4)}</span></div><code className="source-id">{p.chunk_id}</code></div></details>)}</div>
    </section>}
    {!!e.blockers?.length&&<section className="panel content-panel"><h2>Investigation blockers</h2><ListText values={e.blockers}/></section>}
  </>;
}
function History({api,path,revision}) {
  const [page,setPage]=useState(0);
  const [expanded,setExpanded]=useState(null);
  const result=useResource(signal=>api(path+'/investigations?page='+page+'&size=20',{signal}),[api,path,page,revision]);
  const selected=result.data?.items?.find(i=>i.id===expanded);
  return <><section className="panel"><div className="panel-header"><h2>Investigation history</h2><p>Every attempt and its recorded outcome.</p></div><Notice>{result.error}</Notice>{result.loading?<Loading/>:result.data?.items?.length?<div className="table-wrap"><table><thead><tr><th>Attempt</th><th>Provider</th><th>Status</th><th>Recommendation</th><th>Started</th></tr></thead><tbody>{result.data.items.map(i=><tr key={i.id}><td><button className="text-link" onClick={()=>setExpanded(expanded===i.id?null:i.id)}>#{i.attempt} {expanded===i.id?'▴':'▾'}</button></td><td>{i.provider}</td><td><Status value={i.status}/></td><td>{label(i.recommendation?.action)||'—'}</td><td>{date(i.startedAt)}</td></tr>)}</tbody></table></div>:<Empty title="No investigations recorded"/>}<Pagination data={result.data} page={page} setPage={p=>{setPage(p);setExpanded(null);}} loading={result.loading}/></section>{selected&&<Investigation investigation={selected}/>}</>;
}
function Audit({api,path,revision}) {
  const [page,setPage]=useState(0);
  const result=useResource(signal=>api(path+'/audit?page='+page+'&size=20',{signal}),[api,path,page,revision]);
  return <section className="panel"><div className="panel-header"><h2>Audit trail</h2><p>Chronological record of case mutations.</p></div><Notice>{result.error}</Notice>{result.loading?<Loading/>:result.data?.items?.length?<div className="audit-list">{result.data.items.map(a=><article className="audit-event" key={a.id}><span className="audit-dot"/><div><div className="section-heading"><strong>{label(a.action)}</strong><span className="muted">{date(a.occurredAt)}</span></div><p>{a.fromStatus?label(a.fromStatus)+' → ':''}{label(a.toStatus)}</p><span className="muted">Actor {shortId(a.actorId)}{a.investigationId?' · Attempt '+shortId(a.investigationId):''}</span>{a.details&&Object.keys(a.details).length>0&&<details className="audit-details"><summary>Details</summary><pre>{JSON.stringify(a.details,null,2)}</pre></details>}</div></article>)}</div>:<Empty title="No audit events"/>}<Pagination data={result.data} page={page} setPage={setPage} loading={result.loading}/></section>;
}
