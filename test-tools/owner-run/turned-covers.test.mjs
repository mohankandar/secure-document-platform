import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { rejudgeTurnedCovers, turnedCoversOf } from './turned-covers.mjs';

const trace = (turned) => `# t\n\n## redaction.turnedCover  \n\n- **degrees**: 11.0\n\n## redaction.targets  \n\`x\`\n\n- **moment**: FINAL\n- **kind**: CREDIT_CARD_NUMBER\n- **step**: finding:vision\n- **box**: [0.5641,0.3640,0.1938,0.0497]\n- **keptDigits**: 0\n${turned ? '- **turned**: true\n' : ''}`;

test('turned covers are read from the trace; upright ones are not', () => {
  assert.deepEqual(turnedCoversOf(trace(true)).map((c) => c.box), [[0.5641, 0.364, 0.1938, 0.0497]]);
  assert.deepEqual(turnedCoversOf(trace(false)), []);
});

function round(turned) {
  const run = mkdtempSync(join(tmpdir(), 'tc-'));
  for (const side of ['original/c1', 'as-proposed/cycle-1/c1']) { mkdirSync(join(run, 'read', side, 'a.pdf'), { recursive: true }); writeFileSync(join(run, 'read', side, 'a.pdf', 'page-1.png'), ''); }
  const traceDir = join(run, 'trace');
  mkdirSync(join(traceDir, 'installed_x', 'a.pdf', 'page-1'), { recursive: true });
  writeFileSync(join(traceDir, 'installed_x', 'a.pdf', 'page-1', 'trace.md'), trace(turned));
  const card = () => ({ files: [{ file: 'a.pdf', v6: { mustNot: [
    { what: 'card expiry', page: 1, state: 'wrongly covered', box: [0.6093, 0.3954, 0.0226, 0.0105] },
    { what: 'name', page: 1, state: 'wrongly covered', box: [0.1, 0.9, 0.05, 0.01] },
  ] } }] });
  return { run, traceDir, card };
}

test('a must-not under the upright box of a turned cover but not under its burn is kept; others unchanged', () => {
  const { run, traceDir, card } = round(true);
  const p = card();
  const changes = rejudgeTurnedCovers(p, run, traceDir, () => [{ ink: 88, before: 0, after: 0 }]);
  assert.equal(changes.length, 1);
  assert.equal(p.files[0].v6.mustNot[0].state, 'kept');
  assert.equal(p.files[0].v6.mustNot[0].turnedCover.scorer, 'wrongly covered');
  assert.equal(p.files[0].v6.mustNot[1].state, 'wrongly covered'); // no turned cover touches it
});

test('the burn over the value keeps it wrongly covered; no ink keeps it too (fail closed); upright covers are never judged again', () => {
  let { run, traceDir, card } = round(true);
  let p = card();
  rejudgeTurnedCovers(p, run, traceDir, () => [{ ink: 88, before: 0, after: 80 }]);
  assert.equal(p.files[0].v6.mustNot[0].state, 'wrongly covered');
  p = card();
  rejudgeTurnedCovers(p, run, traceDir, () => [{ ink: 0, before: 0, after: 0 }]);
  assert.equal(p.files[0].v6.mustNot[0].state, 'wrongly covered');
  ({ run, traceDir, card } = round(false));
  p = card();
  let asked = 0;
  rejudgeTurnedCovers(p, run, traceDir, () => { asked++; return [{ ink: 88, before: 0, after: 0 }]; });
  assert.equal(asked, 0);
  assert.equal(p.files[0].v6.mustNot[0].state, 'wrongly covered');
});

test('values to cover whose ink is mostly not hidden are listed (owner 20:58, the Dutch zone)', async () => {
  const { inkLeftVisible } = await import('./turned-covers.mjs');
  const run = mkdtempSync(join(tmpdir(), 'ink-'));
  for (const side of ['original/c1', 'as-proposed/cycle-1/c1']) { mkdirSync(join(run, 'read', side, 'id.pdf'), { recursive: true }); writeFileSync(join(run, 'read', side, 'id.pdf', 'page-1.png'), ''); }
  const key = { documents: [{ file: 'id.pdf', expected: [['National ID number', 'x', 1], ['National ID number (MRZ line)', 'y', 1], ['no place', 'z', 1]],
    places: [{ list: 'expected', i: 0, value_box: [0.3, 0.1, 0.1, 0.01] }, { list: 'expected', i: 1, value_box: [0.2, 0.67, 0.16, 0.02] }] }] };
  const proposed = { files: [{ file: 'id.pdf', v6: { values: [] } }] };
  const list = inkLeftVisible(proposed, key, run, () => [{ ink: 1494, before: 54, after: 1494 }, { ink: 2910, before: 81, after: 81 }]);
  assert.deepEqual(list.map((x) => x.label), ['National ID number (MRZ line)']);
  assert.equal(list[0].hidden, 0);
  assert.deepEqual(inkLeftVisible({ files: [] }, key, run, () => { throw new Error('not asked'); }), []);
});

test('every wrongly covered must-not is judged by its ink: kept only when no ink is newly hidden; fail closed; turned ones left (design chat 15 Dec 00:17)', async () => {
  const { rejudgeByInk } = await import('./turned-covers.mjs');
  const { run, card } = round(false);
  let p = card();
  const changes = rejudgeByInk(p, run, (o, c, boxes) => boxes.map((b) => (b[1] < 0.5 ? { ink: 88, before: 0, after: 1 } : { ink: 40, before: 0, after: 30 })));
  assert.equal(changes.length, 1);
  assert.equal(p.files[0].v6.mustNot[0].state, 'kept'); // a cover touching the box hides 1 of 88 ink pixels (under 5 %)
  assert.equal(p.files[0].v6.mustNot[0].byInk.scorer, 'wrongly covered');
  assert.equal(p.files[0].v6.mustNot[1].state, 'wrongly covered'); // 30 of 40 hidden: truly covered
  p = card();
  rejudgeByInk(p, run, () => [{ ink: 0, before: 0, after: 0 }, { ink: 0, before: 0, after: 0 }]);
  assert.deepEqual(p.files[0].v6.mustNot.map((m) => m.state), ['wrongly covered', 'wrongly covered']); // no ink: unknown
  p = card();
  rejudgeByInk(p, join(run, 'nowhere'), () => { throw new Error('no picture: never measured'); });
  assert.equal(p.files[0].v6.mustNot[0].byInk.judged, 'no picture');
  assert.equal(p.files[0].v6.mustNot[0].state, 'wrongly covered');
  p = card();
  p.files[0].v6.mustNot[0].turnedCover = { scorer: 'wrongly covered', byInk: 'wrongly covered' };
  let asked = 0;
  rejudgeByInk(p, run, (o, c, boxes) => { asked += boxes.length; return boxes.map(() => ({ ink: 88, before: 0, after: 0 })); });
  assert.equal(asked, 1); // the turned one is not judged twice
});
