import { useState } from 'react';
import { useResource } from '../hooks.js';
import { date, label, money, shortId } from '../model.js';
import { Status, Notice, Empty, Loading, PageHeader, Pagination, Refresh, Field } from '../components/ui.jsx';

export function Orders({api,onOpen}) {
  const [page,setPage]=useState(0);
  const [query,setQuery]=useState('');
  const result=useResource(signal=>api('/api/orders?page='+page+'&size=20',{signal}),[api,page]);
  const rows=(result.data?.items||[]).filter(o=>[o.orderNumber,o.customerReference,o.status].some(v=>String(v).toLowerCase().includes(query.toLowerCase().trim())));
  return <>
    <PageHeader title="Orders" description="Read-only order catalog and shipment records." actions={<Refresh onClick={result.refresh} disabled={result.loading}/>}/>
    <section className="panel">
      <div className="panel-header toolbar"><div><h2>Order catalog</h2><p>{result.data?.totalElements??'—'} orders</p></div><label className="search"><span aria-hidden="true">⌕</span><input value={query} onChange={e=>setQuery(e.target.value)} aria-label="Search current order page" placeholder="Search orders on this page"/></label></div>
      <Notice>{result.error}</Notice>{result.loading?<Loading/>:rows.length?
        <div className="table-wrap"><table><thead><tr><th>Order</th><th>Customer reference</th><th>Status</th><th>Placed</th><th><span className="sr-only">Open</span></th></tr></thead>
          <tbody>{rows.map(o=><tr key={o.id}><td><button className="text-link" onClick={()=>onOpen(o.id)}>{o.orderNumber}</button></td><td>{o.customerReference||'—'}</td><td><Status value={o.status}/></td><td>{date(o.placedAt)}</td><td><button className="icon-button" aria-label={'Open '+o.orderNumber} onClick={()=>onOpen(o.id)}>›</button></td></tr>)}</tbody></table></div>
        :<Empty title="No matching orders" text="Enable demo business data in Spring Boot if you need sample orders."/>}
      <Pagination data={result.data} page={page} setPage={setPage} loading={result.loading}/>
    </section>
  </>;
}

export function OrderDetail({api,user,id,onBack,onCreate}) {
  const result=useResource(signal=>api('/api/orders/'+id,{signal}),[api,id]);
  const data=result.data;
  return <>
    <button className="back-link" onClick={onBack}>‹ Back to orders</button>
    <PageHeader title={data?.order?.orderNumber||'Order detail'} description={data?'Order ID '+data.order.id:shortId(id)}
      actions={<><Refresh onClick={result.refresh} disabled={result.loading}/>{user.role==='ANALYST'&&data&&<button className="button primary" onClick={()=>onCreate(id)}>+ Create case</button>}</>}/>
    <Notice>{result.error}</Notice>{result.loading?<Loading/>:data&&<>
      <section className="panel content-panel">
        <div className="section-heading"><h2>Order summary</h2><Status value={data.order.status}/></div>
        <div className="field-grid"><Field label="Customer reference">{data.order.customerReference}</Field><Field label="Placed at">{date(data.order.placedAt)}</Field><Field label="Total amount">{money(data.totalAmount,data.order.currency)}</Field></div>
      </section>
      <section className="panel">
        <div className="panel-header"><h2>Order items</h2></div>
        {data.items?.length?<div className="table-wrap"><table><thead><tr><th>Product</th><th>SKU</th><th>Quantity</th><th>Unit price</th></tr></thead><tbody>{data.items.map(item=><tr key={item.id}><td>{item.productName}</td><td className="mono">{item.sku}</td><td>{item.quantity}</td><td>{money(item.unitPrice,data.order.currency)}</td></tr>)}</tbody></table></div>:<Empty title="No items recorded"/>}
      </section>
      <section className="panel content-panel"><h2>Shipments</h2>{data.shipments?.length?data.shipments.map(s=><article key={s.id} className="shipment">
        <div className="section-heading"><strong>{s.trackingNumber||shortId(s.id)}</strong><Status value={s.status}/></div>
        <div className="field-grid"><Field label="Carrier">{s.carrier}</Field><Field label="Expected delivery">{date(s.expectedDeliveryAt)}</Field><Field label="Delivered at">{date(s.deliveredAt)}</Field></div>
        {s.deliveryEvidence && <div className="subtle-card"><strong>Delivery evidence</strong><p>{s.deliveryEvidence}</p></div>}
        <h3>Tracking history</h3>{s.events?.length?<ol className="timeline">{s.events.map(event=><li key={event.id}><span className="timeline-dot"/><div><strong>{label(event.eventType)}</strong><div className="muted">{date(event.occurredAt)}</div><p>{event.description}</p></div></li>)}</ol>:<p className="muted">No tracking events recorded.</p>}
      </article>):<Empty title="No shipments recorded"/>}</section>
    </>}
  </>;
}

export function Users({api}) {
  const result=useResource(signal=>api('/api/admin/users',{signal}),[api]);
  return <><PageHeader title="Users" description="Read-only account directory. Workflow actions remain role restricted." actions={<Refresh onClick={result.refresh} disabled={result.loading}/>}/><section className="panel">
    <div className="panel-header"><h2>Account directory</h2></div><Notice>{result.error}</Notice>{result.loading?<Loading/>:result.data?.length?<div className="table-wrap"><table><thead><tr><th>Email</th><th>Role</th><th>Account status</th><th>Created</th></tr></thead><tbody>{result.data.map(u=><tr key={u.id}><td>{u.email}</td><td><span className="role-chip">{label(u.role)}</span></td><td><span className={'status '+(u.active?'status-green':'status-red')}><span className="status-dot"/>{u.active?'Active':'Inactive'}</span></td><td>{date(u.createdAt)}</td></tr>)}</tbody></table></div>:<Empty title="No users found"/>}</section></>;
}
