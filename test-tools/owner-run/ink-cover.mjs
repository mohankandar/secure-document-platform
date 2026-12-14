/*
 * score-folder.mjs: is a must-not value covered on the exported copy? Measured on its ink, not on its OCR word box
 * (B, 6 Dec, design chat 13:46): the word box is taller than the ink, and a cover's empty margin from the value above
 * it (a straight box on a tilted line) touched only the empty top of the word box, which the old box share counted as
 * covered. CoverShare.java counts the value's ink pixels on the original and those a solid black area hides on each
 * page picture; wrongly covered when the copy hides at least INK_SHARE more of the ink than the original does (a cover
 * over one character of a value of up to 20). No ink found in the place: unknown, never kept.
 */
import { execFileSync } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
export const INK_SHARE = 0.05;

/** For each box: { ink, before, after } (ink pixels, of them hidden on the original, hidden on the copy). */
export function inkHidden(originalPng, copyPng, boxes) {
  if (!boxes.length) return [];
  const text = execFileSync('java', [join(here, 'CoverShare.java'), originalPng, copyPng, ...boxes.map((b) => b.join(','))], { encoding: 'utf8' });
  return text.trim().split(/\r?\n/).map((line) => {
    const [ink, before, after] = line.trim().split(/\s+/).map(Number);
    return { ink, before, after };
  });
}

/** 'wrongly covered', 'kept' or 'unknown' (no ink to measure). */
export function coverState({ ink, before, after }) {
  if (!(ink > 0)) return 'unknown';
  return (after - before) / ink >= INK_SHARE ? 'wrongly covered' : 'kept';
}
