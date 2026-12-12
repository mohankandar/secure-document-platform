// 0329 AI-first PoC, step 2 (CPU): proof before trust, the decisions, and the score. Plan and bar:
// docs/work/0329-ai-first-poc.md (design chat OK 10 Dec 10:15). Script only, no product change; nothing is tuned after a
// run. Reads step 1's answers (ClerkAsk.java), reads each page two ways (docTR through the reading service, as
// detection reads; Tesseract as the final check reads: 150 DPI, 2x bicubic, `-l eng --psm 3 tsv`), grounds every claim,
// and decides the round's waiting items (from the round's database dump) with fixed rules, no score.
// Writes <out>/<set>-<variant>.json (per page and per case, values included: made-up documents only) and prints counts
// only, never a value.
//
// node ground.mjs --set ts1w --set-dir <watched-drops-ts1w> --answers <answers dir> --variant V1 --out <dir>
//      [--dump <round data.sql>] [--read-url http://127.0.0.1:8785] [--limit N]
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';

const args = process.argv.slice(2);
const opt = (n, d) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : d; };
const SET = opt('--set'); const SET_DIR = resolve(opt('--set-dir')); const ANSWERS = resolve(opt('--answers'));
const VARIANT = opt('--variant', 'V1'); const OUT = resolve(opt('--out', 'ground-out')); const DUMP = opt('--dump');
const READ = opt('--read-url', 'http://127.0.0.1:8785'); const LIMIT = Number(opt('--limit', '0'));
const READINGS_ONLY = args.includes('--readings-only'); // read every page (both readings, cached), nothing else
const PY = opt('--python', 'C:/dev/lexavault/reading-venv/Scripts/python.exe');
const TESSERACT = opt('--tesseract', 'tesseract');
const CACHE = join(OUT, 'readings', SET);
mkdirSync(CACHE, { recursive: true });

// ---------------------------------------------------------------- comparison, as the final check compares
/** As RedactedValues.comparable: letters and digits, lower case. */
export const comparable = (s) => String(s ?? '').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
const digits = (s) => String(s ?? '').replace(/\D/g, '');
const INSIDE_MIN = 8; // the final check's floor for a value inside a longer word

const union = (bs) => { const l = Math.min(...bs.map((b) => b[0])), t = Math.min(...bs.map((b) => b[1]));
  return [l, t, Math.max(...bs.map((b) => b[0] + b[2])) - l, Math.max(...bs.map((b) => b[1] + b[3])) - t]; };
/** The share of a's area that b covers. */
export function overlapShare(a, b) {
  const ix = Math.max(0, Math.min(a[0] + a[2], b[0] + b[2]) - Math.max(a[0], b[0]));
  const iy = Math.max(0, Math.min(a[1] + a[3], b[1] + b[3]) - Math.max(a[1], b[1]));
  return a[2] * a[3] > 0 ? (ix * iy) / (a[2] * a[3]) : 0;
}
const centreIn = (a, b) => { const x = a[0] + a[2] / 2, y = a[1] + a[3] / 2; return x >= b[0] && x <= b[0] + b[2] && y >= b[1] && y <= b[1] + b[3]; };

/** Every copy of a value in a reading's words: consecutive words joining to exactly it, or (8+) inside one word. */
export function copies(ws, value) {
  const v = comparable(value);
  if (v.length < 4) return [];
  const out = [];
  for (let i = 0; i < ws.length; i++) {
    let joined = '';
    for (let j = i; j < Math.min(ws.length, i + 8); j++) {
      joined += comparable(ws[j].text);
      if (joined === v) { out.push({ box: union(ws.slice(i, j + 1).map((w) => w.box)) }); break; }
      if (!v.startsWith(joined)) break;
    }
    const c = comparable(ws[i].text);
    if (v.length >= INSIDE_MIN && c !== v && c.includes(v)) out.push({ box: ws[i].box, inside: true });
  }
  return out;
}

// ---------------------------------------------------------------- readings (cached)
function render(pdf, page, dpi, png) {
  if (existsSync(png)) return;
  execFileSync(PY, ['-I', '-c', `import sys, pypdfium2 as p
d = p.PdfDocument(sys.argv[1]); d[int(sys.argv[2]) - 1].render(scale=${dpi}/72).to_pil().save(sys.argv[3])`, pdf, String(page), png]);
}
async function doctr(pdf, page, key) {
  const cache = join(CACHE, `${key}.doctr.json`);
  if (existsSync(cache)) return JSON.parse(readFileSync(cache, 'utf8'));
  const png = join(CACHE, `${key}.300.png`);
  render(pdf, page, 300, png);
  const r = await fetch(`${READ}/v1/read?mode=page&language=eng`, { method: 'POST', headers: { 'content-type': 'image/png' }, body: readFileSync(png) });
  if (!r.ok) throw new Error(`reading service ${r.status}`);
  const j = await r.json();
  const W = j.width ?? j.image?.width, H = j.height ?? j.image?.height;
  const words = (j.words ?? j.pages?.[0]?.words ?? []).map((w) => ({ text: w.text, box: [w.left / W, w.top / H, w.width / W, w.height / H] }));
  writeFileSync(cache, JSON.stringify(words));
  return words;
}
/** As the final check reads a page: 150 DPI, enlarged 2x bicubic, the adapter's Tesseract command. */
function tesseract(pdf, page, key) {
  const cache = join(CACHE, `${key}.tess.json`);
  if (existsSync(cache)) return JSON.parse(readFileSync(cache, 'utf8'));
  const png = join(CACHE, `${key}.150x2.png`);
  if (!existsSync(png)) execFileSync(PY, ['-I', '-c', `import sys, pypdfium2 as p
from PIL import Image
i = p.PdfDocument(sys.argv[1])[int(sys.argv[2]) - 1].render(scale=150/72).to_pil().convert('RGB')
i.resize((i.width * 2, i.height * 2), Image.BICUBIC).save(sys.argv[3])`, pdf, String(page), png]);
  const tsv = execFileSync(TESSERACT, [png, 'stdout', '-l', 'eng', '--psm', '3', 'tsv'], { maxBuffer: 64 << 20 }).toString();
  const rows = tsv.split(/\r?\n/).slice(1).map((l) => l.split('\t')).filter((c) => c.length >= 12 && c[0] === '5' && c[11].trim());
  const pageRow = tsv.split(/\r?\n/).map((l) => l.split('\t')).find((c) => c[0] === '1');
  const W = Number(pageRow?.[8]) || 1, H = Number(pageRow?.[9]) || 1;
  const words = rows.map((c) => ({ text: c[11], box: [c[6] / W, c[7] / H, c[8] / W, c[9] / H] }));
  writeFileSync(cache, JSON.stringify(words));
  return words;
}

// ---------------------------------------------------------------- the model's answer
export function parseAnswer(content) {
  if (!content) return null;
  let t = String(content).trim().replace(/^```(?:json)?\s*/i, '').replace(/```\s*$/, '');
  const a = t.indexOf('{'), b = t.lastIndexOf('}');
  if (a < 0 || b <= a) return null;
  try { return JSON.parse(t.slice(a, b + 1)); } catch { return null; }
}
/** The model's kind, in the product's families; null for kinds the entity does not cover (phone, e-mail, ...). */
export function family(kind) {
  const k = String(kind ?? '').toLowerCase().replace(/[^a-z]/g, '');
  if (/notsensitive/.test(k)) return 'NOT_SENSITIVE';
  if (/itin|ssn|socialsecurity|taxpayer|taxid/.test(k)) return 'SSN';
  if (/birth|dob/.test(k)) return 'DATE_OF_BIRTH';
  if (/driver|licen|dl/.test(k)) return 'DRIVERS_LICENSE_NUMBER';
  if (/passport/.test(k)) return 'PASSPORT_NUMBER';
  if (/nationalid|national|idnumber|curp|nie|dni/.test(k)) return 'NATIONAL_ID_NUMBER';
  if (/routing|aba/.test(k)) return 'BANK_ROUTING_NUMBER';
  if (/securitycode|cvv|cvc|cid/.test(k)) return 'CVV';
  if (/card/.test(k)) return 'CREDIT_CARD_NUMBER';
  if (/account|iban/.test(k)) return 'BANK_ACCOUNT_NUMBER';
  return null;
}
const box1000 = (b) => Array.isArray(b) && b.length === 4 && b.every((x) => Number.isFinite(Number(x)))
  ? [b[0] / 1000, b[1] / 1000, (b[2] - b[0]) / 1000, (b[3] - b[1]) / 1000] : null;

// ---------------------------------------------------------------- the kind's checks (fixed before any run)
const luhn = (d) => { let s = 0; for (let i = 0; i < d.length; i++) { let x = +d[d.length - 1 - i]; if (i % 2) { x *= 2; if (x > 9) x -= 9; } s += x; } return s % 10 === 0; };
const aba = (d) => d.length === 9 && !/^0+$/.test(d) && (3 * (+d[0] + +d[3] + +d[6]) + 7 * (+d[1] + +d[4] + +d[7]) + (+d[2] + +d[5] + +d[8])) % 10 === 0;
const DATE = /^(\d{1,2})[\/.\- ](\d{1,2})[\/.\- ](\d{2}|\d{4})$|^(\d{4})[\/.\-](\d{1,2})[\/.\-](\d{1,2})$|^[a-z]{3,9}\.? \d{1,2},? \d{4}$|^\d{1,2} [a-z]{3,9}\.? \d{4}$/i;
const BIRTH = /birth|\bdob\b|\bborn\b|d\.o\.b|nacimiento/i;
/** Whether a grounded value passes its kind's check; the reason is needed for a date of birth. */
export function passesCheck(fam, value, reason, pageText) {
  const d = digits(value);
  switch (fam) {
    case 'SSN': // shape and valid area, group, serial; 9xx is an ITIN (same family)
      return d.length === 9 && d.slice(0, 3) !== '000' && d.slice(0, 3) !== '666' && d.slice(3, 5) !== '00' && d.slice(5) !== '0000';
    case 'CREDIT_CARD_NUMBER': return d.length >= 13 && d.length <= 19 && luhn(d);
    case 'BANK_ROUTING_NUMBER': return aba(d);
    case 'CVV': return /^\d{3,4}$/.test(String(value).trim());
    case 'DATE_OF_BIRTH': // a date, and a birth label quoted in the reason and printed on the page
      return DATE.test(String(value).trim()) && BIRTH.test(String(reason ?? '')) && BIRTH.test(pageText);
    default: return comparable(value).length >= 4; // DL, passport, national ID, account: no check digit in the plan
  }
}

// ---------------------------------------------------------------- grounding
/** Proof before trust: the claim's characters as a run of words in one reading, inside its widened box, or once. */
export function ground(claim, readings) {
  const b = box1000(claim.box);
  const v = comparable(claim.value);
  if (v.length < 4) return { grounded: false, why: 'SHORT' };
  const all = [];
  for (const [name, ws] of Object.entries(readings)) for (const c of copies(ws, claim.value)) all.push({ ...c, reading: name });
  if (b) {
    const pad = b[3] / 2;
    const wide = [b[0] - pad, b[1] - pad, b[2] + 2 * pad, b[3] + 2 * pad];
    const inside = all.filter((c) => centreIn(c.box, wide));
    if (inside.length) return { grounded: true, how: 'IN_BOX', at: inside[0].box, reading: inside[0].reading };
  }
  // Found elsewhere only: one place on the page (both readings may see it; the same place counts once).
  const places = [];
  for (const c of all) if (!places.some((p) => overlapShare(p.box, c.box) > 0.3 || overlapShare(c.box, p.box) > 0.3)) places.push(c);
  if (places.length === 1) return { grounded: true, how: 'ONCE_ELSEWHERE', at: places[0].box, reading: places[0].reading };
  return { grounded: false, why: places.length === 0 ? 'NOT_FOUND' : 'SEVERAL_ELSEWHERE' };
}

// ---------------------------------------------------------------- the round's waiting items (dump)
function table(sql, name) {
  const lines = sql.split('\n');
  const at = lines.findIndex((l) => l.startsWith(`COPY public.${name} (`));
  if (at < 0) return [];
  const cols = lines[at].slice(lines[at].indexOf('(') + 1, lines[at].indexOf(')')).split(', ');
  const rows = [];
  for (let i = at + 1; i < lines.length && lines[i] !== '\\.'; i++) {
    const v = lines[i].split('\t');
    rows.push(Object.fromEntries(cols.map((c, k) => [c, v[k] === '\\N' ? null : v[k]])));
  }
  return rows;
}

// ---------------------------------------------------------------- run
const index = JSON.parse(readFileSync(join(SET_DIR, '_index.json'), 'utf8'));
/** A case folder on disk: the key's name, or the key's name with a suffix (v6e's folders carry one). */
function folderIn(root, folder) {
  if (existsSync(join(root, folder))) return folder;
  if (!existsSync(root)) return folder;
  const hits = readdirSync(root).filter((n) => n.startsWith(`${folder}-`));
  return hits.length === 1 ? hits[0] : folder;
}
const keyByFile = new Map(index.documents.map((d) => [d.file, d]));
const result = { set: SET, variant: VARIANT, pages: [], cases: {} };
const counts = { pages: 0, answered: 0, unparsed: 0, claims: 0, sensitiveClaims: 0, grounded: 0, inBox: 0, onceElsewhere: 0,
  notFound: 0, severalElsewhere: 0, short: 0, failedCheck: 0, wrongCoverClaims: 0, notSensitiveClaims: 0, unreadableRegions: 0,
  millis: [] };
let n = 0;
for (const doc of index.documents) {
  for (let page = 1; page <= doc.pages; page++) {
    if (LIMIT && n >= LIMIT) break;
    if (READINGS_ONLY) {
      const k = `${doc.file}.p${page}`, f = join(SET_DIR, folderIn(SET_DIR, doc.folder), doc.file);
      await doctr(f, page, k); tesseract(f, page, k);
      if (++n % 50 === 0) console.log(`${SET}: ${n} pages read`);
      continue;
    }
    const answerFile = join(ANSWERS, SET, folderIn(join(ANSWERS, SET), doc.folder), `${doc.file}.p${page}.${VARIANT}.json`);
    if (!existsSync(answerFile)) continue;
    n++;
    counts.pages++;
    const asked = JSON.parse(readFileSync(answerFile, 'utf8'));
    if (asked.millis) counts.millis.push(asked.millis);
    const answer = parseAnswer(asked.content);
    if (!answer) { counts.unparsed++; result.pages.push({ file: doc.file, folder: doc.folder, page, unparsed: true, finish: asked.finish }); continue; }
    counts.answered++;
    const pdf = join(SET_DIR, folderIn(SET_DIR, doc.folder), doc.file);
    const key = `${doc.file}.p${page}`;
    const readings = { doctr: await doctr(pdf, page, key), tesseract: tesseract(pdf, page, key) };
    const pageText = [...readings.doctr, ...readings.tesseract].map((w) => w.text).join(' ');
    const pageComparable = comparable(pageText);
    const expected = (doc.expected ?? []).filter(([, , p]) => p === page).map(([what, value]) => ({ what, value }));
    const mustNot = (doc.must_not ?? []).filter(([, , p]) => p === page).map(([what, value]) => ({ what, value }));
    const claims = [];
    for (const item of Array.isArray(answer.items) ? answer.items : []) {
      counts.claims++;
      const fam = family(item.kind);
      const g = ground(item, readings);
      const claim = { kind: item.kind, family: fam, value: item.value, reason: item.reason, box: item.box, ...g };
      if (g.grounded) { counts.grounded++; g.how === 'IN_BOX' ? counts.inBox++ : counts.onceElsewhere++; }
      else if (g.why === 'NOT_FOUND') counts.notFound++; else if (g.why === 'SHORT') counts.short++; else counts.severalElsewhere++;
      if (fam === 'NOT_SENSITIVE') {
        counts.notSensitiveClaims++;
        claim.reasonOnPage = comparable(item.reason).length >= 4 && pageComparable.includes(comparable(item.reason).slice(0, 40));
      } else if (fam) {
        counts.sensitiveClaims++;
        claim.check = g.grounded && passesCheck(fam, item.value, item.reason, pageText);
        if (g.grounded && !claim.check) counts.failedCheck++;
        claim.trusted = g.grounded && claim.check;
        if (claim.trusted) {
          const v = comparable(item.value);
          claim.mustNot = mustNot.some((m) => comparable(m.value) === v);
          claim.expected = expected.some((e) => comparable(e.value) === v);
          if (claim.mustNot && !claim.expected) counts.wrongCoverClaims++;
        }
      }
      claims.push(claim);
    }
    const unreadable = Array.isArray(answer.unreadable) ? answer.unreadable : [];
    counts.unreadableRegions += unreadable.length;
    result.pages.push({ file: doc.file, folder: doc.folder, page, millis: asked.millis, claims, unreadable, expected, mustNot });
    if (counts.pages % 50 === 0) console.log(`${SET} ${VARIANT}: ${counts.pages} pages grounded`);
  }
}

if (READINGS_ONLY) { console.log(`${SET}: ${n} pages read`); process.exit(0); }
// ---------------------------------------------------------------- decisions on the round's waiting items
if (DUMP) {
  const sql = readFileSync(DUMP, 'utf8');
  const docs = new Map(table(sql, 'documents').map((d) => [d.id, d]));
  const packages = new Map(table(sql, 'document_packages').map((p) => [p.id, p]));
  const pageOf = new Map(result.pages.map((p) => [`${p.file}#${p.page}`, p]));
  const findings = table(sql, 'findings');
  for (const f of findings) {
    const d = docs.get(f.document_id); if (!d) continue;
    const k = keyByFile.get(d.file_name); if (!k) continue;
    const pkg = packages.get(d.package_id);
    const c = (result.cases[k.folder] ??= { folder: k.folder, status: pkg?.status, documents: {}, items: [] });
    c.documents[d.file_name] = d.status;
    if (f.status !== 'DETECTED') continue;
    const page = pageOf.get(`${d.file_name}#${f.page_number}`);
    const item = { file: d.file_name, page: Number(f.page_number), kind: f.entity_type, reason: f.person_reason, placement: f.placement };
    if (f.bbox_left == null) {
      // A page to check: cleared when every sensitive value the AI lists on it is trusted and nothing is unreadable.
      const listed = page?.claims?.filter((cl) => cl.family && cl.family !== 'NOT_SENSITIVE') ?? [];
      item.outcome = !page || page.unparsed ? 'PERSON:NO_ANSWER'
        : page.unreadable.length ? 'PERSON:UNREADABLE'
        : listed.every((cl) => cl.trusted) ? 'CLEARED' : 'PERSON:CLAIM_NOT_PROVEN';
    } else {
      const P = [+f.bbox_left, +f.bbox_top, +f.bbox_width, +f.bbox_height];
      item.box = P;
      // The value under the finding, as docTR read it (for the truth split only, never for a decision).
      const under = readingsUnder(d.file_name, Number(f.page_number), P);
      item.value = under;
      const on = (cl) => cl.grounded && cl.at && (overlapShare(P, cl.at) >= 0.5 || overlapShare(cl.at, P) >= 0.5);
      const sens = page?.claims?.filter((cl) => cl.trusted && on(cl)) ?? [];
      const same = sens.filter((cl) => sameFamily(cl.family, f.entity_type));
      const keep = page?.claims?.filter((cl) => cl.family === 'NOT_SENSITIVE' && on(cl) && cl.reasonOnPage) ?? [];
      // The plan: kept only when no *grounded* sensitive claim lies on P (a grounded claim that fails its kind's check
      // still blocks the keep; it only cannot cover).
      const groundedSens = page?.claims?.filter((cl) => cl.family && cl.family !== 'NOT_SENSITIVE' && on(cl)) ?? [];
      item.outcome = !page || page.unparsed ? 'PERSON:NO_ANSWER'
        : same.length ? 'COVERED'
        : keep.length && !groundedSens.length ? 'KEPT'
        : sens.length ? 'PERSON:OTHER_KIND_CLAIMED' : groundedSens.length ? 'PERSON:CLAIM_FAILED_CHECK' : 'PERSON:NOT_PROVEN';
      // Truth (answer key) of the value under the finding.
      const pg = Number(f.page_number);
      const k2 = { expected: (k.expected ?? []).filter(([, , p]) => p === pg).map(([what, value]) => ({ what, value })),
        mustNot: (k.must_not ?? []).filter(([, , p]) => p === pg).map(([what, value]) => ({ what, value })) };
      const v = comparable(under);
      item.truth = !v ? 'UNREAD'
        : k2.expected.some((e) => comparable(e.value) === v || (v.length >= 4 && comparable(e.value).includes(v))) ? 'TRUE_VALUE'
        : k2.mustNot.some((m) => comparable(m.value) === v || (v.length >= 4 && comparable(m.value).includes(v))) ? 'MUST_NOT' : 'NEITHER';
    }
    c.items.push(item);
  }
}
function readingsUnder(file, page, P) {
  const f = join(CACHE, `${file}.p${page}.doctr.json`);
  if (!existsSync(f)) return '';
  return JSON.parse(readFileSync(f, 'utf8')).filter((w) => overlapShare(w.box, P) >= 0.5).map((w) => w.text).join(' ');
}
function sameFamily(fam, entityType) {
  if (fam === entityType) return true;
  return false;
}

// ---------------------------------------------------------------- write and print counts
mkdirSync(OUT, { recursive: true });
writeFileSync(join(OUT, `${SET}-${VARIANT}.json`), JSON.stringify(result));
const ms = counts.millis.sort((a, b) => a - b);
const summary = { ...counts, millis: undefined,
  secondsPerPage: ms.length ? { mean: +(ms.reduce((a, b) => a + b, 0) / ms.length / 1000).toFixed(1), worst: +(ms[ms.length - 1] / 1000).toFixed(1) } : null };
console.log(JSON.stringify(summary));
if (DUMP) {
  const out = {};
  for (const c of Object.values(result.cases)) for (const it of c.items) {
    const k = `${it.kind}|${it.reason}|${it.truth ?? 'PAGE'}|${it.outcome}`; out[k] = (out[k] ?? 0) + 1;
  }
  console.log(JSON.stringify(out));
}
