import {test} from 'node:test';
import assert from 'node:assert/strict';
import {runCounts} from './runCounts.js';

test('counts active runs and distinct runs needing attention', () => {
  const runs = [
    {status:'STARTING'},
    {status:'RUNNING', waitingInput:true, waitingApproval:true},
    {status:'COMPLETED', failedTools:1, rejectedRequests:2},
    {status:'FAILED'},
    {status:'UNKNOWN'},
    {status:'COMPLETED', saveWarning:true},
    {status:'INTERRUPTED'},
    {status:'COMPLETED'},
  ];
  assert.deepEqual(runCounts(runs), {active:2, attention:5});
  assert.deepEqual(runCounts([]), {active:0, attention:0});
});
