/**
 * Speed of a benchmark round, from what owner-run saved in its run folder (logs\app.log, drops.json,
 * score-before-review.json); no app, no database. Design chat 4 Dec 17:15: the round-8 speed numbers per set, so
 * round 9's performance work starts from data.
 *
 *   node test-tools/owner-run/speed.mjs <run folder> <run folder> ...
 *
 * For each kind of work the app logs with its duration, the summed time and the wall-clock time it was going on (the
 * union of its intervals), within the round (first case taken to last job done, the scorecard's roundSeconds):
 * the AI text calls (AI_ANALYSIS_COMPLETED), the vision page reads (VISION_PAGE_READ), the final check before keeping
 * (FINAL_CHECK_COMPLETED; with its vision pages apart), the text step with OCR (DOCUMENT_EXTRACTION_COMPLETED) and the
 * rest of the redaction step (DOCUMENT_REDACTION_COMPLETED less its final check). "Any AI" is the wall-clock time at
 * least one AI call was going on. The find step's own durationMs is not used: on staged runs it times only the step
 * that joins a document's page batches. OCR inside the find step and the final check is not logged apart.
 * Counts and times only; never a value.
 */
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const num = (s, k) => { const m = s.match(new RegExp(`\\b${k}=(\\d+)`)); return m ? Number(m[1]) : null; };
const at = (xs, p) => { if (!xs.length) return null; const a = [...xs].sort((x, y) => x - y); return a[Math.min(a.length - 1, Math.floor(p * a.length))]; };
const sec = (ms) => Math.round(ms / 1000);

/** The length of the union of [start, end] intervals. */
export function unionLength(intervals) {
  let total = 0, s = null, e = null;
  for (const [x, y] of [...intervals].sort((a, b) => a[0] - b[0])) {
    if (s === null || x > e) { if (s !== null) total += e - s; s = x; e = y; } else e = Math.max(e, y);
  }
  return s === null ? total : total + (e - s);
}

/** A round's speed from its scorecard (before review), its drops and its app log (JSON lines). */
export function speedOf(before, drops, log) {
  const lines = String(log ?? '').split('\n').filter(Boolean).map((l) => { try { return JSON.parse(l); } catch { return null; } }).filter(Boolean);
  const work = { aiText: [], vision: [], finalCheck: [], finalCheckVision: [], text: [], redactRest: [] };
  const firstOf = new Map();
  const checkOf = new Map();
  const counts = { aiTextCalls: 0, visionPages: 0, finalCheckVisionPages: 0, ocrPages: 0, nativePages: 0, slowRequests: 0 };
  let start = Infinity;
  for (const l of lines) {
    const t = Date.parse(l['@timestamp']);
    const m = String(l.message ?? '');
    if (l.packageId && !(firstOf.get(l.packageId) <= t)) firstOf.set(l.packageId, t);
    if (m.startsWith('PACKAGE_PROCESSING_LEASE_ACQUIRED')) start = Math.min(start, t);
    const ending = (d) => [t - d, t];
    if (l.eventName === 'AI_ANALYSIS_COMPLETED') { work.aiText.push(ending(Number(l.durationMs))); counts.aiTextCalls++; }
    else if (m.startsWith('VISION_PAGE_READ')) { work.vision.push(ending(num(m, 'durationMs'))); counts.visionPages++; }
    else if (m.startsWith('FINAL_CHECK_COMPLETED')) {
      const d = num(m, 'durationMs'), v = num(m, 'visionPages') ?? 0;
      work.finalCheck.push(ending(d));
      if (v > 0) work.finalCheckVision.push(ending(d));
      counts.finalCheckVisionPages += v;
      checkOf.set(m.match(/document=(\S+)/)?.[1], d);
    } else if (m.startsWith('DOCUMENT_EXTRACTION_COMPLETED')) {
      work.text.push(ending(num(m, 'durationMs')));
      counts.ocrPages += num(m, 'ocrPages') ?? 0;
      counts.nativePages += num(m, 'nativePages') ?? 0;
    } else if (m.startsWith('DOCUMENT_REDACTION_COMPLETED')) {
      const d = num(m, 'durationMs');
      const rest = Math.max(0, d - (checkOf.get(m.match(/document=(\S+)/)?.[1]) ?? 0));
      work.redactRest.push([t - d, t - d + rest]);
    } else if (m.startsWith('AI_REQUEST_SLOW')) counts.slowRequests++;
  }
  const roundSeconds = before?.timing?.roundSeconds ?? null;
  const end = roundSeconds === null || start === Infinity ? Infinity : start + roundSeconds * 1000;
  const within = (iv) => iv.map(([a, b]) => [Math.max(a, start), Math.min(b, end)]).filter(([a, b]) => b > a);
  const kinds = Object.fromEntries(Object.entries(work).map(([k, iv]) => {
    const w = within(iv);
    return [k, { n: w.length, sum: sec(w.reduce((n, [a, b]) => n + (b - a), 0)), wall: sec(unionLength(w)) }];
  }));
  const anyAi = unionLength(within([...work.aiText, ...work.vision, ...work.finalCheckVision]));
  const cases = (drops ?? []).filter((d) => d.packageId);
  const caseSeconds = cases.filter((d) => firstOf.has(d.packageId) && d.settledAt).map((d) => (d.settledAt - firstOf.get(d.packageId)) / 1000);
  return {
    set: before?.set ?? '?', round: before?.round ?? '?', commit: before?.commit ?? '?', cases: cases.length, roundSeconds,
    perCase: roundSeconds === null || !cases.length ? null : Math.round((roundSeconds / cases.length) * 10) / 10,
    caseMedian: caseSeconds.length ? Math.round(at(caseSeconds, 0.5)) : null,
    caseMax: caseSeconds.length ? Math.round(Math.max(...caseSeconds)) : null,
    ...counts, aiTextCalls: kinds.aiText.n, visionPages: kinds.vision.n, kinds, anyAiWall: sec(anyAi),
    anyAiShare: roundSeconds ? Math.round((anyAi / (roundSeconds * 1000)) * 100) : null,
    waiting: Object.fromEntries((before?.timing?.stages ?? []).map((s) => [s.stage, s.waiting])),
  };
}

/** Rounds' speed as a Markdown table, one column per round. */
export function speedMarkdown(rows) {
  const k = (name, f) => [name, ...rows.map((r) => f(r) ?? '-')];
  const both = (key) => (r) => `${r.kinds[key].sum} / ${r.kinds[key].wall}`;
  const table = [
    k('Set', (r) => r.set), k('Round', (r) => r.round), k('Cases', (r) => r.cases),
    k('Round (s, first case taken to last job done)', (r) => r.roundSeconds), k('Round per case (s)', (r) => r.perCase),
    k('A case, taken to settled (s, median / max)', (r) => `${r.caseMedian} / ${r.caseMax}`),
    k('Any AI call going on (s of the round, %)', (r) => `${r.anyAiWall} (${r.anyAiShare}%)`),
    k('AI text calls: n; summed / wall (s)', (r) => `${r.aiTextCalls}; ${both('aiText')(r)}`),
    k('Vision page reads: pages; summed / wall (s)', (r) => `${r.visionPages}; ${both('vision')(r)}`),
    k('Final check before keeping: summed / wall (s)', both('finalCheck')),
    k('… of which with vision pages: pages; summed / wall (s)', (r) => `${r.finalCheckVisionPages}; ${both('finalCheckVision')(r)}`),
    k('Text step with OCR: OCR / typed pages; summed / wall (s)', (r) => `${r.ocrPages} / ${r.nativePages}; ${both('text')(r)}`),
    k('Redaction less its final check: summed / wall (s)', both('redactRest')),
    k('Slow AI requests (AI_REQUEST_SLOW)', (r) => r.slowRequests),
    k('Queue wait, summed over jobs (s): FIND / VISION / REDACT', (r) => `${r.waiting.FIND ?? '-'} / ${r.waiting.VISION ?? '-'} / ${r.waiting.REDACT ?? '-'}`),
  ];
  return [`| ${table[0].join(' | ')} |`, `|${table[0].map(() => '---').join('|')}|`, ...table.slice(1).map((r) => `| ${r.join(' | ')} |`)].join('\n');
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const runs = process.argv.slice(2);
  if (!runs.length) {
    console.error('STOPPED: name at least one run folder (see the top of speed.mjs)');
    process.exit(1);
  }
  const rows = runs.map((run) => speedOf(JSON.parse(readFileSync(join(run, 'score-before-review.json'), 'utf8')),
    JSON.parse(readFileSync(join(run, 'drops.json'), 'utf8')), readFileSync(join(run, 'logs', 'app.log'), 'utf8')));
  console.log(speedMarkdown(rows));
}
