import React, {useEffect, useState} from 'react';
import CodexThreads from './CodexThreads';
import TaskDetail from './TaskDetail';
import NewTaskDialog from './NewTaskDialog';

export default function Tasks({tasks, onRefresh}) {
  const [selected, setSelected] = useState(null);
  const [creating, setCreating] = useState(false);
  useEffect(() => { onRefresh(); }, []);
  if (selected) return <TaskDetail task={selected} onBack={() => setSelected(null)} onUpdated={onRefresh}/>;
  return <><CodexThreads/><div className="section-title"><div><h2>작업 기록</h2><p>자유롭게 작업을 만들거나 템플릿에서 저장한 요청을 확인합니다.</p></div><button className="primary" onClick={() => setCreating(true)}>＋ 새 작업</button></div>{tasks.length ? <div className="task-list">{tasks.map(task => <button className="task-item" key={task.id} onClick={() => setSelected(task)}><span><strong>{task.title}</strong><small>{new Date(task.createdAt).toLocaleString('ko-KR')}</small></span><span className="tag">작업 초안</span><span>→</span></button>)}</div> : <section className="panel empty"><h2>저장된 작업이 없습니다</h2><p>새 작업을 만들거나 템플릿에서 요청문을 작성해 보세요.</p></section>}{creating && <NewTaskDialog onClose={() => setCreating(false)} onCreated={task => {setCreating(false);setSelected(task);onRefresh();}}/>}</>;
}
