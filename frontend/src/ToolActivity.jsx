import React, {useEffect, useState} from 'react';
import {visibleText} from './visibleText';

export default function ToolActivity({taskId, run, isLatest}) {
  const [details, setDetails] = useState([]);
  const [error, setError] = useState(false);
  const active = ['STARTING', 'RUNNING'].includes(run.status);
  const hasCommand = run.activities?.some(activity => activity.type === 'commandExecution');
  useEffect(() => {
    setDetails([]); setError(false);
    if (!isLatest || !run.runId || !hasCommand) return;
    let stopped = false, timer;
    const controller = new AbortController();
    async function poll() {
      try {
        const response = await fetch('/api/tasks/' + encodeURIComponent(taskId) + '/run/command-details?runId=' + encodeURIComponent(run.runId), {signal:controller.signal});
        if (!response.ok) throw new Error();
        const data = await response.json();
        if (!stopped) {setDetails(data); setError(false);}
      } catch (e) { if (!stopped && e.name !== 'AbortError') setError(true); }
      if (!stopped && active) timer = setTimeout(poll, 1500);
    }
    poll(); return () => {stopped = true; clearTimeout(timer); controller.abort();};
  }, [taskId, run.runId, run.status, isLatest, hasCommand]);
  if (!run.activities?.length) return null;
  return <details className="chat-activity" open={active || undefined}><summary>도구 작업 {run.activities.length}건</summary><ul>{run.activities.map(activity => {
    const detail = details.find(item => item.id === activity.id);
    return <li key={activity.id}>{({commandExecution:'명령 실행', fileChange:'파일 변경', mcpToolCall:'연결된 도구', webSearch:'웹 검색'})[activity.type] || '도구 작업'} · {({running:'진행 중', inProgress:'진행 중', completed:'완료', failed:'실패', declined:'거부됨'})[activity.status] || activity.status}{detail && <details><summary>명령 세부 정보</summary>{detail.command && <><strong>명령</strong><pre dir="ltr">{visibleText(detail.command)}</pre></>}{detail.cwd && <><strong>작업 폴더</strong><pre dir="ltr">{visibleText(detail.cwd)}</pre></>}{detail.output && <><strong>명령 출력</strong><pre dir="ltr" aria-label="명령 출력">{visibleText(detail.output.replace(/\r\n/g, '\n'))}</pre></>}{detail.outputTruncated && <p>출력이 길어 마지막 20,000자만 표시됩니다.</p>}{detail.exitCode !== null && <p>종료 코드: {detail.exitCode}</p>}{detail.truncated && <p>명령 또는 경로가 길어 일부만 표시됩니다.</p>}</details>}</li>;
  })}</ul>{error && <p className="codex-error" role="status">명령 세부 정보는 표시할 수 없습니다.</p>}{isLatest && details.length > 0 && <p className="muted">명령과 출력은 다음 요청 또는 서버 종료 전까지 메모리에 보관됩니다.</p>}</details>;
}
