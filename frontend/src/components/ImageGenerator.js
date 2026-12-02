import React, { useState, useEffect, useRef } from 'react';
import { authFetch } from '../auth';

const PAGE_SIZE = 12;
const GALLERY_POLL_MS = 5000;
const RECOVERY_WINDOW_MS = 11 * 60 * 1000;
const dateFormat = new Intl.DateTimeFormat('en-IN', { dateStyle: 'medium', timeStyle: 'short' });

async function checkedFetch(path, options) {
    const response = await authFetch(path, options);
    if (!response.ok) {
        const messages = {
            404: 'Saved image not found.',
            429: 'Another image is being generated. Try again shortly.',
            503: 'Image Service is unavailable. Start Image Mode and try again.'
        };
        throw new Error(messages[response.status] || 'Image request failed (' + response.status + ').');
    }
    return response;
}

function SavedImage({ image, busy, onDelete }) {
    const [url, setUrl] = useState('');
    const [error, setError] = useState('');
    const [confirm, setConfirm] = useState(false);
    useEffect(() => {
        const controller = new AbortController();
        let objectUrl = '';
        setUrl(''); setError('');
        checkedFetch('/api/images/' + image.id + '/content', { signal: controller.signal })
            .then(response => response.blob())
            .then(blob => {
                if (controller.signal.aborted) return;
                objectUrl = URL.createObjectURL(blob);
                setUrl(objectUrl);
            })
            .catch(e => { if (!controller.signal.aborted) setError(e.message); });
        return () => {
            controller.abort();
            if (objectUrl) URL.revokeObjectURL(objectUrl);
        };
    }, [image.id]);
    const date = new Date(image.createdAt);
    return <article className="saved-image-card">
        <div className="image-slot">
            {url ? <img src={url} alt={image.prompt} loading="lazy"/> : error ? <p className="placeholder-text">{error}</p> : <span className="spinner spinner-dark" role="status" aria-label="Loading image"/>}
        </div>
        <div className="saved-image-meta">
            <p className="saved-image-prompt" title={image.prompt}>{image.prompt}</p>
            <small>{Number.isNaN(date.getTime()) ? 'Date unavailable' : dateFormat.format(date)}</small>
            <div className="saved-image-actions">
                {url && <a className="copy-response" href={url} download={'ai-studio-' + image.id + '.png'}>Download PNG</a>}
                {confirm ? <><button className="copy-response" disabled={busy} onClick={()=>onDelete(image.id)}>Confirm delete</button><button className="copy-response" disabled={busy} onClick={()=>setConfirm(false)}>Cancel</button></> :
                    <button className="copy-response" disabled={busy} onClick={()=>setConfirm(true)}>Delete</button>}
            </div>
        </div>
    </article>;
}

export default function ImageGenerator({ active }) {
    const [prompt, setPrompt] = useState('');
    const [images, setImages] = useState([]);
    const [page, setPage] = useState(0);
    const [revision, setRevision] = useState(0);
    const [loading, setLoading] = useState(false);
    const [busy, setBusy] = useState('');
    const [error, setError] = useState('');
    const [galleryError, setGalleryError] = useState('');
    const lock = useRef(false);
    const [watchUntil, setWatchUntil] = useState(0);

    // A dev proxy or browser connection may close before local inference saves its PNG.
    // Reconcile the gallery independently of the long-running POST; never retry the POST automatically.
    useEffect(() => {
        if (!active || !watchUntil) return;
        const timer = setInterval(() => {
            if (Date.now() >= watchUntil) {
                setWatchUntil(0);
                return;
            }
            setRevision(n => n + 1);
        }, GALLERY_POLL_MS);
        return () => clearInterval(timer);
    }, [active, watchUntil]);

    useEffect(() => {
        if (!active) return;
        const controller = new AbortController();
        setLoading(true); setGalleryError('');
        checkedFetch('/api/images?page=' + page, { signal: controller.signal })
            .then(response => response.json())
            .then(rows => {
                if (controller.signal.aborted) return;
                if (!rows.length && page > 0) { setPage(p=>Math.max(0,p-1)); return; }
                setImages(rows);
            })
            .catch(e => { if (!controller.signal.aborted) setGalleryError(e.message); })
            .finally(() => { if (!controller.signal.aborted) setLoading(false); });
        return () => controller.abort();
    }, [active, page, revision]);

    async function generate(e) {
        e.preventDefault();
        if (!prompt.trim() || lock.current) return;
        lock.current = true; setBusy('Generating and saving image'); setError('');
        setPage(0); setWatchUntil(Date.now() + RECOVERY_WINDOW_MS);
        try {
            const response = await checkedFetch('/generate-image', {
                method: 'POST', headers: {'Content-Type':'application/json'},
                body: JSON.stringify({prompt:prompt.trim()})
            });
            await response.blob();
            setPage(0); setRevision(n=>n+1); setWatchUntil(0);
        } catch (e) {
            setRevision(n=>n+1);
            setError(e.message + ' If the request was interrupted, the gallery will continue checking for saved images automatically.');
        }
        finally { lock.current=false; setBusy(''); }
    }

    async function remove(id) {
        if (lock.current) return;
        lock.current=true; setBusy('Deleting image'); setError('');
        try {
            await checkedFetch('/api/images/' + id, {method:'DELETE'});
            setRevision(n=>n+1);
        } catch(e) { setError(e.message); }
        finally { lock.current=false; setBusy(''); }
    }

    return <div className="panel">
        <div className="panel-header"><h2>Generate Image</h2><p className="panel-subtitle">Describe your image. Local generation may take several minutes. Successful images are saved to your private gallery.</p></div>
        <form className="field-row" onSubmit={generate}>
            <input type="text" value={prompt} onChange={e=>setPrompt(e.target.value)} aria-label="Image prompt" placeholder="A dragon reading a book in a library..." disabled={!!busy} maxLength={4000}/>
            <button className="primary-btn" disabled={!!busy || !prompt.trim()}>Generate</button>
        </form>
        {busy && <p className="doc-status" role="status"><span className="spinner"/> {busy}…</p>}
        {error && <div className="error-banner" role="alert">{error}</div>}
        <div className="gallery-heading"><h2>My image gallery</h2><button className="copy-response" disabled={!!busy || loading} onClick={()=>setRevision(n=>n+1)}>Refresh</button></div>
        {galleryError && <div className="error-banner" role="alert">{galleryError}</div>}
        {loading && active && !images.length && <p className="doc-status" role="status"><span className="spinner"/> Loading gallery…</p>}
        {!loading && !galleryError && !images.length && <p className="placeholder-text">Your generated images will appear here.</p>}
        {active && <div className="image-grid">{images.map(image=><SavedImage key={image.id} image={image} busy={!!busy} onDelete={remove}/>)}</div>}
        <div className="gallery-pagination"><button className="copy-response" disabled={page===0 || loading || !!busy} onClick={()=>setPage(p=>p-1)}>Previous</button><span>Page {page+1}</span><button className="copy-response" disabled={images.length<PAGE_SIZE || page>=10000 || loading || !!busy} onClick={()=>setPage(p=>p+1)}>Next</button></div>
    </div>;
}
