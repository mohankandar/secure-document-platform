/**
 * Owner 14 Dec 15:52 (B3 option A): the scorer's vision answers kept across runs, keyed by the picture's bytes, the
 * vision model, its server and the prompt with its settings. Test scorer only, never the product.
 *
 * Why it is safe now (it was left out of 0171's cache, because the model once answered differently for the same
 * picture): on a7-a10's saved reads every picture read twice got a byte-identical answer, and the bar (item lists
 * identical with and without the store, on a7-a10) was met before this was made the default for --fast-score.
 * A full fresh read once a week (--fresh-vision) reads every picture again and refreshes the store, to catch drift.
 */
import { existsSync, mkdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { keyOf } from './scorer-cache.mjs';

/** The key of one vision read: the picture's bytes plus everything else the answer depends on. */
export function visionKey(png, { model, url, prompt, params }) {
  return keyOf('vision', png, model, url, prompt, JSON.stringify(params));
}

/** A store of answers in a folder, one file per key. {fresh: true}: never reuse (the weekly pass), only keep. */
export function visionStore(dir, { fresh = false } = {}) {
  let reused = 0;
  let read = 0;
  const file = (key) => join(dir, key.slice(0, 2), `${key}.txt`);
  return {
    get(key) {
      if (fresh || !existsSync(file(key))) return null;
      reused += 1;
      return readFileSync(file(key), 'utf8');
    },
    put(key, text) {
      read += 1;
      mkdirSync(join(dir, key.slice(0, 2)), { recursive: true });
      const tmp = `${file(key)}.${process.pid}.tmp`;
      writeFileSync(tmp, text);
      renameSync(tmp, file(key));
    },
    stats: () => ({ reused, fresh: read }),
  };
}

/** The answer for a key: from the store when kept there, else read fresh and kept. No store: read fresh. */
export async function throughStore(store, key, readFresh) {
  const kept = store?.get(key);
  if (kept != null) return { text: kept, reused: true };
  const text = await readFresh();
  store?.put(key, text);
  return { text, reused: false };
}
