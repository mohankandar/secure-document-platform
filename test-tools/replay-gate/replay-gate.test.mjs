import { test } from 'node:test';
import assert from 'node:assert/strict';
import { listDone, shares, workerCount } from './replay-gate.mjs';

test('the files are dealt out in turn, so every share gets long and short files and none is lost', () => {
  const list = ['a\t1\tx', 'b\t1\tx', 'c\t1,2\tx', 'd\t1\tx', 'e\t1\tx'].join('\n') + '\n';
  const parts = shares(list, 2);
  assert.deepEqual(parts, ['a\t1\tx\nc\t1,2\tx\ne\t1\tx\n', 'b\t1\tx\nd\t1\tx\n']);
  const back = parts.flatMap((p) => p.split('\n').filter(Boolean)).sort();
  assert.deepEqual(back, ['a\t1\tx', 'b\t1\tx', 'c\t1,2\tx', 'd\t1\tx', 'e\t1\tx']);
});

test('there are never more shares than files, so no JVM starts with an empty list', () => {
  assert.equal(shares('a\t1\tx\nb\t1\tx\n', 8).length, 2);
  assert.equal(shares('\n\n', 4).length, 0);
});

test('the number of JVMs is a whole number from 1 to 16; anything else is refused', () => {
  assert.equal(workerCount('1'), 1);
  assert.equal(workerCount('8'), 8);
  for (const bad of ['0', '17', '2.5', 'eight', '', undefined]) assert.throws(() => workerCount(bad), /--workers/);
});

test('the shares\' done lines add up; a share with no done line means the run did not finish', () => {
  const logs = ['x\nREPLAY_LIST_DONE files=3 stopped=1 failed=0\n', 'REPLAY_LIST_DONE files=2 stopped=0 failed=1'];
  assert.deepEqual(listDone(logs), { files: 5, stopped: 1, failed: 1 });
  assert.equal(listDone([logs[0], 'REPLAY_WORKER_FAILED java.lang.OutOfMemoryError']), null);
});
