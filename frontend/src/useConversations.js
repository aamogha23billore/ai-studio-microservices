import { useCallback, useEffect, useRef, useState } from 'react';
import { authFetch } from './auth';

async function request(path = '', method = 'GET', body) {
  const response = await authFetch('/api/conversations' + path, {
    method, ...(body === undefined ? {} : { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
  });
  if (!response.ok) throw new Error('Request failed (' + response.status + ').');
  return response.status === 204 ? null : response.json();
}
async function streamReply(id, content, signal, onToken) {
  const response = await authFetch('/api/conversations/'+id+'/messages/stream', {
    method:'POST', headers:{'Content-Type':'application/json','Accept':'text/event-stream'},
    body:JSON.stringify({content}), signal
  });
  if(!response.ok || !response.body) throw new Error('Stream failed ('+response.status+').');
  const reader=response.body.getReader();
  const decoder=new TextDecoder();
  let buffer='', answer='', done=false;
  try {
    while(!done){
      const part=await reader.read();
      if(part.done) break;
      buffer+=decoder.decode(part.value,{stream:true});
      let boundary;
      while((boundary=buffer.indexOf('\n\n'))!==-1){
        const frame=buffer.slice(0,boundary); buffer=buffer.slice(boundary+2);
        const type=frame.split('\n').find(line=>line.startsWith('event: '))?.slice(7);
        const data=frame.split('\n').find(line=>line.startsWith('data: '))?.slice(6)||'';
        const text=new TextDecoder().decode(Uint8Array.from(atob(data),c=>c.charCodeAt(0)));
        if(type==='token'){answer+=text;onToken(answer);}
        if(type==='error') throw new Error(text);
        if(type==='done'){done=true;break;}
      }
    }
    if(!done) throw new Error('Stream interrupted. Reload history before retrying.');
    return answer;
  } finally { await reader.cancel().catch(()=>{}); reader.releaseLock(); }
}
export default function useConversations(enabled = true) {
  const [conversations, setConversations] = useState([]);
  const [selected, setSelected] = useState(null);
  const [messages, setMessages] = useState([]);
  const [busy, setBusy] = useState(false);
  const [pending, setPending] = useState('');
  const [error, setError] = useState('');
  const lock = useRef(false);
  const controller = useRef(null);
  const [streamingText,setStreamingText]=useState('');
  const [generating,setGenerating]=useState(false);
  const refresh = useCallback(async () => { setConversations(await request()); }, []);
  useEffect(() => { if (!enabled) return; let active = true; request().then(data=>{if(active)setConversations(data);}).catch(()=>{if(active)setError('Could not load conversation history.');}); return ()=>{active=false;}; }, [enabled]);
  async function perform(action) {
    if (!enabled || lock.current) return false;
    lock.current = true; setBusy(true); setError('');
    try { await action(); return true; }
    catch (e) { setError(e.message || 'Something went wrong.'); return false; }
    finally { lock.current=false; setBusy(false); setPending(''); }
  }
  function newChat() { if(!lock.current){setSelected(null);setMessages([]);setError('');} }
  function openChat(id) { return perform(async()=>{const rows=await request('/'+id+'/messages');setSelected(id);setMessages(rows);}); }
  function reload() { return perform(async()=>{await refresh();if(selected)setMessages(await request('/'+selected+'/messages'));}); }
  function send(content) {
    return perform(async()=>{
      let id=selected;
      if(!id){
        const created=await request('', 'POST', {title:content.slice(0,100)});
        id=created.id; setSelected(id); setConversations(prev=>[created,...prev]);
      }
      setPending(content);
      const abort=new AbortController();
      controller.current=abort; setGenerating(true); setStreamingText('');
      let answer;
      try { answer=await streamReply(id,content,abort.signal,setStreamingText); }
      catch(e) {
        if(abort.signal.aborted) { try { setMessages(await request('/'+id+'/messages')); await refresh(); } catch { /* Manual reload remains available. */ } setError('Generation stopped in this browser. A response that finished before cancellation may already be saved.'); return; }
        throw e;
      } finally { controller.current=null; setGenerating(false); setStreamingText(''); }
      setMessages(prev=>[...prev,{id:'local-user-'+Date.now(),role:'user',content},{id:'local-ai-'+Date.now(),role:'assistant',content:answer}]);
      setPending('');
      // The message is committed; a failed refresh must not prompt duplicate submission.
      try { setMessages(await request('/'+id+'/messages')); await refresh(); }
      catch { setError('Message saved. Could not refresh history; reload to sync.'); }
    });
  }
  function rename(id,title) { return perform(async()=>{await request('/'+id,'PATCH',{title});setConversations(prev=>prev.map(c=>c.id===id?{...c,title}:c));await refresh();}); }
  function remove(id) { return perform(async()=>{await request('/'+id,'DELETE');setConversations(prev=>prev.filter(c=>c.id!==id));if(selected===id){setSelected(null);setMessages([]);}await refresh();}); }
  return {conversations,selected,messages,busy,pending,error,newChat,openChat,reload,send,rename,remove,streamingText,generating,stop:()=>controller.current?.abort()};
}
