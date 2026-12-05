import React, {useEffect, useMemo, useState} from 'react';
import {fieldValue, fillMissingFields, renderTemplate, templateFields, withCompletionCriteria} from './templateFields';

export default function ChatTemplatePicker({onInsert, disabled}) {
  const [templates, setTemplates] = useState([]);
  const [selected, setSelected] = useState('');
  const [drafts, setDrafts] = useState(() => new Map());
  const [error, setError] = useState('');
  const {values = {}, includeCriteria = false} = drafts.get(selected) || {};
  function updateDraft(patch) { setDrafts(previous => new Map(previous).set(selected, {...previous.get(selected), ...patch})); }
  useEffect(() => {
    const controller = new AbortController();
    function load() { fetch('/api/templates', {signal:controller.signal}).then(r => {if (!r.ok) throw new Error(); return r.json();}).then(data => {setTemplates(data);setError('');}).catch(e => {if (e.name !== 'AbortError') setError('템플릿을 불러오지 못했습니다.');}); }
    load(); window.addEventListener('templates-changed', load);
    return () => {controller.abort(); window.removeEventListener('templates-changed', load);};
  }, []);
  const template = templates.find(item => item.id === selected);
  const fields = useMemo(() => template ? templateFields(template.prompt) : [], [template]);
  const missing = fields.filter(field => !fieldValue(values, field).trim());
  function insert() {
    if (!template || missing.length) return;
    onInsert(withCompletionCriteria(renderTemplate(template.prompt, values), template.done, includeCriteria));
  }
  return <details className="chat-templates"><summary>템플릿으로 메시지 작성</summary><div className="template-picker"><label htmlFor="chat-template">템플릿 선택</label><select id="chat-template" disabled={disabled} value={selected} onChange={e => setSelected(e.target.value)}><option value="">템플릿을 선택하세요</option>{templates.map(item => <option key={item.id} value={item.id}>{item.cat || '미분류'} · {item.title}</option>)}</select>{error && <p className="codex-error" role="alert">{error}</p>}{fields.map(field => <label key={field}>{field}<textarea rows="2" disabled={disabled} value={fieldValue(values, field)} onChange={e => updateDraft({values:{...values,[field]:e.target.value}})}/></label>)}{template && <>{template.done?.trim() && <div className="template-criteria"><strong>완료 기준</strong><p>{template.done}</p><label className="criteria-option"><input type="checkbox" disabled={disabled} checked={includeCriteria} onChange={e => updateDraft({includeCriteria:e.target.checked})}/>요청문에 완료 기준 추가</label></div>}<p className="muted">{missing.length ? `미입력 ${missing.length}개` : '입력한 내용으로 메시지를 만듭니다.'} 템플릿별 입력은 이 작업 화면을 나갈 때까지 유지됩니다.</p><div className="task-actions">{missing.length > 0 && <button type="button" className="secondary" disabled={disabled} onClick={() => updateDraft({values:fillMissingFields(values, fields)})}>빈 항목을 미정으로 채우기</button>}<button type="button" className="secondary" disabled={disabled || missing.length > 0} onClick={insert}>메시지에 넣기</button></div></>}</div></details>;
}
