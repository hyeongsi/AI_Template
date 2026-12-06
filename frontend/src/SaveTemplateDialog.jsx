import React, {useEffect, useRef, useState} from 'react';

export default function SaveTemplateDialog({content, warning, onClose}) {
  const dialog = useRef(null);
  const [form, setForm] = useState({title:'', cat:'사용자', when:'', prompt:content, done:''});
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState('');
  const [saved, setSaved] = useState(false);
  const dirty = form.title !== '' || form.cat !== '사용자' || form.when !== '' || form.prompt !== content || form.done !== '';
  function close() {
    if (!saving && (saved || !dirty || window.confirm('작성 중인 템플릿을 닫으면 수정 내용이 사라집니다. 닫으시겠습니까?'))) onClose();
  }
  useEffect(() => { dialog.current?.showModal(); return () => { if (dialog.current?.open) dialog.current.close(); }; }, []);
  useEffect(() => {
    if (!dirty || saved) return;
    function warn(event) { event.preventDefault(); event.returnValue = ''; }
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [dirty, saved]);
  async function save(event) {
    event.preventDefault(); setSaving(true); setMessage('');
    try {
      const response = await fetch('/api/templates', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(form)});
      if (!response.ok) throw new Error('템플릿을 저장하지 못했습니다.');
      setSaved(true); setMessage('템플릿 관리에서 확인할 수 있습니다.'); window.dispatchEvent(new Event('templates-changed'));
    } catch (error) {setMessage(error.message);} finally {setSaving(false);}
  }
  return <dialog ref={dialog} className="template-dialog" aria-labelledby="save-template-title" onCancel={event => {event.preventDefault(); close();}}><div className="dialog-heading"><div><h2 id="save-template-title">응답을 템플릿으로 저장</h2><p className="muted">본문을 검토하고 필요한 부분을 수정한 뒤 저장하세요.</p></div><button type="button" className="secondary" disabled={saving} onClick={close} aria-label="닫기">✕</button></div>{saved ? <div className="dialog-success" role="status"><strong>템플릿을 저장했습니다.</strong><p>{message}</p><button type="button" className="primary" onClick={onClose}>닫기</button></div> : <form onSubmit={save}>{warning && <p className="output-notice" role="status">{warning}</p>}<label>템플릿 이름<input autoFocus required maxLength="100" value={form.title} onChange={e => setForm({...form,title:e.target.value})}/></label><label>분류<input value={form.cat} onChange={e => setForm({...form,cat:e.target.value})}/></label><label>언제 사용하나요? <span className="muted">선택</span><input value={form.when} onChange={e => setForm({...form,when:e.target.value})}/></label><label>템플릿 본문<textarea required rows="12" value={form.prompt} onChange={e => setForm({...form,prompt:e.target.value})}/></label><p className="muted">[입력 항목]은 입력란이 됩니다. 대괄호를 그대로 쓰려면 여는 괄호 앞에 역슬래시를 붙이세요. 예: {'\\[1, 2]'}</p><label>완료 기준 <span className="muted">선택</span><textarea rows="2" value={form.done} onChange={e => setForm({...form,done:e.target.value})}/></label>{message && <p className="codex-error" role="alert">{message}</p>}<div className="task-actions"><button className="primary" disabled={saving}>{saving ? '저장 중…' : '템플릿 저장'}</button><button type="button" className="secondary" disabled={saving} onClick={close}>취소</button></div></form>}</dialog>;
}
