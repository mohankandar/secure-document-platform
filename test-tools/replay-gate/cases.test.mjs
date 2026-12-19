// Tests for the replay gate's case set (node --test test-tools/replay-gate/cases.test.mjs). Made-up folders.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { corpusCases, loadCorpus } from './cases.mjs';

function world() {
  const root = mkdtempSync(join(tmpdir(), 'replay-gate-'));
  const put = (path, text = '{}') => {
    mkdirSync(join(root, path, '..'), { recursive: true });
    writeFileSync(join(root, path), text);
  };
  put('pdfs/set-a/c1/one.pdf', '%PDF');
  put('pdfs/set-a/c2/two.pdf', '%PDF');
  put('pdfs/set-a/c3/two.pdf', '%PDF');
  put('pdfs/set-b/c1/one.pdf', '%PDF');
  put('run1/installed_x/one.pdf/page-1/trace.json');
  put('run1/installed_x/one.pdf/page-2/trace.json');
  put('run1/installed_y/two.pdf/page-1/trace.json');
  put('run2/installed_z/one.pdf/page-3/trace.json');
  put('bundle/three.pdf/page-1/trace.json');
  put('pdfs/set-c/three.pdf', '%PDF');
  return root;
}

test('each traced file is found in its own set folder, with its pages and recorded answers', () => {
  const root = world();
  const { cases, refused } = corpusCases({ runs: [{ trace: join(root, 'run1'), pdfs: 'set-a' }] }, join(root, 'pdfs'));
  assert.deepEqual(cases.map((c) => [c.pdf, c.pages]), [['set-a/c1/one.pdf', [1, 2]]]);
  assert.equal(cases[0].answers, join(root, 'run1', 'installed_x', 'one.pdf'));
  assert.deepEqual(refused, ['two.pdf: 2 matches in set-a'], 'a name found twice is refused, never guessed');
});

test('a file traced by two runs is replayed once, from the first run', () => {
  const root = world();
  const { cases } = corpusCases({ runs: [{ trace: join(root, 'run1'), pdfs: 'set-b' }, { trace: join(root, 'run2'), pdfs: 'set-b' }] }, join(root, 'pdfs'));
  assert.deepEqual(cases.map((c) => [c.pdf, c.pages]), [['set-b/c1/one.pdf', [1, 2]]]);
});

test('a listed file joins the set; a missing PDF or answers folder is refused', () => {
  const root = world();
  const { cases, refused } = corpusCases({ runs: [], files: [
    { pdf: 'set-c/three.pdf', answers: join(root, 'bundle', 'three.pdf'), pages: [1] },
    { pdf: 'set-c/gone.pdf', answers: join(root, 'bundle', 'three.pdf'), pages: [1] },
    { pdf: 'set-c/three.pdf', answers: join(root, 'nowhere'), pages: [1] },
  ] }, join(root, 'pdfs'));
  assert.deepEqual(cases.map((c) => c.pdf), ['set-c/three.pdf']);
  assert.deepEqual(refused, ['set-c/gone.pdf: not in the test PDFs']);
});

test('a malformed corpus stops before anything runs', () => {
  const root = world();
  writeFileSync(join(root, 'bad.json'), JSON.stringify({ runs: [{ trace: 'x' }] }));
  assert.throws(() => loadCorpus(join(root, 'bad.json')), /runs as \{ trace, pdfs \}/);
});
