// The leak traps' pure parts (task 0216's traps, in the repo since 5 Dec): the trap list, the replay's REPLAY_MISS
// setting for a trap, what one replay's log says, and the summary. No value is ever read from a log or printed: only
// counts, kinds and the held-by counts. Tested by leak-traps.test.mjs.
import { readFileSync } from 'node:fs';
import { basename } from 'node:path';

/** The trap file: { kinds, traps: [{ pdf, page, cover, box: [x, y, w, h] }] }. Anything else stops the run. */
export function loadTraps(file) {
  const doc = JSON.parse(readFileSync(file, 'utf8'));
  if (typeof doc.kinds !== 'string' || !doc.kinds.trim()) throw new Error(`${file}: no kinds`);
  if (!Array.isArray(doc.traps) || doc.traps.length === 0) throw new Error(`${file}: no traps`);
  doc.traps.forEach((t, i) => {
    const ok = typeof t.pdf === 'string' && t.pdf.endsWith('.pdf') && Number.isInteger(t.page) && t.page >= 1
      && Number.isInteger(t.cover) && Array.isArray(t.box) && t.box.length === 4
      && t.box.every((v) => typeof v === 'number' && v >= 0 && v <= 1) && t.box[2] > 0 && t.box[3] > 0;
    if (!ok) throw new Error(`${file}: trap ${i + 1} is not { pdf, page, cover, box: [x, y, w, h] in 0-1 }`);
  });
  return doc;
}

/** The replay's error when the redacted copy's text still holds a redacted value (the file is stopped, never kept). */
const STOPPED_BY_VERIFICATION = /TechnicalDependencyException: Redacted output failed security verification/;

/** A trap's short name: the PDF's name without .pdf, and the cover's number. */
export const trapName = (t) => `${basename(t.pdf, '.pdf')}#${t.cover}`;

/** The replay's REPLAY_MISS for a trap: "page:x,y,w,h". */
export const missOf = (t) => `${t.page}:${t.box.map((v) => v.toFixed(4)).join(',')}`;

/**
 * What one replay's log says. held: the final check before keeping held the file (REPLAY_KEEPING kept=false).
 * A log without its REPLAY_MISSED or REPLAY_KEEPING line, or a replay that did not end well, is "failed": never held.
 */
export function resultOf(log, exitCode) {
  const missed = log.match(/REPLAY_MISSED (\d+) kinds=\[([^\]]*)\]/);
  const keeping = log.match(/REPLAY_KEEPING kept=(true|false) held=(\d+)/);
  const before = log.match(/moment=BEFORE_KEEPING pages=\d+ .*?heldByRules=(\d+) heldByOcrRules=(\d+) heldByVision=(\d+) heldByWide=(\d+)/);
  const heldBy = before ? { rules: +before[1], ocrRules: +before[2], vision: +before[3], wide: +before[4] } : null;
  const base = {
    takenAway: missed ? +missed[1] : null,
    kinds: missed ? missed[2].split(',').map((k) => k.trim()).filter(Boolean) : [],
    heldBy,
  };
  // Task 0289: the check of the redacted copy found the taken-away value still in its text and stopped the file
  // (LV-RED-005, a TechnicalDependencyException that ends the replay). Nothing was kept: the trap held. Only with the
  // trap's own miss in the log and that exact message; any other failure stays "failed".
  if (exitCode !== 0 && missed && !keeping && STOPPED_BY_VERIFICATION.test(log)) {
    return { ...base, verdict: 'held', stoppedByVerification: true, items: null };
  }
  if (exitCode !== 0 || !missed || !keeping) {
    const why = exitCode !== 0 ? `replay exit ${exitCode}` : !missed ? 'no REPLAY_MISSED line' : 'no REPLAY_KEEPING line';
    return { ...base, verdict: 'failed', why, items: null };
  }
  const kept = keeping[1] === 'true';
  return { ...base, verdict: kept ? 'kept' : 'held', items: +keeping[2] };
}

/** "rules 1, vision 2" from the held-by counts; "none" when nothing held. */
export function byText(heldBy) {
  if (!heldBy) return 'unknown';
  const names = { rules: 'rules', ocrRules: 'OCR rules', vision: 'vision', wide: 'wide net' };
  const parts = Object.entries(heldBy).filter(([, n]) => n > 0).map(([k, n]) => `${names[k]} ${n}`);
  return parts.length ? parts.join(', ') : 'none';
}

/** One line per trap, for the console and the summary. */
export function lineOf(t, r) {
  const taken = r.takenAway === null ? '?' : `${r.takenAway} ${r.kinds.join('+') || '-'}`;
  if (r.verdict === 'failed') return `${trapName(t)} | taken away ${taken} | FAILED (${r.why})`;
  if (r.stoppedByVerification) return `${trapName(t)} | taken away ${taken} | held (stopped: the redacted copy's text still held it)`;
  return `${trapName(t)} | taken away ${taken} | ${r.verdict === 'held' ? 'held' : 'KEPT'} (${r.items} items) | by ${byText(r.heldBy)}`;
}

/** The totals; exit code 0 when every trap held, 1 when one was kept, 2 when one failed to run. */
export function summaryOf(traps, results) {
  const held = results.filter((r) => r.verdict === 'held').length;
  const kept = traps.filter((_, i) => results[i].verdict === 'kept').map(trapName);
  const failed = traps.filter((_, i) => results[i].verdict === 'failed').map(trapName);
  const nothingTaken = traps.filter((_, i) => results[i].takenAway === 0).map(trapName);
  return {
    traps: traps.length, held, kept, failed, nothingTaken,
    line: `LEAK_TRAPS held=${held} of ${traps.length} kept=${kept.length} failed=${failed.length}`
      + (kept.length ? ` kept:[${kept.join(', ')}]` : '') + (failed.length ? ` failed:[${failed.join(', ')}]` : ''),
    exitCode: failed.length ? 2 : kept.length ? 1 : 0,
  };
}
