import React, {useEffect, useRef, useState} from 'react';

export default function NewTaskDialog({onClose, onCreated}) {
  const dialog = useRef(null);
  const [title, setTitle] = useState('');
  const [prompt, setPrompt] = useState('');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  useEffect(() => {dialog.current?.showModal(); return () => {if (dialog.current?.open) dialog.current.close();};}, []);
  async function create(event) {
    event.preventDefault(); setSaving(true); setError('');
    try {
      const response = await fetch('/api/tasks', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({title, prompt})});
      if (!response.ok) throw new Error('작업을 저장하지 못했습니다. 제목과 요청을 확인하세요.');
      onCreated(await response.json());
    } catch (e) {setError(e.message);} finally {setSaving(false);}
  }
  return <dialog ref={dialog} className="template-dialog" aria-labelledby="new-task-title" onCancel={event => {event.preventDefault(); if (!saving) onClose();}}><div className="dialog-heading"><div><h2 id="new-task-title">새 작업 시작</h2><p className="muted">원하는 작업을 자유롭게 적어 대화를 준비합니다.</p></div><button type="button" className="secondary" disabled={saving} onClick={onClose} aria-label="닫기">✕</button></div><form onSubmit={create}><label>작업 이름<input autoFocus required maxLength="100" value={title} onChange={event => setTitle(event.target.value)}/></label><label>첫 요청<textarea required rows="8" placeholder="무엇을 도와드릴까요?" value={prompt} onChange={event => setPrompt(event.target.value)}/></label><p className="muted">저장 후 작업 폴더와 실행 권한을 선택할 수 있습니다.</p>{error && <p className="codex-error" role="alert">{error}</p>}<div className="task-actions"><button className="primary" disabled={saving}>{saving ? '저장 중…' : '작업 만들기'}</button><button type="button" className="secondary" disabled={saving} onClick={onClose}>취소</button></div></form></dialog>;
}
