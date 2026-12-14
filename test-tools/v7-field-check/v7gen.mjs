/**
 * Task 0156 (owner 30 Nov 2026, D19 and D20): the v7 test set, field-check part. Builds watched-folder drops (one folder
 * per case: its PDFs and manifest.json) for the case-field check's edge cases, and the expected-outcome file that
 * owner-run scores (pass or hold per case, with the reason). Detection edge cases are added to v7 by the 7c detection
 * tasks later.
 *
 *   node test-tools/v7-field-check/v7gen.mjs [--out <folder>] [--expected <file>]
 *
 * Defaults: --out C:\dev\lexavault\test-pdfs\watched-drops-v7 (owner-run's --test-pdfs folder), --expected
 * test-tools\owner-run\sets\watched-drops-v7-expected.json. Needs Java 21 and PDFBox (the backend's pdfbox.version) in the local Maven repository
 * (a backend build puts it there). Every company, person and number is made up; nothing is read from a real document.
 *
 * "typed" documents carry PDF text; "scan" documents are a picture of the text (LexaVault reads them with OCR, so the check
 * treats them as scans). A scan "one digit off" is printed with that digit changed, so the case does not depend on how
 * well OCR reads the page.
 */
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
/** Task 0157: the PDFBox jars the backend builds with (backend/pom.xml pdfbox.version). */
const PDFBOX = readFileSync(new URL('../../backend/pom.xml', import.meta.url), 'utf8').match(/<pdfbox\.version>([^<]+)</)[1];

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, '..', '..');
const args = process.argv.slice(2);
const option = (name, fallback) => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : fallback; };
const out = resolve(option('--out', 'C:\\dev\\lexavault\\test-pdfs\\watched-drops-v7'));
const expectedFile = resolve(option('--expected', join(root, 'test-tools', 'owner-run', 'sets', 'watched-drops-v7-expected.json')));

/* ---------- made-up numbers ---------- */
const contract = (n) => `7299${String(4100000 + n * 37).padStart(8, '0')}`.slice(0, 12);
const member = (n) => `5260${String(1300000 + n * 41).padStart(7, '0')}`.slice(0, 11);
/** The same number with the digit at {@code at} (from the end) changed: a neighbouring contract, or an OCR misread. */
const off = (value, ...fromEnd) => {
  const d = value.split('');
  for (const at of fromEnd) { const i = d.length - at; d[i] = String((Number(d[i]) + 1) % 10); }
  return d.join('');
};
const dash444 = (v) => `${v.slice(0, 4)}-${v.slice(4, 8)}-${v.slice(8)}`;
const space444 = (v) => `${v.slice(0, 4)} ${v.slice(4, 8)} ${v.slice(8)}`;

const FOOT = 'SYNTHETIC TEST DOCUMENT - fictitious companies, people and numbers';
const note = (c, m, extra = []) => ['PROMISSORY NOTE', 'Harborline Federal Savings Bank', '', `Contract Number: ${c}`, `Member Number: ${m}`,
  'Borrower: Darnell Whitlock', 'Principal amount: $18,400.00', ...extra, '', FOOT];
const agreement = (cLine, extra = []) => ['PURCHASE AGREEMENT', 'Coral Ridge Vacation Club, Inc.', '', cLine, 'Buyer: Darnell Whitlock',
  'Purchase price: $22,900.00', ...extra, '', FOOT];
const idCopy = (mLine) => ['MEMBER IDENTIFICATION', 'Great Plains Community Credit Union', '', mLine, 'Name: Darnell Whitlock', '', FOOT];
const letter = () => ['WELCOME LETTER', 'Thank you for choosing Coral Ridge Vacation Club.', 'Your account documents are enclosed.', '', FOOT];

/**
 * The cases. expect: what the check must do (pass or hold); outcome: the contract number's outcome on the case; docs: the
 * documents (typed or scan) and their lines; printed: each document's contract and member numbers as printed (must not
 * be redacted: they are the business's own identifiers).
 */
function cases() {
  const list = [];
  const add = (slug, mode, expect, outcome, why, docs, numbers) => {
    const n = list.length + 1;
    list.push({ n, folder: `v7-${String(n).padStart(2, '0')}-${slug}`, mode, expect, outcome, why, docs, ...numbers });
  };
  let n = 0;
  const next = () => { n++; return { c: contract(n), m: member(n) }; };

  // Fully digital.
  let x = next();
  add('digital-matches', 'digital', 'pass', 'MATCHES', 'the typed note prints the entered contract and member number',
    [['note', 'typed', note(x.c, x.m)]], x);
  x = next();
  add('digital-one-digit-off', 'digital', 'hold', 'DIFFERENT', 'typed text one digit off is another contract (any difference on typed text)',
    [['note', 'typed', note(off(x.c, 1), x.m)]], x);
  x = next();
  add('digital-not-printed', 'digital', 'pass', 'NOT_PRINTED', 'no document prints the identifiers: never a mismatch (v6-25, v6-28)',
    [['letter', 'typed', letter()]], x);
  x = next();
  add('digital-other-contract', 'digital', 'hold', 'DIFFERENT', 'one document belongs to another contract (v6-02): it holds even though the note matches',
    [['note', 'typed', note(x.c, x.m)], ['agreement', 'typed', agreement(`Contract Number: ${off(x.c, 3, 5, 7)}`)]], x);
  // Mixed.
  x = next();
  add('mixed-scan-one-off-d19', 'mixed', 'pass', 'MATCHES', 'D19: the typed note matches; the scanned agreement reads one digit off (Close): typed decides',
    [['note', 'typed', note(x.c, x.m)], ['agreement', 'scan', agreement(`Contract No. ${off(x.c, 2)}`)]], x);
  x = next();
  add('mixed-scan-two-off', 'mixed', 'hold', 'DIFFERENT', 'the scan reads two digits off: a clear difference holds even with a typed match',
    [['note', 'typed', note(x.c, x.m)], ['agreement', 'scan', agreement(`Contract Number: ${off(x.c, 2, 4)}`)]], x);
  x = next();
  add('mixed-d19-member-split', 'mixed', 'pass', 'MATCHES', "D19's second example: the ID copy's OCR splits the member number and reads one digit off",
    [['note', 'typed', note(x.c, x.m)], ['id-copy', 'scan', idCopy(`Member Number: ${off(x.m, 4).slice(0, 9)} ${off(x.m, 4).slice(9)}`)]], x);
  // Fully scanned.
  x = next();
  add('scanned-close-confirmed', 'scanned', 'pass', 'MATCHES', 'a scan one digit off, with the member number exact on the same document (the safeguard)',
    [['note', 'scan', note(off(x.c, 1), x.m)]], x);
  x = next();
  add('scanned-neighbour-contract', 'scanned', 'hold', 'CLOSE_UNCONFIRMED', 'a neighbouring contract one digit apart on a scan-only case, nothing else on it to confirm',
    [['agreement', 'scan', agreement(`Contract Number: ${off(x.c, 1)}`)]], x);
  x = next();
  add('scanned-two-off', 'scanned', 'hold', 'DIFFERENT', 'a scan two digits off is a clear difference',
    [['note', 'scan', note(off(x.c, 2, 6), x.m)]], x);
  x = next();
  add('scanned-not-printed', 'scanned', 'pass', 'NOT_PRINTED', 'the scanned letter prints no identifier',
    [['letter', 'scan', letter()]], x);
  // Formats, traded contracts, the own place.
  x = next();
  add('formats', 'mixed', 'pass', 'MATCHES', 'hyphenated, spaced and joined to its label ("No.") the number still matches',
    [['note', 'typed', note(dash444(x.c), x.m)], ['agreement', 'scan', agreement(`Contract Number ${space444(x.c)}`)],
      ['addendum', 'typed', ['ADDENDUM', '', `Contract No.${dash444(x.c)}`, '', FOOT]]], x);
  x = next();
  const traded = off(x.c, 2, 3, 5, 6);
  add('traded-contract', 'digital', 'pass', 'MATCHES', 'the new contract number is printed; the traded (old) number on the same page is ignored and not redacted',
    [['note', 'typed', note(x.c, x.m, [`Traded from Contract Number: ${traded}`])]], { ...x, traded });
  x = next();
  add('value-under-label', 'digital', 'hold', 'DIFFERENT', 'the value under its label ("CONTRACT NUMBER" on its own line) differs',
    [['agreement', 'typed', ['PURCHASE AGREEMENT', '', 'CONTRACT NUMBER', off(x.c, 1, 2), 'Buyer: Darnell Whitlock', '', FOOT]]], x);
  return list;
}

/* ---------- PDFs ---------- */
function pdfboxClassPath() {
  const m2 = join(process.env.USERPROFILE ?? process.env.HOME, '.m2', 'repository');
  const logging = join(m2, 'commons-logging', 'commons-logging');
  const version = readdirSync(logging).find((v) => /^\d/.test(v) && readdirSync(join(logging, v)).some((f) => f.endsWith('.jar')));
  const jars = [...['pdfbox', 'fontbox', 'pdfbox-io'].map((a) => join(m2, 'org', 'apache', 'pdfbox', a, PDFBOX, `${a}-${PDFBOX}.jar`)),
    join(logging, version, `commons-logging-${version}.jar`)];
  for (const j of jars) if (!existsSync(j)) throw new Error(`not found: ${j} (build the backend once)`);
  return jars.join(process.platform === 'win32' ? ';' : ':');
}

const cp = pdfboxClassPath();
const work = join(tmpdir(), `lexavault-v7-${Date.now()}`);
mkdirSync(work, { recursive: true });
if (existsSync(out)) rmSync(out, { recursive: true, force: true });
mkdirSync(out, { recursive: true });

const contracts = [];
const documents = [];
for (const c of cases()) {
  const folder = join(out, c.folder);
  mkdirSync(folder, { recursive: true });
  const files = [];
  c.docs.forEach(([type, rendering, lines], i) => {
    const file = `${c.c}-${String(i + 1).padStart(2, '0')}-${type}.pdf`;
    const text = join(work, `${c.folder}-${i}.txt`);
    writeFileSync(text, lines.join('\n'), 'utf8');
    execFileSync('java', ['-cp', cp, join(here, 'MakeFieldCheckPdf.java'), join(folder, file), rendering, text], { stdio: 'inherit' });
    files.push(file);
    const printed = lines.flatMap((l) => [...l.matchAll(/(\d[\d -]{9,}\d)/g)].map((m) => m[1]));
    documents.push({ folder: c.folder, contract: c.c, file, type, rendering, pages: 1, expected: [],
      must_not: printed.map((p) => ['business identifier', p, 1]), hard_for_ocr: [] });
  });
  writeFileSync(join(folder, 'manifest.json'), `${JSON.stringify({
    businessIdentifiers: { contract_number: c.c, member_number: c.m, service_entity: '001' }, metadata: {}, files }, null, 2)}\n`);
  contracts.push({ n: c.n, folder: c.folder, mode: c.mode, contract: c.c, member: c.m, entity: '001',
    field_check_expected: c.expect, field_check_outcome: { contract_number: c.outcome }, note: c.why, docs: files.length });
}
rmSync(work, { recursive: true, force: true });
mkdirSync(dirname(expectedFile), { recursive: true });
writeFileSync(expectedFile, `${JSON.stringify({ set: 'v7', part: 'field check (task 0156)', built: new Date().toISOString().slice(0, 10),
  contracts, documents }, null, 2)}\n`);
console.log(`v7: ${contracts.length} cases, ${documents.length} documents in ${out}`);
console.log(`expected: ${expectedFile} (pass ${contracts.filter((c) => c.field_check_expected === 'pass').length}, hold ${contracts.filter((c) => c.field_check_expected === 'hold').length})`);
