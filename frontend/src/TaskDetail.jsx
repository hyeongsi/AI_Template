import React, {useState} from 'react';
import TaskRunner from './TaskRunner';
import ThreadHistory from './ThreadHistory';
import {filterThreads} from './threadSearch';
import {readTaskDraft, taskDraftKey} from './taskDraft';

export default function TaskDetail({task, onBack, onUpdated}) {
  const [current, setCurrent] = useState(task);
  const [threads, setThreads] = useState(null);
  const [threadCursor, setThreadCursor] = useState(null);
  const [choice, setChoice] = useState('');
  const [threadQuery, setThreadQuery] = useState('');
  const [titleQuery, setTitleQuery] = useState('');
  const [titleSearch, setTitleSearch] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const draftKey = taskDraftKey(task.id);
  const [recovered] = useState(() => {
    try {
      const draft = readTaskDraft(sessionStorage, task.id);
      return draft ? {draft} : {};
    } catch { return {warning:'임시 초안을 불러오지 못했습니다.'}; }
  });
  const [editing, setEditing] = useState(!!recovered.draft);
  const [draft, setDraft] = useState(recovered.draft || {title: task.title, prompt: task.prompt});
  const [draftWarning, setDraftWarning] = useState(recovered.warning || '');
  function updateDraft(value) {
    setDraft(value);
    try { sessionStorage.setItem(draftKey, JSON.stringify(value)); setDraftWarning(''); }
    catch { setDraftWarning('임시 초안을 브라우저에 저장하지 못했습니다. 이동하기 전에 초안을 저장하세요.'); }
  }
  function clearDraft() {
    try { sessionStorage.removeItem(draftKey); setDraftWarning(''); }
    catch { setDraftWarning('임시 초안을 지우지 못했습니다. 다시 열면 이전 내용이 표시될 수 있습니다.'); }
  }
  const [availability, setAvailability] = useState(null);
  const [showLinkedHistory, setShowLinkedHistory] = useState(false);
  async function checkAvailability() {
    setBusy(true); setAvailability(null);
    try {
      const response = await fetch('/api/codex/threads/' + encodeURIComponent(current.threadId) + '/availability', {method:'POST'});
      if (!response.ok) throw new Error();
      setAvailability(await response.json());
    } catch { setAvailability({status:'unknown', message:'대화 상태를 확인하지 못했습니다.'}); } finally { setBusy(false); }
  }
  async function saveDraft(event) {
    event.preventDefault(); setBusy(true); setMessage('');
    try {
      const response = await fetch('/api/tasks/' + encodeURIComponent(current.id) + '/draft', {method:'PUT', headers:{'Content-Type':'application/json'}, body:JSON.stringify(draft)});
      if (!response.ok) throw new Error();
      const saved = await response.json(); setCurrent(saved); setDraft({title:saved.title, prompt:saved.prompt}); clearDraft(); setEditing(false); setMessage('작업 초안을 저장했습니다.'); onUpdated();
    } catch { setMessage('초안을 저장하지 못했습니다.'); } finally { setBusy(false); }
  }
  async function loadThreads(cursor = null, search = titleSearch) {
    setBusy(true); setMessage('');
    try { const params = new URLSearchParams(); if (cursor) params.set('cursor', cursor); if (search) params.set('search', search); const response = await fetch('/api/codex/threads' + (params.size ? '?' + params : '')); if (!response.ok) throw new Error(); const data = await response.json(); setThreads(current => {const existing = cursor ? current || [] : []; const ids = new Set(existing.map(thread => thread.id)); return [...existing, ...(data.data || []).filter(thread => !ids.has(thread.id))];}); setThreadCursor(data.nextCursor || null); if (!cursor) {setTitleSearch(search); setChoice(''); setThreadQuery('');} }
    catch { setMessage('대화 목록을 불러오지 못했습니다.'); } finally { setBusy(false); }
  }
  async function saveThread() {
    const thread = threads.find(t => t.id === choice);
    if (!thread) return;
    setBusy(true); setMessage('');
    try {
      const response = await fetch('/api/tasks/' + encodeURIComponent(current.id) + '/thread', {method:'PUT', headers:{'Content-Type':'application/json'}, body:JSON.stringify({threadId:thread.id, threadTitle:thread.name || thread.preview || '제목 없는 대화'})});
      if (!response.ok) throw new Error();
      const saved = await response.json(); setCurrent(saved); setThreads(null); setAvailability(null); setShowLinkedHistory(false); setMessage('대화를 연결했습니다. 위에서 읽기 전용으로 저장된 요청을 보낼 수 있습니다.'); onUpdated();
    } catch { setMessage('대화 연결을 저장하지 못했습니다.'); } finally { setBusy(false); }
  }
  const matching = filterThreads(threads || [], threadQuery);
  const chosen = threads?.find(thread => thread.id === choice);
  const options = chosen && !matching.includes(chosen) ? [chosen, ...matching] : matching;
  return <section className="panel"><button className="back" onClick={onBack}>← 작업 목록</button><h2>{current.title}</h2><span className="tag">작업 초안</span><p className="muted task-date">{new Date(current.createdAt).toLocaleString('ko-KR')}</p><TaskRunner task={current} unsavedDraft={editing && (draft.title !== current.title || draft.prompt !== current.prompt)}/><div className="thread-selector"><div><h3>기존 Codex 대화</h3><p className="muted" title={current.threadTitle || undefined}>{current.threadTitle || '아직 선택한 대화가 없습니다.'}</p></div><div className="task-actions"><button className="secondary" disabled={busy} onClick={() => loadThreads()}>{current.threadId ? '대화 변경' : '대화 선택'}</button>{current.threadId && <button className="secondary" disabled={busy} onClick={checkAvailability}>{busy ? '확인 중…' : '연결 가능 여부 확인'}</button>}</div></div>{current.threadId && <><p className="muted">연결된 대화 내용을 읽을 수 있습니다. 위 실행 영역에서 읽기 전용으로 요청을 보낼 수 있습니다. 다른 Codex에서 사용 중이면 전송이 거부됩니다.</p><button type="button" className="secondary" onClick={() => setShowLinkedHistory(value => !value)}>{showLinkedHistory ? '대화 내용 닫기' : '대화 내용 보기'}</button>{showLinkedHistory && <ThreadHistory threadId={current.threadId}/>}</>}{availability && <div className={'availability ' + availability.status} role="status">{availability.message}</div>}{threads && <><form className="thread-global-search" onSubmit={e => {e.preventDefault(); if (!busy && titleQuery.trim()) loadThreads(null, titleQuery.trim());}}><label className="thread-search-label" htmlFor="thread-title-search">전체 대화 제목 검색</label><input id="thread-title-search" type="search" maxLength="200" placeholder="제목에 포함된 글자 (대소문자 구분)" value={titleQuery} onChange={e => setTitleQuery(e.target.value)}/><div className="task-actions"><button type="submit" className="secondary" disabled={busy || !titleQuery.trim()}>제목 검색</button>{titleSearch && <button type="button" className="secondary" disabled={busy} onClick={() => {setTitleQuery(''); loadThreads(null, '');}}>전체 목록</button>}</div></form>{titleSearch && <p className="muted" role="status">제목 검색: {titleSearch}</p>}<label className="thread-search-label" htmlFor="thread-search">불러온 대화 검색</label><input id="thread-search" type="search" placeholder="제목 또는 작업 폴더 검색" value={threadQuery} onChange={e => setThreadQuery(e.target.value)}/><p className="muted" role="status">불러온 {threads.length}개 중 {matching.length}개{chosen && !matching.includes(chosen) ? ' · 현재 선택 유지' : ''}{threadCursor ? ' · 이전 대화는 더 불러와 검색하세요' : ''}</p><div className="thread-choice"><label htmlFor="thread-choice">대화 선택</label><select id="thread-choice" value={choice} onChange={e => setChoice(e.target.value)}><option value="">대화를 선택하세요</option>{options.map(t => <option key={t.id} value={t.id}>{t.name || t.preview || '제목 없는 대화'} {t.cwd ? `— ${t.cwd}` : ''}</option>)}</select><button className="primary" disabled={!choice || busy} onClick={saveThread}>연결 저장</button></div>{threadCursor && <button type="button" className="secondary" disabled={busy} onClick={() => loadThreads(threadCursor)}>{busy ? '불러오는 중…' : '이전 대화 목록 더 보기'}</button>}</>}<p className="muted" role="status">{message}</p>{draftWarning && <p className="codex-error" role="alert">{draftWarning}</p>}{editing ? <form onSubmit={saveDraft}><p className="muted">편집 내용은 이 브라우저 탭에 임시 보관됩니다. 초안 저장을 눌러 확정하세요.</p><label>작업 제목<input required disabled={busy} value={draft.title} onChange={e => updateDraft({...draft,title:e.target.value})}/></label><label>요청문<textarea required disabled={busy} rows="16" value={draft.prompt} onChange={e => updateDraft({...draft,prompt:e.target.value})}/></label><div className="task-actions"><button className="primary" disabled={busy}>초안 저장</button><button type="button" className="secondary" disabled={busy} onClick={() => {clearDraft();setDraft({title:current.title,prompt:current.prompt});setEditing(false);}}>취소</button></div></form> : <><div className="codex-heading"><h3>저장된 요청문</h3><button className="secondary" onClick={() => setEditing(true)}>초안 편집</button></div><pre className="task-prompt">{current.prompt}</pre></>}</section>;
}
