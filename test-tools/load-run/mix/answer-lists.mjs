/**
 * Install-ops L1, step 2 (docs/design/install-ops.md 3.2): each pool document's answer list, its made-up values.
 *
 *   node test-tools/load-run/mix/answer-lists.mjs <out folder>
 *
 * Reads pool-v1.json and, for each document, the values its set's answer key (_index.json) says it prints: each value's
 * kind, the value and its page, and the values that must stay visible. Writes answer-lists.json into <out folder>, which
 * must be outside this repository (a run folder): the values never enter the repository, the screen or a log. The screen
 * shows counts by kind only. It also checks that no value is in pool-v1.json (outside its hashes).
 */
import { createHash } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, realpathSync, writeFileSync } from 'node:fs';
import { dirname, isAbsolute, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const repo = realpathSync.native(resolve(here, '..', '..', '..'));
/** The folder as the file system has it, links and junctions resolved (through its deepest part that exists). */
const real = (p) => { let head = resolve(p); const tail = []; while (!existsSync(head)) { tail.unshift(head.split(/[\\/]/).pop()); head = dirname(head); } return join(realpathSync.native(head), ...tail); };
const pdfs = process.env.LEXAVAULT_TEST_PDFS || 'C:/dev/lexavault/test-pdfs';
const out = process.argv[2] ? resolve(process.argv[2]) : '';
const inside = (p) => { const r = relative(repo, real(p)); return !r.startsWith('..') && !isAbsolute(r); };
if (!out) { console.log('REFUSED: give the out folder (outside the repository)'); process.exit(2); }
if (inside(out)) { console.log('REFUSED: the out folder is inside the repository; the values must stay out of it'); process.exit(2); }

const { sources } = JSON.parse(readFileSync(join(here, 'sources.json'), 'utf8'));
const poolText = readFileSync(join(here, 'pool-v1.json'), 'utf8');
const pool = JSON.parse(poolText);
const keys = Object.fromEntries(sources.map((s) => [s.set, JSON.parse(readFileSync(join(pdfs, s.folder, '_index.json'), 'utf8'))]));

const lists = {};
const kinds = {};
let values = 0; let keptVisible = 0; let empty = 0; let changed = 0;
for (const d of pool.documents) {
  const source = sources.find((s) => s.set === d.set);
  const doc = keys[d.set].documents[d.key];
  // The document is still the one the pool hashed: the key's position names the same file.
  const file = join(pdfs, source.folder, doc.folder ? join(doc.folder, doc.file) : doc.file);
  if (createHash('sha256').update(readFileSync(file)).digest('hex') !== d.sha256) { changed++; continue; }
  const expected = (doc.expected ?? []).map(([kind, value, page]) => ({ kind, value: String(value), page }));
  const mustNot = (doc.must_not ?? []).map(([kind, value]) => ({ kind, value: String(value) }));
  if (!expected.length) empty++;
  for (const e of expected) kinds[e.kind] = (kinds[e.kind] ?? 0) + 1;
  values += expected.length; keptVisible += mustNot.length;
  lists[d.sha256] = { expected, mustNot };
}
// The hashes are left out of this check: a 4-digit value (a CVV, a last four) is found inside some 64-digit hash by chance.
const poolWithoutHashes = poolText.replace(/"sha256": "[0-9a-f]{64}"/g, '');
const leaked = Object.values(lists).flatMap((l) => l.expected).filter((e) => e.value.length >= 4 && poolWithoutHashes.includes(e.value)).length;

if (changed) { console.log(`REFUSED: ${changed} document(s) differ from the pool's hash; build the pool again`); process.exit(1); }
if (leaked) { console.log(`REFUSED: ${leaked} value(s) found in pool-v1.json`); process.exit(1); }
mkdirSync(out, { recursive: true });
writeFileSync(join(out, 'answer-lists.json'), JSON.stringify({ pool: createHash('sha256').update(poolText).digest('hex'), lists }));
console.log(`answer lists: ${Object.keys(lists).length} documents, ${values} values to cover, ${keptVisible} that stay visible, ${empty} documents with none`);
for (const [k, n] of Object.entries(kinds).sort((a, b) => b[1] - a[1])) console.log(`  ${n}  ${k}`);
console.log('no value in pool-v1.json; written to the out folder (values inside: never paste it)');
