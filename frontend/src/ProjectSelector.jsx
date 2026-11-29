import React, {useEffect, useState} from 'react';

export default function ProjectSelector({onSelect, disabled, value}) {
  const [projects, setProjects] = useState([]);
  const [error, setError] = useState('');
  useEffect(() => {
    const controller = new AbortController();
    fetch('/api/projects', {signal:controller.signal}).then(r => {if (!r.ok) throw new Error(); return r.json();}).then(setProjects).catch(e => {if (e.name !== 'AbortError') setError('프로젝트 목록을 불러오지 못했습니다.');});
    return () => controller.abort();
  }, []);
  const selected = projects.find(project => project.path === value)?.id || '';
  return <div className="project-selector"><label htmlFor="project-select">등록된 프로젝트 선택 <span className="muted">선택 사항</span></label><select id="project-select" value={selected} disabled={disabled || !projects.length} onChange={e => {const project = projects.find(item => item.id === e.target.value); if (project) onSelect(project.path);}}><option value="">{projects.length ? '프로젝트를 선택하세요' : '설정에서 프로젝트를 등록할 수 있습니다'}</option>{projects.map(project => <option key={project.id} value={project.id}>{project.name} — {project.path}</option>)}</select>{error && <p className="codex-error" role="alert">{error}</p>}</div>;
}
