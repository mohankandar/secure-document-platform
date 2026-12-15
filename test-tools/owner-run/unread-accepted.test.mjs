import { test } from 'node:test';
import assert from 'node:assert/strict';
import { UNREAD_ACCEPTED, valueState } from './unread-accepted.mjs';

test('a readable value on a page held as unreadable is listed apart, never as a leak', () => {
  assert.equal(valueState(true, true), UNREAD_ACCEPTED);
  assert.equal(valueState(true, false), 'missed');
  assert.equal(valueState(false, true), 'covered');
  assert.equal(valueState(false, false), 'covered');
});
