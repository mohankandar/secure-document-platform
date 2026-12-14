import assert from 'node:assert/strict';
import { mkdtempSync, readdirSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { throughStore, visionKey, visionStore } from './vision-store.mjs';

const fresh = (text) => { const f = async () => { f.calls += 1; return text; }; f.calls = 0; return f; };

test('the key: the same picture, model, server and prompt give one key; any change gives another', () => {
  const a = visionKey(Buffer.from('png-1'), { model: 'm', url: 'u', prompt: 'p', params: { t: 0 } });
  assert.equal(a, visionKey(Buffer.from('png-1'), { model: 'm', url: 'u', prompt: 'p', params: { t: 0 } }));
  for (const other of [
    visionKey(Buffer.from('png-2'), { model: 'm', url: 'u', prompt: 'p', params: { t: 0 } }),
    visionKey(Buffer.from('png-1'), { model: 'm2', url: 'u', prompt: 'p', params: { t: 0 } }),
    visionKey(Buffer.from('png-1'), { model: 'm', url: 'u2', prompt: 'p', params: { t: 0 } }),
    visionKey(Buffer.from('png-1'), { model: 'm', url: 'u', prompt: 'p2', params: { t: 0 } }),
    visionKey(Buffer.from('png-1'), { model: 'm', url: 'u', prompt: 'p', params: { t: 1 } }),
  ]) assert.notEqual(a, other);
});

test('throughStore: a stored answer is reused byte for byte; a new key is read once and kept', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'vstore-'));
  try {
    const store = visionStore(dir);
    const read = fresh('line 1\nline 2');
    assert.deepEqual(await throughStore(store, 'k1', read), { text: 'line 1\nline 2', reused: false });
    assert.equal(read.calls, 1);
    const again = fresh('something else');
    assert.deepEqual(await throughStore(store, 'k1', again), { text: 'line 1\nline 2', reused: true });
    assert.equal(again.calls, 0, 'no fresh read for a stored key');
    assert.deepEqual(store.stats(), { reused: 1, fresh: 1 });
  } finally { rmSync(dir, { recursive: true, force: true }); }
});

test('the weekly fresh pass: every answer read again and the store refreshed', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'vstore-'));
  try {
    await throughStore(visionStore(dir), 'k1', fresh('old'));
    const refresh = visionStore(dir, { fresh: true });
    const read = fresh('new');
    assert.deepEqual(await throughStore(refresh, 'k1', read), { text: 'new', reused: false });
    assert.equal(read.calls, 1);
    assert.deepEqual(await throughStore(visionStore(dir), 'k1', fresh('x')), { text: 'new', reused: true });
  } finally { rmSync(dir, { recursive: true, force: true }); }
});

test('no store: every answer is read fresh (the old way)', async () => {
  const read = fresh('a');
  assert.deepEqual(await throughStore(null, 'k', read), { text: 'a', reused: false });
  assert.deepEqual(await throughStore(null, 'k', read), { text: 'a', reused: false });
  assert.equal(read.calls, 2);
});

test('a failed read keeps nothing', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'vstore-'));
  try {
    const store = visionStore(dir);
    await assert.rejects(throughStore(store, 'k', async () => { throw new Error('server 500'); }));
    assert.deepEqual(readdirSync(dir).filter((f) => !f.startsWith('.')), []);
  } finally { rmSync(dir, { recursive: true, force: true }); }
});
