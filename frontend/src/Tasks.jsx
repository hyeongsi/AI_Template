import React, {useEffect, useState} from 'react';
import CodexThreads from './CodexThreads';

export default function Tasks({tasks, onRefresh}) {
  const [selected, setSelected] = useState(null);
  useEffect(() => { onRefresh(); }, []);
  if (selected) return <section className="panel"><button className="back" onClick={() => setSelected(null)}>← 작업 목록</button><h2>{selected.title}</h2><span className="tag">임시 저장 · 실행 전</span><p className="muted task-date">{new Date(selected.createdAt).toLocaleString('ko-KR')}</p><h3>저장된 요청문</h3><pre className="task-prompt">{selected.prompt}</pre><p className="muted">이 작업은 아직 Codex에 전달되지 않았습니다.</p></section>;
  return <><CodexThreads/><div className="section-title"><div><h2>작업 기록</h2><p>템플릿에서 저장한 요청과 실행 상태를 확인합니다.</p></div></div>{tasks.length ? <div className="task-list">{tasks.map(task => <button className="task-item" key={task.id} onClick={() => setSelected(task)}><span><strong>{task.title}</strong><small>{new Date(task.createdAt).toLocaleString('ko-KR')}</small></span><span className="tag">임시 저장 · 실행 전</span><span>→</span></button>)}</div> : <section className="panel empty"><h2>저장된 작업이 없습니다</h2><p>템플릿을 선택하고 요청문을 작성한 다음 작업으로 저장해 보세요.</p></section>}</>;
}
