import React, {useEffect, useRef, useState} from 'react';

export default function ThreadHistory({threadId}) {
  const [history, setHistory] = useState({loading:true, messages:[], error:''});
  const version = useRef(0);
  useEffect(() => {
    const current = ++version.current;
    const controller = new AbortController();
    setHistory({loading:true, messages:[], error:''});
    fetch('/api/codex/threads/' + encodeURIComponent(threadId) + '/messages', {signal:controller.signal})
      .then(response => { if (!response.ok) throw new Error(); return response.json(); })
      .then(data => {if (current === version.current) setHistory({loading:false, messages:data.messages, nextCursor:data.nextCursor, error:''});})
      .catch(e => {if (e.name !== 'AbortError' && current === version.current) setHistory({loading:false, messages:[], error:'대화 내용을 불러오지 못했습니다.'});});
    return () => {version.current++; controller.abort();};
  }, [threadId]);
  async function loadOlder() {
    if (!history.nextCursor || history.loadingMore) return;
    const current = version.current;
    setHistory(value => ({...value, loadingMore:true, moreError:''}));
    try {
      const response = await fetch('/api/codex/threads/' + encodeURIComponent(threadId) + '/messages?cursor=' + encodeURIComponent(history.nextCursor));
      if (!response.ok) throw new Error();
      const data = await response.json();
      if (current === version.current) setHistory(value => ({...value, messages:[...data.messages, ...value.messages], nextCursor:data.nextCursor, loadingMore:false}));
    } catch {if (current === version.current) setHistory(value => ({...value, loadingMore:false, moreError:'이전 대화를 불러오지 못했습니다. 다시 시도하세요.'}));}
  }
  if (history.loading) return <p className="muted history-status">대화 내용을 불러오는 중…</p>;
  if (history.error) return <p className="codex-error" role="alert">{history.error}</p>;
  return <div className="history">{history.nextCursor && <button type="button" className="secondary" disabled={history.loadingMore} onClick={loadOlder}>{history.loadingMore ? '불러오는 중…' : '이전 대화 더 보기'}</button>}{history.moreError && <p className="codex-error" role="alert">{history.moreError}</p>}{history.messages.length ? history.messages.map((m, i) => <article key={i} className={'message ' + m.role}><strong>{m.role === 'user' ? '나' : 'Codex'}</strong><p>{m.text}</p></article>) : <p className="muted">표시할 텍스트 메시지가 없습니다.</p>}</div>;
}
