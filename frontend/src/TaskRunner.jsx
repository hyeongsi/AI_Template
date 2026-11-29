import React, {useEffect, useState} from 'react';
import RunHistory from './RunHistory';

const labels = {NOT_STARTED:'아직 실행하지 않음', STARTING:'대화 준비 중', RUNNING:'실행 중', COMPLETED:'응답 완료', FAILED:'실패 또는 중단', UNKNOWN:'결과 확인 필요'};
export default function TaskRunner({task}) {
  const [cwd, setCwd] = useState('');
  const [run, setRun] = useState({status:'NOT_STARTED'});
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);
  const [acknowledge, setAcknowledge] = useState(false);
  async function refresh() {
    try { const r = await fetch('/api/tasks/' + encodeURIComponent(task.id) + '/run'); if (!r.ok) throw new Error(); setRun(await r.json()); }
    catch { setError('실행 상태를 확인할 수 없습니다.'); }
  }
  useEffect(() => { refresh(); }, [task.id]);
  useEffect(() => {
    if (!['STARTING','RUNNING'].includes(run.status)) return;
    const timer = setInterval(refresh, 1500);
    return () => clearInterval(timer);
  }, [run.status, task.id]);
  async function start(event) {
    event.preventDefault(); setLoading(true); setError('');
    try {
      const r = await fetch('/api/tasks/' + encodeURIComponent(task.id) + '/run', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({cwd, acknowledgeUncertain:acknowledge})});
      if (!r.ok) throw new Error(r.status === 409 ? '이미 실행 중인 작업입니다.' : '실행하지 못했습니다. 작업 폴더의 절대 경로를 확인하세요.');
      setRun(await r.json()); setAcknowledge(false);
    } catch (e) { setError(e.message); } finally { setLoading(false); }
  }
  const running = ['STARTING','RUNNING'].includes(run.status);
  return <section className="runner"><div className="codex-heading"><div><h3>별도 Codex 대화에서 분석 실행</h3><p className="muted">새 대화를 만들고 저장된 요청문을 실행합니다.</p></div><span className="tag">{labels[run.status] || run.status}</span></div><p className="runner-note">읽기 전용 시험 실행입니다. 파일을 수정할 수 없고 승인·추가 입력 요청은 처리하지 않습니다.최대 실행 시간은 5분입니다.</p>{run.status === 'UNKNOWN' && <div className="availability in_use">실행 결과를 확인할 수 없습니다. Codex 대화를 먼저 확인하세요.</div>}<form onSubmit={start}><label>작업 폴더 절대 경로<input required placeholder="예: D:\\workspace\\my-project" value={cwd} disabled={running || loading} onChange={e => setCwd(e.target.value)}/></label>{run.status === 'UNKNOWN' && <label className="run-ack"><input type="checkbox" checked={acknowledge} onChange={e => setAcknowledge(e.target.checked)}/>이전 실행 결과를 확인했으며 재실행하겠습니다.</label>}<button className="primary" disabled={running || loading || (run.status === 'UNKNOWN' && !acknowledge)}>{running ? '실행 중…' : '새 대화에서 분석 실행'}</button></form>{error && <p className="codex-error" role="alert">{error}</p>}{run.error && <p className="codex-error" role="alert">{run.error}</p>}{run.cwd && <p className="muted run-id">실행 폴더: {run.cwd}</p>}{run.threadId && <p className="muted run-id">Codex 대화 ID: {run.threadId}</p>}{run.output && <><h3>Codex 응답</h3><pre className="task-prompt">{run.output}</pre></>}<RunHistory taskId={task.id} status={run.status}/></section>;
}
