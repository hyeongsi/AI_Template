export function deliveryLabel(run) {
  switch (run.deliveryStatus) {
    case 'NOT_SENT': return run.status === 'STARTING' ? '전송 준비 중' : run.status === 'FAILED' ? '전송되지 않음' : '전달 상태 확인 필요';
    case 'UNKNOWN': return run.status === 'STARTING' ? '전달 확인 중' : '전달 여부 확인 필요';
    case 'ACCEPTED': return 'Codex 수신 확인';
    case 'REJECTED': return '전송 거부됨';
    default: return '';
  }
}

export function canRestoreRequest(run) {
  return run.status === 'FAILED' && ['NOT_SENT', 'REJECTED'].includes(run.deliveryStatus) && typeof run.prompt === 'string' && !!run.prompt.trim();
}

export function appendRestoredDraft(draft, text) {
  return draft ? draft + '\n\n' + text : text;
}
