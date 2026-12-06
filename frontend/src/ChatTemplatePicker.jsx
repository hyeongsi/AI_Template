import React, {useEffect, useMemo, useState} from 'react';
import {fieldValue, fillMissingFields, renderTemplate, templateFields, withCompletionCriteria} from './templateFields';

export default function ChatTemplatePicker({onInsert, disabled}) {
  const [templates, setTemplates] = useState([]);
  const [selected, setSelected] = useState('');
  const [query, setQuery] = useState('');
  const [drafts, setDrafts] = useState(() => new Map());
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  const {values = {}, includeCriteria = false} = drafts.get(selected) || {};
  function updateDraft(patch) { setDrafts(previous => new Map(previous).set(selected, {...previous.get(selected), ...patch})); }
  useEffect(() => {
    const controller = new AbortController();
    function load() { fetch('/api/templates', {signal:controller.signal}).then(r => {if (!r.ok) throw new Error(); return r.json();}).then(data => {setTemplates(data);setError('');}).catch(e => {if (e.name !== 'AbortError') setError('템플릿을 불러오지 못했습니다.');}); }
    load(); window.addEventListener('templates-changed', load);
    return () => {controller.abort(); window.removeEventListener('templates-changed', load);};
  }, [retry]);
  const template = templates.find(item => item.id === selected);
  const search = query.trim().toLowerCase();
  const matching = templates.filter(item => [item.title, item.cat, item.when, item.prompt].some(value => (value || '').toLowerCase().includes(search))).sort((a, b) => Number(b.favorite) - Number(a.favorite));
  const options = template && !matching.includes(template) ? [template, ...matching] : matching;
  const fields = useMemo(() => template ? templateFields(template.prompt) : [], [template]);
  const missing = fields.filter(field => !fieldValue(values, field).trim());
  const preview = template ? withCompletionCriteria(renderTemplate(template.prompt, values), template.done, includeCriteria) : '';
  function insert() {
    if (!template || missing.length) return;
    onInsert(preview);
  }
  return <details className="chat-templates"><summary>템플릿으로 메시지 작성</summary><div className="template-picker"><label htmlFor="chat-template-search">템플릿 검색</label><input id="chat-template-search" type="search" placeholder="이름, 분류 또는 내용 검색" value={query} onChange={e => setQuery(e.target.value)}/><p className="muted" role="status">{search ? `검색 결과 ${matching.length}개${template && !matching.includes(template) ? ' · 현재 선택 유지' : ''}` : `전체 ${matching.length}개`}</p><label htmlFor="chat-template">템플릿 선택</label><select id="chat-template" disabled={disabled} value={selected} onChange={e => setSelected(e.target.value)}><option value="">템플릿을 선택하세요</option>{options.map(item => <option key={item.id} value={item.id}>{item.favorite ? '★ ' : ''}{item.cat || '미분류'} · {item.title}{item.id === selected && !matching.includes(item) ? ' (현재 선택)' : ''}</option>)}</select>{error && <p className="codex-error" role="alert">{error} <button type="button" className="text" onClick={() => {setError(''); setRetry(value => value + 1);}}>다시 불러오기</button></p>}{fields.map(field => <label key={field}>{field}<textarea rows="2" disabled={disabled} value={fieldValue(values, field)} onChange={e => updateDraft({values:{...values,[field]:e.target.value}})}/></label>)}{template && <>{template.done?.trim() && <div className="template-criteria"><strong>완료 기준</strong><p>{template.done}</p><label className="criteria-option"><input type="checkbox" disabled={disabled} checked={includeCriteria} onChange={e => updateDraft({includeCriteria:e.target.checked})}/>요청문에 완료 기준 추가</label></div>}<details className="template-preview"><summary>완성될 메시지 미리보기</summary>{missing.length > 0 && <p className="muted">미입력 항목은 [항목명]으로 표시됩니다.</p>}<pre className="task-prompt">{preview}</pre></details><p className="muted">{missing.length ? `미입력 ${missing.length}개` : '입력한 내용으로 메시지를 만듭니다.'} 템플릿별 입력은 이 작업 화면을 나갈 때까지 유지됩니다.</p><div className="task-actions">{missing.length > 0 && <button type="button" className="secondary" disabled={disabled} onClick={() => updateDraft({values:fillMissingFields(values, fields)})}>빈 항목을 미정으로 채우기</button>}<button type="button" className="secondary" disabled={disabled || missing.length > 0} onClick={insert}>메시지에 넣기</button></div></>}</div></details>;
}
