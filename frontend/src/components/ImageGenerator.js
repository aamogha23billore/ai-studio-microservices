import React, { useState, useEffect, useRef } from "react";

const MAX_IMAGES = 4;

function ImageGenerator() {
    const [prompt, setPrompt] = useState('');
    const [images, setImages] = useState([]); // { id, url }
    const [isLoading, setIsLoading] = useState(false);
    const [error, setError] = useState('');
    const nextId = useRef(0);

    // Revoke object URLs on unmount to avoid memory leaks
    useEffect(() => {
        return () => {
            images.forEach((img) => URL.revokeObjectURL(img.url));
        };
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, []);

    const generateImage = async () => {
        if (!prompt.trim() || isLoading) return;

        setIsLoading(true);
        setError('');
        try {
            const response = await fetch(`/generate-image`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ prompt }),
            });

            if (!response.ok) {
                throw new Error(`Server responded with ${response.status}`);
            }

            const blob = await response.blob();
            const url = URL.createObjectURL(blob);
            const id = nextId.current++;

            setImages((prev) => {
                const updated = [{ id, url }, ...prev];
                if (updated.length > MAX_IMAGES) {
                    const removed = updated.slice(MAX_IMAGES);
                    removed.forEach((img) => URL.revokeObjectURL(img.url));
                    return updated.slice(0, MAX_IMAGES);
                }
                return updated;
            });
        } catch (err) {
            console.error("Error generating image: ", err);
            setError("Couldn't generate an image. Please check the backend is running and try again.");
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
                <p className="panel-subtitle">Describe what you want to see, and the AI will paint it.</p>
            </div>

            <div className="field-row">
                <input
                    type="text"
                    value={prompt}
                    onChange={(e) => setPrompt(e.target.value)}
                    onKeyDown={handleKeyDown}
                    placeholder="A dragon reading a book in a library..."
                    disabled={isLoading}
                />
                <button className="primary-btn" onClick={generateImage} disabled={isLoading || !prompt.trim()}>
                    {isLoading ? <span className="spinner" /> : 'Generate'}
                </button>
            </div>

            {error && <div className="error-banner">{error}</div>}

            <div className="image-grid">
                {isLoading && (
                    <div className="image-slot loading-slot">
                        <span className="spinner spinner-dark" />
                    </div>
                )}
                {images.map((img) => (
                    <div className="image-slot" key={img.id}>
                        <img src={img.url} alt="AI generated" />
                    </div>
                ))}
                {[...Array(emptySlots)].map((_, index) => (
                    <div key={`empty-${index}`} className="image-slot empty-image-slot" />
                ))}
            </div>
        </div>
    );
}

export default ImageGenerator;
