import React, {useEffect, useState} from 'react';
import OutputNotice from './OutputNotice';
import {deliveryLabel} from './deliveryStatus';

const labels = {STARTING:'대화 준비 중', RUNNING:'실행 중', COMPLETED:'응답 완료', INTERRUPTED:'중지됨', FAILED:'실패', UNKNOWN:'결과 확인 필요'};
export default function RunHistory({taskId, status}) {
  const [records, setRecords] = useState([]);
  const [error, setError] = useState('');
  async function load() {
    try { const response = await fetch('/api/tasks/' + encodeURIComponent(taskId) + '/run/history'); if (!response.ok) throw new Error(); setRecords(await response.json()); setError(''); }
    catch { setError('실행 이력을 불러오지 못했습니다.'); }
  }
  useEffect(() => { load(); }, [taskId, status]);
  return <div className="run-history"><div className="codex-heading"><h3>실행 이력</h3><button type="button" className="secondary" onClick={load}>새로고침</button></div>{error && <p className="codex-error" role="alert">{error}</p>}{!records.length && !error && <p className="muted">아직 실행 이력이 없습니다.</p>}{records.map(record => <details className="history-entry" key={record.runId}><summary><span>{record.startedAt ? new Date(record.startedAt).toLocaleString('ko-KR') : '이전 버전의 실행'}</span><span className="tag">{labels[record.status] || record.status}</span></summary><p className="muted">폴더: {record.cwd || '정보 없음'}</p><p className="muted">대화 모드: {record.plan ? '계획' : '기본'}</p><p className="muted">명령·파일 승인 요청: {record.commandApprovals ? '사용' : '사용 안 함'}</p><p className="muted">권한: {record.mode === 'workspace-write' ? '작업 폴더 수정 (실험 중)' : '읽기 전용'}</p><p className="muted">Codex 대화 ID: {record.threadId || '없음'}</p><p className="muted">최대 실행 시간: {record.timeoutMinutes ?? 5}분</p>{record.failedTools > 0 && <p className="codex-error">도구 {record.failedTools}건 실패 — 실제 결과 확인 필요</p>}{record.rejectedRequests > 0 && <p className="codex-error">지원하지 않는 서버 요청(승인 등) {record.rejectedRequests}건 거부</p>}{record.error && <p className="codex-error">{record.error}</p>}{deliveryLabel(record) && <p className="muted">요청 전달: {deliveryLabel(record)}</p>}<h4>실행 당시 요청문</h4><pre className="task-prompt">{record.prompt || '이전 버전에서 저장된 요청문 정보가 없습니다.'}</pre><h4>응답</h4><OutputNotice record={record}/><pre className="task-prompt">{record.output || '저장된 응답이 없습니다.'}</pre></details>)}</div>;
}
