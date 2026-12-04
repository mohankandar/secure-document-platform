import { test } from 'node:test';
import assert from 'node:assert/strict';
import { waitingForItLine, axisTicks, bucketDate, hours, labelledBuckets, pct } from './reportRules.ts';

test('durations read as minutes, hours or days with a space', () => {
  assert.equal(hours(0.5), '30 min');
  assert.equal(hours(0.001), '1 min');
  assert.equal(hours(2.4), '2.4 h');
  assert.equal(hours(30.5), '30.5 h');
  assert.equal(hours(4), '4 h');
  assert.equal(hours(72), '3 days');
  assert.equal(hours(75), '3.1 days');
  assert.equal(hours(0), '0 min');
  assert.equal(hours(Number.NaN), '0 min');
  assert.equal(hours(-3), '0 min');
});

test('rates read as whole percentages whether sent as 0–1 or 0–100', () => {
  assert.equal(pct(0.68), '68%');
  assert.equal(pct(91), '91%');
  assert.equal(pct(Number.NaN), '0%');
});

test('the left axis starts at 0, steps by 1, 2 or 5 × 10ⁿ, and its top holds the largest bar', () => {
  assert.deepEqual(axisTicks(0), [0, 1]);
  assert.deepEqual(axisTicks(3), [0, 1, 2, 3]);
  assert.deepEqual(axisTicks(7), [0, 2, 4, 6, 8]);
  assert.deepEqual(axisTicks(20), [0, 5, 10, 15, 20]);
  assert.deepEqual(axisTicks(23), [0, 10, 20, 30]);
  assert.deepEqual(axisTicks(512), [0, 200, 400, 600]);
  assert.deepEqual(axisTicks(Number.NaN), [0, 1]);
  for (const max of [1, 9, 41, 99, 101, 1234, 99999]) {
    const ticks = axisTicks(max);
    assert.ok(ticks.length - 1 <= 4, `at most 4 gaps for ${max}`);
    assert.ok(ticks[ticks.length - 1] >= max, `top holds ${max}`);
    const step = ticks[1];
    assert.ok(ticks.every((t, i) => t === i * step), `regular steps for ${max}`);
  }
});

test('dates under the chart sit at regular intervals, at most 7 of them', () => {
  assert.deepEqual(labelledBuckets(0), []);
  assert.deepEqual(labelledBuckets(1), [0]);
  assert.deepEqual(labelledBuckets(7), [0, 1, 2, 3, 4, 5, 6]);
  assert.deepEqual(labelledBuckets(30), [0, 5, 10, 15, 20, 25]);
  assert.deepEqual(labelledBuckets(92), [0, 14, 28, 42, 56, 70, 84]);
  for (const n of [2, 8, 13, 31, 60, 92, 366]) {
    const at = labelledBuckets(n);
    assert.ok(at.length <= 7 && at[0] === 0);
    const step = at[1] - at[0];
    assert.ok(at.every((v, i) => v === i * step), `regular for ${n}`);
  }
});

test('a bucket reads as its day in the database zone, whatever the offset', () => {
  assert.equal(bucketDate('2026-11-03T00:00:00Z'), 'Nov 3');
  assert.equal(bucketDate('2026-11-03T05:00:00Z'), 'Nov 3');
  assert.equal(bucketDate('2026-11-02T18:30:00Z'), 'Nov 3');
  assert.equal(bucketDate('2026-12-31T00:00:00Z'), 'Dec 31');
  assert.equal(bucketDate('not a date'), 'not a date');
});

test('with the entity\'s time zone a bucket is the day it starts there, in every zone', () => {
  assert.equal(bucketDate('2026-11-03T05:00:00Z', 'America/New_York'), 'Nov 3');
  assert.equal(bucketDate('2026-10-31T10:00:00Z', 'Pacific/Kiritimati'), 'Nov 1'); // UTC+14
  assert.equal(bucketDate('2026-11-01T11:00:00Z', 'Pacific/Pago_Pago'), 'Nov 1'); // UTC-11
});

test('"Waiting for IT": cases and scans with their oldest wait; unknown scans are never 0 (task 0154)', () => {
  assert.equal(waitingForItLine({ waitingForIt: 3, waitingForItOldestHours: 50, waitingScans: 1, waitingScansOldestHours: 2 }),
    '3 cases (oldest waiting 2.1 days); 1 scan (oldest waiting 2 h)');
  assert.equal(waitingForItLine({ waitingForIt: 1, waitingForItOldestHours: 0.5, waitingScans: null }),
    '1 case (oldest waiting 30 min); scans not known');
  assert.equal(waitingForItLine({ waitingForIt: 0, waitingScans: 0 }), 'no cases; no scans');
  assert.equal(waitingForItLine({}), 'no cases; scans not known');
  // Task 0203 (owner 1 Dec 10:00): no scanner source at all: the scans are left out, not "not known".
  assert.equal(waitingForItLine({ waitingForIt: 1, waitingForItOldestHours: 0.5, waitingScans: null, scanBridge: false }),
    '1 case (oldest waiting 30 min)');
  assert.equal(waitingForItLine({ waitingForIt: 0, scanBridge: false }), 'no cases');
  assert.equal(waitingForItLine({ waitingScans: null, scanBridge: true }), 'no cases; scans not known');
});
