import assert from 'node:assert/strict';
import test from 'node:test';
import { isEntityId, localEntityGone, localEntityOf } from './localEntity.ts';

const DEMO = '30216241-b724-5a3a-aef3-3034fd546d17';
const SECOND = '5b1c0a2e-0000-4000-8000-000000000002';

test('0272: local test mode sends the demo entity unless a well-formed one was picked', () => {
  assert.equal(localEntityOf(null, DEMO), DEMO);
  assert.equal(localEntityOf('', DEMO), DEMO);
  assert.equal(localEntityOf('not-an-id', DEMO), DEMO, 'anything else is never sent');
  assert.equal(localEntityOf(SECOND, DEMO), SECOND);
  assert.equal(isEntityId(SECOND), true);
  assert.equal(isEntityId(`${SECOND} `), false);
});

test('0272: a picked entity that can no longer be picked goes back to the demo entity', () => {
  const choices = [{ id: DEMO }, { id: SECOND }];
  assert.equal(localEntityGone(SECOND, DEMO, choices), false);
  assert.equal(localEntityGone(DEMO, DEMO, []), false, 'the demo entity is never gone');
  assert.equal(localEntityGone(SECOND, DEMO, [{ id: DEMO }]), true, 'suspended or removed');
  assert.equal(localEntityGone(SECOND, DEMO, []), true, 'no list here (not local test mode)');
});
