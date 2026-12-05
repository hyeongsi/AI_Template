import {test} from 'node:test';
import assert from 'node:assert/strict';
import {runCounts, isActiveRun, needsAttention} from './runCounts.js';

test('counts active runs and distinct runs needing attention', () => {
  const runs = [
    {status:'STARTING'},
    {status:'RUNNING', waitingInput:true, waitingApproval:true},
    {status:'COMPLETED', failedTools:1, rejectedRequests:2},
    {status:'FAILED'},
    {status:'UNKNOWN'},
    {status:'COMPLETED', saveWarning:true},
    {status:'RUNNING', steerUncertain:true},
    {status:'INTERRUPTED'},
    {status:'COMPLETED'},
  ];
  assert.deepEqual(runCounts(runs), {active:3, attention:6});
  assert.deepEqual(runCounts([]), {active:0, attention:0});
  assert.equal(isActiveRun(null), false);
  assert.equal(needsAttention(undefined), false);
  assert.equal(isActiveRun(runs[1]), true);
  assert.equal(needsAttention(runs[1]), true);
  assert.equal(needsAttention(runs.at(-1)), false);
});
