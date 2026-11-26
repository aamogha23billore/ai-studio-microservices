import { useCallback, useEffect, useRef, useState } from 'react';
import { authFetch } from './auth';

async function request(path = '', method = 'GET', body) {
  const response = await authFetch('/api/conversations' + path, {
    method, ...(body === undefined ? {} : { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
  });
  if (!response.ok) throw new Error('Request failed (' + response.status + ').');
  return response.status === 204 ? null : response.json();
}
export default function useConversations() {
  const [conversations, setConversations] = useState([]);
  const [selected, setSelected] = useState(null);
  const [messages, setMessages] = useState([]);
  const [busy, setBusy] = useState(false);
  const [pending, setPending] = useState('');
  const [error, setError] = useState('');
  const lock = useRef(false);
  const refresh = useCallback(async () => { setConversations(await request()); }, []);
  useEffect(() => { let active = true; request().then(data=>{if(active)setConversations(data);}).catch(()=>{if(active)setError('Could not load conversation history.');}); return ()=>{active=false;}; }, []);
  async function perform(action) {
    if (lock.current) return false;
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
      const answer=await request('/'+id+'/messages','POST',{content});
      setMessages(prev=>[...prev,{id:'local-user-'+Date.now(),role:'user',content},{id:'local-ai-'+Date.now(),role:'assistant',content:answer.content}]);
      setPending('');
      // The message is committed; a failed refresh must not prompt duplicate submission.
      try { setMessages(await request('/'+id+'/messages')); await refresh(); }
      catch { setError('Message saved. Could not refresh history; reload to sync.'); }
    });
  }
  function rename(id,title) { return perform(async()=>{await request('/'+id,'PATCH',{title});setConversations(prev=>prev.map(c=>c.id===id?{...c,title}:c));await refresh();}); }
  function remove(id) { return perform(async()=>{await request('/'+id,'DELETE');setConversations(prev=>prev.filter(c=>c.id!==id));if(selected===id){setSelected(null);setMessages([]);}await refresh();}); }
  return {conversations,selected,messages,busy,pending,error,newChat,openChat,reload,send,rename,remove};
}
