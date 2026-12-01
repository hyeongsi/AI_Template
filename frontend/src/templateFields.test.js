import {test} from 'node:test';
import assert from 'node:assert/strict';
import {fieldValue, renderTemplate, templateFields} from './templateFields.js';

test('renders repeated fields and preserves escaped brackets', () => {
  const prompt = '대상 [이름], 다시 [이름], 배열 \\[1, 2]';
  assert.deepEqual(templateFields(prompt), ['이름']);
  assert.equal(renderTemplate(prompt, {'이름':' 홍길동 '}), '대상 홍길동, 다시 홍길동, 배열 [1, 2]');
  assert.equal(renderTemplate(prompt, {}), '대상 [이름], 다시 [이름], 배열 [1, 2]');
});

test('handles field names inherited from Object safely', () => {
  const prompt = '[__proto__] [constructor]';
  assert.deepEqual(templateFields(prompt), ['__proto__', 'constructor']);
  assert.equal(fieldValue({}, '__proto__'), '');
  assert.equal(renderTemplate(prompt, {['__proto__']:'값', constructor:'이름'}), '값 이름');
});
