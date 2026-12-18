import React from 'react';
import { createRoot } from 'react-dom/client';
import './style.css';
function App() {
  return <main><p className="eyebrow">OPERATIONS WORKSPACE</p><h1>ExceptionDesk</h1><p>Business exception management with evidence-backed AI investigations.</p><section><h2>Foundation</h2><p>Application shell only. Authentication and case workflows are not yet implemented.</p></section></main>;
}
createRoot(document.getElementById('root')).render(<App />);
