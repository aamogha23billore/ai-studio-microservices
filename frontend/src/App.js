import React, { useState } from 'react';
import './App.css';
import ImageGenerator from './components/ImageGenerator';
import ChatComponent from './components/ChatComponent';
import RecipeGenerator from './components/RecipeGenerator';

const TABS = [
  { id: 'image-generator', label: 'Image Generator', icon: '🎨' },
  { id: 'chat', label: 'Ask AI', icon: '💬' },
  { id: 'recipe-generator', label: 'Recipe Generator', icon: '🍳' },
];

function App() {
  const [activeTab, setActiveTab] = useState('image-generator');

  return (
    <div className="app-shell">
      <div className="app-container">
        <header className="app-header">
          <div className="brand">
            <span className="brand-mark">✦</span>
            <h1>Spring AI Studio</h1>
          </div>
          <p className="brand-subtitle">One place to chat, cook and create with AI.</p>
        </header>

        <nav className="tabs">
          {TABS.map((tab) => (
            <button
              key={tab.id}
              className={`tab-btn ${activeTab === tab.id ? 'active' : ''}`}
              onClick={() => setActiveTab(tab.id)}
            >
              <span className="tab-icon" aria-hidden="true">{tab.icon}</span>
              {tab.label}
            </button>
          ))}
        </nav>

        <main className="tab-content">
          {activeTab === 'image-generator' && <ImageGenerator />}
          {activeTab === 'chat' && <ChatComponent />}
          {activeTab === 'recipe-generator' && <RecipeGenerator />}
        </main>

        <footer className="app-footer">
          Powered by Spring AI &amp; React
        </footer>
      </div>
    </div>
  );
}

export default App;
