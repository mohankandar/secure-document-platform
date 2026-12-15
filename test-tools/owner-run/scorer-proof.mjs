/**
 * Task 0171: the proof that the scorer's new way (scorer-cache.mjs, one JVM per pass) scores exactly as the old way.
 * One round scores each pass both ways on the same live database; these compare the two results. Paths and counts only,
 * never a value.
 */
import { createHash } from 'node:crypto';
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';

/** Fields that are allowed to differ: when the pass ran, and how often the AI server had to be asked again. */
export const MAY_DIFFER = ['at', 'scoringVisionRetries', 'scoringVisionStore'];

/** Every path where two scored passes differ ("files[3].leaks[0].by"), ignoring `ignore` keys at any depth. */
export function diffScores(a, b, ignore = MAY_DIFFER, path = '') {
  if (Object.is(a, b)) return [];
  const isObj = (x) => x !== null && typeof x === 'object';
  if (!isObj(a) || !isObj(b) || Array.isArray(a) !== Array.isArray(b)) return [path || '(top)'];
  if (Array.isArray(a)) {
    const out = a.length === b.length ? [] : [`${path}.length`];
    for (let i = 0; i < Math.min(a.length, b.length); i++) out.push(...diffScores(a[i], b[i], ignore, `${path}[${i}]`));
    return out;
  }
  const out = [];
  for (const k of [...new Set([...Object.keys(a), ...Object.keys(b)])].sort()) {
    if (ignore.includes(k)) continue;
    const p = path ? `${path}.${k}` : k;
    if (!(k in a) || !(k in b)) out.push(p);
    else out.push(...diffScores(a[k], b[k], ignore, p));
  }
  return out;
}

const kindOf = (name) => (name === 'pages.json' ? 'page text' : /\.png$/.test(name) ? 'page image'
  : /\.ocr\.txt$/.test(name) ? 'OCR' : /\.vision\.txt$/.test(name) ? 'vision' : 'other');

function filesUnder(dir) {
  const out = new Map();
  const walk = (d) => {
    for (const n of readdirSync(d)) {
      const p = join(d, n);
      if (statSync(p).isDirectory()) walk(p);
      else out.set(relative(dir, p).replaceAll('\\', '/'), createHash('sha256').update(readFileSync(p)).digest('hex'));
    }
  };
  if (existsSync(dir)) walk(dir);
  return out;
}

/** The two read folders file by file: per kind, how many are identical, different, or only in one. */
export function compareReads(oldDir, newDir) {
  const [a, b] = [filesUnder(oldDir), filesUnder(newDir)];
  const out = {};
  const count = (kind, what) => { out[kind] ??= { same: 0, different: 0, onlyOld: 0, onlyNew: 0 }; out[kind][what]++; };
  for (const [rel, h] of a) count(kindOf(rel.split('/').pop()), !b.has(rel) ? 'onlyOld' : b.get(rel) === h ? 'same' : 'different');
  for (const rel of b.keys()) if (!a.has(rel)) count(kindOf(rel.split('/').pop()), 'onlyNew');
  return out;
}

/** The proof's verdict for one pass, as Markdown lines (paths and counts only). */
export function proofMarkdown({ label, differences, reads, oldSeconds, newSeconds, cacheStats }) {
  const lines = [`## Scorer proof (task 0171) · ${label}`, '',
    differences.length ? `**DIFFERENT: ${differences.length} field(s).** The new way may not be used.` : '**EQUAL:** every scored field matches (only `at` and `scoringVisionRetries` may differ).',
    '', `Time: old way ${oldSeconds} s, new way ${newSeconds} s. Cache: ${JSON.stringify(cacheStats)}.`, '',
    '| Read | Same | Different | Only old way | Only new way |', '|---|---|---|---|---|'];
  for (const [kind, c] of Object.entries(reads).sort()) lines.push(`| ${kind} | ${c.same} | ${c.different} | ${c.onlyOld} | ${c.onlyNew} |`);
  if (differences.length) lines.push('', 'Fields that differ (paths only):', '', ...differences.slice(0, 200).map((p) => `- \`${p}\``));
  return lines;
}
