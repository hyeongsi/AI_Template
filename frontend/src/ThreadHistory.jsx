import React, {useEffect, useLayoutEffect, useRef, useState} from 'react';
import SaveTemplateDialog from './SaveTemplateDialog';
import AssistantMessage from './AssistantMessage';

export default function ThreadHistory({threadId}) {
  const [history, setHistory] = useState({loading:true, messages:[], error:''});
  const [reload, setReload] = useState(0);
  const [templateContent, setTemplateContent] = useState(null);
  const [showLatest, setShowLatest] = useState(false);
  const [autoRefresh, setAutoRefresh] = useState(false);
  const [newContent, setNewContent] = useState(false);
  const [autoError, setAutoError] = useState(false);
  const version = useRef(0);
  const container = useRef(null);
  const previousPosition = useRef(null);
  const latestSnapshot = useRef(null);
  const atBottom = useRef(true);
  const loadedOlder = useRef(false);
  const loadingOlder = useRef(false);
  const messageKeys = useRef(new WeakMap());
  const nextMessageKey = useRef(0);
  function messageKey(message) {
    if (!messageKeys.current.has(message)) messageKeys.current.set(message, ++nextMessageKey.current);
    return messageKeys.current.get(message);
  }
  useEffect(() => {
    const current = ++version.current;
    const controller = new AbortController();
    previousPosition.current = null;
    latestSnapshot.current = null;
    loadedOlder.current = false;
    loadingOlder.current = false;
    atBottom.current = true;
    setNewContent(false);
    setAutoError(false);
    setShowLatest(false);
    setHistory({loading:true, messages:[], error:''});
    fetch('/api/codex/threads/' + encodeURIComponent(threadId) + '/messages', {signal:controller.signal})
      .then(response => { if (!response.ok) throw new Error(); return response.json(); })
      .then(data => {if (current === version.current) {latestSnapshot.current = JSON.stringify(data.messages); setHistory({loading:false, messages:data.messages, nextCursor:data.nextCursor, error:''});}})
      .catch(e => {if (e.name !== 'AbortError' && current === version.current) setHistory({loading:false, messages:[], error:'대화 내용을 불러오지 못했습니다.'});});
    return () => {version.current++; controller.abort();};
  }, [threadId, reload]);
  useEffect(() => {
    if (!autoRefresh) {setAutoError(false); return;}
    let stopped = false, timer, controller;
    async function poll() {
      if (!document.hidden && latestSnapshot.current !== null && !loadingOlder.current) {
        const current = version.current;
        controller = new AbortController();
        try {
          const response = await fetch('/api/codex/threads/' + encodeURIComponent(threadId) + '/messages', {signal:controller.signal});
          if (!response.ok) throw new Error();
          const data = await response.json();
          if (!stopped && current === version.current && latestSnapshot.current !== null) {
            setAutoError(false);
            const snapshot = JSON.stringify(data.messages);
            if (snapshot !== latestSnapshot.current) {
              if (atBottom.current && !loadedOlder.current && !loadingOlder.current) {
                latestSnapshot.current = snapshot;
                setNewContent(false);
                setHistory({loading:false, messages:data.messages, nextCursor:data.nextCursor, error:''});
              } else setNewContent(true);
            } else setNewContent(false);
          }
        } catch (error) {if (!stopped && error.name !== 'AbortError' && current === version.current) setAutoError(true);}
      }
      if (!stopped) timer = setTimeout(poll, 15000);
    }
    timer = setTimeout(poll, 15000);
    return () => {stopped = true; clearTimeout(timer); controller?.abort();};
  }, [autoRefresh, threadId]);
  useLayoutEffect(() => {
    const element = container.current;
    if (!element || history.loading || history.error) return;
    if (previousPosition.current) {
      element.scrollTop = previousPosition.current.top + element.scrollHeight - previousPosition.current.height;
      previousPosition.current = null;
    } else element.scrollTop = element.scrollHeight;
    atBottom.current = element.scrollHeight - element.scrollTop - element.clientHeight <= 40;
  }, [history.messages, history.loading, history.error]);
  async function loadOlder() {
    if (!history.nextCursor || history.loadingMore) return;
    const current = version.current;
    loadingOlder.current = true;
    setHistory(value => ({...value, loadingMore:true, moreError:''}));
    try {
      const response = await fetch('/api/codex/threads/' + encodeURIComponent(threadId) + '/messages?cursor=' + encodeURIComponent(history.nextCursor));
      if (!response.ok) throw new Error();
      const data = await response.json();
      if (current === version.current) {
        loadedOlder.current = true;
        const element = container.current;
        if (element) previousPosition.current = {top:element.scrollTop, height:element.scrollHeight};
        setHistory(value => ({...value, messages:[...data.messages, ...value.messages], nextCursor:data.nextCursor, loadingMore:false}));
      }
    } catch {if (current === version.current) setHistory(value => ({...value, loadingMore:false, moreError:'이전 대화를 불러오지 못했습니다. 다시 시도하세요.'}));}
    finally {if (current === version.current) loadingOlder.current = false;}
  }
  function refreshHistory() { version.current++; setReload(value => value + 1); }
  return <><div className="task-actions"><button type="button" className="secondary" disabled={history.loading || history.loadingMore} onClick={refreshHistory}>대화 내용 새로고침</button></div><label className="thread-auto-check"><input type="checkbox" checked={autoRefresh} onChange={e => setAutoRefresh(e.target.checked)}/>15초마다 대화 내용 자동 확인</label><p className="muted">새로고침하면 최신 20턴부터 다시 불러옵니다. 자동 확인은 브라우저 탭이 활성화된 동안 작동합니다.</p>{autoError && <p className="codex-error" role="status">자동 확인에 실패했습니다. 잠시 후 다시 확인합니다.</p>}{newContent && <p className="availability available_at_check" role="status">새 대화 내용이 있습니다. 읽던 위치를 유지했습니다. <button type="button" className="text" disabled={history.loading || history.loadingMore} onClick={refreshHistory}>새 내용 불러오기</button></p>}{history.loading ? <p className="muted history-status">대화 내용을 불러오는 중…</p> : history.error ? <p className="codex-error" role="alert">{history.error}</p> : <div className="history" ref={container} tabIndex="0" aria-label="Codex 대화 내용" onScroll={e => {const el = e.currentTarget; atBottom.current = el.scrollHeight - el.scrollTop - el.clientHeight <= 40; setShowLatest(!atBottom.current);}}>{history.nextCursor && <button type="button" className="secondary" disabled={history.loadingMore} onClick={loadOlder}>{history.loadingMore ? '불러오는 중…' : '이전 대화 더 보기'}</button>}{history.moreError && <p className="codex-error" role="alert">{history.moreError}</p>}{history.messages.length ? history.messages.map(m => <article key={messageKey(m)} className={'message ' + m.role}><strong>{m.role === 'user' ? '나' : 'Codex'}</strong>{m.role === 'assistant' ? <AssistantMessage text={m.text} showImages={false}/> : <p>{m.text}</p>}{m.role === 'assistant' && <button type="button" className="save-response" onClick={() => setTemplateContent(m.text)}>템플릿으로 저장</button>}</article>) : <p className="muted">표시할 텍스트 메시지가 없습니다.</p>}</div>}{showLatest && !history.loading && !history.error && <button type="button" className="latest-message" onClick={() => {if (container.current) container.current.scrollTop = container.current.scrollHeight; setShowLatest(false);}}>최신 메시지로 이동 ↓</button>}{templateContent !== null && <SaveTemplateDialog content={templateContent} warning="선택한 메시지 한 건을 불러왔습니다. 중간 설명이나 누락된 내용이 없는지 확인하세요." onClose={() => setTemplateContent(null)}/>}</>;
}
