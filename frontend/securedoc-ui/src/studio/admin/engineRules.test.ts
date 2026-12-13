import assert from 'node:assert/strict';
import test from 'node:test';
import { ENGINE_CHOICES, choiceName, engineChanges, lastProvenText, orderedRows, savedByText, valueText, type EngineRow } from './engineRules.ts';

const row = (name: string, value: string, changeable = true, offered: string[] = []): EngineRow =>
  ({ name, value, defaultValue: value, offered, changeable, whyNot: changeable ? null : 'read-only' });

test('task 0351: the seven parts, each named with one plain sentence; no trial switch and no safety check', () => {
  assert.deepEqual(Object.keys(ENGINE_CHOICES), ['scan-reader', 'sideways-reader', 'picture-ai-model', 'text-ai-model', 'docling', 'clerk', 'manager-reread']);
  for (const [key, c] of Object.entries(ENGINE_CHOICES)) {
    assert.ok(c.name && c.name !== key, key);
    assert.ok(c.sentence.endsWith('.'), key);
  }
  assert.equal(choiceName('something-new'), 'something-new');
});

test('task 0351: values in words; a model keeps its own name; none is "Not set"', () => {
  assert.equal(valueText('full-read'), 'Full read');
  assert.equal(valueText('flagged-items'), 'Flagged items');
  assert.equal(valueText('on'), 'On');
  assert.equal(valueText('doctr'), 'docTR');
  assert.equal(valueText('some-model:8b'), 'some-model:8b');
  assert.equal(valueText(''), 'Not set');
});

test("task 0351: only a changed, changeable choice is sent", () => {
  const rows = [row('clerk', 'off'), row('docling', 'off'), row('scan-reader', 'doctr', false)];
  assert.deepEqual(engineChanges(rows, { clerk: 'on', docling: 'off', 'scan-reader': 'other' }), { clerk: 'on' });
  assert.deepEqual(engineChanges(rows, { clerk: 'off' }), {});
});

test("task 0351: rows in the page's order, an unknown one last; who saved them", () => {
  const rows = orderedRows([row('x-new', 'a'), row('manager-reread', 'full-read'), row('scan-reader', 'doctr', false)]);
  assert.deepEqual(rows.map((r) => r.name), ['scan-reader', 'manager-reread', 'x-new']);
  assert.equal(savedByText('install-settings'), "the install's settings");
  assert.equal(savedByText('7f6c0e7a-0000-0000-0000-000000000000'), 'a Platform Operations administrator');
});

test('task 0351: the last proof in words; none, or a date that does not read: "Not proven"', () => {
  assert.equal(lastProvenText({ date: '2026-12-12', round: 'r17' }), '12 Dec 2026 (round r17)');
  assert.equal(lastProvenText(null), 'Not proven');
  assert.equal(lastProvenText(undefined), 'Not proven');
  assert.equal(lastProvenText({ date: 'soon', round: 'r1' }), 'Not proven');
});
