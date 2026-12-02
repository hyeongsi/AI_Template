import React, {useEffect, useLayoutEffect, useRef, useState} from 'react';
import AssistantMessage from './AssistantMessage';
import SaveTemplateDialog from './SaveTemplateDialog';
import OutputNotice from './OutputNotice';

export default function ChatHistory({taskId, run}) {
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
  useLayoutEffect(() => { if (followBottom.current && container.current) container.current.scrollTop = container.current.scrollHeight; }, [records, run.output, run.activities]);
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
    return <React.Fragment key={record.runId}><article className="chat-bubble user"><strong>나</strong>{record.plan && <span className="tag">계획 모드</span>}<p>{record.prompt || '이전 실행의 요청문은 저장되지 않았습니다.'}</p></article><article className="chat-bubble assistant"><strong>Codex</strong>{['UNKNOWN','FAILED','INTERRUPTED'].includes(current.status) && <p className="output-notice" role="status">{({UNKNOWN:'결과 확인 필요 — 응답이나 작업 결과가 불완전할 수 있습니다.',FAILED:'실행 실패',INTERRUPTED:'응답 중지됨'})[current.status]}{current.error && <> · {current.error}</>}</p>}{current.failedTools > 0 && <p className="output-notice" role="status">도구 실행 {current.failedTools}건 실패 — 실제 결과를 확인하세요.</p>}{current.rejectedRequests > 0 && <p className="output-notice" role="status">지원하지 않는 서버 요청(승인 등) {current.rejectedRequests}건을 거부했습니다. 작업이 불완전할 수 있습니다.</p>}{current.activities?.length > 0 && <details className="chat-activity" open={['STARTING','RUNNING'].includes(current.status) || undefined}><summary>도구 작업 {current.activities.length}건</summary><ul>{current.activities.map(activity => <li key={activity.id}>{({commandExecution:'명령 실행', fileChange:'파일 변경', mcpToolCall:'연결된 도구', webSearch:'웹 검색'})[activity.type] || '도구 작업'} · {({running:'진행 중', inProgress:'진행 중', completed:'완료', failed:'실패', declined:'거부됨'})[activity.status] || activity.status}</li>)}</ul></details>}<OutputNotice record={current}/><AssistantMessage text={current.output || (['STARTING','RUNNING'].includes(current.status) ? '응답을 기다리는 중…' : current.error || '저장된 응답이 없습니다.')}/>{current.status === 'COMPLETED' && current.output && <button type="button" className="save-response" onClick={() => setTemplateContent(current.output)}>템플릿으로 저장</button>}</article></React.Fragment>;
  })}</div>{showLatest && <button type="button" className="latest-message" onClick={scrollToLatest}>최신 메시지로 이동 ↓</button>}{templateContent !== null && <SaveTemplateDialog content={templateContent} onClose={() => setTemplateContent(null)}/>}</>;
}
