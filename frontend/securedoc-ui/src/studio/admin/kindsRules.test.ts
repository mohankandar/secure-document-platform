import test from 'node:test';
import assert from 'node:assert/strict';
import type { KindEntry, KindsList } from '../../types';
import {
  atSuggestions, kindGroups, needsResponsibility, presetRows, setKind, setLastFour, setPreset, toSuggestions, unknownKinds,
} from './kindsRules.ts';

const kind = (key: string, group: string, suggested: boolean, extra: Partial<KindEntry> = {}): KindEntry => ({
  key, name: key, finds: `${key} values`, group, suggested, locked: false, whose: 'person', styles: ['remove'], presets: [], ...extra,
});

const LIST: KindsList = {
  listVersion: '2026.12.1',
  kinds: [
    kind('SSN', 'identity', true, { styles: ['remove', 'last-four'] }),
    kind('CREDIT_CARD_NUMBER', 'card', true),
    kind('CREDIT_SCORE', 'financial', false),
    // A kind added as data only (task 0317's plug-in test): its group has no name yet.
    kind('MEDICAL_RECORD_NUMBER', 'health', false, { name: 'Medical record number' }),
  ],
  groups: [{ key: 'identity', name: 'Identity' }, { key: 'card', name: 'Card' }, { key: 'financial', name: 'Financial' }],
  presets: [
    { key: 'PCI_DSS', name: 'PCI DSS', covers: 'c', notCovered: 'n', kinds: ['CREDIT_CARD_NUMBER'], suggestedKinds: [] },
    { key: 'GLBA', name: 'GLBA', covers: 'c', notCovered: 'n', kinds: ['SSN', 'CREDIT_SCORE'], suggestedKinds: [] },
    { key: 'HIPAA', name: 'HIPAA', covers: 'c', notCovered: 'n', kinds: ['SSN'], suggestedKinds: [] },
    { key: 'FRCP_5_2', name: 'FRCP 5.2', covers: 'c', notCovered: 'n', kinds: ['SSN'], suggestedKinds: [] },
  ],
};

test('0322: presets: Card and Financial switch; Health and Europe are coming; FRCP 5.2 only for an entity that uses it', () => {
  const rows = presetRows(LIST, { enabledEntityTypes: [] });
  assert.deepEqual(rows.map((r) => [r.kind, r.name]), [['switch', 'Card (PCI DSS)'], ['switch', 'Financial (GLBA)'], ['coming', 'Health'], ['coming', 'Europe']]);
  const using = presetRows(LIST, { enabledEntityTypes: ['SSN'], enabledPacks: ['HIPAA', 'FRCP_5_2'] });
  const health = using.find((r) => r.name === 'Health');
  assert.ok(health?.kind === 'switch' && health.on && health.reworked);
  assert.ok(using.some((r) => r.kind === 'switch' && r.preset.key === 'FRCP_5_2' && r.reworked));
});

test('0322: a preset turns its kinds on; a kind the customer then turns off is named under it', () => {
  const glba = LIST.presets[1];
  const on = setPreset({ enabledEntityTypes: [] as string[] }, glba, true);
  assert.deepEqual(on.enabledEntityTypes, ['SSN', 'CREDIT_SCORE']);
  const off = setKind(LIST, on, 'CREDIT_SCORE', false);
  const row = presetRows(LIST, off).find((r) => r.kind === 'switch' && r.preset.key === 'GLBA');
  assert.ok(row?.kind === 'switch' && row.on);
  assert.deepEqual(row.kind === 'switch' && row.turnedOff, ['CREDIT_SCORE']);
  assert.deepEqual(setPreset(off, glba, false).enabledEntityTypes, ['SSN'], 'turning a preset off leaves its kinds');
});

test('0322: kinds in the list\'s groups, with our suggestion and whether the choice differs; a data-only kind shows too', () => {
  const groups = kindGroups(LIST, { enabledEntityTypes: ['SSN', 'CREDIT_SCORE'] });
  assert.deepEqual(groups.map((g) => g.name), ['Identity', 'Card', 'Financial', 'health']);
  const rows = groups.flatMap((g) => g.rows);
  assert.deepEqual(rows.map((r) => [r.kind.key, r.on, r.differs]), [
    ['SSN', true, false], ['CREDIT_CARD_NUMBER', false, true], ['CREDIT_SCORE', true, true], ['MEDICAL_RECORD_NUMBER', false, false],
  ]);
});

test('0322: turning off a kind we suggest on asks once; others and locked kinds do not', () => {
  assert.equal(needsResponsibility(LIST.kinds[0], false), true);
  assert.equal(needsResponsibility(LIST.kinds[0], true), false);
  assert.equal(needsResponsibility(LIST.kinds[2], false), false);
  assert.equal(needsResponsibility({ ...LIST.kinds[1], locked: true }, false), false);
});

test('0322: a locked kind (switch off in 0317) stays on and does not change', () => {
  const locked: KindsList = { ...LIST, kinds: LIST.kinds.map((k) => k.key === 'CREDIT_CARD_NUMBER' ? { ...k, locked: true } : k) };
  const values = { enabledEntityTypes: [] as string[] };
  assert.equal(setKind(locked, values, 'CREDIT_CARD_NUMBER', false), values);
  assert.equal(kindGroups(locked, values).flatMap((g) => g.rows).find((r) => r.kind.key === 'CREDIT_CARD_NUMBER')?.on, true);
});

test('0322: "Use our suggestions" sets every kind to its suggestion; keep the last 4 stays only for kinds that stay on', () => {
  const values = { enabledEntityTypes: ['CREDIT_SCORE', 'MEDICAL_RECORD_NUMBER'], keepLastFourKinds: ['SSN', 'CREDIT_SCORE'], enabledPacks: ['GLBA'] };
  assert.equal(atSuggestions(LIST, values), false);
  const s = toSuggestions(LIST, values);
  assert.deepEqual(s.enabledEntityTypes, ['SSN', 'CREDIT_CARD_NUMBER']);
  assert.deepEqual(s.keepLastFourKinds, ['SSN']);
  assert.deepEqual(s.enabledPacks, ['GLBA'], 'presets unchanged');
  assert.equal(atSuggestions(LIST, s), true);
});

test('0322: turning a kind off drops its keep-the-last-4; a key not in the list is named as not looked for', () => {
  const v = setLastFour({ enabledEntityTypes: ['SSN'] as string[] }, 'SSN', true);
  assert.deepEqual(v.keepLastFourKinds, ['SSN']);
  assert.deepEqual(setKind(LIST, v, 'SSN', false).keepLastFourKinds, []);
  assert.deepEqual(unknownKinds(LIST, { enabledEntityTypes: ['SSN', 'OLD_KIND'] }), ['OLD_KIND']);
});
