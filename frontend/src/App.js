import React, { useState } from 'react';
import './App.css';
import ImageGenerator from './components/ImageGenerator';
import ChatComponent from './components/ChatComponent';
import RecipeGenerator from './components/RecipeGenerator';

const tools = [
  { id: 'chat', label: 'AI Chat', detail: 'Ask, explore and learn', icon: 'chat', component: ChatComponent },
  { id: 'image-generator', label: 'Image Studio', detail: 'Create visual concepts', icon: 'image', component: ImageGenerator },
  { id: 'recipe-generator', label: 'Recipe Lab', detail: 'Turn ingredients into ideas', icon: 'recipe', component: RecipeGenerator },
];

function ToolIcon({ name }) {
  return <svg width="21" height="21" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    {name === 'chat' && <path d="M21 11.5a8.5 8.5 0 0 1-8.5 8.5H4l1.7-4.2A8.5 8.5 0 1 1 21 11.5Z"/>}
    {name === 'image' && <><rect x="3" y="3" width="18" height="18" rx="3"/><circle cx="8.5" cy="8.5" r="1.5"/><path d="m3 17 6-6 4 4 3-3 5 5"/></>}
    {name === 'recipe' && <><path d="M4 3v6a3 3 0 0 0 6 0V3M7 3v18M20 3c-4 2-5 5-5 9h5M20 3v18"/></>}
  </svg>;
}

function App() {
  const [activeTab, setActiveTab] = useState('chat');
  const active = tools.find(tool => tool.id === activeTab);
  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand"><span className="brand-mark" aria-hidden="true">✦</span><div><strong>AI Studio</strong><small>LOCAL AI WORKSPACE</small></div></div>
        <p className="nav-label">WORKSPACE</p>
        <nav className="tabs" aria-label="AI tools">
          {tools.map(tool => <button key={tool.id} className={'tab-btn ' + (activeTab === tool.id ? 'active' : '')} aria-current={activeTab === tool.id ? 'page' : undefined} onClick={() => setActiveTab(tool.id)}><ToolIcon name={tool.icon}/><span>{tool.label}<small>{tool.detail}</small></span></button>)}
        </nav>
        <div className="sidebar-bottom"><span className="local-dot"/> Local-first configuration<small>Spring AI · Ollama · React</small></div>
      </aside>
      <div className="app-container">
        <header className="topbar"><span>Workspace <span className="breadcrumb-separator">/</span> {active.label}</span><span className="model-pill">Llama 3.2 · Local</span></header>
        <main className="workspace">
          <div className="app-header"><p className="eyebrow">GENERATIVE AI WORKSPACE</p><h1>{active.label}</h1><p className="brand-subtitle">{active.detail}. Build, experiment and create with your AI workspace.</p></div>
          {activeTab === 'image-generator' && <div className="notice">Image generation requires a configured provider. External providers are disabled by default to avoid charges.</div>}
          {tools.map(({ id, component: Component }) => <section key={id} className="tab-content" hidden={id !== activeTab} aria-label={id}><Component/></section>)}
          <footer className="app-footer">AI Studio <span>·</span> AI responses may contain mistakes. Verify important information.</footer>
        </main>
      </div>
    </div>
  );
}
export default App;
