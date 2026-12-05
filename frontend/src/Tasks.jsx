import React, {useEffect, useState} from 'react';
import CodexThreads from './CodexThreads';
import TaskDetail from './TaskDetail';
import NewTaskDialog from './NewTaskDialog';
import {isActiveRun, needsAttention} from './runCounts';
import {hasUnsavedTaskDraft} from './taskDraft';

function statusLabel(run) {
  if (!run) return '작업 초안';
  if (run.saveWarning) return '저장 확인 필요';
  if (run.steerUncertain) return '추가 지시 확인 필요';
  if (run.waitingApproval) return '승인 대기';
  if (run.waitingInput) return '답변 대기';
  if (run.finalizing) return '결과 저장 중';
  if (run.status === 'COMPLETED' && (run.failedTools || run.rejectedRequests)) return '결과 확인 필요';
  return ({STARTING:'대화 준비 중', RUNNING:'Codex 응답 중', COMPLETED:'응답 완료', FAILED:'실행 실패', INTERRUPTED:'중지됨', UNKNOWN:'결과 확인 필요'})[run.status] || '상태 확인 필요';
}

export default function Tasks({tasks, onRefresh, initialFilter = 'all'}) {
  const [selected, setSelected] = useState(null);
  const [creating, setCreating] = useState(false);
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState(initialFilter);
  const [summaries, setSummaries] = useState({});
  const [summaryError, setSummaryError] = useState('실행 상태를 확인하는 중입니다.');
  useEffect(() => { onRefresh(); }, []);
  useEffect(() => {
    if (selected) return;
    let stopped = false, timer;
    const controller = new AbortController();
    async function poll() {
      try { const response = await fetch('/api/run-summary', {signal:controller.signal}); if (!response.ok) throw new Error(); const data = await response.json(); if (!stopped) {setSummaries(data); setSummaryError('');} }
      catch (error) { if (!stopped && error.name !== 'AbortError') {setSummaryError('실행 상태를 확인하지 못했습니다. 전체 작업을 표시합니다.'); setFilter('all');} }
      if (!stopped) timer = setTimeout(poll, 5000);
    }
    poll(); return () => {stopped = true; clearTimeout(timer); controller.abort();};
  }, [selected]);
  if (selected) return <TaskDetail task={selected} onBack={() => setSelected(null)} onUpdated={onRefresh}/>;
  const search = query.trim().toLocaleLowerCase();
  const visible = tasks.filter(task => [task.title, task.prompt].some(value => (value || '').toLocaleLowerCase().includes(search)) && (summaryError || filter === 'all' || (filter === 'active' ? isActiveRun(summaries[task.id]) : needsAttention(summaries[task.id]))));
  return <><CodexThreads/><div className="section-title"><div><h2>작업 기록</h2><p>자유롭게 작업을 만들거나 템플릿에서 저장한 요청을 확인합니다.</p></div><button className="primary" onClick={() => setCreating(true)}>＋ 새 작업</button></div>{summaryError && <p className="codex-error" role="status">{summaryError}</p>}{tasks.length ? <><label htmlFor="task-search" className="task-search-label">작업 검색</label><input id="task-search" type="search" placeholder="제목 또는 요청 내용 검색" value={query} onChange={e => setQuery(e.target.value)}/><label htmlFor="task-status-filter" className="task-search-label">작업 상태</label><select id="task-status-filter" value={filter} disabled={!!summaryError} onChange={e => setFilter(e.target.value)}><option value="all">전체</option><option value="active">진행 중</option><option value="attention">확인 필요</option></select><p className="count" role="status">{visible.length}개 작업{(search || filter !== 'all') && ` · 전체 ${tasks.length}개`}</p>{visible.length ? <div className="task-list">{visible.map(task => <button className="task-item" key={task.id} onClick={() => setSelected(task)}><span><strong>{task.title}</strong><small>{new Date(task.createdAt).toLocaleString('ko-KR')}</small>{hasUnsavedTaskDraft(task) && <small className="draft-indicator">저장하지 않은 편집 내용 있음</small>}</span><span className="tag">{summaryError ? '상태 미확인' : statusLabel(summaries[task.id])}</span><span>→</span></button>)}</div> : <section className="panel empty"><h2>조건에 맞는 작업이 없습니다</h2><p>검색어나 상태 조건을 바꿔 보세요.</p></section>}</> : <section className="panel empty"><h2>저장된 작업이 없습니다</h2><p>새 작업을 만들거나 템플릿에서 요청문을 작성해 보세요.</p></section>}{creating && <NewTaskDialog onClose={() => setCreating(false)} onCreated={task => {setCreating(false);setSelected(task);onRefresh();}}/>}</>;
}
