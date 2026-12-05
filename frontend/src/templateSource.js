export function templateSource(record) {
  const hasFinal = typeof record.finalAnswer === 'string' && record.finalAnswer.trim() !== '';
  const truncated = hasFinal ? record.finalAnswerTruncated : record.outputTruncated;
  const warnings = [];
  if (!hasFinal) warnings.push('최종 답변 구분 정보가 없어 전체 응답을 불러왔습니다. 진행 설명이 포함됐는지 확인하세요.');
  if (truncated) warnings.push('응답이 길어 일부만 불러왔습니다. Codex 대화에서 전체 내용을 확인하세요.');
  return {text:hasFinal ? record.finalAnswer : record.output || '', warning:warnings.join(' ')};
}
