import {test} from 'node:test';
import assert from 'node:assert/strict';
import {templateSource} from './templateSource.js';

test('selects the final answer and warns when it is truncated', () => {
  assert.deepEqual(templateSource({output:'진행\n답변', finalAnswer:'답변', finalAnswerTruncated:false}), {text:'답변', warning:''});
  assert.match(templateSource({output:'일부', finalAnswer:'답변', finalAnswerTruncated:true}).warning, /일부만/);
});

test('keeps older responses available with an explicit warning', () => {
  const result = templateSource({output:'이전 응답', outputTruncated:true});
  assert.equal(result.text, '이전 응답');
  assert.match(result.warning, /전체 응답/);
  assert.match(result.warning, /일부만/);
});
