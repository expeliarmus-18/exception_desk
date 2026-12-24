import { useEffect, useRef } from 'react';
import { label } from '../model.js';

export function Status({value}) {
  const tone = ({OPEN:'blue',INVESTIGATING:'violet',RECOMMENDATION_READY:'teal',PENDING_APPROVAL:'amber',
    RESOLVED:'green',REJECTED:'red',INVESTIGATION_FAILED:'red',RUNNING:'violet',SUCCEEDED:'green',FAILED:'red',
    DELIVERED:'green',SHIPPED:'blue',IN_TRANSIT:'blue',EXCEPTION:'red',CANCELLED:'red',GUARDRAIL:'amber',
    COMPLETED:'green',APPROVED:'green'})[value] || 'neutral';
  return <span className={'status status-'+tone}><span className="status-dot"/>{label(value)}</span>;
}
export function Notice({type='error',children}) {
  return children ? <div className={'notice notice-'+type} role={type==='error'?'alert':'status'}>{children}</div> : null;
}
export function Empty({title='Nothing here yet',text,children}) {
  return <div className="empty"><div className="empty-mark" aria-hidden="true">□</div><h3>{title}</h3>{text&&<p>{text}</p>}{children}</div>;
}
export function Loading({text='Loading…'}) {
  return <div className="loading" role="status"><span className="spinner"/>{text}</div>;
}
export function PageHeader({title,description,actions}) {
  return <header className="page-heading"><div><h1>{title}</h1>{description&&<p>{description}</p>}</div>{actions&&<div className="page-actions">{actions}</div>}</header>;
}
export function Pagination({data,page,setPage,loading}) {
  if (!data) return null;
  return <div className="pagination"><span>{data.totalElements} records · Page {data.totalPages===0?0:page+1} of {data.totalPages}</span>
    <div className="button-group"><button className="button small secondary" disabled={loading||page===0} onClick={()=>setPage(p=>p-1)}>‹ Previous</button><button className="button small secondary" disabled={loading||page+1>=data.totalPages} onClick={()=>setPage(p=>p+1)}>Next ›</button></div></div>;
}
export function Refresh({onClick,disabled}) {
  return <button className="button secondary" onClick={onClick} disabled={disabled}><span aria-hidden="true">↻</span> Refresh</button>;
}
export function Field({label:caption,children}) {
  return <div className="field-value"><span>{caption}</span><div>{children??'—'}</div></div>;
}
export function ListText({values,empty='None recorded'}) {
  return values?.length ? <ul className="detail-list">{values.map((value,i)=><li key={i}>{String(value)}</li>)}</ul> : <p className="muted">{empty}</p>;
}
export function Modal({title,subtitle,onClose,children,busy}) {
  const dialog=useRef(null);
  useEffect(()=>{
    const prior=document.activeElement;
    const previousOverflow=document.body.style.overflow;
    document.body.style.overflow='hidden';
    dialog.current?.focus();
    return ()=>{document.body.style.overflow=previousOverflow;if(prior?.isConnected) prior.focus();};
  },[]);
  function keyboard(e) {
    if(e.key==='Escape'&&!busy) {e.preventDefault();onClose();}
    if(e.key==='Tab') {
      const controls=Array.from(dialog.current?.querySelectorAll('button:not(:disabled),input:not(:disabled),select:not(:disabled),textarea:not(:disabled),[tabindex="0"]')||[]);
      if(!controls.length){e.preventDefault();return;}
      const first=controls[0],last=controls[controls.length-1];
      if(e.shiftKey&&(document.activeElement===first||document.activeElement===dialog.current)){e.preventDefault();last.focus();}
      else if(!e.shiftKey&&document.activeElement===last){e.preventDefault();first.focus();}
    }
  }
  return <div className="dialog-backdrop" onMouseDown={e=>{if(e.target===e.currentTarget&&!busy) onClose();}}>
    <section ref={dialog} tabIndex={-1} className="dialog" role="dialog" aria-modal="true" aria-label={title} onKeyDown={keyboard}>
      <header className="dialog-header"><div><h2>{title}</h2>{subtitle&&<p>{subtitle}</p>}</div><button className="icon-button" aria-label="Close dialog" onClick={onClose} disabled={busy}>×</button></header>{children}
    </section>
  </div>;
}
