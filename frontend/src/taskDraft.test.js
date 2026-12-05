import {test} from 'node:test';
import assert from 'node:assert/strict';
import {hasUnsavedTaskDraft, readTaskDraft, taskDraftKey} from './taskDraft.js';

test('marks only valid task drafts that differ from the saved task', () => {
  const task = {id:'one', title:'제목', prompt:'요청'};
  let value = JSON.stringify({title:'제목', prompt:'요청'});
  const storage = {getItem: key => {assert.equal(key, taskDraftKey('one')); return value;}};
  assert.equal(hasUnsavedTaskDraft(task, () => storage), false);
  value = JSON.stringify({title:'제목', prompt:'수정'});
  assert.equal(hasUnsavedTaskDraft(task, () => storage), true);
  assert.equal(readTaskDraft(storage, 'one').prompt, '수정');
  value = '{';
  assert.equal(hasUnsavedTaskDraft(task, () => storage), false);
  assert.equal(hasUnsavedTaskDraft(task, () => {throw new Error('unavailable');}), false);
});
