import {test} from 'node:test';
import assert from 'node:assert/strict';
import {deliveryLabel} from './deliveryStatus.js';

test('distinguishes unsent, uncertain, accepted and legacy requests', () => {
  assert.equal(deliveryLabel({status:'STARTING', deliveryStatus:'NOT_SENT'}), '전송 준비 중');
  assert.equal(deliveryLabel({status:'FAILED', deliveryStatus:'NOT_SENT'}), '전송되지 않음');
  assert.equal(deliveryLabel({status:'UNKNOWN', deliveryStatus:'UNKNOWN'}), '전달 여부 확인 필요');
  assert.equal(deliveryLabel({status:'FAILED', deliveryStatus:'REJECTED'}), '전송 거부됨');
  assert.equal(deliveryLabel({status:'COMPLETED', deliveryStatus:'ACCEPTED'}), 'Codex 수신 확인');
  assert.equal(deliveryLabel({status:'FAILED'}), '');
});
