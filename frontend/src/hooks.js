import { useCallback, useEffect, useRef, useState } from 'react';

// Requests from older views/sessions must never overwrite new state.
export function useResource(load, deps) {
  const [state,setState]=useState({data:null, loading:true, error:null});
  const [revision,setRevision]=useState(0);
  const refresh=useCallback(()=>{setState(s=>({...s,loading:true,error:null}));setRevision(n=>n+1);},[]);
  useEffect(()=>{
    let active=true;
    const controller=new AbortController();
    setState(s=>({data:s.data,loading:true,error:null}));
    Promise.resolve().then(()=>load(controller.signal)).then(data=>{
      if(active) setState({data,loading:false,error:null});
    }).catch(error=>{
      if(active) setState({data:null,loading:false,error:error.message});
    });
    return ()=>{active=false; controller.abort();};
  }, [...deps,revision]);
  return {...state,refresh};
}

export function useLock() {
  const lock=useRef(false);
  const [busy,setBusy]=useState(false);
  async function run(fn) {
    if (lock.current) return;
    lock.current=true;setBusy(true);
    try { return await fn(); } finally {lock.current=false;setBusy(false);}
  }
  return {busy,run};
}
