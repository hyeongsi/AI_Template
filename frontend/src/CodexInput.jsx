import React, {useEffect, useRef, useState} from 'react';

export default function CodexInput({taskId, run}) {
  const [request, setRequest] = useState(null);
  const [answers, setAnswers] = useState(new Map());
  const [other, setOther] = useState(new Set());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [pollError, setPollError] = useState('');
  const currentToken = useRef(null);
  const version = useRef(0);
  const base = '/api/tasks/' + encodeURIComponent(taskId) + '/run/input';
  useEffect(() => {
    if (!['STARTING','RUNNING'].includes(run.status)) { version.current++; currentToken.current = null; setRequest(null); setAnswers(new Map()); setOther(new Set()); return; }
    let stopped = false, timer;
    async function poll() {
      const started = version.current;
      try {
        const response = await fetch(base);
        if (!response.ok) throw new Error();
        const next = response.status === 204 ? null : await response.json();
        if (!stopped && started === version.current) {
          if (currentToken.current !== (next?.token || null)) {currentToken.current = next?.token || null; setAnswers(new Map()); setOther(new Set()); if (next) setError('');}
          setRequest(next); setPollError('');
        }
      } catch { if (!stopped && started === version.current) setPollError('질문을 확인하지 못했습니다. 연결을 확인하세요.'); }
      if (!stopped) timer = setTimeout(poll, 1500);
    }
    poll(); return () => {stopped = true; clearTimeout(timer);};
  }, [taskId, run.runId, run.status]);
  if (!request) return (error || pollError) && ['STARTING','RUNNING'].includes(run.status) ? <p className="codex-error" role="status">{error || pollError}</p> : null;
  function update(id, value) { setAnswers(previous => new Map(previous).set(id, value)); }
  async function submit(event) {
    event.preventDefault(); setBusy(true); setError('');
    try {
      const response = await fetch(base, {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({token:request.token, answers:Object.fromEntries(answers)})});
      if (!response.ok) throw new Error(response.status === 409 ? '요청이 종료되었거나 변경됐습니다.' : '답변 전달 여부를 확인하지 못했습니다. 실행 상태를 확인하세요.');
      version.current++; currentToken.current = null; setRequest(null); setAnswers(new Map()); setOther(new Set());
    } catch (e) {setError(e.message);} finally {setBusy(false);}
  }
  return <form className="codex-input-request" onSubmit={submit}><h4>Codex가 답변을 기다립니다</h4><p className="muted">입력값은 이 화면에 임시 보관하며 Codex로 전달되면 Codex 대화에 남을 수 있습니다. 실행이 중지되거나 시간이 초과되면 요청이 종료됩니다.</p>{request.questions.map(question => {
    const options = Array.isArray(question.options) ? question.options : [];
    const isOther = other.has(question.id);
    return <fieldset key={question.id} disabled={busy}><legend>{question.header && <strong>{question.header}: </strong>}{question.question}</legend>{options.length > 0 && <div className="input-options">{options.map(option => <label key={option.label}><input type="radio" name={'question-' + question.id} checked={!isOther && answers.get(question.id) === option.label} onChange={() => {setOther(previous => {const next = new Set(previous); next.delete(question.id); return next;}); update(question.id, option.label);}}/>{option.label}{option.description && <small>{option.description}</small>}</label>)}{question.isOther && <label><input type="radio" name={'question-' + question.id} checked={isOther} onChange={() => {setOther(previous => new Set(previous).add(question.id)); update(question.id, '');}}/>직접 입력</label>}</div>}{(!options.length || isOther) && <input type={question.isSecret ? 'password' : 'text'} autoComplete="off" aria-label={question.question} value={answers.get(question.id) || ''} onChange={e => update(question.id, e.target.value)}/>}</fieldset>;
  })}{pollError && <p className="codex-error" role="alert">{pollError} 연결이 복구되면 요청을 다시 확인합니다.</p>}{error && <p className="codex-error" role="alert">{error}</p>}<button className="primary" disabled={busy || !!pollError || request.questions.some(question => !answers.get(question.id)?.trim())}>{busy ? '전달 중…' : '답변 보내기'}</button></form>;
}
