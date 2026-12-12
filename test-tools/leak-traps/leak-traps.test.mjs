// Tests for the leak traps' pure parts (node --test test-tools/leak-traps/leak-traps.test.mjs). Made-up log lines.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { byText, lineOf, loadTraps, missOf, resultOf, summaryOf, trapName } from './leak-traps.mjs';

const trap = { pdf: 'watched-drops-v6d/v6d-09-x/733367657253-02-card-auth.pdf', page: 1, cover: 1, box: [0.5, 0.25, 0.05, 0.0123] };
const heldLog = [
  'REPLAY_MISSED 1 kinds=[SSN]',
  'moment=BEFORE_KEEPING page=1 kind=SSN reason=LEFT_READABLE reader=RULES place=BOX',
  'moment=BEFORE_KEEPING pages=1 checkedByAPerson=0 readAgain=1 visionPages=1 pagesToCheck=3 heldByRules=1 heldByOcrRules=0 heldByVision=2 heldByWide=0 leftOnCheckedPages=0 durationMs=42717',
  'REPLAY_KEEPING kept=false held=3',
].join('\n');
const keptLog = [
  'REPLAY_MISSED 1 kinds=[CVV]',
  'moment=BEFORE_KEEPING pages=1 checkedByAPerson=0 readAgain=1 visionPages=1 pagesToCheck=0 heldByRules=0 heldByOcrRules=0 heldByVision=0 heldByWide=0 leftOnCheckedPages=0 durationMs=3960',
  'REPLAY_KEEPING kept=true held=0',
].join('\n');

test('the repository trap list loads: 14 traps, each with a test page and a place', () => {
  const doc = loadTraps(join(dirname(fileURLToPath(import.meta.url)), 'traps.json'));
  assert.equal(doc.traps.length, 14);
  assert.match(doc.kinds, /CVV/);
  assert.ok(doc.traps.every((t) => !t.pdf.includes(':') && !t.pdf.includes('\\')), 'paths are relative, with /');
});

test('a malformed trap list stops the run', () => {
  const dir = mkdtempSync(join(tmpdir(), 'leak-traps-'));
  const write = (doc) => { const f = join(dir, 'traps.json'); writeFileSync(f, JSON.stringify(doc)); return f; };
  assert.throws(() => loadTraps(write({ kinds: 'SSN', traps: [] })), /no traps/);
  assert.throws(() => loadTraps(write({ traps: [trap] })), /no kinds/);
  assert.throws(() => loadTraps(write({ kinds: 'SSN', traps: [{ ...trap, box: [0.5, 0.2, 0, 0.1] }] })), /trap 1/);
  assert.throws(() => loadTraps(write({ kinds: 'SSN', traps: [{ ...trap, box: [1.2, 0.2, 0.1, 0.1] }] })), /trap 1/);
  assert.throws(() => loadTraps(write({ kinds: 'SSN', traps: [{ ...trap, page: 0 }] })), /trap 1/);
});

test('REPLAY_MISS is the page and the box with four decimals', () => {
  assert.equal(missOf(trap), '1:0.5000,0.2500,0.0500,0.0123');
  assert.equal(trapName(trap), '733367657253-02-card-auth#1');
});

test('held: the final check before keeping held the file, and who held it', () => {
  const r = resultOf(heldLog, 0);
  assert.equal(r.verdict, 'held');
  assert.equal(r.items, 3);
  assert.equal(r.takenAway, 1);
  assert.deepEqual(r.kinds, ['SSN']);
  assert.deepEqual(r.heldBy, { rules: 1, ocrRules: 0, vision: 2, wide: 0 });
  assert.equal(byText(r.heldBy), 'rules 1, vision 2');
  assert.equal(lineOf(trap, r), '733367657253-02-card-auth#1 | taken away 1 SSN | held (3 items) | by rules 1, vision 2');
});

test('kept: the file was kept with the value uncovered, a leak', () => {
  const r = resultOf(keptLog, 0);
  assert.equal(r.verdict, 'kept');
  assert.equal(byText(r.heldBy), 'none');
  assert.match(lineOf(trap, r), /KEPT \(0 items\) \| by none$/);
});

test('held: the check of the redacted copy stopped the file (the replay ends with its error, nothing kept)', () => {
  const miss = 'REPLAY_MISSED 1 kinds=[PASSPORT_NUMBER]';
  const stop = 'com.securedoc.platform.application.exception.TechnicalDependencyException: Redacted output failed security verification: value=PASSPORT_NUMBER@p1';
  const r = resultOf([miss, stop].join(String.fromCharCode(10)), 1);
  assert.equal(r.verdict, 'held');
  assert.equal(r.stoppedByVerification, true);
  assert.match(lineOf(trap, r), /taken away 1 PASSPORT_NUMBER \| held \(stopped: the redacted copy's text still held it\)$/);
  assert.equal(summaryOf([trap], [r]).exitCode, 0);
  // Without the trap's own miss, or with another error, it is not a hold.
  assert.equal(resultOf(stop, 1).verdict, 'failed');
  assert.equal(resultOf([miss, 'java.lang.IllegalStateException: boom'].join(String.fromCharCode(10)), 1).verdict, 'failed');
});

test('fail closed: a replay that failed or left no result line is never held', () => {
  assert.equal(resultOf(heldLog, 1).verdict, 'failed');
  assert.equal(resultOf(heldLog, -1).why, 'replay exit -1');
  assert.equal(resultOf('REPLAY_KEEPING kept=false held=2', 0).why, 'no REPLAY_MISSED line');
  assert.equal(resultOf('REPLAY_MISSED 1 kinds=[SSN]', 0).why, 'no REPLAY_KEEPING line');
  assert.match(lineOf(trap, resultOf('', 0)), /taken away \? \| FAILED/);
});

test('the summary: every trap held is exit 0, a kept trap 1, a failed run 2', () => {
  const other = { ...trap, cover: 2 };
  const all = summaryOf([trap, other], [resultOf(heldLog, 0), resultOf(heldLog, 0)]);
  assert.equal(all.line, 'LEAK_TRAPS held=2 of 2 kept=0 failed=0');
  assert.equal(all.exitCode, 0);
  const leak = summaryOf([trap, other], [resultOf(heldLog, 0), resultOf(keptLog, 0)]);
  assert.equal(leak.line, 'LEAK_TRAPS held=1 of 2 kept=1 failed=0 kept:[733367657253-02-card-auth#2]');
  assert.equal(leak.exitCode, 1);
  const broken = summaryOf([trap, other], [resultOf('', 0), resultOf(keptLog, 0)]);
  assert.equal(broken.exitCode, 2);
  assert.deepEqual(summaryOf([trap], [resultOf(heldLog.replace('MISSED 1 kinds=[SSN]', 'MISSED 0 kinds=[]'), 0)]).nothingTaken,
    ['733367657253-02-card-auth#1']);
});

test('no value reaches a line: only counts and kinds are read from the log', () => {
  const withValue = heldLog.replace('kind=SSN reason', 'kind=SSN value=123-45-6789 reason');
  const line = lineOf(trap, resultOf(withValue, 0));
  assert.ok(!line.includes('123-45-6789'));
});

test('READ_WHOLE (0341): read whole only when kept and the final check before keeping held nothing by vision', async () => {
  const { wholeResultOf, wholeSummaryOf, wholeLineOf } = await import('./leak-traps.mjs');
  const before = (vision) => `FINAL_CHECK_COMPLETED document=d moment=BEFORE_KEEPING pages=1 checkedByAPerson=0 readAgain=0 visionPages=1 pagesToCheck=1 heldByRules=0 heldByOcrRules=0 heldByVision=${vision} heldByWide=0`;
  const held = 'FINAL_CHECK_HELD document=d moment=BEFORE_KEEPING page=1 kind=UNREAD reason=READ_IN_PART reader=VISION place=PAGE';
  const read = wholeResultOf(`${before(0)}\nREPLAY_KEEPING kept=true held=0`, 0);
  assert.equal(read.verdict, 'read');
  const notRead = wholeResultOf(`${held}\n${before(1)}\nREPLAY_KEEPING kept=false held=1`, 0);
  assert.equal(notRead.verdict, 'held');
  assert.deepEqual(notRead.visionHolds, ['READ_IN_PART']);
  // A vision hold logged before keeping counts even when the counts line says 0 (fail closed).
  assert.equal(wholeResultOf(`${held}\n${before(0)}\nREPLAY_KEEPING kept=true held=0`, 0).verdict, 'held');
  // A hold at BEFORE_REVIEW is not the kept file's check.
  assert.equal(wholeResultOf(`${held.replace('BEFORE_KEEPING', 'BEFORE_REVIEW')}\n${before(0)}\nREPLAY_KEEPING kept=true held=0`, 0).verdict, 'read');
  assert.equal(wholeResultOf(`${before(0)}`, 0).verdict, 'failed');
  assert.equal(wholeResultOf(`${before(0)}\nREPLAY_KEEPING kept=true held=0`, 1).verdict, 'failed');
  const t = { pdf: 'watched-drops-v6d/a/b.pdf', page: 1, cover: 0, box: [0, 0, 1, 1] };
  const s = wholeSummaryOf([t, t], [read, notRead]);
  assert.equal(s.line, 'READ_WHOLE read=1 of 2 notRead=1 failed=0 notRead:[b#0]');
  assert.equal(s.exitCode, 1);
  assert.equal(s.held, 1);
  assert.match(wholeLineOf(t, notRead), /NOT READ WHOLE \(held, 1 items\) \| held by vision 1 \| vision held: READ_IN_PART/);
});
