/*
 * Turned covers (T37, design chat 14 Dec 20:43, C 20:44): a card number printed along a slope is burned along it, but the
 * finding (and the trace's cover line) keeps only the cover's upright box. A must-not value beside the card (its expiry)
 * lies inside that upright box without being under the burn, and the scorer called it wrongly covered.
 * The fix measures the burn itself: for a must-not value scored "wrongly covered" whose place a turned cover's upright box
 * touches, the value's ink is counted on the original and on the delivered page picture (CoverShare: ink under a solid
 * black area), as score-folder does. Kept only when the ink says kept; no ink to measure keeps "wrongly covered"
 * (fail closed). Upright covers are never judged again: their box is their burn.
 */
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { coverState, inkHidden } from './ink-cover.mjs';

/** The turned covers of a page trace: [{ box, kind, moment }] (redaction.targets sections with turned: true). */
export function turnedCoversOf(traceMd) {
  const out = [];
  for (const section of String(traceMd ?? '').split(/^## /m).slice(1)) {
    if (!/^redaction\.targets\b/.test(section)) continue;
    const field = (k) => (section.match(new RegExp(`^- \\*\\*${k}\\*\\*: (.*)$`, 'm')) ?? [])[1]?.trim() ?? null;
    if (field('turned') !== 'true') continue;
    const nums = (field('box') ?? '').match(/-?\d+(\.\d+)?(e-?\d+)?/gi)?.map(Number) ?? [];
    if (nums.length === 4) out.push({ box: nums, kind: field('kind'), moment: field('moment') });
  }
  return out;
}

const overlaps = (a, b) => a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];

/**
 * Judges again, by ink, each "wrongly covered" must-not value that a turned cover's upright box touches.
 * @param proposed  the as-proposed scorecard (changed in place)
 * @param runDir    the round's folder (read/original and read/as-proposed pictures)
 * @param traceDir  the round's trace folder
 * @param measure   (originalPng, copyPng, boxes) => [{ink, before, after}] (inkHidden; replaced in tests)
 * @returns [{ file, page, what, before, after, ink }]
 */
export function rejudgeTurnedCovers(proposed, runDir, traceDir, measure = inkHidden) {
  const changes = [];
  if (!traceDir || !existsSync(traceDir)) return changes;
  const installed = readdirSync(traceDir).filter((d) => d.startsWith('installed_'));
  const traceOf = (file, page) => {
    for (const d of installed) { const t = join(traceDir, d, file, `page-${page}`, 'trace.md'); if (existsSync(t)) return readFileSync(t, 'utf8'); }
    return null;
  };
  const picture = (side, file, page) => {
    const base = join(runDir, 'read', side);
    if (!existsSync(base)) return null;
    const find = (dir, depth) => {
      for (const e of readdirSync(dir, { withFileTypes: true })) {
        if (!e.isDirectory()) continue;
        const p = join(dir, e.name);
        if (e.name === file) { const png = join(p, `page-${page}.png`); return existsSync(png) ? png : null; }
        if (depth > 0) { const r = find(p, depth - 1); if (r) return r; }
      }
      return null;
    };
    return find(base, 3);
  };
  for (const f of proposed?.files ?? []) {
    for (const m of f.v6?.mustNot ?? []) {
      if (m.state !== 'wrongly covered' || !m.box) continue;
      const turned = turnedCoversOf(traceOf(f.file, m.page)).filter((c) => overlaps(c.box, m.box));
      if (!turned.length) continue;
      const original = picture('original', f.file, m.page);
      const copy = picture('as-proposed', f.file, m.page);
      if (!original || !copy) { m.turnedCover = { judged: 'no picture', scorer: m.state }; continue; }
      const [ink] = measure(original, copy, [m.box]);
      const state = coverState(ink);
      m.turnedCover = { scorer: m.state, byInk: state, ink };
      if (state === 'kept') {
        changes.push({ file: f.file, page: m.page, what: m.what, before: m.state, after: 'kept', ink });
        m.state = 'kept';
      }
    }
  }
  return changes;
}
