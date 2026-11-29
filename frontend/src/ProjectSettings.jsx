import React, {useEffect, useState} from 'react';

const empty = {name:'', path:'', description:''};
export default function ProjectSettings() {
  const [projects, setProjects] = useState([]);
  const [form, setForm] = useState(empty);
  const [status, setStatus] = useState('');
  const [busy, setBusy] = useState(false);
  async function load() {
    try { const response = await fetch('/api/projects'); if (!response.ok) throw new Error(); setProjects(await response.json()); return true; }
    catch { setStatus('프로젝트 목록을 불러오지 못했습니다.'); return false; }
  }
  useEffect(() => {load();}, []);
  async function save(event) {
    event.preventDefault(); setBusy(true); setStatus('');
    try {
      const response = await fetch('/api/projects' + (form.id ? '/' + encodeURIComponent(form.id) : ''), {method:form.id ? 'PUT' : 'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(form)});
      if (!response.ok) throw new Error(response.status === 400 ? '이름과 존재하는 절대 폴더 경로를 확인하세요.' : '프로젝트를 저장하지 못했습니다.');
      setForm(empty); if (await load()) setStatus('프로젝트를 저장했습니다.');
    } catch (error) {setStatus(error.message);} finally {setBusy(false);}
  }
  async function remove(project) {
    if (!window.confirm(`“${project.name}” 등록을 삭제할까요? 실제 폴더와 파일은 삭제되지 않습니다.`)) return;
    setBusy(true); setStatus('');
    try { const response = await fetch('/api/projects/' + encodeURIComponent(project.id), {method:'DELETE'}); if (!response.ok) throw new Error(); if (form.id === project.id) setForm(empty); if (await load()) setStatus('프로젝트 등록을 삭제했습니다.'); }
    catch {setStatus('프로젝트 등록을 삭제하지 못했습니다.');} finally {setBusy(false);}
  }
  return <section className="panel project-settings"><div className="codex-heading"><div><h2>프로젝트 관리</h2><p className="muted">자주 사용하는 작업 폴더를 등록하고 대화에서 선택하세요.</p></div></div><div className="project-layout"><form onSubmit={save}><h3>{form.id ? '프로젝트 편집' : '프로젝트 등록'}</h3><label>프로젝트 이름<input required maxLength="100" value={form.name} onChange={e => setForm({...form,name:e.target.value})}/></label><label>폴더 절대 경로<input required placeholder="예: D:\\workspace\\my-project" value={form.path} onChange={e => setForm({...form,path:e.target.value})}/></label><label>설명 <span className="muted">선택</span><input value={form.description} onChange={e => setForm({...form,description:e.target.value})}/></label><div className="task-actions"><button className="primary" disabled={busy}>{form.id ? '변경 저장' : '프로젝트 등록'}</button>{form.id && <button className="secondary" type="button" onClick={() => setForm(empty)}>취소</button>}</div><p className="muted" role="status">{status}</p></form><div><h3>등록된 프로젝트 <span className="muted">{projects.length}개</span></h3>{projects.length ? <div className="project-list">{projects.map(project => <article className="project-item" key={project.id}><strong>{project.name}</strong><small>{project.path}</small>{project.description && <p>{project.description}</p>}<div><button type="button" className="text" disabled={busy} onClick={() => {setForm(project);setStatus('');}}>편집</button><button type="button" className="text remove-project" disabled={busy} onClick={() => remove(project)}>등록 삭제</button></div></article>)}</div> : <p className="muted">등록된 프로젝트가 없습니다.</p>}</div></div></section>;
}
