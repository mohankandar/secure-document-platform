// Tests for five-sets.mjs (node --test test-tools/owner-run/five-sets.test.mjs). Made-up counts.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseReport, table, verdict } from './five-sets.mjs';

const report = (round, set, commit, [missed, wrong, person, id, doubtful]) => [
  `# Working 10, round ${round} · set ${set} · commit \`${commit}\``, '',
  '| Measure (goal 0, 0, 0) | Result |', '|---|---|',
  `| Non-ID leaks as proposed | ${missed} |`,
  `| Non-ID doubtful values left visible (apart, never inside 0) | ${doubtful} |`,
  `| Non-ID wrong covers as proposed | ${wrong} |`,
  '|   scorer\'s count before the ink check (cover box touches the key place) | 9 |',
  `| Contracts in system review for a non-ID reason | ${person} |`,
  '|   of which true review (every item on a not-readable page) | 0 |',
  `| ID pages to review (not counted) | ${id} |`].join('\n');

test('a report gives its set, round, commit and the five measures', () => {
  const r = parseReport(report('20261215-130334', 'ts1w-work10d', '0a694597', [0, 2, 6, 16, 1]));
  assert.equal(r.set, 'ts1w-work10d');
  assert.equal(r.round, '20261215-130334');
  assert.equal(r.commit, '0a694597');
  assert.deepEqual(r.values, { missed: 0, 'wrongly covered': 2, 'contracts to a person': 6, 'ID pages': 16, 'doubtful visible': 1 });
});

test('an older header with the set in the round name is read too', () => {
  const r = parseReport(report('20261215-040630-ts1w-work10', 'ts1w-work10', '475f9606', [0, 0, 4, 18, 3]));
  assert.equal(r.round, '20261215-040630');
  assert.equal(r.set, 'ts1w-work10');
});

test('not a report, or a missing row: refused', () => {
  assert.throws(() => parseReport('# something else'));
  assert.throws(() => parseReport(report('r', 's', 'abc', [0, 0, 0, 0, 0]).replace(/\| Non-ID leaks[^\n]*\n/, '')));
});

test('the pass mark: the new worst run against the old best run, on missed, wrongly covered and to a person', () => {
  const r = (v) => ({ values: { missed: v[0], 'wrongly covered': v[1], 'contracts to a person': v[2] } });
  assert.equal(verdict([r([0, 2, 6]), r([0, 1, 6])], [r([0, 1, 5]), r([0, 1, 6])]), 'not worse');
  assert.equal(verdict([r([0, 1, 6])], [r([1, 1, 6])]), 'WORSE: missed 0 → 1');
  assert.equal(verdict([r([0, 1, 6])], [r([0, 2, 7])]), 'WORSE: wrongly covered 1 → 2; contracts to a person 6 → 7');
  assert.equal(verdict([], [r([0, 0, 0])]), 'no comparison');
});

test('the table shows each run and one verdict per set', () => {
  const old = [parseReport(report('a', 'ts1w-work10d', '1111111', [0, 2, 6, 16, 1]))];
  const now = [parseReport(report('b', 'ts1w-work10d', '2222222', [0, 1, 6, 16, 1]))];
  const out = table(old, now);
  assert.match(out, /\| ts1w-work10d \| old \| a \| `1111111` \| 0 \| 2 \| 6 \| 16 \| 1 \|/);
  assert.match(out, /\| ts1w-work10d \| new \| b \| `2222222` \| 0 \| 1 \| 6 \| 16 \| 1 \|/);
  assert.match(out, /- ts1w-work10d: not worse/);
});
