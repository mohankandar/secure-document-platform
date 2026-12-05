import { test } from 'node:test';
import assert from 'node:assert/strict';
import { linesOfCases, setsDisagree } from './combined-round.mjs';

const KINDS = ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'CREDIT_SCORE'];
const SETTINGS = { mask_ssn_last_four: true, kinds_off: ['EIN', 'ITIN', 'PASSPORT_NUMBER'] };
const set = (name, extra = {}) => ({ name, kindsOn: KINDS, settings: SETTINGS, folders: [`${name}-01`, `${name}-02`], ...extra });

test('sets with the same kinds and settings and their own folders share a round', () => {
  assert.equal(setsDisagree([set('v6d'), set('v6', { kindsOn: [...KINDS].reverse(),
    settings: { kinds_off: ['PASSPORT_NUMBER', 'ITIN', 'EIN'], mask_ssn_last_four: true } })]), null);
});

test('other kinds, other settings, a shared folder or one set: refused', () => {
  assert.match(setsDisagree([set('v6d'), set('v6', { kindsOn: [...KINDS, 'EIN'] })]), /other kinds/);
  assert.match(setsDisagree([set('v6d'), set('v6', { settings: { ...SETTINGS, mask_ssn_last_four: false } })]), /other settings/);
  assert.match(setsDisagree([set('v6d'), set('v6', { settings: { ...SETTINGS, kinds_off: ['EIN'] } })]), /other settings/);
  assert.match(setsDisagree([set('v6d'), set('v6', { settings: null })]), /other settings/);
  assert.match(setsDisagree([set('v6d'), set('v6', { folders: ['v6-01', 'v6d-02'] })]), /both have a folder v6d-02/);
  assert.match(setsDisagree([set('v6d')]), /at least two/);
});

test("a set's app-log lines are its own cases' and the app's own", () => {
  const log = [
    '{"message":"VISION_PAGE_READ page=1 durationMs=3000","packageId":"a"}',
    '{"message":"VISION_PAGE_READ page=1 durationMs=4000","packageId":"b"}',
    '{"message":"PIPELINE_STATUS VISION waiting=3"}',
    '{"message":"DOCUMENT_DETECTION_COMPLETED durationMs=10","packageId":"c"}',
  ].join('\n');
  const kept = linesOfCases(log, ['a', 'c', undefined]).split('\n');
  assert.equal(kept.length, 3);
  assert.ok(kept.every((l) => !l.includes('"packageId":"b"')));
  assert.ok(kept.some((l) => l.includes('PIPELINE_STATUS')));
});
