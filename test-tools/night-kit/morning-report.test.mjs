// Task 0299: tests for the morning report and the hardware sampler. Made-up rows only.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { readGuide, stageTimes, hardware, render, GUIDE } from './morning-report.mjs';
import { parseGpu, modelsInVram } from './hw-sample.mjs';
import { reconcile } from './buckets.mjs';

test('the product\'s code list is read: title, who acts, what to do', () => {
  const g = readGuide(readFileSync(GUIDE, 'utf8'));
  assert.ok(g.size > 100);
  assert.equal(g.get('LV-PRC-005').title, 'Text reader not available');
  assert.ok(g.get('LV-INT-030').whatToDo.length > 10);
});

test('stage work time is summed from CASE_FINISHED lines; cases timed elsewhere are counted apart', () => {
  const s = stageTimes([
    'x CASE_FINISHED case=a outcome=EXPORTED documents=2 pages=4 time=TEXT:wait=5ms/work=60000ms,FIND:wait=1ms/work=120000ms reasons=',
    'x CASE_FINISHED case=b outcome=REVIEW documents=1 pages=1 time=TEXT:wait=0ms/work=60000ms reasons=',
    'x CASE_FINISHED case=c outcome=STOPPED documents=1 pages=1 time=not-on-this-server reasons=',
    'x PIPELINE_STATUS something',
  ].join('\n'));
  assert.deepEqual(s, { cases: 3, notHere: 1, work: { TEXT: 120000, FIND: 120000 } });
});

test('GPU or CPU: a model in GPU memory means GPU; none in any sample means CPU', () => {
  assert.match(hardware(['{"gpuUtil":0,"modelsInVram":0}', '{"gpuUtil":null,"modelsInVram":0}', '']), /^CPU/);
  assert.match(hardware(['{"gpuUtil":80,"modelsInVram":2}', '{"gpuUtil":0,"modelsInVram":2}']), /^GPU .*at most 80 %/);
  assert.equal(hardware([]), 'not sampled');
  assert.deepEqual(parseGpu('37, 10240\n'), { gpuUtil: 37, gpuMemMb: 10240 });
  assert.equal(parseGpu(''), null);
  assert.deepEqual(modelsInVram({ models: [{ size_vram: 5 }, { size_vram: 0 }] }), { modelsLoaded: 2, modelsInVram: 1 });
});

test('the report: counts, the reasons with what to do, the one-click retry line, time per 100 documents', () => {
  const db = { observations: [], packages: [], documents: [], jobs: [], exports: [], incidents: [], jobDoubles: 0 };
  const drops = [];
  for (let i = 1; i <= 4; i++) {
    const files = ['a.pdf', 'b.pdf'];
    drops.push({ case: `c${i}`, reference: `installed/c${i}`, files, droppedAt: '2026-12-09T01:00:00.000Z' });
    db.observations.push({ reference: `installed/c${i}`, status: 'ACCEPTED', packageId: `p${i}` });
    db.packages.push({ id: `p${i}`, status: i < 3 ? 'COMPLETED' : 'FAILED' });
    for (const f of files) db.documents.push({ packageId: `p${i}`, fileName: f });
    if (i < 3) db.exports.push({ packageId: `p${i}`, cycle: 1 });
    else db.jobs.push({ packageId: `p${i}`, status: 'NEEDS_IT', lvCode: 'LV-PRC-012', updatedAt: '1' });
  }
  const r = { ...reconcile(drops, db), timing: { pages: 16, lastJobDone: '2026-12-09 01:40:00+00' } };
  const text = render({ r, drops: { night: 'n1', started: '2026-12-09T01:00:00.000Z', drops }, stages: null, hw: 'CPU (test)',
    // A made-up list: LV-PRC-012 comes with task 0297, not on this branch's base.
    guide: new Map([['LV-PRC-012', { title: 'Text reader too busy', whoActs: 'IT Admin', whatToDo: 'Retry from Support.' }]]) });
  assert.match(text, /Every document is accounted for/);
  assert.match(text, /\| Delivered \| 4 \|/);
  assert.match(text, /\| Stopped \| 4 \|/);
  assert.match(text, /stopped: LV-PRC-012 Text reader too busy \| 2 \| 4 \| IT Admin \|/);
  assert.match(text, /Retry 2 cases stopped as too busy since 2026-12-09T01:00:00.000Z/);
  assert.match(text, /First drop to last stage job done: 40 min/);
  assert.match(text, /Per 100 documents: 500 min; per 100 pages: 250 min/);
  assert.match(text, /AI ran on: CPU \(test\)/);
});

test('task 0307: the report counts live and migration apart, and says how many cases routing skipped', () => {
  const drops = [];
  const db = { observations: [], packages: [], documents: [], jobs: [], exports: [], incidents: [], jobDoubles: 0, routingSkipped: 1 };
  for (let i = 1; i <= 3; i++) {
    drops.push({ case: `c${i}`, reference: `installed/c${i}`, files: ['a.pdf'] });
    db.observations.push({ reference: `installed/c${i}`, status: 'ACCEPTED', packageId: `p${i}` });
    db.packages.push({ id: `p${i}`, status: 'COMPLETED', intakeType: i === 1 ? 'LIVE' : 'MIGRATION' });
    db.documents.push({ packageId: `p${i}`, fileName: 'a.pdf' });
    db.exports.push({ packageId: `p${i}`, cycle: 1 });
  }
  const text = render({ r: { ...reconcile(drops, db), timing: null }, drops: { night: 'n1', drops }, stages: null, hw: 'not sampled', guide: new Map() });
  assert.match(text, /## Live and migration/);
  assert.match(text, /\| \| Live \| Migration \|/);
  assert.match(text, /\| Delivered \| 1 \| 2 \|/);
  assert.match(text, /Routing skipped: migration, for 1 case \(/);
  const old = render({ r: { ...reconcile(drops, { ...db, packages: db.packages.map(({ intakeType, ...p }) => p) }), timing: null },
    drops: { night: 'n1', drops }, stages: null, hw: 'not sampled', guide: new Map() });
  assert.doesNotMatch(old, /Live and migration/, 'an app without the type: the report as before');
});

test('an unreconciled night says so first', () => {
  const r = { ...reconcile([{ case: 'c1', reference: 'installed/c1', files: ['a.pdf'] }], { observations: [], packages: [], documents: [], jobs: [], exports: [], incidents: [], jobDoubles: 0 }), timing: null };
  const text = render({ r, drops: { night: 'n1', drops: [] }, stages: null, hw: 'not sampled', guide: new Map() });
  assert.match(text.split('\n')[2], /NOT RECONCILED: 1 documents unaccounted/);
});
