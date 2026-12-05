import {test} from 'node:test';
import assert from 'node:assert/strict';
import {filterThreads} from './threadSearch.js';

test('filters loaded conversations by title, preview or folder', () => {
  const threads = [{id:'1', name:'업무 보고', cwd:'D:/Workspace/App'}, {id:'2', preview:'API Investigation'}, {id:'3'}];
  assert.deepEqual(filterThreads(threads, '  WORKSPACE  ').map(t => t.id), ['1']);
  assert.deepEqual(filterThreads(threads, 'api').map(t => t.id), ['2']);
  assert.deepEqual(filterThreads(threads, '업무').map(t => t.id), ['1']);
  assert.equal(filterThreads(threads, '').length, 3);
  assert.equal(filterThreads(threads, 'not found').length, 0);
});
