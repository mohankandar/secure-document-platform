/**
 * Install-ops L1, step 1 (docs/design/install-ops.md 3.2, provenance first): the pool the load mix is made from.
 *
 *   node test-tools/load-run/mix/build-pool.mjs [--write]
 *
 * For each source in sources.json it reads the set's answer key (_index.json) and takes only the documents the key lists.
 * Each one is hashed (SHA-256) and classed by its rendering: typed, scanned (OCR) or picture (the vision model's kind).
 * A PDF in the folder that the key does not list, a document the key lists that is missing, a set whose key names another
 * set or seed, and a file met twice are refused and counted. With --write the pool goes to pool-v1.json beside this file:
 * hashes, sources, pages and classes only. No value, no file name and no answer key leaves the test-PDF folder; the screen
 * shows counts only.
 */
import { createHash } from 'node:crypto';
import { existsSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const pdfs = process.env.LEXAVAULT_TEST_PDFS || 'C:/dev/lexavault/test-pdfs';
const { sources } = JSON.parse(readFileSync(join(here, 'sources.json'), 'utf8'));
const classOf = (rendering) => /^typed/.test(rendering) ? 'typed' : /^scanned/.test(rendering) ? 'scanned' : /^image/.test(rendering) ? 'picture' : null;
const sizeOf = (pages) => pages <= 5 ? '1-5' : pages < 10 ? '6-9' : pages <= 60 ? '10-60' : pages < 100 ? '61-99' : '100-300';

const pool = [];
const seen = new Map();
const refused = { unlisted: 0, missing: 0, twice: 0, unclassed: 0 };
let failed = false;
for (const s of sources) {
  const dir = join(pdfs, s.folder);
  const keyFile = join(dir, '_index.json');
  if (!existsSync(keyFile)) { console.log(`REFUSED ${s.set}: no answer key`); failed = true; continue; }
  const key = JSON.parse(readFileSync(keyFile, 'utf8'));
  if ((key.set && key.set !== s.set) || (s.seed !== undefined && key.seed !== s.seed)) {
    console.log(`REFUSED ${s.set}: its answer key names another set or seed`); failed = true; continue;
  }
  const listed = new Set();
  key.documents.forEach((d, i) => {
    const rel = d.folder ? join(d.folder, d.file) : d.file;
    listed.add(rel.replaceAll('\\', '/'));
    const file = join(dir, rel);
    if (!existsSync(file)) { refused.missing++; return; }
    const sha256 = createHash('sha256').update(readFileSync(file)).digest('hex');
    if (seen.has(sha256)) { refused.twice++; return; }
    const cls = classOf(d.rendering ?? '');
    if (!cls) { refused.unclassed++; return; }
    seen.set(sha256, s.set);
    pool.push({ sha256, set: s.set, key: i, pages: d.pages, class: cls, size: sizeOf(d.pages) });
  });
  const inFolder = readdirSync(dir, { recursive: true }).map((f) => String(f).replaceAll('\\', '/')).filter((f) => f.toLowerCase().endsWith('.pdf'));
  refused.unlisted += inFolder.filter((f) => !listed.has(f)).length;
}

const sum = (f) => pool.reduce((n, d) => n + f(d), 0);
const pages = sum((d) => d.pages);
const pct = (n, of) => `${Math.round((100 * n) / Math.max(of, 1))}%`;
console.log(`pool: ${pool.length} documents, ${pages} pages from ${sources.length} sources`);
for (const s of sources) console.log(`  ${s.set}: ${pool.filter((d) => d.set === s.set).length} documents`);
for (const c of ['typed', 'scanned', 'picture']) console.log(`  ${c}: ${sum((d) => (d.class === c ? d.pages : 0))} pages (${pct(sum((d) => (d.class === c ? d.pages : 0)), pages)})`);
for (const z of ['1-5', '6-9', '10-60', '61-99', '100-300']) console.log(`  ${z} pages: ${pool.filter((d) => d.size === z).length} documents`);
console.log(`refused: ${refused.unlisted} not in a key, ${refused.missing} missing, ${refused.twice} met twice, ${refused.unclassed} with no class`);

if (process.argv.includes('--write')) {
  if (failed) { console.log('NOT WRITTEN: a source was refused'); process.exit(1); }
  pool.sort((a, b) => a.set.localeCompare(b.set) || a.key - b.key);
  const body = { version: 1, built: new Date().toISOString().slice(0, 10), sources: 'sources.json', documents: pool };
  const text = `${JSON.stringify(body, null, 1)}\n`;
  writeFileSync(join(here, 'pool-v1.json'), text);
  console.log(`written: pool-v1.json, SHA-256 ${createHash('sha256').update(text).digest('hex')}`);
}
process.exit(failed ? 1 : 0);
