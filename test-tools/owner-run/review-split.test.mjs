import { test } from 'node:test';
import assert from 'node:assert/strict';
import { reviewSplit, splitLine } from './review-split.mjs';

const U = [{ file: 'a.pdf', page: 1, box: [0.3, 0.4, 0.2, 0.02] }];
const held = (file, page, box) => ({ toPerson: true, file, page, box });
const c = (name, findings, extra = {}) => ({ name, inReview: true, fieldHeld: false, findings, ...extra });

test('held only on an unreadable value: true review', () => {
  const s = reviewSplit([c('ts1w-01', [held('a.pdf', 1, [0.31, 0.4, 0.1, 0.02])])], U);
  assert.equal(s.trueReview, 1);
  assert.equal(s.systemReview, 0);
  assert.deepEqual(s.trueCases, ['ts1w-01']);
});

test('one more held item that is readable: system review', () => {
  const s = reviewSplit([c('x', [held('a.pdf', 1, [0.31, 0.4, 0.1, 0.02]), held('a.pdf', 1, [0.7, 0.8, 0.1, 0.02])])], U);
  assert.equal(s.systemReview, 1);
});

test('same place on another page or file: system review', () => {
  assert.equal(reviewSplit([c('x', [held('a.pdf', 2, [0.31, 0.4, 0.1, 0.02])])], U).systemReview, 1);
  assert.equal(reviewSplit([c('x', [held('b.pdf', 1, [0.31, 0.4, 0.1, 0.02])])], U).systemReview, 1);
});

test('when in doubt, system review: no box, no held item, or the field check holds too', () => {
  assert.equal(reviewSplit([c('x', [held('a.pdf', 1, undefined)])], U).systemReview, 1);
  assert.equal(reviewSplit([c('x', [])], U).systemReview, 1);
  assert.equal(reviewSplit([c('x', [held('a.pdf', 1, [0.31, 0.4, 0.1, 0.02])], { fieldHeld: true })], U).systemReview, 1);
});

test('cases not in Review count only in the total; the percent is system review of all cases, per era too', () => {
  const cases = [c('ts1w-01', [held('a.pdf', 1, [0.31, 0.4, 0.1, 0.02])]), c('ts1w-02', []),
    { name: 'ts1w-03', inReview: false, findings: [] }, { name: 'ts1w-04', inReview: false, findings: [] }];
  const era = (n) => (n === 'ts1w-01' || n === 'ts1w-03' ? '1975-1989' : '2006-2026');
  const s = reviewSplit(cases, U, era);
  assert.deepEqual([s.cases, s.review, s.trueReview, s.systemReview, s.systemPercent], [4, 2, 1, 1, 25]);
  assert.deepEqual(s.byEra['1975-1989'], { cases: 2, review: 1, trueReview: 1, systemReview: 0, systemPercent: 0 });
  assert.deepEqual(s.byEra['2006-2026'], { cases: 2, review: 1, trueReview: 0, systemReview: 1, systemPercent: 50 });
  assert.match(splitLine(s), /system review 1 of 4 = 250 per 1,000 \(target at most 30\)/i);
  assert.match(splitLine(s), /true review 1 = 250 per 1,000 \(not counted\)/);
});

test('no unreadable places (an older set): every Review case is system review', () => {
  const s = reviewSplit([c('x', [held('a.pdf', 1, [0.31, 0.4, 0.1, 0.02])])], []);
  assert.equal(s.systemReview, 1);
  assert.equal(s.trueReview, 0);
});

test('0331: per 1,000 contracts, rounded to whole contracts; the target is 30 (3 %)', () => {
  const cases = [c('x', []), ...Array.from({ length: 59 }, (_, i) => ({ name: `n${i}`, inReview: false, findings: [] }))];
  const s = reviewSplit(cases, []);
  assert.deepEqual([s.systemPerThousand, s.truePerThousand, s.stoppedPerThousand], [17, 0, 0]);
  assert.equal(s.withinTarget, true);
  const s2 = reviewSplit([c('a', []), c('b', []), ...Array.from({ length: 58 }, (_, i) => ({ name: `n${i}`, inReview: false, findings: [] }))], []);
  assert.equal(s2.systemPerThousand, 33);
  assert.equal(s2.withinTarget, false);
});

test('0331 (design chat 11 Dec 20:22): a case stopped for a person is counted apart, never as system review', () => {
  const cases = [{ name: 's', inReview: false, stopped: true, findings: [] }, { name: 'r', inReview: true, stopped: true, findings: [] },
    c('x', []), { name: 'ok', inReview: false, findings: [] }];
  const s = reviewSplit(cases, []);
  assert.deepEqual([s.cases, s.stopped, s.review, s.systemReview], [4, 2, 1, 1]);
  assert.equal(s.stoppedPerThousand, 500);
  assert.match(splitLine(s), /stopped: IT 2 = 500 per 1,000/);
});
