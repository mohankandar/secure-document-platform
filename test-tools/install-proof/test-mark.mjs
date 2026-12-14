/**
 * Task 0282: whether a PDF carries the licence-for-tests mark (task 0057: "TEST – NOT FOR PRODUCTION USE", drawn, and the
 * NonProduction flag in the file's information). The flag is the readable part. LexaVault's PDF library keeps it in a
 * compressed object stream, so every stream is inflated and looked through as well as the plain text.
 */
import { readFileSync } from 'node:fs';
import { constants, inflateSync } from 'node:zlib';

export function markedBytes(bytes) {
  const text = bytes.toString('latin1');
  if (text.includes('/NonProduction')) return true;
  const start = /stream\r?\n/g;
  for (let m; (m = start.exec(text));) {
    if (text.slice(m.index - 3, m.index) === 'end') continue;
    const from = m.index + m[0].length;
    const to = text.indexOf('endstream', from);
    if (to < 0) break;
    try {
      if (inflateSync(bytes.subarray(from, to), { finishFlush: constants.Z_SYNC_FLUSH }).toString('latin1').includes('/NonProduction')) return true;
    } catch { /* not a compressed stream */ }
    start.lastIndex = to;
  }
  return false;
}

export const testMarked = (file) => markedBytes(readFileSync(file));
