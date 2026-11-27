import React, { useState, useEffect, useRef } from "react";
import { authFetch } from '../auth';

const MAX_IMAGES = 4;

function ImageGenerator() {
    const [prompt, setPrompt] = useState('');
    const [images, setImages] = useState([]); // { id, url }
    const [isLoading, setIsLoading] = useState(false);
    const [error, setError] = useState('');
    const nextId = useRef(0);
    const imageUrls = useRef(new Set());

    // Revoke object URLs on unmount to avoid memory leaks
    useEffect(() => {
        return () => {
            imageUrls.current.forEach((url) => URL.revokeObjectURL(url));
            imageUrls.current.clear();
        };
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, []);

    const generateImage = async () => {
        if (!prompt.trim() || isLoading) return;

        setIsLoading(true);
        setError('');
        try {
            const response = await authFetch(`/generate-image`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ prompt }),
            });

            if (!response.ok) {
                if (response.status === 429) throw new Error("Another image is being generated. Try again shortly.");
                if (response.status === 503) throw new Error("Local image server is unavailable. Start Stable Diffusion and try again.");
                throw new Error(`Server responded with ${response.status}`);
            }

            const blob = await response.blob();
            const url = URL.createObjectURL(blob);
            imageUrls.current.add(url);
            const id = nextId.current++;

            setImages((prev) => {
                const updated = [{ id, url }, ...prev];
                if (updated.length > MAX_IMAGES) {
                    const removed = updated.slice(MAX_IMAGES);
                    removed.forEach((img) => { URL.revokeObjectURL(img.url); imageUrls.current.delete(img.url); });
                    return updated.slice(0, MAX_IMAGES);
                }
                return updated;
            });
        } catch (err) {
            console.error("Error generating image: ", err);
            setError(err.message || "Could not generate an image.");
        } finally {
            setIsLoading(false);
        }
    };

    const handleKeyDown = (e) => {
        if (e.key === 'Enter') {
            generateImage();
        }
    };

    const emptySlots = Math.max(0, MAX_IMAGES - images.length - (isLoading ? 1 : 0));

    return (
        <div className="panel">
            <div className="panel-header">
                <h2>Generate Image</h2>
                <p className="panel-subtitle">Describe your image. Local generation may take several minutes.</p>
            </div>

            <div className="field-row">
                <input
                    type="text"
                    value={prompt}
                    onChange={(e) => setPrompt(e.target.value)}
                    onKeyDown={handleKeyDown}
                    aria-label="Image prompt"
                    placeholder="A dragon reading a book in a library..."
                    disabled={isLoading}
                    maxLength={4000}
                />
                <button className="primary-btn" onClick={generateImage} disabled={isLoading || !prompt.trim()}>
                    {isLoading ? <span className="spinner" /> : 'Generate'}
                </button>
            </div>

            {error && <div className="error-banner" role="alert">{error}</div>}

            <div className="image-grid">
                {isLoading && (
                    <div className="image-slot loading-slot">
                        <span className="spinner spinner-dark" />
                    </div>
                )}
                {images.map((img) => (
                    <div key={img.id}><div className="image-slot"><img src={img.url} alt="AI generated" /></div><a className="copy-response" href={img.url} download={`ai-studio-${img.id}.png`}>Download PNG</a></div>
                ))}
                {[...Array(emptySlots)].map((_, index) => (
                    <div key={`empty-${index}`} className="image-slot empty-image-slot" />
                ))}
            </div>
        </div>
    );
}

export default ImageGenerator;
