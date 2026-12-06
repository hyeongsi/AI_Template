import React, {useEffect, useLayoutEffect, useRef, useState} from 'react';
import AssistantMessage from './AssistantMessage';
import SaveTemplateDialog from './SaveTemplateDialog';
import OutputNotice from './OutputNotice';
import ToolActivity from './ToolActivity';
import {templateSource} from './templateSource';
import {canRestoreRequest, deliveryLabel} from './deliveryStatus';

export default function ChatHistory({taskId, run, isLatest, onRestore, restoreDisabled}) {
  const [records, setRecords] = useState([]);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const [templateContent, setTemplateContent] = useState(null);
  const container = useRef(null);
  const followBottom = useRef(true);
  const [showLatest, setShowLatest] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    fetch('/api/tasks/' + encodeURIComponent(taskId) + '/run/history', {signal:controller.signal})
      .then(r => { if (!r.ok) throw new Error(); return r.json(); })
      .then(data => {setRecords(data.reverse());setError('');})
      .catch(e => {if (e.name !== 'AbortError') setError('대화 이력을 불러오지 못했습니다.');});
    return () => controller.abort();
  }, [taskId, run.runId, run.status, reload]);
  function scrollToLatest() {
    followBottom.current = true; setShowLatest(false);
    if (container.current) container.current.scrollTop = container.current.scrollHeight;
  }
  useLayoutEffect(() => { scrollToLatest(); }, [taskId, run.threadId, run.runId]);
  useLayoutEffect(() => { if (followBottom.current && container.current) container.current.scrollTop = container.current.scrollHeight; }, [records, run.output, run.activities, run.steers]);
  function onScroll() {
    const element = container.current;
    if (!element) return;
    followBottom.current = element.scrollHeight - element.scrollTop - element.clientHeight < 40;
    setShowLatest(!followBottom.current);
  }
  const conversation = records.filter(item => item.threadId && item.threadId === run.threadId);
  if (run.runId && run.threadId && !conversation.some(item => item.runId === run.runId)) conversation.push(run);
  return <><div ref={container} onScroll={onScroll} className="chat-history" aria-label="Codex 대화 이력">{error && <p className="codex-error" role="alert">{error} <button type="button" className="text" onClick={() => setReload(value => value + 1)}>다시 불러오기</button></p>}{conversation.map(record => {
    const current = record.runId === run.runId ? run : record;
    return <React.Fragment key={record.runId}><article className="chat-bubble user"><strong>나</strong>{record.plan && <span className="tag">계획 모드</span>}<p>{record.prompt || '이전 실행의 요청문은 저장되지 않았습니다.'}</p>{deliveryLabel(current) && <small role="status">{deliveryLabel(current)}</small>}{canRestoreRequest(current) && <button type="button" className="save-response" disabled={restoreDisabled} onClick={() => onRestore(current.prompt)}>입력란에 다시 넣기</button>}</article>{current.steers?.map(item => <article className="chat-bubble user steer-message" key={item.id}><strong>나 · 진행 중 추가 지시</strong><p>{item.text}</p><small>{({PENDING:'전달 확인 중', ACCEPTED:'Codex 수신 확인', REJECTED:'전달 거부됨', UNKNOWN:'전달 여부 확인 필요'})[item.status] || '상태 확인 필요'}</small></article>)}<article className="chat-bubble assistant"><strong>Codex</strong>{current.steers?.length > 0 && <p className="output-notice">Codex 응답은 이 실행에서 발생한 내용을 모아 표시합니다.</p>}{['UNKNOWN','FAILED','INTERRUPTED'].includes(current.status) && <p className="output-notice" role="status">{({UNKNOWN:'결과 확인 필요 — 응답이나 작업 결과가 불완전할 수 있습니다.',FAILED:'실행 실패',INTERRUPTED:'응답 중지됨'})[current.status]}{current.error && <> · {current.error}</>}</p>}{current.failedTools > 0 && <p className="output-notice" role="status">도구 실행 {current.failedTools}건 실패 — 실제 결과를 확인하세요.</p>}{current.rejectedRequests > 0 && <p className="output-notice" role="status">지원하지 않는 서버 요청(승인 등) {current.rejectedRequests}건을 거부했습니다. 작업이 불완전할 수 있습니다.</p>}<ToolActivity taskId={taskId} run={current} isLatest={isLatest && current.runId === run.runId}/><OutputNotice record={current}/><AssistantMessage text={current.output || current.finalAnswer || (['STARTING','RUNNING'].includes(current.status) ? '응답을 기다리는 중…' : current.error || '저장된 응답이 없습니다.')}/>{current.status === 'COMPLETED' && (current.output || current.finalAnswer) && <button type="button" className="save-response" onClick={() => setTemplateContent(templateSource(current))}>템플릿으로 저장</button>}</article></React.Fragment>;
  })}</div>{showLatest && <button type="button" className="latest-message" onClick={scrollToLatest}>최신 메시지로 이동 ↓</button>}{templateContent !== null && <SaveTemplateDialog content={templateContent.text} warning={templateContent.warning} onClose={() => setTemplateContent(null)}/>}</>;
}
