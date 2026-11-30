import React from 'react';

export default function OutputNotice({record}) {
  if (record.outputTruncated === true) return <p className="output-notice" role="status">응답이 저장 한도(100,000자)를 넘어 일부만 표시됩니다. 전체 내용은 Codex 대화에서 확인하세요.</p>;
  if (record.outputTruncated == null && record.output?.length >= 100000) return <p className="output-notice" role="status">이전 버전에서 저장된 긴 응답은 일부가 누락됐을 수 있습니다. Codex 대화에서 확인하세요.</p>;
  return null;
}
