import {test} from 'node:test';
import assert from 'node:assert/strict';
import {visibleText} from './visibleText.js';

test('shows hidden direction controls while preserving line breaks', () => {
  assert.equal(visibleText('echo\u202evalue\nnext'), 'echo\\u202evalue\nnext');
});
