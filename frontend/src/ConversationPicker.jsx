import React, {useEffect, useState} from 'react';

export default function ConversationPicker({taskId, run, selected, onSelect, disabled}) {
  const [conversations, setConversations] = useState([]);
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    fetch('/api/tasks/' + encodeURIComponent(taskId) + '/run/history', {signal:controller.signal})
      .then(r => {if (!r.ok) throw new Error(); return r.json();})
      .then(records => {const seen = new Set(); setConversations(records.filter(record => record.threadId && !seen.has(record.threadId) && seen.add(record.threadId))); setError('');})
      .catch(e => {if (e.name !== 'AbortError') setError('대화 목록을 불러오지 못했습니다.');});
    return () => controller.abort();
  }, [taskId, run.runId, run.status, retry]);
  if (!conversations.length && !error) return null;
  return <div className="conversation-picker"><label htmlFor="conversation-select">이 작업의 대화</label><select id="conversation-select" disabled={disabled} value={selected?.threadId || run.threadId || ''} onChange={e => {const chosen = conversations.find(c => c.threadId === e.target.value); if (chosen) onSelect(chosen.threadId === run.threadId ? null : chosen);}}><option value="" disabled>대화를 선택하세요</option>{conversations.map(c => <option key={c.threadId} value={c.threadId}>{c.startedAt ? new Date(c.startedAt).toLocaleString('ko-KR') : '이전 대화'} · {(c.prompt || '저장된 요청 없음').replace(/\s+/g, ' ').slice(0, 50)}</option>)}</select>{error && <p className="codex-error" role="alert">{error} <button type="button" className="text" onClick={() => setRetry(value => value + 1)}>다시 불러오기</button></p>}</div>;
}
