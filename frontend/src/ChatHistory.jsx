import React, {useEffect, useRef, useState} from 'react';
import AssistantMessage from './AssistantMessage';
import SaveTemplateDialog from './SaveTemplateDialog';
import OutputNotice from './OutputNotice';

export default function ChatHistory({taskId, run}) {
  const [records, setRecords] = useState([]);
  const [error, setError] = useState('');
  const [templateContent, setTemplateContent] = useState(null);
  const container = useRef(null);
  useEffect(() => {
    const controller = new AbortController();
    fetch('/api/tasks/' + encodeURIComponent(taskId) + '/run/history', {signal:controller.signal})
      .then(r => { if (!r.ok) throw new Error(); return r.json(); })
      .then(data => {setRecords(data.reverse());setError('');})
      .catch(e => {if (e.name !== 'AbortError') setError('대화 이력을 불러오지 못했습니다.');});
    return () => controller.abort();
  }, [taskId, run.runId, run.status]);
  useEffect(() => { if (container.current) container.current.scrollTop = container.current.scrollHeight; }, [records, run.output]);
  const conversation = records.filter(item => item.threadId && item.threadId === run.threadId);
  return <><div ref={container} className="chat-history" aria-label="Codex 대화 이력">{error && <p className="codex-error" role="alert">{error}</p>}{conversation.map(record => {
    const current = record.runId === run.runId ? run : record;
    return <React.Fragment key={record.runId}><article className="chat-bubble user"><strong>나</strong><p>{record.prompt || '이전 실행의 요청문은 저장되지 않았습니다.'}</p></article><article className="chat-bubble assistant"><strong>Codex</strong>{current.activities?.length > 0 && <details className="chat-activity" open={['STARTING','RUNNING'].includes(current.status) || undefined}><summary>도구 작업 {current.activities.length}건</summary><ul>{current.activities.map(activity => <li key={activity.id}>{({commandExecution:'명령 실행', fileChange:'파일 변경', mcpToolCall:'연결된 도구', webSearch:'웹 검색'})[activity.type] || '도구 작업'} · {({running:'진행 중', inProgress:'진행 중', completed:'완료', failed:'실패', declined:'거부됨'})[activity.status] || activity.status}</li>)}</ul></details>}<OutputNotice record={current}/><AssistantMessage text={current.output || (['STARTING','RUNNING'].includes(current.status) ? '응답을 기다리는 중…' : current.error || '저장된 응답이 없습니다.')}/>{current.status === 'COMPLETED' && current.output && <button type="button" className="save-response" onClick={() => setTemplateContent(current.output)}>템플릿으로 저장</button>}</article></React.Fragment>;
  })}</div>{templateContent !== null && <SaveTemplateDialog content={templateContent} onClose={() => setTemplateContent(null)}/>}</>;
}
