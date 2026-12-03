import React, { useState, useEffect } from 'react';
import './App.css';
import useConversations from './useConversations';
import { initializeAuth, accountName, signOut } from './auth';
import ImageGenerator from './components/ImageGenerator';
import ChatComponent from './components/ChatComponent';
import RecipeGenerator from './components/RecipeGenerator';

import DocumentStudio from './components/DocumentStudio';

const tools = [
  { id: 'chat', label: 'AI Chat', detail: 'Ask, explore and learn', icon: 'chat', component: ChatComponent },
  { id: 'image-generator', label: 'Image Studio', detail: 'Create visual concepts', icon: 'image', component: ImageGenerator },
  { id: 'documents', label: 'Document Studio', detail: 'Explore your PDF documents', icon: 'document', component: DocumentStudio },
  { id: 'recipe-generator', label: 'Recipe Lab', detail: 'Turn ingredients into ideas', icon: 'recipe', component: RecipeGenerator },
];

function ToolIcon({ name }) {
  return <svg width="21" height="21" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    {name === 'chat' && <path d="M21 11.5a8.5 8.5 0 0 1-8.5 8.5H4l1.7-4.2A8.5 8.5 0 1 1 21 11.5Z"/>}
    {name === 'image' && <><rect x="3" y="3" width="18" height="18" rx="3"/><circle cx="8.5" cy="8.5" r="1.5"/><path d="m3 17 6-6 4 4 3-3 5 5"/></>}
    {name === 'document' && <><path d="M6 3h8l4 4v14H6zM14 3v5h4M9 12h6M9 16h6"/></>}
    {name === 'recipe' && <><path d="M4 3v6a3 3 0 0 0 6 0V3M7 3v18M20 3c-4 2-5 5-5 9h5M20 3v18"/></>}
  </svg>;
}

const mode = import.meta.env.VITE_AI_STUDIO_MODE || 'all';
const chatEnabled = mode !== 'image';
const imageEnabled = mode !== 'chat';
const available = id => id === 'image-generator' ? imageEnabled : chatEnabled;

export function Workspace({ user = 'My account', onLogout = () => {} }) {
  const [activeTab, setActiveTab] = useState(chatEnabled ? 'chat' : 'image-generator');
  const chat = useConversations(chatEnabled);
  const [search, setSearch] = useState('');
  const [editing, setEditing] = useState(null);
  const [titleDraft, setTitleDraft] = useState('');
  const [deleting, setDeleting] = useState(null);
  const active = tools.find(tool => tool.id === activeTab);
  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand"><span className="brand-mark" aria-hidden="true">✦</span><div><strong>AI Studio</strong></div></div>
        <p className="nav-label">WORKSPACE</p>
        <nav className="tabs" aria-label="AI tools">
          {tools.map(tool => <button key={tool.id} className={'tab-btn ' + (activeTab === tool.id ? 'active' : '')} aria-current={activeTab === tool.id ? 'page' : undefined} disabled={!available(tool.id)} title={!available(tool.id) ? 'Switch application mode to use this tool' : undefined} onClick={() => setActiveTab(tool.id)}><ToolIcon name={tool.icon}/><span>{tool.label}{!available(tool.id) && ' (offline)'}</span></button>)}
        </nav>
        {chatEnabled ? <div className="history-panel">
          <button className="new-chat" disabled={chat.busy} onClick={()=>{chat.newChat();setActiveTab('chat');}}>＋ New chat</button>
          <p className="nav-label">CHAT HISTORY</p>
          <input type="text" aria-label="Search chats" placeholder="Search chats" value={search} onChange={e=>setSearch(e.target.value)}/>
          <div className="history-list">
            {chat.conversations.filter(c=>c.title.toLowerCase().includes(search.toLowerCase())).map(c=><div key={c.id} className={'history-row '+(c.id===chat.selected?'selected':'')}>
              {editing===c.id ? <form className="history-edit" onSubmit={async e=>{e.preventDefault();if(titleDraft.trim()&&await chat.rename(c.id,titleDraft.trim()))setEditing(null);}}><input type="text" aria-label="Chat title" maxLength={120} value={titleDraft} onChange={e=>setTitleDraft(e.target.value)}/><button disabled={chat.busy}>Save</button><button type="button" onClick={()=>setEditing(null)}>Cancel</button></form> : deleting===c.id ? <div className="history-edit"><span>Delete this chat?</span><button disabled={chat.busy} onClick={async()=>{if(await chat.remove(c.id))setDeleting(null);}}>Delete</button><button onClick={()=>setDeleting(null)}>Cancel</button></div> : <><button className="history-title" disabled={chat.busy} title={c.title} onClick={()=>{setActiveTab('chat');chat.openChat(c.id);}}>{c.title}</button><button className="history-action" aria-label={'Rename '+c.title} disabled={chat.busy} onClick={()=>{setEditing(c.id);setTitleDraft(c.title);}}>✎</button><button className="history-action" aria-label={'Delete '+c.title} disabled={chat.busy} onClick={()=>setDeleting(c.id)}>×</button></>}
            </div>)}
            {!chat.conversations.length && <p className="history-empty">Your conversations will appear here.</p>}
          </div>
        </div>
        : <p className="history-empty">Chat history is available in Chat Mode.</p>}
        <div className="account-panel"><span className="account-avatar" aria-hidden="true">{user.trim().charAt(0).toUpperCase()}</span><span className="account-name" title={user}>{user}</span><button className="account-logout" onClick={onLogout} title="Sign out" aria-label="Sign out"><svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M10 17l5-5-5-5m5 5H3m12-9h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4"/></svg></button></div>
        
      </aside>
      <div className="app-container">
        <header className="topbar"><span>Workspace <span className="breadcrumb-separator">/</span> {active.label}</span></header>
        <main className="workspace">
          <div className="app-header"><p className="eyebrow">GENERATIVE AI WORKSPACE{mode !== 'all' ? ' · ' + mode.toUpperCase() + ' MODE' : ''}</p><h1>{active.label}</h1><p className="brand-subtitle">{active.detail}. Build, experiment and create with your AI workspace.</p></div>
          {tools.filter(tool => available(tool.id)).map(({ id, component: Component }) => <section key={id} className="tab-content" hidden={id !== activeTab} aria-label={id}>{id === 'chat' ? <ChatComponent messages={chat.messages} streamingText={chat.streamingText} generating={chat.generating} onStop={chat.stop} pending={chat.pending} busy={chat.busy} error={chat.error} title={chat.conversations.find(c=>c.id===chat.selected)?.title} onSend={chat.send} onRetry={chat.reload}/> : <Component active={id === activeTab}/>}</section>)}
          <footer className="app-footer">AI Studio <span>·</span> AI responses may contain mistakes. Verify important information.</footer>
        </main>
      </div>
    </div>
  );
}
function App() {
  const [status, setStatus] = useState('loading');
  useEffect(() => {
    let active = true;
    initializeAuth().then(ok => { if (active) setStatus(ok ? 'ready' : 'error'); }).catch(() => { if (active) setStatus('error'); });
    return () => { active = false; };
  }, []);
  if (status !== 'ready') return <main className="auth-status"><div className="tab-content"><h1>AI Studio</h1><p>{status === 'loading' ? 'Connecting to your account…' : 'Unable to connect to sign-in. Check the identity service and try again.'}</p>{status === 'error' && <button className="primary-btn" onClick={() => window.location.reload()}>Retry</button>}</div></main>;
  return <Workspace user={accountName()} onLogout={signOut}/>;
}
export default App;
