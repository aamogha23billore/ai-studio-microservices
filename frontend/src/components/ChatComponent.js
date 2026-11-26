import React, { useState } from "react";
import { authFetch } from '../auth';
import { renderMarkdown } from "../utils/markdown";

function ChatComponent() {
    const [prompt, setPrompt] = useState('');
    const [chatResponse, setChatResponse] = useState('');
    const [isLoading, setIsLoading] = useState(false);
    const [error, setError] = useState('');

    const askAI = async () => {
        if (!prompt.trim() || isLoading) return;

        setIsLoading(true);
        setError('');
        setChatResponse('');
        try {
            const response = await authFetch(`/ask-ai?prompt=${encodeURIComponent(prompt)}`);
            if (!response.ok) {
                throw new Error(`Server responded with ${response.status}`);
            }
            const data = await response.text();
            setChatResponse(data);
        } catch (err) {
            console.error("Error generating response: ", err);
            setError("Something went wrong talking to the AI. Please check the backend is running and try again.");
        } finally {
            setIsLoading(false);
        }
    };

    const handleKeyDown = (e) => {
        if (e.key === 'Enter') {
            askAI();
        }
    };

    return (
        <div className="panel">
            <div className="panel-header">
                <h2>Ask AI</h2>
                <p className="panel-subtitle">Chat with the model — ask anything and get a straight answer.</p>
            </div>

            <div className="field-row">
                <input
                    type="text"
                    value={prompt}
                    onChange={(e) => setPrompt(e.target.value)}
                    onKeyDown={handleKeyDown}
                    aria-label="Your AI prompt"
                    placeholder="Ask the AI something..."
                    disabled={isLoading}
                />
                <button className="primary-btn" onClick={askAI} disabled={isLoading || !prompt.trim()}>
                    {isLoading ? 'Generating…' : 'Ask AI'}
                </button>
            </div>

            {error && <div className="error-banner" role="alert">{error}</div>}

            {(chatResponse || isLoading) && (
                <div className="output-card" aria-live="polite">
                    {isLoading && !chatResponse ? (
                        <p className="placeholder-text">Thinking...</p>
                    ) : (
                        <div
                            className="chat-response"
                            dangerouslySetInnerHTML={{ __html: renderMarkdown(chatResponse) }}
                        />
                    )}
                </div>
            )}
        </div>
    );
}

export default ChatComponent;
