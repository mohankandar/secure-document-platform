/**
 * Install-ops L1, the load mix (docs/design/install-ops.md 3.2; design chat 21 Dec 08:45 (a)).
 *
 *   node test-tools/load-run/mix/build-mix.mjs recipe [--write]      the recipe from pool-v1.json: mix-v1.json
 *   node test-tools/load-run/mix/build-mix.mjs build <run folder>    the mix's PDFs, its manifest and its answer lists
 *
 * A mix document is the pool documents of one made-up contract, in their key's order, followed by generated typed filler
 * pages (JoinMix.java, with its own seed and answer list) up to the document's size. Sizes: 40 documents of 1 to 5 pages
 * (one pool document each, scanned or picture first), 40 of 10 to 20 pages and 20 of 100 to 110 pages (one contract each,
 * filled). Sizes sit near each band's low end and the contracts with the most scanned and picture pages are taken first,
 * so the type shares come as near the 70/20/10 target as the pool allows; the recipe prints the shares beside the target.
 *
 * The recipe (committed) holds pool hashes, filler page counts and seeds only. The build writes everything with values
 * (the PDFs, answer-lists.json) into the run folder, which must be outside the repository; mix-manifest.json there lists
 * each mix document's own SHA-256, its parts' hashes and its filler seed. The screen shows counts only.
 */
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, readdirSync, realpathSync, writeFileSync } from 'node:fs';
import { dirname, isAbsolute, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const repo = realpathSync.native(resolve(here, '..', '..', '..'));
/** The folder as the file system has it, links and junctions resolved (through its deepest part that exists). */
const real = (p) => { let head = resolve(p); const tail = []; while (!existsSync(head)) { tail.unshift(head.split(/[\\/]/).pop()); head = dirname(head); } return join(realpathSync.native(head), ...tail); };
const pdfs = process.env.LEXAVAULT_TEST_PDFS || 'C:/dev/lexavault/test-pdfs';
const SEED = 20261221;
const SIZES = [{ size: '1-5', count: 40 }, { size: '10-60', count: 40, from: 10, to: 20 }, { size: '100-300', count: 20, from: 100, to: 110 }];
const TARGET = { typed: 70, scanned: 20, picture: 10 };
const sha = (b) => createHash('sha256').update(b).digest('hex');
const rng = (seed) => () => { seed |= 0; seed = (seed + 0x6D2B79F5) | 0; let t = Math.imul(seed ^ (seed >>> 15), 1 | seed); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };

const { sources } = JSON.parse(readFileSync(join(here, 'sources.json'), 'utf8'));
const poolText = readFileSync(join(here, 'pool-v1.json'), 'utf8');
const pool = JSON.parse(poolText).documents;
const keys = () => Object.fromEntries(sources.map((s) => [s.set, JSON.parse(readFileSync(join(pdfs, s.folder, '_index.json'), 'utf8'))]));

function shares(recipe) {
  const by = Object.fromEntries(pool.map((d) => [d.sha256, d]));
  const pages = { typed: 0, scanned: 0, picture: 0 };
  const sizes = {};
  for (const m of recipe.documents) {
    for (const h of m.parts) pages[by[h].class] += by[h].pages;
    pages.typed += m.filler;
    sizes[m.size] = (sizes[m.size] ?? 0) + 1;
  }
  const total = pages.typed + pages.scanned + pages.picture;
  console.log(`mix: ${recipe.documents.length} documents, ${total} pages, ${new Set(recipe.documents.flatMap((m) => m.parts)).size} pool documents used`);
  for (const c of Object.keys(pages)) console.log(`  ${c}: ${pages[c]} pages, ${Math.round((100 * pages[c]) / total)}% (target ${TARGET[c]}%)`);
  for (const s of SIZES) console.log(`  ${s.size} pages: ${sizes[s.size] ?? 0} documents, ${Math.round((100 * (sizes[s.size] ?? 0)) / recipe.documents.length)}% (target ${s.size === '100-300' ? 20 : 40}%)`);
  return { pages, total };
}

function recipe() {
  const k = keys();
  const random = rng(SEED);
  // The pool's documents by made-up contract, in their key's order. The contract's number stays in memory only.
  const contracts = new Map();
  for (const d of pool) {
    const c = `${d.set}\u0000${k[d.set].documents[d.key].contract ?? `doc-${d.key}`}`;
    if (!contracts.has(c)) contracts.set(c, []);
    contracts.get(c).push(d);
  }
  const groups = [...contracts.values()].map((docs) => docs.sort((a, b) => a.key - b.key));
  const notTyped = (g) => g.reduce((n, d) => n + (d.class === 'typed' ? 0 : d.pages), 0);
  groups.sort((a, b) => notTyped(b) - notTyped(a) || a[0].sha256.localeCompare(b[0].sha256));
  const documents = [];
  let g = 0;
  for (const s of SIZES.filter((x) => x.from).reverse()) {
    for (let i = 0; i < s.count; i++, g++) {
      const parts = groups[g];
      const have = parts.reduce((n, d) => n + d.pages, 0);
      const want = s.from + Math.floor(random() * (s.to - s.from + 1));
      documents.push({ size: s.size, parts: parts.map((d) => d.sha256), filler: Math.max(0, want - have), seed: Math.floor(random() * 2 ** 31) });
    }
  }
  const rest = groups.slice(g).flat().filter((d) => d.pages <= 5);
  const notTypedRest = rest.filter((d) => d.class !== 'typed');
  for (let i = 0; i < SIZES[0].count && rest.length; i++) {
    const from = notTypedRest.length ? notTypedRest : rest;
    const [d] = from.splice(Math.floor(random() * from.length), 1);
    if (from === notTypedRest) rest.splice(rest.indexOf(d), 1);
    documents.push({ size: '1-5', parts: [d.sha256], filler: 0, seed: 0 });
  }
  documents.forEach((m, i) => { m.n = i + 1; });
  return { version: 1, seed: SEED, pool: sha(poolText), documents: documents.map(({ n, size, parts, filler, seed }) => ({ n, size, parts, filler, seed })) };
}

function pdfboxClasspath() {
  const version = readFileSync(join(repo, 'backend', 'pom.xml'), 'utf8').match(/<pdfbox\.version>([^<]+)</)[1];
  const m2 = join(process.env.USERPROFILE || process.env.HOME, '.m2', 'repository');
  const logging = join(m2, 'commons-logging', 'commons-logging');
  const lv = readdirSync(logging).find((v) => /^\d/.test(v) && readdirSync(join(logging, v)).some((f) => f.endsWith('.jar')));
  const jars = [...['pdfbox', 'fontbox', 'pdfbox-io'].map((a) => join(m2, 'org', 'apache', 'pdfbox', a, version, `${a}-${version}.jar`)), join(logging, lv, `commons-logging-${lv}.jar`)];
  for (const j of jars) if (!existsSync(j)) throw new Error(`missing ${j} (build the backend once)`);
  return jars.join(process.platform === 'win32' ? ';' : ':');
}

function build(runFolder) {
  const out = resolve(runFolder);
  const r = relative(repo, real(out));
  if (!r.startsWith('..') && !isAbsolute(r)) { console.log('REFUSED: the run folder is inside the repository; the values must stay out of it'); process.exit(2); }
  const mix = JSON.parse(readFileSync(join(here, 'mix-v1.json'), 'utf8'));
  if (mix.pool !== sha(poolText)) { console.log('REFUSED: mix-v1.json was made from another pool'); process.exit(1); }
  const k = keys();
  const by = Object.fromEntries(pool.map((d) => [d.sha256, d]));
  const fileOf = (d) => { const s = sources.find((x) => x.set === d.set); const doc = k[d.set].documents[d.key]; return join(pdfs, s.folder, doc.folder ? join(doc.folder, doc.file) : doc.file); };
  const dir = join(out, 'mix');
  mkdirSync(dir, { recursive: true });
  const cp = pdfboxClasspath();
  const manifest = []; const lists = {};
  let values = 0;
  for (const m of mix.documents) {
    const parts = m.parts.map((h) => by[h]);
    for (const p of parts) if (sha(readFileSync(fileOf(p))) !== p.sha256) { console.log(`REFUSED: a part of mix document ${m.n} differs from the pool`); process.exit(1); }
    const file = join(dir, `mix-${String(m.n).padStart(3, '0')}.pdf`);
    execFileSync('java', ['-cp', cp, join(here, 'JoinMix.java'), file, String(m.filler), String(m.seed), ...parts.map(fileOf)], { stdio: ['ignore', 'ignore', 'pipe'] });
    const expected = []; const mustNot = [];
    let offset = 0;
    for (const p of parts) {
      const doc = k[p.set].documents[p.key];
      for (const [kind, value, page] of doc.expected ?? []) expected.push({ kind, value: String(value), page: offset + Number(page) });
      for (const [kind, value] of doc.must_not ?? []) mustNot.push({ kind, value: String(value) });
      offset += p.pages;
    }
    const tsv = `${file}.filler.tsv`;
    for (const line of readFileSync(tsv, 'utf8').split('\n').filter(Boolean)) { const [page, kind, value] = line.split('\t'); expected.push({ kind, value, page: Number(page) }); }
    const hash = sha(readFileSync(file));
    lists[hash] = { expected, mustNot };
    values += expected.length;
    manifest.push({ n: m.n, sha256: hash, size: m.size, pages: offset + m.filler, parts: m.parts, filler: m.filler, fillerSeed: m.seed });
  }
  writeFileSync(join(out, 'mix-manifest.json'), JSON.stringify({ version: mix.version, recipe: sha(readFileSync(join(here, 'mix-v1.json'))), documents: manifest }, null, 1));
  writeFileSync(join(out, 'answer-lists.json'), JSON.stringify({ mix: mix.version, lists }));
  console.log(`built: ${manifest.length} documents, ${manifest.reduce((n, d) => n + d.pages, 0)} pages, ${values} values in the answer lists (in the run folder only)`);
}

const [command, arg] = process.argv.slice(2);
if (command === 'recipe') {
  const r = recipe();
  shares(r);
  if (process.argv.includes('--write')) {
    const text = `${JSON.stringify(r, null, 1)}\n`;
    writeFileSync(join(here, 'mix-v1.json'), text);
    console.log(`written: mix-v1.json, SHA-256 ${sha(text)}`);
  }
} else if (command === 'build' && arg) build(arg);
else { console.log('usage: build-mix.mjs recipe [--write] | build <run folder>'); process.exit(2); }
