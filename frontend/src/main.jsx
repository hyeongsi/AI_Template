import React, { useEffect, useMemo, useState } from 'react';
import { createRoot } from 'react-dom/client';
import MenuSettings from './MenuSettings';
import ProjectSettings from './ProjectSettings';
import Tasks from './Tasks';
import DashboardRuns from './DashboardRuns';
import './style.css';
import {fieldValue, fillMissingFields, renderTemplate, templateFields, withCompletionCriteria} from './templateFields';

const defaultMenus = [{ id: 'home', label: '대시보드', icon: '◫', visible: true }, { id: 'templates', label: '템플릿 관리', icon: '▤', visible: true }, { id: 'tasks', label: '작업 관리', icon: '◷', visible: true }, { id: 'settings', label: '설정', icon: '⚙', visible: true }];
const draftKey = 'ai-workspace:template-draft';
const blank = { title: '', cat: '', when: '', prompt: '', done: '', pattern: '', env: '', example: '' };
async function api(path, options) { const response = await fetch(path, options); if (!response.ok) throw new Error('요청을 처리하지 못했습니다. 서버 상태를 확인해 주세요.'); return response.json(); }
function App() {
  const [recovered] = useState(() => {
    try {
      const value = JSON.parse(sessionStorage.getItem(draftKey) || 'null');
      if (!value || typeof value !== 'object') return {};
      const edit = value.edit && typeof value.edit.title === 'string' && typeof value.edit.prompt === 'string' ? value.edit : null;
      const selected = !edit && value.selected && typeof value.selected.title === 'string' && typeof value.selected.prompt === 'string' ? value.selected : null;
      return {edit, selected, values: value.values && typeof value.values === 'object' && !Array.isArray(value.values) ? value.values : {}, includeCriteria: value.includeCriteria === true};
    } catch { return {warning:'임시 작성 내용을 불러오지 못했습니다.'}; }
  });
  const [draftWarning, setDraftWarning] = useState(recovered.warning || '');
  const [page, setPage] = useState(recovered.edit || recovered.selected ? 'templates' : 'home'); const [templates, setTemplates] = useState([]); const [loading, setLoading] = useState(true); const [query, setQuery] = useState(''); const [category, setCategory] = useState('전체');
  const [edit, setEdit] = useState(recovered.edit || null); const [selected, setSelected] = useState(recovered.selected || null); const [values, setValues] = useState(recovered.values || {}); const [error, setError] = useState('');
  const [menus, setMenus] = useState(defaultMenus);
  const [tasks, setTasks] = useState([]); const [taskSaving, setTaskSaving] = useState(false);
  const [includeCriteria, setIncludeCriteria] = useState(recovered.includeCriteria || false);
  const [favoritesOnly, setFavoritesOnly] = useState(false);
  const [favoriteBusy, setFavoriteBusy] = useState(false);
  const [taskFilter, setTaskFilter] = useState('all');
  useEffect(() => {
    if (recovered.warning && !edit && !selected) return;
    try {
      if (edit || selected) sessionStorage.setItem(draftKey, JSON.stringify({edit, selected, values, includeCriteria}));
      else sessionStorage.removeItem(draftKey);
      setDraftWarning('');
    } catch { setDraftWarning('임시 작성 내용을 브라우저에 저장하지 못했습니다. 새로고침 전에 내용을 저장하세요.'); }
  }, [edit, selected, values, includeCriteria]);
  async function refresh() { setLoading(true); try { setTemplates(await api('/api/templates')); setError(''); } catch (e) { setError(e.message); } finally { setLoading(false); } }
  useEffect(() => { refresh(); api('/api/menus').then(setMenus).catch(() => setError('메뉴를 불러오지 못했습니다. 서버 연결을 확인해 주세요.')); window.addEventListener('templates-changed', refresh); return () => window.removeEventListener('templates-changed', refresh); }, []);
  async function saveMenus(next) { const saved = await api('/api/menus', {method:'PUT', headers:{'Content-Type':'application/json'}, body:JSON.stringify(next)}); setMenus(saved); }
  async function refreshTasks() { try { setTasks(await api('/api/tasks')); setError(''); } catch (e) { setError(e.message); } }
  async function saveTask() { if (taskSaving || missingFields.length) return; setTaskSaving(true); try { await api('/api/tasks', {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({title:selected.title,templateId:selected.id,prompt:result})}); await refreshTasks(); setSelected(null); setPage('tasks'); } catch (e) { setError(e.message); } finally { setTaskSaving(false); } }
  const categories = ['전체', ...new Set(templates.map(t => t.cat).filter(Boolean))];
  const visible = templates.filter(t => (!favoritesOnly || t.favorite) && (category === '전체' || t.cat === category) && [t.title, t.when, t.prompt].some(v => (v || '').toLowerCase().includes(query.toLowerCase()))).sort((a, b) => Number(b.favorite) - Number(a.favorite));
  const fields = useMemo(() => selected ? templateFields(selected.prompt) : [], [selected]);
  const missingFields = fields.filter(field => !fieldValue(values, field).trim());
  const result = selected ? withCompletionCriteria(renderTemplate(selected.prompt, values), selected.done, includeCriteria) : '';
  async function save(e) { e.preventDefault(); try { await api('/api/templates' + (edit.id ? '/' + encodeURIComponent(edit.id) : ''), { method: edit.id ? 'PUT' : 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(edit) }); setEdit(null); await refresh(); } catch (e) { setError(e.message); } }
  async function toggleFavorite(template) {
    setFavoriteBusy(true);
    try {
      const updated = await api('/api/templates/' + encodeURIComponent(template.id) + '/favorite', {method:'PUT', headers:{'Content-Type':'application/json'}, body:JSON.stringify({favorite:!template.favorite})});
      setTemplates(current => current.map(item => item.id === updated.id ? updated : item));
      window.dispatchEvent(new Event('templates-changed')); setError('');
    } catch (e) {setError(e.message);} finally {setFavoriteBusy(false);}
  }
  return <div className="app"><aside><div className="brand"><span className="logo">A</span><div><strong>AI Workspace</strong><small>나만의 업무 공간</small></div></div><div className="nav-label">WORKSPACE</div><nav>{menus.filter(m => m.visible).map(m => <button key={m.id} className={page === m.id ? 'active' : ''} onClick={() => { setPage(m.id); setTaskFilter('all'); }}><span>{m.icon}</span>{m.label}</button>)}</nav><div className="aside-bottom">● &nbsp;로컬 작업 공간</div></aside><main><header><div><span className="breadcrumb">WORKSPACE / {menus.find(m => m.id === page)?.label}</span><h1>{menus.find(m => m.id === page)?.label}</h1></div><span className="profile">개인 워크스페이스</span></header>{draftWarning && <div className="alert" role="alert">{draftWarning}</div>}{error && <div className="alert" role="alert">{error} <button onClick={refresh}>다시 연결</button></div>}
  {page === 'home' && <><div className="welcome"><div><span className="eyebrow">YOUR WORKSPACE</span><h2>좋은 작업은 명확한 요청에서 시작됩니다.</h2><p>자주 사용하는 지시를 템플릿으로 관리하고, 필요한 순간에 꺼내 쓰세요.</p><button className="primary" onClick={() => setPage('templates')}>템플릿 살펴보기 →</button></div><div className="welcome-art">✳</div></div><div className="section-title"><div><h2>작업 공간 한눈에 보기</h2><p>업무에 필요한 도구를 한곳에서 관리합니다.</p></div></div><div className="summary"><button onClick={() => setPage('templates')}><span>▤</span><strong>{loading ? '불러오는 중' : error ? '연결 실패' : templates.length}</strong><small>등록된 템플릿</small></button><DashboardRuns onOpen={filter => {setTaskFilter(filter); setPage('tasks');}}/><div><span>◇</span><strong>로컬</strong><small>데이터 저장 위치</small></div></div><div className="hint"><strong>시작해 볼까요?</strong><p>기본 제공 템플릿을 선택한 뒤 필요한 항목을 입력해 보세요. 직접 만든 템플릿도 저장할 수 있습니다.</p></div></>}
  {page === 'templates' && !edit && !selected && <><div className="section-title"><div><h2>템플릿 라이브러리</h2><p>업무 상황에 맞는 템플릿을 찾고 나만의 방식으로 관리하세요.</p></div><div className="task-actions">{templates.some(t => t.id === 'ai-template-generator') && <button className="secondary" onClick={() => {setSelected(templates.find(t => t.id === 'ai-template-generator'));setValues({});setIncludeCriteria(false);}}>AI 템플릿 만들기</button>}<button className="primary" onClick={() => setEdit({...blank})}>＋ 새 템플릿</button></div></div><div className="filters"><input aria-label="템플릿 검색" placeholder="템플릿 이름이나 내용 검색" value={query} onChange={e => setQuery(e.target.value)}/><select aria-label="분류" value={category} onChange={e => setCategory(e.target.value)}>{categories.map(c => <option key={c}>{c}</option>)}</select></div><label className="favorites-filter"><input type="checkbox" checked={favoritesOnly} onChange={e => setFavoritesOnly(e.target.checked)}/>즐겨찾기만 보기</label><p className="count">{loading ? '불러오는 중' : error ? '연결 실패' : '전체 ' + visible.length + '개'}</p><div className="grid">{visible.map(t => <article className="card" key={t.id}><div className="cardtop"><span className="tag">{t.cat || '미분류'}</span><div className="card-actions"><button type="button" className="text favorite-toggle" aria-pressed={!!t.favorite} aria-label={`${t.title} 즐겨찾기 ${t.favorite ? '해제' : '추가'}`} disabled={favoriteBusy} onClick={() => toggleFavorite(t)}>{t.favorite ? '★' : '☆'}</button><button className="text" onClick={() => setEdit({...t})}>편집</button><button className="text" onClick={() => {const {id, ...copy} = t; setEdit({...copy, title: t.title + ' (복사)'});}}>복제</button></div></div><h3>{t.title}</h3><p>{t.when || '설명이 없습니다.'}</p><div className="cardfoot"><span>{t.env || '사용자 템플릿'}</span><button onClick={() => {setSelected(t);setValues({});setIncludeCriteria(false);}}>사용하기 →</button></div></article>)}</div>{!loading && !error && !visible.length && <div className="empty">검색 결과가 없습니다.</div>}</>}
  {page === 'templates' && edit && <section className="panel"><button className="back" onClick={() => setEdit(null)}>← 목록으로</button><h2>{edit.id ? '템플릿 편집' : '새 템플릿'}</h2><p className="muted">작성 내용은 현재 브라우저 탭에 임시 보관되어 새로고침 후에도 복구됩니다. 목록으로 돌아가면 임시 내용이 사라지며 탭 종료 후 복구는 보장되지 않습니다.</p><form onSubmit={save}>{[['title','제목'],['cat','분류'],['when','설명'],['prompt','템플릿 본문'],['done','완료 기준']].map(([key,label]) => <label key={key}>{label}{key === 'prompt' || key === 'done' ? <textarea required={key === 'prompt'} rows={key === 'prompt' ? 14 : 3} value={edit[key] || ''} onChange={e => setEdit({...edit,[key]:e.target.value})}/> : <input required={key === 'title'} value={edit[key] || ''} onChange={e => setEdit({...edit,[key]:e.target.value})}/>}</label>)}<p className="muted">본문에서 [입력할 내용]은 입력란이 됩니다. 대괄호를 그대로 쓰려면 여는 괄호 앞에 역슬래시를 붙이세요. 예: {'\\[1, 2]'}</p><button className="primary">저장하기</button></form></section>}
  {page === 'templates' && selected && <section className="panel"><button className="back" onClick={() => setSelected(null)}>← 목록으로</button><span className="tag">{selected.cat}</span><h2>{selected.title}</h2><p className="muted">{selected.when}</p>{selected.done?.trim() && <div className="template-criteria"><strong>완료 기준</strong><p>{selected.done}</p><label className="criteria-option"><input type="checkbox" checked={includeCriteria} onChange={e => setIncludeCriteria(e.target.checked)}/>요청문에 완료 기준 추가</label></div>}<div className="workgrid"><div><h3>작업 내용 입력</h3><p className="muted">필요한 항목을 입력하면 요청문에 반영됩니다. 입력은 현재 브라우저 탭에 임시 보관되어 새로고침 후에도 복구됩니다. 목록으로 돌아가면 임시 내용이 사라지며 탭 종료 후 복구는 보장되지 않습니다.</p>{missingFields.length > 0 && <button type="button" className="secondary" onClick={() => setValues(fillMissingFields(values, fields))}>빈 항목을 미정으로 채우기</button>}{fields.map(f => <label key={f}>{f}<textarea rows="2" value={fieldValue(values, f)} onChange={e => setValues({...values,[f]:e.target.value})}/></label>)}</div><div><h3>완성된 요청문</h3><pre>{result}</pre><p className="muted">작업으로 저장해도 Codex에 자동 전달되지는 않습니다.</p>{missingFields.length > 0 && <p className="output-notice" role="status">미입력 {missingFields.length}개: {missingFields.join(', ')} · 입력하거나 미정으로 채워 주세요.</p>}<div className="task-actions"><button className="primary" disabled={taskSaving || missingFields.length > 0} onClick={saveTask}>{taskSaving ? '저장 중…' : '작업으로 저장'}</button><button className="secondary" onClick={async () => { try {await navigator.clipboard.writeText(result); setError('');} catch {setError('복사할 수 없습니다. 요청문을 직접 선택해 주세요.');}}}>요청문 복사</button></div></div></div></section>}
  {page === 'settings' && <><MenuSettings menus={menus} onSave={saveMenus}/><ProjectSettings/></>}
  {page === 'tasks' && <Tasks tasks={tasks} onRefresh={refreshTasks} initialFilter={taskFilter}/>}</main></div>;
}
createRoot(document.getElementById('root')).render(<App/>);
