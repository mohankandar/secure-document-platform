import { test } from 'node:test';
import assert from 'node:assert/strict';
import { speedMarkdown, speedOf, unionLength } from './speed.mjs';

const line = (time, message, extra = {}) => JSON.stringify({ '@timestamp': `2026-12-04T10:00:${time}.000-05:00`, message, ...extra });

test('the union of intervals counts overlapping time once', () => {
  assert.equal(unionLength([[0, 10], [5, 15], [20, 25]]), 20);
  assert.equal(unionLength([]), 0);
});

test('a round: AI calls summed and on the wall clock, within the round only, the final check apart from redaction', () => {
  const before = { set: 'v6d', round: 'r', commit: 'c', timing: { roundSeconds: 40, stages: [{ stage: 'FIND', waiting: 7 }] } };
  const drops = [{ packageId: 'p1', settledAt: Date.parse('2026-12-04T10:00:40.000-05:00') }, { name: 'not taken' }];
  const log = [
    line('00', 'PACKAGE_PROCESSING_LEASE_ACQUIRED package=p1', { packageId: 'p1' }),
    line('05', 'DOCUMENT_EXTRACTION_COMPLETED document=d1 package=p1 pages=2 nativePages=1 ocrPages=1 chars=9 durationMs=3000', { packageId: 'p1' }),
    line('20', 'AI analysis completed', { eventName: 'AI_ANALYSIS_COMPLETED', durationMs: '10000', packageId: 'p1' }),
    line('25', 'VISION_PAGE_READ document=d1 page=1 items=1 durationMs=10000'),
    line('35', 'FINAL_CHECK_COMPLETED document=d1 moment=BEFORE_KEEPING pages=2 visionPages=1 durationMs=4000'),
    line('36', 'DOCUMENT_REDACTION_COMPLETED document=d1 package=p1 durationMs=6000'),
    line('50', 'AI analysis completed', { eventName: 'AI_ANALYSIS_COMPLETED', durationMs: '5000' }),
    'not json',
  ].join('\n');
  const s = speedOf(before, drops, log);
  assert.equal(s.cases, 1);
  assert.equal(s.perCase, 40);
  assert.equal(s.caseMedian, 40);
  assert.deepEqual(s.kinds.aiText, { n: 1, sum: 10, wall: 10 }, 'the call after the round is left out');
  assert.deepEqual(s.kinds.vision, { n: 1, sum: 10, wall: 10 });
  assert.deepEqual(s.kinds.finalCheckVision, { n: 1, sum: 4, wall: 4 });
  assert.deepEqual(s.kinds.redactRest, { n: 1, sum: 2, wall: 2 }, 'redaction less its final check');
  assert.equal(s.anyAiWall, 19, 'text 10-20 and vision 15-25 overlap; the final check 31-35');
  assert.equal(s.anyAiShare, 48);
  assert.equal(s.ocrPages, 1);
  assert.equal(s.waiting.FIND, 7);
  const md = speedMarkdown([s]);
  assert.match(md, /\| Any AI call going on \(s of the round, %\) \| 19 \(48%\) \|/);
  assert.match(md, /\| AI text calls: n; summed \/ wall \(s\) \| 1; 10 \/ 10 \|/);
});
