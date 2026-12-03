import React, { useState, useEffect, useRef } from 'react';
import { authFetch } from '../auth';

const PAGE_SIZE = 12;
const JOB_POLL_MS = 1500;
const dateFormat = new Intl.DateTimeFormat('en-IN', { dateStyle: 'medium', timeStyle: 'short' });

async function checkedFetch(path, options) {
    const response = await authFetch(path, options);
    if (!response.ok) {
        const messages = {
            404: 'Saved image not found.',
            429: 'Another image is being generated. Try again shortly.',
            503: 'Image Service is unavailable. Start Image Mode and try again.'
        };
        const error = new Error(messages[response.status] || 'Image request failed (' + response.status + ').');
        error.status = response.status;
        throw error;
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
    const [failedJobs, setFailedJobs] = useState([]);
    const [retryError, setRetryError] = useState('');
    const lock = useRef(false);
    const [job, setJob] = useState(null);
    const [restoring, setRestoring] = useState(false);
    const jobId = job?.id;
    const running = job && !['completed','failed','cancelled'].includes(job.status);
    useEffect(() => {
        if (!jobId || !running) return;
        const controller = new AbortController();
        let timer;
        async function poll() {
            try {
                const response = await checkedFetch('/api/images/jobs/' + jobId, {signal:controller.signal});
                const next = await response.json();
                if (controller.signal.aborted) return;
                setJob(next); setError('');
                if (next.status === 'completed') {
                    setPage(0); setRevision(n=>n+1); setBusy(''); lock.current=false; return;
                }
                if (next.status === 'failed' || next.status === 'cancelled') {
                    setError(next.error || 'Generation did not complete.');
                    setRevision(n=>n+1);
                    setBusy(''); lock.current=false; return;
                }
            } catch(e) {
                if (controller.signal.aborted) return;
                if (e.status === 404) {
                    setError('Job is no longer available. Check your gallery.');
                    setJob(null); setBusy(''); lock.current=false; setRevision(n=>n+1); return;
                }
                setError('Progress connection interrupted. Reconnecting…');
            }
            if (!controller.signal.aborted) timer=setTimeout(poll, JOB_POLL_MS);
        }
        poll();
        return () => { controller.abort(); clearTimeout(timer); };
    }, [jobId, running]);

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

    useEffect(() => {
        if (!active) return;
        const controller = new AbortController();
        setRetryError('');
        checkedFetch('/api/images/jobs/retryable', {signal:controller.signal})
            .then(response=>response.json())
            .then(rows=>{if (!controller.signal.aborted) setFailedJobs(rows);})
            .catch(e=>{if (!controller.signal.aborted) setRetryError(e.message);});
        return ()=>controller.abort();
    },[active,revision]);

    useEffect(() => {
        if (!active) return;
        const controller = new AbortController();
        setRestoring(true);
        checkedFetch('/api/images/jobs/active', {signal:controller.signal})
            .then(response=>response.json())
            .then(rows=>{
                if (controller.signal.aborted || lock.current || !rows.length) return;
                lock.current=true;
                setJob(rows[0]); setBusy('Generating'); setError('');
            })
            .catch(e=>{if (!controller.signal.aborted && !lock.current) setError(e.message);})
            .finally(()=>{if (!controller.signal.aborted) setRestoring(false);});
        return ()=>{controller.abort(); setRestoring(false);};
    },[active]);

    async function retry(id) {
        if (restoring || lock.current) return;
        lock.current=true; setBusy('Retrying image job'); setError(''); setRetryError('');
        try {
            const response=await checkedFetch('/api/images/jobs/'+id+'/retry',{method:'POST'});
            const next=await response.json();
            if (!next.id) throw new Error('Job ID missing.');
            setJob(next); setPage(0); setRevision(n=>n+1);
            if (['completed','failed','cancelled'].includes(next.status)) {
                if (next.status!=='completed') setError(next.error || 'Generation did not complete.');
                setBusy(''); lock.current=false;
            } else setBusy('Generating');
        } catch(e) { setRetryError(e.message); setBusy(''); lock.current=false; }
    }

    async function generate(e) {
        e.preventDefault();
        if (restoring || !prompt.trim() || lock.current) return;
        lock.current=true; setBusy('Submitting image job'); setError(''); setJob(null);
        try {
            const response = await checkedFetch('/generate-image', {
                method:'POST', headers:{'Content-Type':'application/json'},
                body:JSON.stringify({prompt:prompt.trim()})
            });
            const next = await response.json();
            if (!next.id) throw new Error('Job ID missing.');
            setPage(0); setJob(next); setBusy('Generating');
        } catch(e) { setError(e.message); setBusy(''); lock.current=false; }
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
            <input type="text" value={prompt} onChange={e=>setPrompt(e.target.value)} aria-label="Image prompt" placeholder="A dragon reading a book in a library..." disabled={restoring || !!busy} maxLength={4000}/>
            <button className="primary-btn" disabled={restoring || !!busy || !prompt.trim()}>Generate</button>
        </form>
        {job && job.status !== 'failed' && job.status !== 'cancelled' && <div className="image-progress" role="status">
            <div className="image-progress-heading"><strong>{job.status==='completed'?'Image ready':({queued:'Queued',waiting_for_memory:'Waiting for available memory',waiting:'Waiting for inference',preparing:'Preparing model',conditioning:'Processing prompt',sampling:'Diffusion sampling',vae_decode:'Decoding image',encoding:'Encoding PNG',saving:'Saving image'}[job.stage] || 'Generating image')}</strong><span>{job.status==='completed'?'100%':job.stage==='sampling' && job.total>0 && job.completed!=null?Math.round(100*job.completed/job.total)+'% of sampling':''}</span></div>
            {job.status==='completed'?<progress max={100} value={100}/>:job.stage==='sampling' && job.total>0 && job.completed!=null?<progress max={job.total} value={Math.min(job.completed,job.total)}/>:<progress/>}
            <small>{job.stage==='sampling' && job.total>0 && job.completed!=null?'Step '+job.completed+' of '+job.total:job.status==='completed'?'Saved to your gallery.':job.stage==='waiting_for_memory'?'Your request is saved. Generation will start automatically when memory is available.':'Working — completion time varies by stage.'}</small>
        </div>}
        {busy && (!job || busy==='Deleting image') && <p className="doc-status" role="status"><span className="spinner"/> {busy}…</p>}
        {error && <div className="error-banner" role="alert">{error}</div>}
        {active && (failedJobs.length>0 || retryError) && <section aria-label="Failed image jobs">
            <div className="gallery-heading"><h2>Failed image requests</h2><button className="copy-response" disabled={restoring || !!busy} onClick={()=>setRevision(n=>n+1)}>Refresh</button></div>
            {retryError && <div className="error-banner" role="alert">{retryError}</div>}
            {failedJobs.map(item=><article className="saved-image-card" key={item.id}>
                <div className="saved-image-meta">
                    <p className="saved-image-prompt" title={item.prompt}>{item.prompt}</p>
                    <small>{item.error || 'Generation failed.'} · {3-item.retryDepth} retries remaining</small>
                    <div className="saved-image-actions"><button className="copy-response" disabled={restoring || !!busy} onClick={()=>retry(item.id)}>Retry generation</button></div>
                </div>
            </article>)}
        </section>}
        <div className="gallery-heading"><h2>My image gallery</h2><button className="copy-response" disabled={restoring || !!busy || loading} onClick={()=>setRevision(n=>n+1)}>Refresh</button></div>
        {galleryError && <div className="error-banner" role="alert">{galleryError}</div>}
        {loading && active && !images.length && <p className="doc-status" role="status"><span className="spinner"/> Loading gallery…</p>}
        {!loading && !galleryError && !images.length && <p className="placeholder-text">Your generated images will appear here.</p>}
        {active && <div className="image-grid">{images.map(image=><SavedImage key={image.id} image={image} busy={!!busy} onDelete={remove}/>)}</div>}
        <div className="gallery-pagination"><button className="copy-response" disabled={page===0 || loading || !!busy} onClick={()=>setPage(p=>p-1)}>Previous</button><span>Page {page+1}</span><button className="copy-response" disabled={images.length<PAGE_SIZE || page>=10000 || loading || !!busy} onClick={()=>setPage(p=>p+1)}>Next</button></div>
    </div>;
}
