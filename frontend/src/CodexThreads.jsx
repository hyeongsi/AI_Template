import React, {useEffect, useRef, useState} from 'react';
import {filterThreads} from './threadSearch';

export default function CodexThreads() {
  const [state, setState] = useState({loading:true, threads:[], error:''});
  const [selected, setSelected] = useState(null);
  const [query, setQuery] = useState('');
  const [titleQuery, setTitleQuery] = useState('');
  const [history, setHistory] = useState({loading:false, messages:[], error:'', hasMore:false});
  const historyVersion = useRef(0);
  async function load(search = '') {
    setState(s => ({...s, loading:true, titleSearch:search, error:''}));
    try {
      const params = new URLSearchParams(); if (search) params.set('search', search);
      const response = await fetch('/api/codex/threads' + (params.size ? '?' + params : ''));
      if (!response.ok) throw new Error('Codex 대화를 불러오지 못했습니다. 설치 및 로그인 상태를 확인하세요.');
      const result = await response.json();
      setState({loading:false, threads:result.data || [], nextCursor:result.nextCursor, titleSearch:search, error:''});
    } catch (e) { setState({loading:false, threads:[], titleSearch:search, error:e.message}); }
  }
  useEffect(() => { load(); }, []);
  async function loadMoreThreads() {
    if (!state.nextCursor || state.loadingMore) return;
    setState(current => ({...current, loadingMore:true, moreError:''}));
    try {
      const params = new URLSearchParams({cursor:state.nextCursor}); if (state.titleSearch) params.set('search', state.titleSearch);
      const response = await fetch('/api/codex/threads?' + params);
      if (!response.ok) throw new Error();
      const data = await response.json();
      setState(current => {const ids = new Set(current.threads.map(thread => thread.id)); return {...current, threads:[...current.threads, ...(data.data || []).filter(thread => !ids.has(thread.id))], nextCursor:data.nextCursor, loadingMore:false};});
    } catch {setState(current => ({...current, loadingMore:false, moreError:'이전 대화 목록을 불러오지 못했습니다. 다시 시도하세요.'}));}
  }
  useEffect(() => {
    const version = ++historyVersion.current;
    if (!selected) return;
    const controller = new AbortController();
    setHistory({loading:true, messages:[], error:'', hasMore:false});
    fetch('/api/codex/threads/' + encodeURIComponent(selected.id) + '/messages', {signal:controller.signal})
      .then(response => { if (!response.ok) throw new Error('대화 내용을 불러오지 못했습니다.'); return response.json(); })
      .then(data => {if (version === historyVersion.current) setHistory({loading:false, messages:data.messages, nextCursor:data.nextCursor, error:'', moreError:'', loadingMore:false});})
      .catch(e => { if (e.name !== 'AbortError') setHistory({loading:false, messages:[], hasMore:false, error:e.message}); });
    return () => controller.abort();
  }, [selected]);
  async function loadOlder() {
    if (!selected || !history.nextCursor || history.loadingMore) return;
    const version = historyVersion.current;
    setHistory(current => ({...current, loadingMore:true, moreError:''}));
    try {
      const response = await fetch('/api/codex/threads/' + encodeURIComponent(selected.id) + '/messages?cursor=' + encodeURIComponent(history.nextCursor));
      if (!response.ok) throw new Error();
      const data = await response.json();
      if (version === historyVersion.current) setHistory(current => ({...current, messages:[...data.messages, ...current.messages], nextCursor:data.nextCursor, loadingMore:false}));
    } catch { if (version === historyVersion.current) setHistory(current => ({...current, loadingMore:false, moreError:'이전 대화를 불러오지 못했습니다. 다시 시도하세요.'})); }
  }
  const visible = filterThreads(state.threads, query);
  if (selected) return <section className="panel codex-panel"><button className="back" onClick={() => setSelected(null)}>← 대화 목록</button><h2>{selected.name || selected.preview || '제목 없는 대화'}</h2><p className="muted">대화 내용을 읽기 전용으로 보여줍니다. 요청 전송은 준비 중입니다.</p>{history.loading ? <p className="muted history-status">대화 내용을 불러오는 중…</p> : history.error ? <p className="codex-error" role="alert">{history.error}</p> : <div className="history">{history.nextCursor && <button type="button" className="secondary" disabled={history.loadingMore} onClick={loadOlder}>{history.loadingMore ? '불러오는 중…' : '이전 대화 더 보기'}</button>}{history.moreError && <p className="codex-error" role="alert">{history.moreError}</p>}{history.messages.length ? history.messages.map((m,i) => <article key={i} className={'message ' + m.role}><strong>{m.role === 'user' ? '나' : 'Codex'}</strong><p>{m.text}</p></article>) : <p className="muted">표시할 텍스트 메시지가 없습니다.</p>}</div>}</section>;
  return <section className="panel codex-panel"><div className="codex-heading"><div><h2>Codex 대화</h2><p className="muted">이 컴퓨터에 저장된 대화를 50개씩 읽어옵니다.</p></div><button className="secondary" disabled={state.loading || state.loadingMore} onClick={() => load(state.titleSearch || '')}>새로고침</button></div><form className="thread-global-search" onSubmit={e => {e.preventDefault(); setQuery(''); load(titleQuery.trim());}}><label className="thread-search-label" htmlFor="codex-title-search">전체 대화 제목 검색</label><input id="codex-title-search" type="search" maxLength="200" placeholder="제목에 포함된 글자 (대소문자 구분)" value={titleQuery} onChange={e => setTitleQuery(e.target.value)}/><div className="task-actions"><button type="submit" className="secondary" disabled={state.loading || state.loadingMore || !titleQuery.trim()}>제목 검색</button>{state.titleSearch && <button type="button" className="secondary" disabled={state.loading || state.loadingMore} onClick={() => {setTitleQuery(''); setQuery(''); load();}}>전체 목록</button>}</div></form>{state.titleSearch && <p className="muted" role="status">제목 검색: {state.titleSearch}</p>}{state.loading ? <p className="muted">대화를 불러오는 중…</p> : state.error ? <p className="codex-error" role="alert">{state.error}</p> : state.threads.length ? <><label className="thread-search-label" htmlFor="codex-search">불러온 대화 검색</label><input id="codex-search" type="search" placeholder="제목 또는 작업 폴더 검색" value={query} onChange={e => setQuery(e.target.value)}/><p className="muted" role="status">불러온 {state.threads.length}개 중 {visible.length}개{state.nextCursor ? ' · 결과를 더 불러올 수 있습니다' : ''}</p>{visible.length ? <div className="codex-list">{visible.map(t => <button className="codex-item" key={t.id} onClick={() => setSelected(t)}><strong>{t.name || t.preview || '제목 없는 대화'}</strong><small>{t.cwd || '작업 경로 정보 없음'}</small></button>)}</div> : <p className="muted history-status">일치하는 대화가 없습니다.</p>}{state.moreError && <p className="codex-error" role="alert">{state.moreError}</p>}{state.nextCursor && <button type="button" className="secondary" disabled={state.loadingMore} onClick={loadMoreThreads}>{state.loadingMore ? '불러오는 중…' : '이전 대화 목록 더 보기'}</button>}</> : <p className="muted">{state.titleSearch ? '일치하는 대화 제목이 없습니다.' : '조회된 대화가 없습니다.'}</p>}</section>;
}
