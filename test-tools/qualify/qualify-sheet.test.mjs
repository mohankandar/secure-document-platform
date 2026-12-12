import { test } from 'node:test';
import assert from 'node:assert/strict';
import { envOf, planSteps, setLine, sheetMarkdown, trapLine, verdict, WORKING_SETS } from './qualify-sheet.mjs';

test('the steps: both trap lists, then the working sets; held-back sets only with --final and a named run', () => {
  const s = planSteps({ candidate: 'clerk-v1', switches: {}, final: false, finalNamed: null });
  assert.deepEqual(s.map((x) => x.id), ['traps14', 'traps15', 'working']);
  assert.deepEqual(s[2].sets, WORKING_SETS);
  assert.equal(s[1].python, true);
  assert.throws(() => planSteps({ candidate: 'x', switches: {}, final: true, finalNamed: null }), /names the run/);
  assert.deepEqual(planSteps({ candidate: 'x', switches: {}, final: true, finalNamed: '2026-12-20 09:15' }).at(-1).sets, ['ts1h', 'fs1h']);
  assert.throws(() => planSteps({ candidate: 'a b', switches: {} }), /candidate/);
});

test('a switch is a securedoc setting, passed to the app as its environment variable', () => {
  assert.equal(envOf('securedoc.detection.mrz-check.enabled'), 'SECUREDOC_DETECTION_MRZCHECK_ENABLED');
  assert.throws(() => envOf('spring.datasource.url'), /securedoc/);
});

const score = (o = {}) => ({
  totals: { accepted: 60, leaks: 0, ...o.totals },
  v6: { wronglyCovered: 0, mustNot: 900, missed: 0, reviewSplit: { systemPerThousand: 33, truePerThousand: 17, stoppedPerThousand: 0 },
    foundButAsked: { items: 14, cases: 9 }, ...o.v6 },
  files: [{ pages: 300 }, { pages: 328 }], timing: { roundSeconds: 3140 },
});

test('a set line: the stops, the stated numbers, and seconds a page', () => {
  const l = setLine('ts1w', score());
  assert.deepEqual([l.cases, l.leaks, l.wronglyCovered, l.systemPerThousand, l.truePerThousand, l.pages, l.secondsPerPage],
    [60, 0, 0, 33, 17, 628, 5]);
  assert.deepEqual(l.foundButAsked, { items: 14, cases: 9 });
  const old = setLine('v6d', { totals: { accepted: 30, leaks: 0 }, v6: {}, files: [] });
  assert.equal(old.systemPerThousand, null, 'an older scorer: n/a, not 0');
});

test('PASS needs every trap held and no leak or wrong cover; system review over 30 is stated, not a stop', () => {
  const traps = [trapLine('traps14', { traps: 14, held: 14 }), trapLine('traps15', { traps: 15, held: 15 })];
  const ok = { candidate: 'x', commit: 'abc', machine: 'laptop', switches: {}, traps, sets: [setLine('ts1w', score())] };
  assert.equal(verdict(ok).pass, true);
  assert.equal(verdict({ ...ok, sets: [setLine('ts1w', score({ totals: { leaks: 1 } }))] }).pass, false);
  assert.equal(verdict({ ...ok, sets: [setLine('ts1w', score({ v6: { wronglyCovered: 2 } }))] }).pass, false);
  assert.match(verdict({ ...ok, traps: [trapLine('traps15', { traps: 15, held: 14, failed: ['t'] })] }).why[0], /14 of 15/);
  assert.equal(verdict({ ...ok, missing: ['fs1w'] }).pass, false, 'a set with no result fails');
  assert.equal(verdict({ ...ok, traps: [trapLine('traps14', {})] }).pass, false, 'no traps run fails');
});

test('the sheet says PASS or FAIL and why, with one row per set', () => {
  const sheet = { candidate: 'clerk-v1', commit: 'abc1234', machine: 'A10 24 GB', switches: { 'securedoc.x.enabled': 'true' },
    traps: [trapLine('traps14', { traps: 14, held: 14 })], sets: [setLine('ts1w', score({ totals: { leaks: 2 } }))] };
  const md = sheetMarkdown(sheet).join('\n');
  assert.match(md, /\*\*FAIL\*\*: ts1w: 2 leaks/);
  assert.match(md, /securedoc\.x\.enabled=true/);
  assert.match(md, /\| ts1w \| 60 \| 2 \| 0 of 900 \| 0 \| 33 \| 17 \| 0 \| 14 \/ 9 \| 5 \|/);
});
