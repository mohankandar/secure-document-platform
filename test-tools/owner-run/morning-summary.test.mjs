import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { changesOf, nightOf, pickRuns, runsUnder, summaryMarkdown } from './morning-summary.mjs';

const drop = (name, status, extra = {}) => ({ name, status, packageId: `p-${name}`, findings: { list: [] }, ...extra });
function card(label, round, { drops, leaks = [], wrong = [], covered = 10, wrongly = 0, review = 1 } = {}) {
  return {
    label, round, set: 'ts1w', finalCheckVision: 'on', commit: 'abcdef1234',
    drops,
    files: [{ drop: drops[0].name, file: 'a.pdf', leaks: leaks.map((kind) => ({ page: 1, kind })),
      v6: { mustNot: wrong.map((what) => ({ what, page: 2, state: 'wrongly covered' })).concat([{ what: 'kept one', page: 1, state: 'kept' }]) } }],
    totals: { leaks: leaks.length },
    v6: { covered, values: 12, mustNot: 40, wronglyCovered: wrongly, reviewSplit: { systemReview: review, trueReview: 0, stopped: 0 } },
    timing: { roundSeconds: 3600 },
  };
}

test('a night: its block, each case\'s outcome, its leaks and wrong covers by place and kind (no values)', () => {
  const drops = [drop('ts1w-01-a', 'COMPLETED'), drop('ts1w-02-b', 'PENDING_REVIEW'), drop('ts1w-03-c', 'FAILED')];
  const n = nightOf(card('before-review', 'r2', { drops, leaks: ['SSN'], wrong: ['contract number'], wrongly: 1 }), card('as-proposed', 'r2', { drops }));
  assert.deepEqual([...n.cases], [['ts1w-01-a', 'exported'], ['ts1w-02-b', 'Review'], ['ts1w-03-c', 'stopped']]);
  assert.deepEqual(n.leaks, [{ pass: 'before review', drop: 'ts1w-01-a', file: 'a.pdf', page: 1, kind: 'SSN' }]);
  assert.deepEqual(n.wrong, [{ pass: 'before review', drop: 'ts1w-01-a', file: 'a.pdf', page: 2, what: 'contract number' }]);
  assert.equal(n.block.leaksBefore, 1);
  assert.equal(n.block.wrongBefore, 1);
});

test('changes: measures with their change, cases that moved (suffixes ignored), leaks and wrong covers new and gone', () => {
  const lastDrops = [drop('v6e-01-a-2-3', 'PENDING_REVIEW'), drop('v6e-02-b-2-3', 'COMPLETED')];
  const nowDrops = [drop('v6e-01-a-2-3-4', 'COMPLETED'), drop('v6e-02-b-2-3-4', 'COMPLETED')];
  const last = nightOf(card('before-review', 'r1', { drops: lastDrops, leaks: ['SSN'], review: 1 }), card('as-proposed', 'r1', { drops: lastDrops }));
  const now = nightOf(card('before-review', 'r2', { drops: nowDrops, wrong: ['passport MRZ'], wrongly: 1, review: 0 }), card('as-proposed', 'r2', { drops: nowDrops }));
  const c = changesOf(now, last);
  assert.deepEqual(c.moved, [{ drop: 'v6e-01-a-2-3-4', last: 'Review', tonight: 'exported' }]);
  assert.equal(c.newLeaks.length, 0);
  assert.deepEqual(c.goneLeaks.map((x) => x.kind), ['SSN']);
  assert.deepEqual(c.newWrong.map((x) => x.what), ['passport MRZ']);
  const m = Object.fromEntries(c.measures.map((x) => [x.name, x]));
  assert.deepEqual([m['Leaks before review'].last, m['Leaks before review'].tonight, m['Leaks before review'].change], [1, 0, -1]);
  assert.equal(m['System review'].change, -1);
  assert.equal(m['Round time (min)'].change, 0);
  const md = summaryMarkdown(now, last).join('\n');
  assert.match(md, /## Changes against round r1/);
  assert.match(md, /\| Leaks before review \| 1 \| 0 \| -1 \|/);
  assert.match(md, /v6e-01-a-2-3-4: Review -> exported/);
  assert.match(md, /\*\*New wrong covers:\*\* \n- v6e-01-a-2-3-4 · a\.pdf p2 · passport MRZ \(before review\)/);
  assert.match(summaryMarkdown(now, null).join('\n'), /No earlier night/);
});

test('finding the runs: newest of the set tonight; last = newest earlier with the same cases and manager vision', () => {
  const root = mkdtempSync(join(tmpdir(), 'morning-'));
  try {
    const put = (dir, round, cases, fcv) => {
      mkdirSync(dir, { recursive: true });
      const s = { round, set: 'ts1w', finalCheckVision: fcv, drops: Array.from({ length: cases }, (_, i) => ({ name: `c${i}` })) };
      writeFileSync(join(dir, 'score-before-review.json'), JSON.stringify(s));
      writeFileSync(join(dir, 'score-as-proposed.json'), JSON.stringify(s));
    };
    put(join(root, '20261212-231457'), '20261212-231457', 60, 'on');
    put(join(root, '20261213-013844'), '20261213-013844', 60, 'off');
    put(join(root, '20261213-120000'), '20261213-120000', 10, 'on');
    put(join(root, '20261213-220000'), '20261213-220000', 60, 'on');
    mkdirSync(join(root, '20261213-230000'), { recursive: true }); // no score files: skipped
    put(join(root, '20261213-194953', 'sets', 'v6e'), '20261213-194953-v6e', 30, 'on');
    const runs = runsUnder(root);
    assert.equal(runs.length, 5);
    const { tonight, last } = pickRuns(runs, 'ts1w');
    assert.equal(tonight.round, '20261213-220000');
    assert.equal(last.round, '20261212-231457');
    assert.equal(pickRuns(runs, 'nothing').tonight, null);
  } finally { rmSync(root, { recursive: true, force: true }); }
});
