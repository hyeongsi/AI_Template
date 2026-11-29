import React, {useEffect, useState} from 'react';

export default function CodexThreads() {
  const [state, setState] = useState({loading:true, threads:[], error:''});
  async function load() {
    setState(s => ({...s, loading:true, error:''}));
    try {
      const response = await fetch('/api/codex/threads');
      if (!response.ok) throw new Error('Codex 대화를 불러오지 못했습니다. 설치 및 로그인 상태를 확인하세요.');
      const result = await response.json();
      setState({loading:false, threads:result.data || [], error:''});
    } catch (e) { setState({loading:false, threads:[], error:e.message}); }
  }
  useEffect(() => { load(); }, []);
  return <section className="panel codex-panel"><div className="codex-heading"><div><h2>Codex 대화</h2><p className="muted">이 컴퓨터에 저장된 최근 대화 최대 50개를 읽어옵니다. 현재는 목록 조회만 가능합니다.</p></div><button className="secondary" disabled={state.loading} onClick={load}>새로고침</button></div>{state.loading ? <p className="muted">대화를 불러오는 중…</p> : state.error ? <p className="codex-error" role="alert">{state.error}</p> : state.threads.length ? <div className="codex-list">{state.threads.map(t => <div className="codex-item" key={t.id}><strong>{t.name || t.preview || '제목 없는 대화'}</strong><small>{t.cwd || '작업 경로 정보 없음'}</small></div>)}</div> : <p className="muted">조회된 대화가 없습니다.</p>}</section>;
}
