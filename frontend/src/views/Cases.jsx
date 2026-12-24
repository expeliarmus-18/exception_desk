import { useState } from 'react';
import { CATEGORIES, STATUSES, label, date, caseRef, shortId } from '../model.js';
import { getPending, mutate } from '../api.js';
import { useResource, useLock } from '../hooks.js';
import { Status, Notice, Empty, Loading, PageHeader, Pagination, Refresh, Modal } from '../components/ui.jsx';

export function Cases({api,user,onOpen,onCreate}) {
  const [page,setPage]=useState(0);
  const [query,setQuery]=useState('');
  const [status,setStatus]=useState('');
  const resource=useResource(signal=>api('/api/cases?page='+page+'&size=20',{signal}),[api,page]);
  const rows=resource.data?.items||[];
  const filtered=rows.filter(c=>(!status||c.status===status) && (!query ||
    [caseRef(c.id),c.id,c.orderId,label(c.category),c.description].some(v=>String(v).toLowerCase().includes(query.toLowerCase().trim()))));
  return <>
    <PageHeader title="Exception cases" description={user.role==='ANALYST'?'Cases you created or are assigned to.':'Monitor and review exception investigations.'}
      actions={<><Refresh onClick={resource.refresh} disabled={resource.loading}/>{user.role==='ANALYST'&&<button className="button primary" onClick={()=>onCreate()}>+ New case</button>}</>}/>
    {resource.data&&<div className="metrics">
      <div className="metric"><span>Visible cases</span><strong>{resource.data.totalElements}</strong><small>All pages</small></div>
      <div className="metric"><span>Open & failed</span><strong>{rows.filter(c=>['OPEN','INVESTIGATION_FAILED','REJECTED'].includes(c.status)).length}</strong><small>Current page</small></div>
      <div className="metric"><span>Pending approval</span><strong>{rows.filter(c=>c.status==='PENDING_APPROVAL').length}</strong><small>Current page</small></div>
      <div className="metric"><span>Resolved</span><strong>{rows.filter(c=>c.status==='RESOLVED').length}</strong><small>Current page</small></div>
    </div>}
    <section className="panel">
      <div className="panel-header toolbar"><div><h2>Case queue</h2><p>{filtered.length} displayed on this page</p></div>
        <div className="filters">
          <label className="search"><span aria-hidden="true">⌕</span><input aria-label="Search current page" placeholder="Search cases on this page" value={query} onChange={e=>setQuery(e.target.value)}/></label>
          <select aria-label="Filter by status" value={status} onChange={e=>setStatus(e.target.value)}><option value="">All statuses</option>{STATUSES.map(s=><option key={s} value={s}>{label(s)}</option>)}</select>
        </div>
      </div>
      <Notice>{resource.error}</Notice>
      {resource.loading?<Loading/>:!filtered.length?<Empty title={rows.length?'No matching cases':'No cases yet'} text={rows.length?'Try another search or status.':user.role==='ANALYST'?'Create a case for an existing order to begin.':'New cases will appear here.'}
        >{!rows.length&&user.role==='ANALYST'&&<button className="button primary" onClick={()=>onCreate()}>Create a case</button>}</Empty>:
        <div className="table-wrap"><table><thead><tr><th>Case / issue</th><th>Category</th><th>Status</th><th>Assignment</th><th>Updated</th><th><span className="sr-only">Open</span></th></tr></thead>
          <tbody>{filtered.map(c=><tr key={c.id}><td className="case-cell"><button className="text-link case-link" onClick={()=>onOpen(c.id)}>{caseRef(c.id)}</button><div className="case-description" title={c.description}>{c.description}</div></td>
            <td>{label(c.category)}</td><td><Status value={c.status}/></td><td>{c.assignedTo===user.id?'You':c.assignedTo?<span title={c.assignedTo}>{shortId(c.assignedTo)}</span>:<span className="muted">Unassigned</span>}</td><td className="nowrap">{date(c.updatedAt)}</td>
            <td><button className="icon-button" aria-label={'Open '+caseRef(c.id)} onClick={()=>onOpen(c.id)}>›</button></td></tr>)}</tbody></table></div>}
      <Pagination data={resource.data} page={page} setPage={setPage} loading={resource.loading}/>
    </section>
  </>;
}

export function CreateCase({api,user,initialOrder,onClose,onCreated}) {
  const path='/api/cases';
  const pending=getPending(user.id,path);
  const [order,setOrder]=useState(pending?.body?.orderId||initialOrder||'');
  const [category,setCategory]=useState(pending?.body?.category||CATEGORIES[0]);
  const [description,setDescription]=useState(pending?.body?.description||'');
  const [page,setPage]=useState(0);
  const [error,setError]=useState('');
  const {busy,run}=useLock();
  const orders=useResource(signal=>api('/api/orders?page='+page+'&size=20',{signal}),[api,page]);
  const fixed=Boolean(pending);
  // Preserve a selected order when paging, even if not on the visible page.
  const visible=orders.data?.items||[];
  const selected=visible.some(o=>o.id===order);
  async function submit(e) {
    e.preventDefault();
    if (!order||!description.trim()) {setError('Select an order and describe the exception.');return;}
    await run(async()=>{
      setError('');
      try {
        const {data}=await mutate(api,user.id,path,{orderId:order,category,description:description.trim()},{retry:fixed});
        onCreated(data.id);
      } catch(e) {setError(e.message);}
    });
  }
  return <Modal title="Create exception case" subtitle="Link an existing order and describe the reported issue." onClose={onClose} busy={busy}>
    <form onSubmit={submit} className="form-stack">
      {fixed&&<Notice type="warning">A previous create request has an uncertain outcome. Retry the same request to avoid creating a duplicate.</Notice>}
      <Notice>{error||orders.error}</Notice>
      <label>Order<select aria-label="Order" required value={order} onChange={e=>setOrder(e.target.value)} disabled={busy||fixed||orders.loading}>
        <option value="">Choose an order</option>{order&&!selected&&<option value={order}>{shortId(order)} · selected order</option>}
        {visible.map(o=><option key={o.id} value={o.id}>{o.orderNumber} · {label(o.status)}</option>)}</select></label>
      {!fixed&&orders.data?.totalPages>1&&<Pagination data={orders.data} page={page} setPage={setPage} loading={orders.loading||busy}/>}
      <label>Exception category<select aria-label="Exception category" value={category} onChange={e=>setCategory(e.target.value)} disabled={busy||fixed}>{CATEGORIES.map(c=><option key={c} value={c}>{label(c)}</option>)}</select></label>
      <label>Issue description<textarea aria-label="Issue description" required maxLength={2000} rows={5} placeholder="Describe what happened and what the customer reported…" value={description} onChange={e=>setDescription(e.target.value)} disabled={busy||fixed}/><span className="input-help">{description.length}/2000 characters</span></label>
      <div className="dialog-footer"><button type="button" className="button secondary" onClick={onClose} disabled={busy}>Cancel</button><button className="button primary" type="submit" disabled={busy||!order||!description.trim()}>{busy?'Saving…':fixed?'Retry previous request':'Create case'}</button></div>
    </form>
  </Modal>;
}
