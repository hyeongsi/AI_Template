export const isActiveRun = run => !!run && ['STARTING','RUNNING'].includes(run.status);
export const needsAttention = run => !!run && (run.waitingInput || run.waitingApproval || run.saveWarning || run.steerUncertain || ['FAILED','UNKNOWN'].includes(run.status) || run.failedTools > 0 || run.rejectedRequests > 0);

export function runCounts(runs) {
  return {
    active: runs.filter(isActiveRun).length,
    attention: runs.filter(needsAttention).length,
  };
}
