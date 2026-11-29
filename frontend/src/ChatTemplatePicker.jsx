import React, {useEffect, useMemo, useState} from 'react';

export default function ChatTemplatePicker({onInsert, disabled}) {
  const [templates, setTemplates] = useState([]);
  const [selected, setSelected] = useState('');
  const [values, setValues] = useState({});
  const [error, setError] = useState('');
  useEffect(() => {
    const controller = new AbortController();
    function load() { fetch('/api/templates', {signal:controller.signal}).then(r => {if (!r.ok) throw new Error(); return r.json();}).then(data => {setTemplates(data);setError('');}).catch(e => {if (e.name !== 'AbortError') setError('템플릿을 불러오지 못했습니다.');}); }
    load(); window.addEventListener('templates-changed', load);
    return () => {controller.abort(); window.removeEventListener('templates-changed', load);};
  }, []);
  const template = templates.find(item => item.id === selected);
  const fields = useMemo(() => template ? [...new Set([...template.prompt.matchAll(/\[([^\[\]\n]+)\]/g)].map(match => match[1]))] : [], [template]);
  const missing = fields.filter(field => !values[field]?.trim());
  function insert() {
    if (!template || missing.length) return;
    onInsert(template.prompt.replace(/\[([^\[\]\n]+)\]/g, (_, field) => values[field].trim()));
  }
  return <details className="chat-templates"><summary>템플릿으로 메시지 작성</summary><div className="template-picker"><label htmlFor="chat-template">템플릿 선택</label><select id="chat-template" disabled={disabled} value={selected} onChange={e => {setSelected(e.target.value);setValues({});}}><option value="">템플릿을 선택하세요</option>{templates.map(item => <option key={item.id} value={item.id}>{item.cat || '미분류'} · {item.title}</option>)}</select>{error && <p className="codex-error" role="alert">{error}</p>}{fields.map(field => <label key={field}>{field}<textarea rows="2" disabled={disabled} value={values[field] || ''} onChange={e => setValues({...values,[field]:e.target.value})}/></label>)}{template && <><p className="muted">{missing.length ? `미입력 ${missing.length}개` : '입력한 내용으로 메시지를 만듭니다.'}</p><button type="button" className="secondary" disabled={disabled || missing.length > 0} onClick={insert}>메시지에 넣기</button></>}</div></details>;
}
