import React, { useState, useEffect, useCallback, useRef } from 'react';
import { authFetch } from '../auth';

const api = '/api/documents';
const historyDate = new Intl.DateTimeFormat('en-IN', {
  dateStyle: 'medium', timeStyle: 'short'
});
function formatCreatedAt(value) {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? 'Date unavailable' : historyDate.format(date);
}
async function request(path = '', options = {}) {
  const response = await authFetch(api + path, options);
  if (!response.ok) {
    const messages = {400:'Invalid PDF or question. Use a readable PDF with at most 100 pages.', 404:'Document not found.', 413:'PDF exceeds the upload limit.', 429:'Document processing is busy. Try again shortly.', 503:'Local AI provider is unavailable. Check Chat Mode and Ollama.'};
    throw new Error(messages[response.status] || 'Document request failed (' + response.status + ').');
  }
  return response.status === 204 ? null : response.json();
}

export default function DocumentStudio({ active }) {
  const [docs, setDocs] = useState([]);
  const [selected, setSelected] = useState(null);
  const [file, setFile] = useState(null);
  const [question, setQuestion] = useState('');
  const [answer, setAnswer] = useState(null);
  const [history, setHistory] = useState([]);
  const [copied, setCopied] = useState(false);
  const [busy, setBusy] = useState('');
  const [error, setError] = useState('');
  const [confirm, setConfirm] = useState(null);
  const input = useRef(null);
  const load = useCallback(async () => {
    setBusy('Loading documents'); setError('');
    try { setDocs(await request()); }
    catch (e) { setError(e.message); }
    finally { setBusy(''); }
  }, []);
  useEffect(() => { if (active) load(); }, [active, load]);
  async function openDocument(id) {
    if (busy) return;
    setSelected(id); setAnswer(null); setQuestion(''); setConfirm(null);
    setHistory([]); setCopied(false); setBusy('Loading question history'); setError('');
    try { setHistory(await request('/' + id + '/history')); }
    catch (e) { setError(e.message); }
    finally { setBusy(''); }
  }
  async function copyAnswer() {
    try { await navigator.clipboard.writeText(answer.answer); setCopied(true); }
    catch { setError('Clipboard unavailable. Select and copy the answer manually.'); }
  }
  async function upload(e) {
    e.preventDefault();
    if (!file || busy) return;
    if (file.size > 10 * 1024 * 1024 || !file.name.toLowerCase().endsWith('.pdf')) {
      setError('Choose a PDF no larger than 10 MiB.'); return;
    }
    setBusy('Extracting text and generating embeddings'); setError('');
    try {
      const body = new FormData(); body.append('file', file);
      const doc = await request('', { method:'POST', body });
      setDocs(old => [doc, ...old]); setSelected(doc.id); setAnswer(null); setHistory([]); setQuestion(''); setCopied(false);
      setFile(null); if (input.current) input.current.value = '';
    } catch(e) { setError(e.message); }
    finally { setBusy(''); }
  }
  async function ask(e) {
    e.preventDefault(); if (!selected || !question.trim() || busy) return;
    setBusy('Searching document and generating answer'); setError(''); setAnswer(null); setCopied(false);
    try {
      const data = await request('/' + selected + '/ask', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({question:question.trim()})});
      setAnswer(data);
      setHistory(await request('/' + selected + '/history'));
    } catch(e) { setError(e.message); }
    finally { setBusy(''); }
  }
  async function remove(id) {
    if (busy) return;
    setBusy('Deleting document'); setError('');
    try {
      await request('/' + id, {method:'DELETE'});
      setDocs(old => old.filter(d => d.id !== id));
      if (selected === id) {setSelected(null); setAnswer(null); setHistory([]);}
      setConfirm(null);
    } catch(e) {setError(e.message);}
    finally {setBusy('');}
  }
  const current = docs.find(d => d.id === selected);
  return <div className="document-studio">
    <div className="panel-header"><h2>Your document workspace</h2><p className="panel-subtitle">Upload a readable PDF and ask questions grounded in its contents. Local inference only.</p></div>
    <form className="doc-upload" onSubmit={upload}>
      <label htmlFor="doc-file">Upload PDF <small>10 MiB · 100 pages maximum</small></label>
      <input ref={input} id="doc-file" type="file" accept=".pdf,application/pdf" disabled={!!busy} onChange={e=>setFile(e.target.files[0] || null)}/>
      <button className="primary-btn" disabled={!file || !!busy}>Upload &amp; index</button>
    </form>
    {error && <div className="error-banner" role="alert">{error}</div>}
    {busy && <p className="doc-status" role="status"><span className="spinner"/> {busy}…</p>}
    <div className="doc-layout">
      <div className="doc-list"><div className="doc-list-heading"><h3>My documents</h3><button className="copy-response" disabled={!!busy} onClick={load}>Refresh</button></div>
        {!docs.length && <p className="placeholder-text">No documents indexed yet.</p>}
        {docs.map(d=><div key={d.id} className={'doc-item '+(selected===d.id?'selected':'')}>
          <button className="doc-select" disabled={!!busy} onClick={()=>openDocument(d.id)}><strong>{d.filename}</strong><small>{d.pageCount} pages · {d.chunkCount} chunks</small></button>
          {confirm===d.id ? <div className="doc-confirm"><button disabled={!!busy} onClick={()=>remove(d.id)}>Delete</button><button disabled={!!busy} onClick={()=>setConfirm(null)}>Cancel</button></div> : <button className="doc-delete" disabled={!!busy} aria-label={'Delete '+d.filename} onClick={()=>setConfirm(d.id)}>×</button>}
        </div>)}
      </div>
      <div className="doc-question"><h3>{current ? current.filename : 'Ask your document'}</h3>
        <form className="field-stack" onSubmit={ask}><label>Your question<textarea value={question} maxLength={500} disabled={!current || !!busy} onChange={e=>setQuestion(e.target.value)} placeholder="What are the main points of this document?"/></label><button className="primary-btn" disabled={!current || !question.trim() || !!busy}>Ask document</button></form>
        {current && history.length > 0 && <details className="output-card"><summary>Question history · {history.length} recent answers</summary>{history.map(entry=><button key={entry.id} className="doc-select" style={{display:"block",width:"100%"}} disabled={!!busy} onClick={()=>{setQuestion(entry.question);setAnswer(entry);setCopied(false);}}><strong>{entry.question}</strong><small>{formatCreatedAt(entry.createdAt)}</small></button>)}</details>}
        {answer && <div className="output-card"><p className="output-label">DOCUMENT ANSWER</p><div className="doc-answer">{answer.answer}</div><button className="copy-response" onClick={copyAnswer}>{copied ? "Copied" : "Copy answer"}</button>
          {!!answer.sources?.length && <div className="doc-sources"><h3>Retrieved source excerpts</h3>{answer.sources.map(s=><details key={s.chunkIndex}><summary>Page {s.pageNumber} · similarity {Number(s.similarity).toFixed(2)}</summary><p>{s.content}</p></details>)}</div>}
        </div>}
      </div>
    </div>
  </div>;
}
