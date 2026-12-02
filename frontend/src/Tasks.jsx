import React, {useEffect, useState} from 'react';
import CodexThreads from './CodexThreads';
import TaskDetail from './TaskDetail';
import NewTaskDialog from './NewTaskDialog';

export default function Tasks({tasks, onRefresh}) {
  const [selected, setSelected] = useState(null);
  const [creating, setCreating] = useState(false);
  const [query, setQuery] = useState('');
  useEffect(() => { onRefresh(); }, []);
  if (selected) return <TaskDetail task={selected} onBack={() => setSelected(null)} onUpdated={onRefresh}/>;
  const search = query.trim().toLocaleLowerCase();
  const visible = tasks.filter(task => [task.title, task.prompt].some(value => (value || '').toLocaleLowerCase().includes(search)));
  return <><CodexThreads/><div className="section-title"><div><h2>작업 기록</h2><p>자유롭게 작업을 만들거나 템플릿에서 저장한 요청을 확인합니다.</p></div><button className="primary" onClick={() => setCreating(true)}>＋ 새 작업</button></div>{tasks.length ? <><label htmlFor="task-search" className="task-search-label">작업 검색</label><input id="task-search" type="search" placeholder="제목 또는 요청 내용 검색" value={query} onChange={e => setQuery(e.target.value)}/><p className="count" role="status">{visible.length}개 작업{search && ` · 전체 ${tasks.length}개`}</p>{visible.length ? <div className="task-list">{visible.map(task => <button className="task-item" key={task.id} onClick={() => setSelected(task)}><span><strong>{task.title}</strong><small>{new Date(task.createdAt).toLocaleString('ko-KR')}</small></span><span className="tag">작업 초안</span><span>→</span></button>)}</div> : <section className="panel empty"><h2>검색 결과가 없습니다</h2><p>다른 검색어로 다시 찾아보세요.</p></section>}</> : <section className="panel empty"><h2>저장된 작업이 없습니다</h2><p>새 작업을 만들거나 템플릿에서 요청문을 작성해 보세요.</p></section>}{creating && <NewTaskDialog onClose={() => setCreating(false)} onCreated={task => {setCreating(false);setSelected(task);onRefresh();}}/>}</>;
}
