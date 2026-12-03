import React, {useEffect, useRef, useState} from 'react';

function visible(value) { return value.replace(/[\u0000-\u0008\u000b-\u001f\u007f\u200b-\u200f\u202a-\u202e\u2066-\u2069]/g, character => '\\u' + character.charCodeAt(0).toString(16).padStart(4, '0')); }

export default function CodexApproval({taskId, run}) {
  const [request, setRequest] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [pollError, setPollError] = useState('');
  const version = useRef(0);
  const base = '/api/tasks/' + encodeURIComponent(taskId) + '/run/approval';
  useEffect(() => {
    if (!['STARTING','RUNNING'].includes(run.status)) {version.current++; setRequest(null); setError(''); return;}
    let stopped = false, timer;
    async function poll() {
      const started = version.current;
      try {
        const response = await fetch(base); if (!response.ok) throw new Error();
        const next = response.status === 204 ? null : await response.json();
        if (!stopped && started === version.current) {setRequest(next); setPollError('');}
      } catch { if (!stopped && started === version.current) setPollError('승인 요청을 확인하지 못했습니다. 연결을 확인하세요.'); }
      if (!stopped) timer = setTimeout(poll, 1500);
    }
    poll(); return () => {stopped = true; clearTimeout(timer);};
  }, [taskId, run.runId, run.status]);
  async function decide(decision) {
    setBusy(true); setError('');
    try {
      const response = await fetch(base, {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({token:request.token, decision})});
      if (!response.ok) throw new Error(response.status === 409 ? '요청이 종료되었거나 변경됐습니다.' : '결정 전달 여부를 확인하지 못했습니다. 실행 상태를 확인하세요.');
      version.current++; setRequest(null);
    } catch (e) {setError(e.message);} finally {setBusy(false);}
  }
  if (!request) return (error || pollError) && ['STARTING','RUNNING'].includes(run.status) ? <p className="codex-error" role="status">{error || pollError}</p> : null;
  const fileChange = request.type === 'fileChange';
  return <section className="codex-approval" aria-label={fileChange ? '파일 변경 승인 요청' : '명령 승인 요청'}><h4>{fileChange ? '파일 변경 승인 요청' : '명령 실행 승인 요청'}</h4>{fileChange ? <><p>승인하면 아래 파일 변경이 적용됩니다. 경로와 변경 내용을 모두 확인하세요.</p><strong>작업 폴더</strong><pre dir="ltr">{visible(request.cwd)}</pre>{request.changes.map((change, index) => <div key={index}><strong>{({add:'추가',update:'수정',delete:'삭제'})[change.kind.type]}</strong><pre dir="ltr">{visible(change.path)}{change.kind.move_path && '\n이동 대상: ' + visible(change.kind.move_path)}</pre><strong>변경 내용</strong><pre dir="ltr">{visible(change.diff)}</pre></div>)}</> : <><p>승인하면 이 명령이 요청된 권한으로 실행됩니다. 작업 폴더 밖 파일이나 네트워크에 접근할 수 있으므로 내용을 확인하세요.</p><strong>승인 요청의 명령</strong><pre dir="ltr">{visible(request.command)}</pre><strong>승인 요청의 작업 폴더</strong><pre dir="ltr">{visible(request.cwd)}</pre>{request.itemCommand && <><strong>작업 항목에 표시된 명령</strong><pre dir="ltr">{visible(request.itemCommand)}</pre></>}{request.itemCwd && <><strong>작업 항목에 표시된 폴더</strong><pre dir="ltr">{visible(request.itemCwd)}</pre></>}</>}{request.reason && <><strong>요청 이유</strong><p>{visible(request.reason)}</p></>}{pollError && <p className="codex-error" role="alert">{pollError} 연결이 복구되면 요청을 다시 확인합니다.</p>}{error && <p className="codex-error" role="alert">{error}</p>}<div className="task-actions"><button type="button" className="primary" disabled={busy || !!pollError} onClick={() => decide('accept')}>{fileChange ? '이번 변경 승인' : '이번 명령 승인'}</button><button type="button" className="secondary" disabled={busy || !!pollError} onClick={() => decide(request.rejectDecision)}>{request.rejectDecision === 'cancel' ? '거부하고 중단' : '거부'}</button></div></section>;
}
