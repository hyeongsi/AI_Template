export function runCounts(runs) {
  return {
    active: runs.filter(run => ['STARTING','RUNNING'].includes(run.status)).length,
    attention: runs.filter(run => run.waitingInput || run.waitingApproval || run.saveWarning || ['FAILED','UNKNOWN'].includes(run.status) || run.failedTools > 0 || run.rejectedRequests > 0).length,
  };
}
