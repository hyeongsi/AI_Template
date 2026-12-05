import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {fieldValue, fillMissingFields, renderTemplate, templateFields, withCompletionCriteria} from './templateFields.js';

test('renders repeated fields and preserves escaped brackets', () => {
  const prompt = '대상 [이름], 다시 [이름], 배열 \\[1, 2]';
  assert.deepEqual(templateFields(prompt), ['이름']);
  assert.equal(renderTemplate(prompt, {'이름':' 홍길동 '}), '대상 홍길동, 다시 홍길동, 배열 [1, 2]');
  assert.equal(renderTemplate(prompt, {}), '대상 [이름], 다시 [이름], 배열 [1, 2]');
});

test('fills only blank fields and handles special field names', () => {
  const values = {name:'홍길동', empty:'  '};
  const filled = fillMissingFields(values, ['name', 'empty', '__proto__']);
  assert.equal(filled.name, '홍길동');
  assert.equal(filled.empty, '미정');
  assert.equal(fieldValue(filled, '__proto__'), '미정');
  assert.equal(values.empty, '  ');
});

test('handles field names inherited from Object safely', () => {
  const prompt = '[__proto__] [constructor]';
  assert.deepEqual(templateFields(prompt), ['__proto__', 'constructor']);
  assert.equal(fieldValue({}, '__proto__'), '');
  assert.equal(renderTemplate(prompt, {['__proto__']:'값', constructor:'이름'}), '값 이름');
});

test('adds completion criteria only when selected and nonempty', () => {
  assert.equal(withCompletionCriteria('요청', ' 검증 완료 ', true), '요청\n\n# 추가 완료 기준\n검증 완료');
  assert.equal(withCompletionCriteria('요청', '검증 완료', false), '요청');
  assert.equal(withCompletionCriteria('요청', '  ', true), '요청');
});

test('AI template generator asks only for its three intended inputs', () => {
  const template = JSON.parse(readFileSync(new URL('../../src/main/resources/generator-template.json', import.meta.url), 'utf8'));
  assert.deepEqual(templateFields(template.prompt), ['업무 목적과 원하는 결과', '사용자와 사용 환경', '제약 사항이나 주의점']);
});
