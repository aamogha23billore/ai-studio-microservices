import React, { useEffect, useRef, useState } from 'react';
import { renderMarkdown } from '../utils/markdown';

export default function ChatComponent({ messages, pending, busy, error, title, onSend, onRetry, streamingText = '', generating = false, onStop }) {
  const [prompt, setPrompt] = useState('');
  const end = useRef(null);
  useEffect(() => { end.current?.scrollIntoView?.({ block: 'nearest' }); }, [messages, pending, streamingText]);
  async function submit(e) {
    e.preventDefault();
    const text = prompt.trim();
    if (!text || busy) return;
    setPrompt('');
    if (!(await onSend(text))) setPrompt(text);
  }
  return <div className="chat-workspace">
    <div className="chat-heading"><h2>{title || 'New conversation'}</h2><span>Private conversation</span></div>
    <div className="chat-transcript" aria-live="polite">
      {!messages.length && !pending && <div className="chat-empty"><span className="brand-mark" aria-hidden="true">✦</span><h3>What can I help you with?</h3><p>Explore ideas, solve problems or learn something new.</p><div className="suggestions">{['Explain Docker with an example', 'Help me prepare for a Java interview', 'Explain how REST APIs work'].map(s => <button key={s} type="button" disabled={busy} onClick={() => setPrompt(s)}>{s}</button>)}</div></div>}
      {messages.map(m => <article key={m.id} className={'chat-message '+m.role}><div className="message-label">{m.role === 'user' ? 'You' : 'AI Studio'}</div><div className="chat-response" dangerouslySetInnerHTML={{__html:renderMarkdown(m.content)}}/>{m.role === 'assistant' && <button type="button" className="history-action" onClick={()=>navigator.clipboard.writeText(m.content).catch(()=>{})}>Copy response</button>}</article>)}
      {pending && <><article className="chat-message user"><div className="message-label">You</div><div className="chat-response" style={{whiteSpace:'pre-wrap'}}>{pending}</div></article><article className="chat-message assistant"><div className="message-label">AI Studio</div>{streamingText ? <div className="chat-response" dangerouslySetInnerHTML={{__html:renderMarkdown(streamingText)}}/> : <p className="placeholder-text"><span className="spinner spinner-dark"/> Generating response…</p>}</article></>}
      <div ref={end}/>
    </div>
    {error && <div className="error-banner" role="alert">{error} <button className="history-action" onClick={onRetry} disabled={busy}>Reload history</button></div>}
    <form className="chat-composer" onSubmit={submit}>
      <textarea aria-label="Your AI prompt" placeholder="Ask anything…" value={prompt} maxLength={4000} disabled={busy} onChange={e=>setPrompt(e.target.value)} onKeyDown={e=>{if(e.key==='Enter'&&!e.shiftKey&&!e.nativeEvent.isComposing){e.preventDefault();submit(e);}}}/>
      {generating ? <button className="primary-btn" type="button" onClick={onStop}>■ Stop</button> : <button className="primary-btn" type="submit" disabled={busy||!prompt.trim()} aria-label="Ask AI">{busy?'Please wait…':'Send ↑'}</button>}
    </form>
    <p className="composer-note">Enter to send · Shift + Enter for a new line</p>
  </div>;
}
