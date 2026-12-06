import React, {useEffect, useRef, useState} from 'react';
import RunHistory from './RunHistory';
import ChatHistory from './ChatHistory';
import ChatTemplatePicker from './ChatTemplatePicker';
import ConversationPicker from './ConversationPicker';
import ProjectSelector from './ProjectSelector';
import CodexInput from './CodexInput';
import CodexApproval from './CodexApproval';
import {appendRestoredDraft} from './deliveryStatus';

const labels = {NOT_STARTED:'아직 실행하지 않음', STARTING:'대화 준비 중', RUNNING:'응답 중', COMPLETED:'응답 완료', INTERRUPTED:'중지됨', FAILED:'실패', UNKNOWN:'결과 확인 필요'};
export default function TaskRunner({task, unsavedDraft = false}) {
  const cwdKey = 'ai-workspace:task-cwd:' + task.id;
  const [cwdState, setCwdState] = useState(() => {
    try { return {value:localStorage.getItem(cwdKey) || '', warning:''}; }
    catch { return {value:'', warning:'저장된 작업 폴더를 불러오지 못했습니다.'}; }
  });
  const cwd = cwdState.value;
  function updateCwd(value) {
    let warning = '';
    try { if (value) localStorage.setItem(cwdKey, value); else localStorage.removeItem(cwdKey); }
    catch { warning = '작업 폴더를 브라우저에 저장하지 못했습니다. 이 화면에서만 유지됩니다.'; }
    setCwdState({value, warning});
  }
  const [run, setRun] = useState({status:'NOT_STARTED'});
  const [error, setError] = useState('');
  const [statusError, setStatusError] = useState('실행 상태를 확인하는 중입니다.');
  const statusVersion = useRef(0);
  const chatInput = useRef(null);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [acknowledge, setAcknowledge] = useState(false);
  const [mode, setMode] = useState('read-only');
  const [plan, setPlan] = useState(false);
  const [commandApprovals, setCommandApprovals] = useState(false);
  const [timeoutMinutes, setTimeoutMinutes] = useState(30);
  const [selectedConversation, setSelectedConversation] = useState(null);
  const [linkedReview, setLinkedReview] = useState(null);
  const [linkedReviewRetry, setLinkedReviewRetry] = useState(0);
  const pendingKey = 'ai-workspace:pending-send:' + task.id;
  const [uncertain, setUncertain] = useState(() => { try { return localStorage.getItem(pendingKey) === '1'; } catch { return false; } });
  const [pendingStorageError, setPendingStorageError] = useState(false);
  function rememberPending(value) {
    setUncertain(value);
    try { if (value) localStorage.setItem(pendingKey, '1'); else localStorage.removeItem(pendingKey); setPendingStorageError(false); }
    catch { setPendingStorageError(true); }
  }
  const storageKey = 'ai-workspace:chat-drafts:' + task.id;
  const [draftState, setDraftState] = useState(() => {
    try { const value = JSON.parse(localStorage.getItem(storageKey) || '{}'); return {values: value && typeof value === 'object' && !Array.isArray(value) ? value : {}, warning:''}; }
    catch { return {values:{}, warning:'브라우저에 초안을 불러오지 못했습니다. 이 화면에서만 임시 보관됩니다.'}; }
  });
  const viewRun = selectedConversation || run;
  const message = viewRun.threadId && typeof draftState.values[viewRun.threadId] === 'string' ? draftState.values[viewRun.threadId] : '';
  function updateDraft(threadId, value) {
    if (!threadId) return;
    const values = {...draftState.values};
    if (value) values[threadId] = value; else delete values[threadId];
    let warning = '';
    try { localStorage.setItem(storageKey, JSON.stringify(values)); }
    catch { warning = '브라우저에 초안을 저장하지 못했습니다. 이 화면에서만 임시 보관됩니다.'; }
    setDraftState({values, warning});
  }
  function insertTemplate(text) {
    const start = Math.min(chatInput.current?.selectionStart ?? message.length, message.length);
    const end = Math.min(chatInput.current?.selectionEnd ?? start, message.length);
    const prefix = start === end && start === message.length && message.trim() ? '\n\n' : '';
    const insertion = prefix + text;
    updateDraft(viewRun.threadId, message.slice(0, start) + insertion + message.slice(end));
    const cursor = start + insertion.length;
    requestAnimationFrame(() => { if (chatInput.current) {chatInput.current.focus(); chatInput.current.setSelectionRange(cursor, cursor);} });
  }
  function restoreRequest(text) {
    updateDraft(viewRun.threadId, appendRestoredDraft(message, text));
    requestAnimationFrame(() => chatInput.current?.focus());
  }
  const [readiness, setReadiness] = useState(null);
  const [readinessLoading, setReadinessLoading] = useState(false);
  async function checkReadiness() {
    setReadinessLoading(true); setReadiness(null);
    try { const r = await fetch('/api/codex/sandbox-readiness'); if (!r.ok) throw new Error(); const data = await r.json(); setReadiness(data.status || 'unknown'); }
    catch { setReadiness('unknown'); } finally { setReadinessLoading(false); }
  }
  async function refresh() {
    const version = ++statusVersion.current;
    try { const r = await fetch('/api/tasks/' + encodeURIComponent(task.id) + '/run'); if (!r.ok) throw new Error(); const data = await r.json(); if (version === statusVersion.current) {setRun(data); setStatusError('');} }
    catch { if (version === statusVersion.current) setStatusError('실행 상태를 확인할 수 없습니다. 다시 확인한 후 전송하세요.'); }
  }
  function applyRun(value) { statusVersion.current++; setRun(value); setStatusError(''); }
  useEffect(() => { refresh(); }, [task.id]);
  useEffect(() => {
    if (!task.threadId) {setLinkedReview(false); return;}
    const controller = new AbortController();
    setLinkedReview(null);
    fetch('/api/tasks/' + encodeURIComponent(task.id) + '/run/history', {signal:controller.signal})
      .then(response => {if (!response.ok) throw new Error(); return response.json();})
      .then(records => {const prior = records.find(record => record.threadId === task.threadId); setLinkedReview(!!prior && (prior.status === 'UNKNOWN' || !!prior.steers?.some(item => item.status === 'UNKNOWN' || item.status === 'PENDING')));})
      .catch(error => {if (error.name !== 'AbortError') setLinkedReview('error');});
    return () => controller.abort();
  }, [task.id, task.threadId, run.runId, run.status, linkedReviewRetry]);
  useEffect(() => { if (mode === 'workspace-write' || viewRun.mode === 'workspace-write') checkReadiness(); }, [mode, viewRun.mode]);
  useEffect(() => {
    if (!['STARTING','RUNNING'].includes(run.status) && !run.finalizing) return;
    let stopped = false, timer;
    async function poll() { await refresh(); if (!stopped) timer = setTimeout(poll, 1500); }
    timer = setTimeout(poll, 1500);
    return () => { stopped = true; clearTimeout(timer); };
  }, [run.status, run.finalizing, task.id]);
  async function start(event) {
    event.preventDefault(); const linked = event.nativeEvent.submitter?.value === 'linked'; if (unsavedDraft || uncertain || loading || statusError || (linked && (!task.threadId || mode !== 'read-only' || commandApprovals || linkedReview === null || linkedReview === 'error' || (linkedReview && !acknowledge)))) return; statusVersion.current++; setLoading(true); setError(''); rememberPending(true);
    try {
      const r = await fetch('/api/tasks/' + encodeURIComponent(task.id) + '/run' + (linked ? '/linked' : ''), {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({cwd, mode, plan, commandApprovals, timeoutMinutes, acknowledgeUncertain:acknowledge})});
      if (!r.ok) { if ([400,404,409,422].includes(r.status)) rememberPending(false); throw new Error(r.status === 409 ? '이미 실행 중이거나 이전 실행을 확인해야 합니다.' : '실행 요청을 처리하지 못했습니다.'); }
      const result = await r.json(); applyRun(result); setSelectedConversation(null); setAcknowledge(false); rememberPending(false);
    } catch (e) { setError(e.message); refresh(); } finally { setLoading(false); }
  }
  async function sendMessage(event) {
    event.preventDefault(); if (!message.trim() || composeDisabled || (canSteer && message.length > 20000)) return;
    const steering = run.status === 'RUNNING' && viewRun.runId === run.runId;
    statusVersion.current++;
    setLoading(true); setError(''); rememberPending(true);
    try {
      const r = await fetch('/api/tasks/' + encodeURIComponent(task.id) + '/run/' + (steering ? 'steer' : 'followup'), {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(steering ? {runId:run.runId, message} : {prompt:message, threadId:viewRun.threadId, plan, commandApprovals, timeoutMinutes, acknowledgeUncertain:acknowledge})});
      if (!r.ok) { if ([400,404,409,422].includes(r.status)) rememberPending(false); throw new Error(r.status === 409 ? (steering ? '실행이 종료되었거나 추가 지시를 받을 수 없습니다. 초안을 확인하세요.' : '대화가 사용 중이거나 이전 실행이 정리 중입니다. 잠시 후 다시 시도하세요.') : r.status === 503 && !steering ? 'Windows 샌드박스 준비 상태를 확인하세요.' : '메시지 요청을 처리하지 못했습니다.'); }
      const result = await r.json(); updateDraft(viewRun.threadId, ''); if (steering) await refresh(); else applyRun(result); setSelectedConversation(null); setAcknowledge(false); rememberPending(false);
    } catch (e) { setError(e.message); refresh(); } finally { setLoading(false); }
  }
  async function interrupt() {
    setError('');
    try {
      const response = await fetch('/api/tasks/' + encodeURIComponent(task.id) + '/run/interrupt', {method:'POST'});
      if (!response.ok) throw new Error('중지 요청을 보내지 못했습니다. 현재 실행 상태를 확인하세요.');
      applyRun(await response.json());
    } catch (e) {setError(e.message);}
  }
  async function retrySave() {
    setSaving(true); setError('');
    try {
      const response = await fetch('/api/tasks/' + encodeURIComponent(task.id) + '/run/retry-save', {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({runId:run.runId})});
      if (!response.ok) throw new Error();
      applyRun(await response.json());
    } catch { setError('저장에 실패했거나 실행 상태가 변경됐습니다. 응답을 복사해 두고 저장 공간과 권한을 확인하세요.'); }
    finally { setSaving(false); }
  }
  const running = ['STARTING','RUNNING'].includes(run.status) || run.finalizing || saving;
  const sandboxReady = readiness === 'ready' || readiness === 'notRequired';
  const uncertainSteer = [run, viewRun].some(value => value.steers?.some(item => item.status === 'UNKNOWN'));
  const pendingSteer = run.steers?.some(item => item.status === 'PENDING');
  const steerRemaining = Math.max(0, 30 - (run.steers?.length || 0));
  const needsReview = run.status === 'UNKNOWN' || viewRun.status === 'UNKNOWN' || uncertainSteer;
  const canSteer = run.status === 'RUNNING' && viewRun.runId === run.runId && !run.interruptRequested && !pendingSteer && !uncertainSteer && steerRemaining > 0;
  const canFollowup = !running && (['COMPLETED','FAILED','INTERRUPTED'].includes(viewRun.status) || (viewRun.status === 'UNKNOWN' && acknowledge)) && (viewRun.mode !== 'workspace-write' || sandboxReady);
  const composeDisabled = loading || uncertain || !!statusError || (needsReview && !acknowledge) || !(canSteer || canFollowup);
  return <section className="runner">
    <div className="codex-heading"><div><h3>Codex와 대화</h3><p className="muted">이 작업에서 Codex 대화를 관리합니다.</p></div><div className="run-controls"><span className="tag">{labels[viewRun.status] || viewRun.status}</span>{run.status === 'RUNNING' && <button type="button" className="secondary" disabled={run.interruptRequested} onClick={interrupt}>{run.interruptRequested ? '중지 요청 중…' : '응답 중지'}</button>}</div></div>
    <p className="runner-note">{viewRun.threadId ? (viewRun.mode === 'workspace-write' ? '이 대화는 실험적인 작업 폴더 수정 모드입니다. 도구 환경에 따라 파일 변경이 실패할 수 있습니다.' : (viewRun.commandApprovals ? '이 대화는 읽기 전용 모드이며, 승인 시 제한이 달라질 수 있습니다.' : '이 대화는 읽기 전용 모드입니다.')) : '새 대화의 실행 권한을 선택하세요.'} 명령·파일 변경 승인 요청은 선택적으로 받을 수 있으며, 추가 경로·네트워크 등 다른 승인 요청은 거부됩니다.{running && run.timeoutMinutes && ` 현재 실행 제한: ${run.timeoutMinutes}분.`}</p>
    <label htmlFor="run-timeout" className="run-timeout">다음 요청의 최대 실행 시간<select id="run-timeout" value={timeoutMinutes} disabled={running || loading} onChange={e => setTimeoutMinutes(Number(e.target.value))}>{[5, 15, 30, 60].map(minutes => <option key={minutes} value={minutes}>{minutes}분</option>)}</select></label>
    <p className="runner-note">질문과 승인에 답하는 시간도 실행 시간에 포함됩니다.</p>
    <label className="run-plan"><input type="checkbox" checked={plan} disabled={running || loading} onChange={e => setPlan(e.target.checked)}/>다음 요청을 계획 모드로 진행 <span className="muted">계획과 질문 중심</span></label>
    <label className="run-plan"><input type="checkbox" checked={commandApprovals} disabled={running || loading} onChange={e => setCommandApprovals(e.target.checked)}/>다음 요청에서 Codex의 명령·파일 변경 승인 요청 받기</label>
    {commandApprovals && <p className="runner-note">Codex가 승인을 요청한 명령과 변경만 확인합니다. 샌드박스에서 허용된 명령은 승인 없이 실행될 수 있습니다.</p>}
    {running && run.mode === 'workspace-write' && <p className="runner-note">응답을 중지해도 이미 수행된 파일 변경은 되돌려지지 않습니다.</p>}
    {(mode === 'workspace-write' || viewRun.mode === 'workspace-write') && <div className={'availability ' + (sandboxReady ? 'available_at_check' : 'in_use')} role="status">{readinessLoading ? 'Windows 샌드박스 준비 상태 확인 중…' : sandboxReady ? '샌드박스 준비 상태가 확인됐습니다. 실제 도구 실행 결과도 확인하세요.' : readiness === 'updateRequired' ? 'Windows 샌드박스 설정 또는 업데이트가 필요합니다. 준비가 완료될 때까지 폴더 수정 실행을 막습니다.' : '샌드박스 준비 상태를 확인하지 못했습니다. 폴더 수정 실행을 막습니다.'} <button type="button" className="text" disabled={readinessLoading} onClick={checkReadiness}>다시 확인</button></div>}
    <ConversationPicker taskId={task.id} run={run} selected={selectedConversation} onSelect={value => {setSelectedConversation(value); setAcknowledge(false);}} disabled={running || loading || run.status === 'UNKNOWN'}/>
    {statusError && <div className="availability in_use" role="status">{statusError} <button type="button" className="text" onClick={refresh}>상태 다시 확인</button></div>}
    {uncertain && !loading && <div className="availability in_use" role="alert">전송 결과를 확인하지 못했습니다. 요청이 이미 실행됐을 수 있으니 대화와 실행 이력을 확인한 후 전송 잠금을 해제하세요. 초안은 유지됩니다. <button type="button" className="text" onClick={refresh}>실행 상태 새로고침</button> <button type="button" className="text" disabled={running} onClick={() => {rememberPending(false); setError('');}}>확인 후 잠금 해제</button></div>}
    {pendingStorageError && <p className="codex-error" role="alert">브라우저에 전송 상태를 저장하지 못했습니다. 새로고침하기 전에 실행 이력을 확인하세요.</p>}
    {run.saveWarning && <div className="availability in_use" role="alert">실행 결과를 디스크에 저장하지 못했습니다. 화면의 응답을 복사해 두고 저장 공간과 권한을 확인하세요.{(['STARTING','RUNNING'].includes(run.status) || run.finalizing) ? ' 실행 중에는 저장을 다시 시도합니다.' : <> <button type="button" className="text" disabled={saving} onClick={retrySave}>{saving ? '저장 중…' : '저장 다시 시도'}</button></>}</div>}
    <CodexInput taskId={task.id} run={run}/>
    <CodexApproval taskId={task.id} run={run}/>
    {needsReview && <div className="availability in_use">실행 또는 추가 지시의 결과를 확인할 수 없습니다. Codex 대화와 실제 작업 결과를 먼저 확인하세요. <label className="run-ack"><input type="checkbox" checked={acknowledge} disabled={running} onChange={e => setAcknowledge(e.target.checked)}/>이전 실행과 추가 지시 결과를 확인했습니다.</label></div>}
    {viewRun.threadId && <><p className="muted run-id">Codex 대화 ID: {viewRun.threadId}</p><ChatHistory taskId={task.id} run={viewRun} isLatest={viewRun.runId === run.runId} onRestore={restoreRequest} restoreDisabled={composeDisabled}/><ChatTemplatePicker disabled={composeDisabled} onInsert={insertTemplate}/><form className="chat-compose" onSubmit={sendMessage}><label htmlFor="chat-message">{canSteer ? '진행 중인 작업에 추가 지시' : '이 대화에 이어서 메시지 보내기'}</label><textarea id="chat-message" ref={chatInput} rows="3" placeholder={canSteer ? '진행 중인 작업에 덧붙일 내용을 입력하세요' : '이전 대화에 이어서 요청을 입력하세요'} value={message} disabled={composeDisabled} onChange={e => updateDraft(viewRun.threadId, e.target.value)} onKeyDown={e => {if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {e.preventDefault(); if (message.trim()) e.currentTarget.form.requestSubmit();}}}/>{run.status === 'RUNNING' && viewRun.runId === run.runId && <small className={message.length > 20000 ? 'codex-error' : 'muted'} role="status">추가 지시 {steerRemaining}건 남음 · {message.length.toLocaleString('ko-KR')} / 20,000자{steerRemaining === 0 ? ' · 응답이 끝나면 대화를 이어갈 수 있습니다.' : message.length > 20000 ? ' · 20,000자 이하로 줄여 주세요.' : ''}</small>}<small className="muted">Enter로 보내기 · Shift+Enter로 줄 바꿈 · 초안은 이 브라우저에 저장됩니다</small>{draftState.warning && <small className="codex-error" role="alert">{draftState.warning}</small>}<button className="primary" disabled={composeDisabled || !message.trim() || (canSteer && message.length > 20000)}>{loading ? '전송 중…' : canSteer ? '진행 중 추가 지시' : '보내기'}</button></form></>}
    <details className="new-chat" open={!run.threadId}><summary>{task.threadId ? '대화 시작 또는 연결 대화 실행' : '새 대화 시작'}</summary><form onSubmit={start}><ProjectSelector value={cwd} onSelect={updateCwd} disabled={running || loading}/><label>작업 폴더 절대 경로<input required placeholder="예: D:\\workspace\\my-project" value={cwd} disabled={running || loading} onChange={e => updateCwd(e.target.value)}/></label><p className="muted">작업 폴더는 이 브라우저에 저장됩니다. 실행 전에 경로를 확인하세요.</p>{cwdState.warning && <p className="codex-error" role="alert">{cwdState.warning}</p>}<fieldset className="run-modes" disabled={running || loading}><legend>실행 권한</legend><label><input type="radio" name="run-mode" checked={mode === 'read-only'} onChange={() => setMode('read-only')}/>읽기 전용 — 파일을 변경하지 않는 분석</label><label><input type="radio" name="run-mode" checked={mode === 'workspace-write'} onChange={() => setMode('workspace-write')}/>작업 폴더 수정 (실험 중) — 선택한 폴더의 파일 변경 허용</label></fieldset><p className="muted">작업 폴더 수정 모드는 현재 환경에서 도구 실행에 실패할 수 있으며, 임시 파일 쓰기도 허용할 수 있습니다. 추가 경로·네트워크 등 지원하지 않는 승인 요청은 거부됩니다. 이 대화의 후속 메시지에도 같은 권한이 적용됩니다.</p>{needsReview && <label className="run-ack"><input type="checkbox" checked={acknowledge} onChange={e => setAcknowledge(e.target.checked)}/>이전 실행 결과를 확인했으며 새 대화를 시작하겠습니다.</label>}{unsavedDraft && <p className="codex-error" role="status">편집 중인 작업 초안을 저장하거나 취소한 후 새 대화를 시작하세요.</p>}<button className="secondary" disabled={unsavedDraft || running || loading || uncertain || !!statusError || (mode === 'workspace-write' && !sandboxReady) || (needsReview && !acknowledge)}>{running ? '실행 중…' : '저장된 요청문으로 새 대화 시작'}</button>{task.threadId && <><p className="runner-note">연결된 기존 대화에 저장된 요청문을 보낼 수 있습니다. 읽기 전용과 승인 요청 끄기를 선택하세요. 다른 Codex가 대화를 사용 중이면 전송 전에 실패합니다.</p>{linkedReview === null && <p className="muted" role="status">연결 대화의 이전 실행을 확인하는 중…</p>}{linkedReview === 'error' && <p className="codex-error" role="alert">연결 대화의 이전 실행을 확인하지 못했습니다. <button type="button" className="text" onClick={() => setLinkedReviewRetry(value => value + 1)}>다시 확인</button></p>}{linkedReview === true && !needsReview && <label className="run-ack"><input type="checkbox" checked={acknowledge} disabled={running} onChange={e => setAcknowledge(e.target.checked)}/>연결 대화의 이전 실행과 추가 지시 결과를 확인했습니다.</label>}<button type="submit" value="linked" className="secondary" disabled={unsavedDraft || running || loading || uncertain || !!statusError || mode !== 'read-only' || commandApprovals || linkedReview === null || linkedReview === 'error' || ((needsReview || linkedReview) && !acknowledge)}>연결된 대화에 요청 보내기</button></>}</form></details>
    {error && <p className="codex-error" role="alert">{error}</p>}{run.interruptError && <p className="codex-error" role="alert">{run.interruptError}</p>}{viewRun.error && <p className="codex-error" role="alert">{viewRun.error}</p>}{viewRun.failedTools > 0 && <div className="availability in_use" role="status">도구 실행 {viewRun.failedTools}건이 실패했습니다. 응답 완료는 작업 성공을 의미하지 않습니다. Codex 응답과 실제 결과를 확인하세요.</div>}{viewRun.cwd && <p className="muted run-id">실행 폴더: {viewRun.cwd}</p>}
    <RunHistory taskId={task.id} status={run.status}/>
  </section>;
}
