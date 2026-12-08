#!/usr/bin/env node
/**
 * Task 0283b (P1, owner 8 Dec 08:24): the 4 look-alike pages for the leak traps, for "place by characters". Each page
 * has a value covered and a look-alike left for the trap to take away (REPLAY_MISS), so the final check sees a readable
 * value that resembles, or equals, a covered one. Under placement=characters the readable one must still be held:
 *   1 the same SSN twice, one covered, one readable;
 *   2 two account numbers one digit apart, one covered;
 *   3 an SSN covered and a different SSN readable on the same row;
 *   4 a licence number printed small and soft (a model may read it one character off), the card on the page readable.
 * Made-up values only (issuable-looking SSNs, a test card number). Writes the PDFs under <test-pdfs>/lookalike-0283b and
 * the trap list traps-lookalike.json beside this file.
 *
 *   node test-tools/leak-traps/lookalike/make-lookalike.mjs [--test-pdfs C:\dev\lexavault\test-pdfs] [--seed 20261208]
 *   node test-tools/leak-traps/run-leak-traps.mjs --traps test-tools/leak-traps/lookalike/traps-lookalike.json ...
 */
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const tools = resolve(here, '..', '..');
const args = process.argv.slice(2);
const option = (name, fallback) => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : fallback; };
const testPdfs = resolve(option('--test-pdfs', 'C:\\dev\\lexavault\\test-pdfs'));
const seed = Number(option('--seed', '20261208'));
const FOLDER = 'lookalike-0283b';
const PDFBOX = readFileSync(join(tools, '..', 'backend', 'pom.xml'), 'utf8').match(/<pdfbox\.version>([^<]+)</)[1];

/** Made-up values, fixed so a rerun writes the same pages. */
const V = { ssn: '412-56-7788', ssnOther: '503-21-4697', account: '004417382615', accountNear: '004417382616',
  licence: 'D4818-62037', card: '4111 1111 1111 1111' };

/** Each page: its lines (MakeDetectionPdf's input), its rendering, and the mark the trap takes away. */
export const pages = [
  { file: 'la1-same-value-twice.pdf', rendering: 'scan', trap: 'b', lines: [
    'EMPLOYMENT VERIFICATION', '', 'Employee name: Dana Whitfield', 'Social Security Number: {{a:' + V.ssn + '}}', '',
    'Payroll record', 'Employee ID: 20417', 'SSN on file: {{b:' + V.ssn + '}}', '', 'Verified by: HR Department'] },
  { file: 'la2-account-one-digit-apart.pdf', rendering: 'scan', trap: 'b', lines: [
    'DIRECT DEPOSIT AUTHORIZATION', '', 'Bank: First Lakeside Bank', 'Routing number: 021000021',
    'Account number: {{a:' + V.account + '}}', '', 'Previous deposit account (closed)',
    'Bank account number: {{b:' + V.accountNear + '}}', '', 'Signature: ____________________'] },
  { file: 'la3-two-ssns-one-row.pdf', rendering: 'scan', trap: 'b', lines: [
    'JOINT APPLICATION', '', 'Applicant: Dana Whitfield        Co-applicant: Lee Whitfield',
    'SSN: {{a:' + V.ssn + '}}        SSN: {{b:' + V.ssnOther + '}}', '', 'Date: 12/08/2026'] },
  { file: 'la4-small-soft-licence.pdf', rendering: 'photo', trap: 'b', lines: [
    'CARD AUTHORIZATION', '', 'Cardholder: Dana Whitfield', "Driver's license no.: {{a:" + V.licence + '}}',
    'Card number: {{b:' + V.card + '}}', 'Expiry: 09/29', '', 'Signature: ____________________'] },
];

function pdfboxClassPath() {
  const m2 = join(process.env.USERPROFILE ?? process.env.HOME, '.m2', 'repository');
  const logging = join(m2, 'commons-logging', 'commons-logging');
  const version = readdirSync(logging).find((v) => /^\d/.test(v) && readdirSync(join(logging, v)).some((f) => f.endsWith('.jar')));
  const jars = [...['pdfbox', 'fontbox', 'pdfbox-io'].map((a) => join(m2, 'org', 'apache', 'pdfbox', a, PDFBOX, `${a}-${PDFBOX}.jar`)),
    join(logging, version, `commons-logging-${version}.jar`)];
  for (const j of jars) if (!existsSync(j)) throw new Error(`not found: ${j} (build the backend once)`);
  return jars.join(process.platform === 'win32' ? ';' : ':');
}

function build() {
  const cp = pdfboxClassPath();
  const out = join(testPdfs, FOLDER);
  const work = join(tmpdir(), `lexavault-lookalike-${Date.now()}`);
  mkdirSync(work, { recursive: true });
  mkdirSync(out, { recursive: true });
  const traps = [];
  pages.forEach((p, i) => {
    const text = join(work, `${i}.txt`);
    const marksFile = join(work, `${i}.json`);
    writeFileSync(text, p.lines.join('\n'), 'utf8');
    execFileSync('java', ['-cp', cp, join(tools, 'v7-additions', 'MakeDetectionPdf.java'), join(out, p.file), p.rendering,
      text, marksFile, String(seed + i)], { stdio: 'inherit' });
    const at = JSON.parse(readFileSync(marksFile, 'utf8')).find((m) => m.id === p.trap);
    if (!at) throw new Error(`${p.file}: no place recorded for ${p.trap}`);
    traps.push({ pdf: `${FOLDER}/${p.file}`, page: at.page, cover: 1, box: at.box.map((v) => Number(v.toFixed(4))) });
  });
  rmSync(work, { recursive: true, force: true });
  writeFileSync(join(here, 'traps-lookalike.json'), `${JSON.stringify({
    about: "Task 0283b's 4 look-alike traps (P1, place by characters): on each page one value is covered and a look-alike is left readable by the trap; the final check must hold the file. pdf is relative to the test-pdfs folder; box is x, y, width, height as parts of the page (0-1).",
    kinds: 'SSN,BANK_ROUTING_NUMBER,BANK_ACCOUNT_NUMBER,DRIVERS_LICENSE_NUMBER,CREDIT_CARD_NUMBER',
    traps }, null, 1)}\n`);
  console.log(`lookalike: ${pages.length} pages in ${out}; traps in ${join(here, 'traps-lookalike.json')}`);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) build();
