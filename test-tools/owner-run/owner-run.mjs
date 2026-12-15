/**
 * Task 0106: the owner's test round in one command, with a scorecard. Read README.md first.
 *
 *   node test-tools/owner-run/owner-run.mjs              a round: start, drop the test set, wait, score, stop
 *   node test-tools/owner-run/owner-run.mjs --review     the same, but the app stays up on port 8080 (or --port <n>) for a person's review
 *   node test-tools/owner-run/owner-run.mjs --after      after the review: score again, show what the person changed, stop
 *   node test-tools/owner-run/owner-run.mjs --stop       stop a round kept with --review, without scoring
 *   node test-tools/owner-run/owner-run.mjs --quick      the quick check: a round of v6d, then of v6, and one summary (quick.mjs)
 *
 * Options: --test-pdfs <folder> (default C:\dev\lexavault\test-pdfs), --backend <folder>, --wait-minutes <n> (default 90),
 * --ai-link <url>, --text-model <name>, --vision-model <name> (task 0139: see "The AI server" below),
 * --only drop-09,drop-14 (some drops only, for a quick try; such a scorecard is not comparable with a full round).
 * Task 0107: --typo swaps the last two digits of the first drop's contract number (a typing mistake the case-field
 * check before export must hold); --new-numbers gives every drop a new contract number, as before 0107 (the documents
 * then never show it, so every case is held by the case-field check).
 * Task 0133: --set real-v3 drops the 24 contract folders of watched-drops-real-v3 (their own manifests and PDFs) and scores
 * them against watched-drops-real-v3-expected.json, with two more sections: controls flagged and consistency per
 * document type. Without --set (or with --set run2) the round is the same as before.
 * Task 0153: --set v6 drops the 30 folders of watched-drops-v6 and scores them against sets\watched-drops-v6-expected.json.
 * Task 0156: --set v7 drops the field-check cases of watched-drops-v7 (built by test-tools\v7-field-check\v7gen.mjs) and
 * scores each one pass or hold against sets\watched-drops-v7-expected.json.
 *
 * Task 0223: ONE test database container (lexavault-0106-pg) is kept and used again by every round, and only by
 * these rounds; the app runs in LOCAL mode against it, with a real AI server. The first round makes it (its password is
 * kept in %TEMP%\lexavault-0106\db, never printed) and records the entity's policy as it starts; each later round puts
 * that policy back before switching its set's kinds on, names its drops with the round's name, and counts only the
 * cases its own drops made, after its own start. --fresh-db removes the database and its files first; --drop-db
 * removes them and stops. A round stops if an earlier one left work unfinished in the database (--fresh-db then).
 *
 * The AI server (task 0139): the product names no model, and neither does this runner. The link and the two models come
 * from --ai-link / --text-model / --vision-model, else SECUREDOC_AI_BASE_URL / SECUREDOC_AI_MODEL /
 * SECUREDOC_AI_VISION_MODEL, else lexavault-ai.properties at the repository root (not committed; the same file
 * Start-LexaVault-Local.ps1 reads). A link given nowhere is http://localhost:11434, as in Start-LexaVault-Local.ps1; a
 * model given nowhere stops the round. The app and the scoring speak the OpenAI-compatible chat format
 * (/v1/chat/completions, /v1/models). A round kept for review is scored --after with the models it ran with.
 * Nothing else is touched: not the owner's containers, not his normal database, not his folders.
 * The scorecard holds kinds, pages, counts and codes only; never a value from a document.
 */
import { spawn, spawnSync, execFileSync } from 'node:child_process';
import { createHash, randomUUID } from 'node:crypto';
import { cpSync, existsSync, mkdirSync, openSync, readFileSync, readdirSync, renameSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { cpus, tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { aiSettings, listModels, requireSetting } from '../lib/ai-settings.mjs';
import { condense, occurrences, readable } from './matching.mjs';
import { measures, measuresMarkdown, reasonSourceOf } from './measures.mjs';
import { REAL_KINDS, V6_KINDS, v6Value } from './labels.mjs';
import { barcodeReadBy } from './barcodes.mjs';
import { PDFBOX, TESSERACT_ARGS, WORDS_ARGS, ocr as ocrRaw, ocrWords as ocrWordsRaw, readMany as readManyPdfs, readPdf as readPdfRaw, readingWay, visionReader } from './readings.mjs';
import { countReadingFallbacks, documentReadings, documentReadingsIn, documentReadingsMarkdown, readingFallbacksIn,
  readingFallbacksMarkdown } from './reading-fallbacks.mjs';
import { attribute, coveredAt, pipelineWaits, placeNear, placeOfValue, setFigures, setMarkdown } from './review-cost.mjs';
import { reviewSplit, splitLine, splitMarkdown } from './review-split.mjs';
import { finalCheckVisionOf, resultBlock, resultBlockLines } from './result-block.mjs';
import { askedLine, askedMarkdown, askedOnPage, foundButAsked, truthOf } from './found-but-asked.mjs';
import { quickCheck } from './quick.mjs';
import { contractFor } from './originals.mjs';
import { mustNotKeyPlaces, mustNotState, placeOfOccurrenceWithKey, readableFolded } from './must-not.mjs';
import { findingsKey, reusableResult } from './reuse-score.mjs';
import { UNREAD_ACCEPTED, valueState } from './unread-accepted.mjs';
import { ocrAhead, pagesToRead, wordsAhead, serialQueue, stepClock, stepLine } from './fast-score.mjs';
import { batchSets, inSet } from './set-batches.mjs';
import { groupSets, linesOfCases, setsDisagree } from './combined-round.mjs';
import { heldBackRefusal } from './held-back.mjs';
import { kindsOnlyLine, kindsOnlyMismatch, kindsOnlyOf, kindsOnlyPolicy } from './kinds-only.mjs';
import { ScorerCache, keyOf } from './scorer-cache.mjs';
import { visionStore } from './vision-store.mjs';
import { clearTraces, folderSize, makeRoomForRun, megabytes, traceRoot, writeIndex } from './trace-folder.mjs';
import { keyAndScore, keyCheck, waitQuiet } from './trace/trace-run.mjs';
import { MAY_DIFFER, compareReads, diffScores, proofMarkdown } from './scorer-proof.mjs';
/** Task 0157: the PDFBox jars the backend builds with (backend/pom.xml pdfbox.version). */

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, '..', '..');
const args = process.argv.slice(2);
// The quick check (owner 5 Dec 00:14): one round of each of its sets, then one summary. See quick.mjs.
if (args.includes('--quick')) process.exit(await quickCheck(args));
const option = (name, fallback) => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : fallback; };
const mode = args.includes('--after') ? 'after' : args.includes('--stop') ? 'stop' : args.includes('--review') ? 'review' : 'round';
const testPdfs = resolve(option('--test-pdfs', 'C:\\dev\\lexavault\\test-pdfs'));
const backend = resolve(option('--backend', join(root, 'backend')));
const waitMinutes = Number(option('--wait-minutes', '90'));
const only = option('--only', '').split(',').filter(Boolean);
// Owner 15 Dec 16:07: --kinds-only SSN,CREDIT_CARD_NUMBER runs the round with exactly these kinds on; with
// --unnamed-kinds-default, every other kind keeps its default (see kinds-only.mjs).
const kindsOnly = kindsOnlyOf(args);
const typo = args.includes('--typo');
const newNumbers = args.includes('--new-numbers');
// Task 0350: --trace writes the worker trace to C:\dev\lexavault\trace\<run id>\ (it switches the debug trace on).
const workerTrace = args.includes('--trace');
const debugTrace = args.includes('--debug-trace') || workerTrace;
// Task 0218: --reading python runs the round with the reading service (securedoc.reading.engine=PYTHON) at
// --reading-url (default http://127.0.0.1:8765); the scorecard names the reading. Default: standard.
const reading = option('--reading', 'standard').toUpperCase();
if (!['STANDARD', 'PYTHON'].includes(reading)) throw new Error('--reading must be standard or python');
const readingUrl = option('--reading-url', 'http://127.0.0.1:8765');
// Task 0269a: given with --reading standard, the URL is passed too: the pipeline reads the standard way and the field
// check's second reading (Python) uses the service there (a replay of the owner's 6 Dec 22:30 case).
// Task 0266: --reading-clean-up on|off sets the app's internal switch securedoc.reading.python.clean-up (the service
// cleans each page image before reading it); off by default. The scorecard's reading names it.
const readingCleanUp = option('--reading-clean-up', 'off');
if (!['on', 'off'].includes(readingCleanUp)) throw new Error('--reading-clean-up must be on or off');
if (readingCleanUp === 'on' && reading !== 'PYTHON') throw new Error('--reading-clean-up on needs --reading python');
// Task 0331 (design chat 12 Dec 11:42, owner 11:25): --final-check-vision off keeps the vision model off the finished
// file (task 0338's test-only switch; effective only under a licence for tests) to measure the first check alone. The
// round stops unless the app's STARTUP_SETTINGS line confirms it. Never on an owner's install: this tool runs its own app.
const finalCheckVision = option('--final-check-vision', 'on');
if (!['on', 'off'].includes(finalCheckVision)) throw new Error('--final-check-vision must be on or off');
// Task 0171: how the scorer reads pages. 'old' (the default, as before 0171); 'cache' (--scorer-cache: page reads and
// OCR kept by content, one JVM per pass); 'prove' (--prove-scorer-cache: each pass scored the old way, then the new way
// into read-new\, sharing each vision answer, and the two compared field by field). The new way is used for a gate only
// after the proof showed every measure equal (owner 2 Dec).
// Design chat 13 Dec 15:42: --fast-score reads the old way's files sooner (fast-score.mjs); --prove-fast-score scores each
// pass the old way and the fast way and compares every field, as --prove-scorer-cache does for the cache.
const scorerWay = args.includes('--prove-scorer-cache') ? 'prove' : args.includes('--prove-fast-score') ? 'prove-fast'
  : args.includes('--scorer-cache') ? 'cache' : args.includes('--fast-score') ? 'fast' : 'old';
// Task 0133: the test sets. run2 is the set of task 0106 (files of the test set named by folder); real-v3 holds its PDFs
// in each folder and has its own expected file.
const SETS = {
  run2: { folder: 'watched-drops-run2', prefix: /^run2-/ },
  // Owner 2026-11-30: the set's bank and driver's license numbers are switched on for the round, so its leaks count them.
  'real-v3': { folder: 'watched-drops-real-v3', prefix: /^$/, expected: 'watched-drops-real-v3-expected.json',
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER'] },
  // Round 6 (owner 2026-11-30): the owner's v4 set, same layout and kinds as real-v3; its expected values are kept in the
  // queue folder beside test-pdfs (queue	est-sets).
  'real-v4': { folder: 'watched-drops-real-v4', prefix: /^$/, expected: '../queue/test-sets/watched-drops-real-v4-expected.json',
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER'] },
  // Task 0153: the design chat's v6 set (30 contracts, 104 documents), its expected file kept beside this tool (sets\).
  // Each value has its page; each document also lists values that must NOT be covered (must_not). Scored as covered or
  // missed (by kind, hard_for_ocr apart), must-not values wrongly covered, and the field-check traps.
  v6: { folder: 'watched-drops-v6', prefix: /^$/, expected: join(here, 'sets', 'watched-drops-v6-expected.json'), format: 'v6',
    // Task 0193: the owner's settings, as v6c and v6d: EIN, ITIN and passport off (the expected file's settings.kinds_off).
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'CREDIT_SCORE'],
    traps: ['v6-02', 'v6-15', 'v6-28'] },
  // Task 0164: v6b, the same kinds and layout as v6 (photo, skew and image copies). Task 0166: its corrected expected file
  // (227 / 418, the labelled last fours covered) is kept beside this tool (sets\), with the last-four setting it was made for.
  v6b: { folder: 'watched-drops-v6b', prefix: /^$/, expected: join(here, 'sets', 'watched-drops-v6b-expected.json'), format: 'v6',
    // Task 0193: the owner's settings, as v6c and v6d: EIN, ITIN and passport off (the expected file's settings.kinds_off).
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'CREDIT_SCORE'],
    traps: ['v6b-02', 'v6b-15', 'v6b-28'] },
  // Task 0170: v6c, the owner's validation set (v6b's generator, a new seed), run first by the owner. Its expected file
  // follows the owner's settings: EIN, ITIN and passport are off (settings.kinds_off; their values are must-not).
  v6c: { folder: 'watched-drops-v6c', prefix: /^$/, expected: join(here, 'sets', 'watched-drops-v6c-expected.json'), format: 'v6',
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'CREDIT_SCORE'],
    traps: ['v6c-02', 'v6c-15', 'v6c-28'] },
  // Task 0183: v6d, the owner's round-8 set (task 0175: v6b's generator, a new seed), its expected file in the queue
  // folder beside test-pdfs (queue\test-sets). Its settings: last four on; EIN, ITIN and passport off (their values are
  // must-not). Part of the shared benchmark (v6d + real-v3 + real-v4).
  v6d: { folder: 'watched-drops-v6d', prefix: /^$/, expected: '../queue/test-sets/watched-drops-v6d-expected.json', format: 'v6',
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'CREDIT_SCORE'],
    traps: ['v6d-02', 'v6d-15', 'v6d-28'] },
  // Task 0209: v6d with a searchable layer on its scanned pages (test-tools\layered-scans\LayerScans.java: Tesseract's
  // invisible text over each page without text, as scanners and OCR tools write it). Same files, expected file and settings.
  'v6d-layered': { folder: 'watched-drops-v6d-layered', prefix: /^$/, expected: '../queue/test-sets/watched-drops-v6d-expected.json', format: 'v6',
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'CREDIT_SCORE'],
    traps: ['v6d-02', 'v6d-15', 'v6d-28'] },
  // Task 0182: v6e, the round-8 unseen set (v6bgen.py with VARY=on: label spellings, label layouts, document mix and
  // order, size and skew vary; trap cases keep their v6b plans). Same settings as v6d.
  v6e: { folder: 'watched-drops-v6e', prefix: /^$/, expected: '../queue/test-sets/watched-drops-v6e-expected.json', format: 'v6',
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'CREDIT_SCORE'],
    traps: ['v6e-02', 'v6e-15', 'v6e-28'] },
  // Task 0156: v7, the field-check part (test-tools\v7-field-check\v7gen.mjs builds it). Every case is a field-check case:
  // each is scored pass or hold against its expected outcome. Its documents hold no value to cover; each lists its own
  // contract and member numbers as must-not (business identifiers are never redacted).
  v7: { folder: 'watched-drops-v7', prefix: /^$/, expected: join(here, 'sets', 'watched-drops-v7-expected.json'), format: 'v6',
    kindsOn: [], traps: 'all' },
  // Task 0166: the v7 additions (test-tools7-additions7add.mjs builds them): the own-label rule's edge cases, each value
  // with its box; values that must reach a person and pages that must be checked are measured too. v7x runs with "Treat
  // labeled last-four SSNs as sensitive" on, v7x-off with it off (each expected file names its setting).
  v7x: { folder: 'watched-drops-v7x', prefix: /^$/, expected: join(here, 'sets', 'watched-drops-v7x-expected.json'), format: 'v6',
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'EIN', 'ITIN', 'CREDIT_SCORE'] },
  'v7x-off': { folder: 'watched-drops-v7x', prefix: /^$/, expected: join(here, 'sets', 'watched-drops-v7x-expected-last-four-off.json'),
    format: 'v6', kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'EIN', 'ITIN', 'CREDIT_SCORE'] },
  // Task 0289 (R1-R3): the made-up timeshare set (test-tools\timeshare\tsgen.py). ts1w is the working part; ts1h is the
  // held-back part (about a third, its own seed), never used for tuning: it runs only with --held-back, alone, and its
  // scorecard shows scores only (no per-case or per-file lines). Passport is on: timeshare buyers are often international.
  // NATIONAL_ID_NUMBER (owner 21:03) joins kindsOn once the app has the kind (A's 0291); until then its values count as missed.
  ts1w: { folder: 'watched-drops-ts1w', prefix: /^$/, expected: '../queue/test-sets/watched-drops-ts1w-expected.json', format: 'v6',
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'CREDIT_SCORE'],
    traps: ['ts1w-02', 'ts1w-15', 'ts1w-28'] },
  ts1h: { folder: 'watched-drops-ts1h', prefix: /^$/, expected: '../queue/test-sets/held-back/watched-drops-ts1h-expected.json',
    format: 'v6', heldBack: true,
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'CREDIT_SCORE'],
    traps: ['ts1h-02', 'ts1h-15', 'ts1h-28'] },
  // Design chat 13 Dec 13:38 (NOW 15:27, B item 3): the made-up ID set (test-tools\idset\idgen.py): front and back, two IDs
  // on a page, pages turned 90 and 180 degrees, a mobile licence screenshot, a turned passport, a typed page with pasted IDs.
  id1w: { folder: 'watched-drops-id1w', prefix: /^$/, expected: '../queue/test-sets/watched-drops-id1w-expected.json', format: 'v6',
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'CREDIT_SCORE'] },
  // Task 0321: the made-up general-business financial set (test-tools\finset\fsgen.py, page types as plug-ins). fs1w is the
  // working part; fs1h is held back as ts1h is (--held-back, alone, scores only; never tuned or calibrated on). Every
  // kind the set covers is on, so a miss is the product's, not a switch's.
  // B18 (design chat 13 Dec 19:41, DOB spec LV-ARCH-002 v1.1): made-up birth-date pages (never-again/pages/dob_pages.py):
  // partial birth dates and a smudged value under a clear label to cover; an ordinary year, an invoice date and a
  // shipping label's barcode to keep.
  dob1: { folder: 'watched-drops-dob1', prefix: /^$/, expected: '../queue/test-sets/watched-drops-dob1-expected.json', format: 'v6',
    kindsOn: [] },
  // 0382 (design chat 13 Dec 20:04, card spec LV-ARCH-003 v1.1): made-up card pages (never-again/pages/card_pages.py):
  // a labelled card failing Luhn by one digit, one with an unknown prefix, one split by a stray mark (to cover) and a
  // Luhn-passing reference number with an unknown prefix (to keep).
  card1: { folder: 'watched-drops-card1', prefix: /^$/, expected: '../queue/test-sets/watched-drops-card1-expected.json', format: 'v6',
    kindsOn: [] },
  fs1w: { folder: 'watched-drops-fs1w', prefix: /^$/, expected: '../queue/test-sets/watched-drops-fs1w-expected.json', format: 'v6',
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'EIN', 'CREDIT_SCORE',
      'NATIONAL_ID_NUMBER'] },
  fs1h: { folder: 'watched-drops-fs1h', prefix: /^$/, expected: '../queue/test-sets/held-back/watched-drops-fs1h-expected.json',
    format: 'v6', heldBack: true,
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'EIN', 'CREDIT_SCORE',
      'NATIONAL_ID_NUMBER'] },
  // Task 0331 (owner 11 Dec 16:35, design chat 20:22): the final held-back proof set grows to about 1,000 contracts, two
  // thirds timeshare (ts2h, 667 cases) and one third financial (fs2h, 333), built by test-tools\heldback\build-hb1k.sh with
  // their own seeds. Held back as ts1h and fs1h. Trap prefixes end with '-' (ts2h-02- is not ts2h-020-...).
  ts2h: { folder: 'watched-drops-ts2h', prefix: /^$/, expected: '../queue/test-sets/held-back/watched-drops-ts2h-expected.json',
    format: 'v6', heldBack: true,
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'CREDIT_SCORE'],
    traps: ['ts2h-02-', 'ts2h-15-', 'ts2h-28-'] },
  fs2h: { folder: 'watched-drops-fs2h', prefix: /^$/, expected: '../queue/test-sets/held-back/watched-drops-fs2h-expected.json',
    format: 'v6', heldBack: true,
    kindsOn: ['BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'EIN', 'CREDIT_SCORE',
      'NATIONAL_ID_NUMBER'] },
};
// Owner 13 Dec 13:42-13:44 (STANDING-RULES 5): ts1w's six fixed batches of 10 (sets\ts1w-batches.json), each a set of
// its own: --set ts1w-b1 ... ts1w-b6 drops only that batch's contracts and scores them against ts1w's answer key.
Object.assign(SETS, batchSets('ts1w', SETS.ts1w, JSON.parse(readFileSync(join(here, 'sets', 'ts1w-batches.json'), 'utf8'))));
// Speed-up 3 (owner 5 Dec 08:01): --sets a,b runs several sets in one round: one app start, every set's folders dropped
// together, each set scored against its own expected file into <run>\sets\<set> (combinedRound). Used by --quick.
const setNames = option('--sets', '').split(',').filter(Boolean);
if (setNames.length && args.includes('--set')) { console.error('STOPPED: --set and --sets together'); process.exit(1); }
let setName = setNames[0] ?? option('--set', 'run2');
let SET = SETS[setName];
for (const n of setNames.length ? setNames : [setName]) {
  if (!SETS[n]) { console.error(`STOPPED: unknown --set ${n} (known: ${Object.keys(SETS).join(', ')})`); process.exit(1); }
}
// Task 0289: a held-back set is scored only on purpose, and alone.
{
  const stop = heldBackRefusal(setNames.length ? setNames : [setName], SETS, args.includes('--held-back'));
  if (stop) { console.error(`STOPPED: ${stop}`); process.exit(1); }
}
/** Speed-up 3: the set the helpers below (drops, expected answers, scoring) work on. */
function useSet(name) { setName = name; SET = SETS[name]; }
const jar = join(backend, 'securedoc-api', 'target', 'securedoc-api-0.1.0-SNAPSHOT.jar');
const container = 'lexavault-0106-pg';
const dbPort = 55406;
// Task 0186: --port <n> keeps a review round on another port (with --review, --after and --stop alike); default 8080.
const appPort = mode === 'round' ? 18106 : reviewPort(option('--port', ''));
function reviewPort(text) {
  if (!text) return 8080;
  const n = Number(text);
  if (!Number.isInteger(n) || n < 1024 || n > 65535) throw new Error(`--port must be a port number from 1024 to 65535, not "${text}"`);
  return n;
}
const base = `http://localhost:${appPort}`;
/** The AI server and its two models (useAi); set before a round starts or is scored. */
let AI = null;
function useAi(kept = {}) {
  const s = aiSettings({ baseUrl: option('--ai-link', '') || kept.aiLink, model: option('--text-model', '') || kept.textModel,
    visionModel: option('--vision-model', '') || kept.visionModel });
  AI = { ...s, baseUrl: s.baseUrl || 'http://localhost:11434',
    visionBaseUrl: s.visionBaseUrl || s.baseUrl || 'http://localhost:11434',
    model: requireSetting(s.model, 'text model', '--text-model'),
    visionModel: requireSetting(s.visionModel, 'vision model', '--vision-model') };
}
const ENTITY = '30216241-b724-5a3a-aef3-3034fd546d17';
const ACTOR = '00000000-0000-0000-0000-000000000099';
const LOCKED = ['CREDIT_CARD_NUMBER', 'CVV', 'PIN'];
const DONE = ['COMPLETED', 'VAULTED', 'REJECTED', 'FAILED', 'CANCELLED'];
const WAITING_FOR_A_PERSON = ['PENDING_REVIEW', 'IN_REVIEW', 'PENDING_FINAL_APPROVAL', 'APPROVED'];
const workRoot = join(tmpdir(), 'lexavault-0106');
const keptFile = join(workRoot, 'kept-round.json');
const activeFile = join(workRoot, 'active-round.json');
// Task 0223: the reused test database's own folder: its password, the entity's first policy, and the case files.
const dbDir = join(workRoot, 'db');
const dbPasswordFile = join(dbDir, 'password');
const dbStateFile = join(dbDir, 'state.json');
const resultsDir = join(here, 'results');

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const sql = (q) => execFileSync('docker', ['exec', container, 'psql', '-U', 'securedoc', '-d', 'securedoc', '-tA', '-F', '\t', '-c', q], { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 }).trim();
const rows = (q) => { const out = sql(q); return out ? out.split('\n').map((l) => l.split('\t')) : []; };
const short = (id) => (id ? id.slice(0, 8) : '-');
const say = (line) => console.log(line);
async function until(what, check, seconds) {
  for (const end = Date.now() + seconds * 1000; Date.now() < end; await sleep(2000)) {
    const value = await check();
    if (value) return value;
  }
  throw new Error(`waited ${Math.round(seconds / 60)} minutes for: ${what}`);
}

/* ---------- the expected answers ---------- */
/** One expected value: file, page, kind, value. From expected.json (files 01-13) and long\*-expected.txt. */
function expectedValues() {
  if (SET.format === 'v6') return v6Expected();
  if (SET.expected) return realExpected();
  const list = JSON.parse(readFileSync(join(here, 'expected.json'), 'utf8')).values.map((v) => ({ ...v }));
  const pageKinds = {};
  for (const file of readdirSync(join(testPdfs, 'long')).filter((f) => f.endsWith('-expected.txt'))) {
    const pdf = file.replace('-expected.txt', '.pdf');
    for (const line of readFileSync(join(testPdfs, 'long', file), 'utf8').split(/\r?\n/)) {
      const m = /^p(\d+)\s+(\w+)\s*(.*)$/.exec(line);
      if (!m) continue;
      const [page, type, text] = [Number(m[1]), m[2], m[3]];
      pageKinds[`${pdf}#${page}`] = type;
      const add = (kind, value) => list.push({ file: pdf, page, kind, value: value.trim() });
      for (const [re, kind] of [[/(?:Date of birth:|DOB)\s+(\d\d\/\d\d\/\d{4})/g, 'DATE_OF_BIRTH'], [/SSN:?\s+(\d{3}-\d\d-\d{4})/g, 'SSN'],
        [/Account(?: number)?:?\s+(\d{6,17})/g, 'BANK_ACCOUNT_NUMBER'], [/[Rr]outing:?\s+(\d{9})/g, 'BANK_ROUTING_NUMBER'],
        [/Card on file:\s+(\d{4} \d{4} \d{4} \d{4})/g, 'CREDIT_CARD_NUMBER'], [/Borrower:\s+(.+?)\s{2,}/g, 'PERSON_NAME'],
        [/Account holder:\s+(.+?)\s+\|/g, 'PERSON_NAME'], [/^(.+?)\s+\|\s+SSN/g, 'PERSON_NAME'], [/^(.+?)\s+signed on/g, 'PERSON_NAME']]) {
        for (const x of text.matchAll(re)) add(kind, x[1]);
      }
    }
  }
  return { list, pageKinds };
}

/**
 * Task 0133: the expected answers of a set made by the design chat. Per document: its type, whether it is scanned, and
 * [label, value] pairs; a label starting with "(control)" is a control (a value, or a whole document, that must NOT give
 * a finding). The values carry no page, so they count on any page of their file.
 */
function realExpected() {
  const set = JSON.parse(readFileSync(resolve(testPdfs, SET.expected), 'utf8'));
  const list = [];
  const documents = new Map();
  for (const d of set.documents) {
    const controls = [];
    const kinds = new Set();
    for (const [label, value] of d.expected) {
      if (label.startsWith('(control)')) {
        controls.push({ label: label.replace(/^\(control\)\s*/, ''), whole: /should produce no findings/.test(label) });
        continue;
      }
      const kind = REAL_KINDS[label];
      if (!kind) throw new Error(`${SET.expected}: unknown label "${label}" (add it to REAL_KINDS)`);
      kinds.add(kind);
      // A credit score is a short number: it counts only next to its label, as in expected.json.
      list.push({ file: d.file, page: null, kind, value, ...(kind === 'CREDIT_SCORE' ? { label: 'score' } : {}) });
    }
    documents.set(d.file, { type: d.type.replace(/\s*\((long, )?control\)$/, ''), kinds, controls });
  }
  return { list, pageKinds: {}, documents };
}
/**
 * Task 0153: the v6 set. Per document: [label, value, page] to cover (expected) and not to cover (must_not), its rendering
 * and the values OCR can't read on the made file (hard_for_ocr). A CVV or score counts only next to its label; a value of
 * the passport's machine-readable lines (MRZ) runs into other characters there, so it counts anywhere on its page.
 */
function v6Expected() {
  const set = JSON.parse(readFileSync(resolve(testPdfs, SET.expected), 'utf8'));
  const list = [];
  const mustNot = [];
  const person = [];
  const pageChecks = [];
  const unreadable = [];
  const documents = new Map();
  for (const d of set.documents) {
    // Owner 9 Dec 01:19: the places of values the generator made unreadable for a person (true review).
    for (const [, , page, box] of d.not_human_readable ?? []) unreadable.push({ file: d.file, page, box });
    const kinds = new Set();
    const hard = new Set(d.hard_for_ocr ?? []);
    for (const [label, value, page, box] of d.expected) {
      const entry = v6Value(SET.expected, d.file, label, value, page, box, hard.has(value));
      kinds.add(entry.kind);
      list.push(entry);
    }
    // B 14 Dec (NOW B4): with the answer key's place, for a value OCR places nowhere (must-not.mjs).
    const keyPlaces = mustNotKeyPlaces(d);
    d.must_not.forEach(([label, value, page], i) =>
      mustNot.push({ file: d.file, page, what: label, value, ...(keyPlaces[i] ? { keyBox: keyPlaces[i] } : {}) }));
    // Task 0166 (v7x): kinds and places only, never values, for the measures.
    for (const [label, , page, reason] of d.person ?? []) person.push({ file: d.file, page, kind: V6_KINDS[label], reason });
    for (const page of d.page_checks ?? []) pageChecks.push({ file: d.file, page });
    documents.set(d.file, { type: d.type, kinds, controls: [], rendering: d.rendering });
  }
  return { list, pageKinds: {}, documents, mustNot, contracts: set.contracts, settings: set.settings ?? null, person, pageChecks, unreadable };
}

/** Kinds that are numbers or dates: in a control document, one of these that the document should not hold is flagged. */
const NUMBER_KINDS = ['SSN', 'ITIN', 'EIN', 'DATE_OF_BIRTH', 'BANK_ROUTING_NUMBER', 'BANK_ACCOUNT_NUMBER', 'CREDIT_CARD_NUMBER',
  'CVV', 'PIN', 'CREDIT_SCORE', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER'];
/** A card number the sender already masked: only the last 4 digits shown (XXXX1005, ****1005). Tested, never kept. */
const MASKED_CARD = /^[X*•\s-]{4,}\d{4}$/i;

/* ---------- reading a PDF: text layer, OCR, vision ---------- */
/** Task 0183: a value's place on the original page (null: OCR did not read it) and the finding there. */
/** Task 0331: the found-but-asked items of one file: { case, kind, reason, truth } (places and codes only). */
function askedItems(caseName, file, findings, originalOf, expected, mustNot) {
  const pages = [...new Set(findings.filter((f) => f.toPerson && f.box && f.file === file).map((f) => f.page))];
  if (!pages.length) return [];
  const original = originalOf();
  const items = [];
  for (const p of pages) {
    const pg = original.pages.find((x) => x.page === p);
    const words = pg ? ocrWords(pg.image) : [];
    const truePlaces = expected.filter((v) => v.file === file && (v.page === p || v.page === null))
      .map((v) => v.box ?? placeOfValue(words, v.value));
    const mustNotPlaces = mustNot.filter((m) => m.file === file && m.page === p).map((m) => placeOfValue(words, m.value));
    for (const f of askedOnPage(findings, file, p)) {
      items.push({ case: caseName, kind: f.kind, reason: f.reason, truth: truthOf(f.box, truePlaces, mustNotPlaces) });
    }
  }
  return items;
}

function placed(findings, file, page, kind, value, image) {
  const box = placeOfValue(ocrWords(image), value);
  return { placed: box != null, finding: attribute(findings, { file, page, kind, box }) };
}

/* ---------- task 0171: the scorer's new way and its proof (the reads themselves are in readings.mjs) ---------- */
let useCache = false;       // this pass reads the new way
let fastNow = false;        // this pass reads the fast way (fast-score.mjs)
let visionQueue = serialQueue();
let readRoot = 'read';      // where this pass writes its reads in the run folder
let cacheInstance = null;
const firstLine = (cmd, cmdArgs) => {
  const r = spawnSync(cmd, cmdArgs, { encoding: 'utf8' });
  if (r.status !== 0) throw new Error(`scorer cache: ${cmd} ${cmdArgs.join(' ')} failed`);
  return `${r.stdout}${r.stderr}`.trim();
};
/** The cache and its keys: everything a page read or an OCR text depends on besides the file itself. */
function scorerCache() {
  if (cacheInstance) return cacheInstance;
  const javaVersion = firstLine('java', ['-version']);
  const tesseractVersion = firstLine('tesseract', ['--version']);
  // Tesseract's language data: the folder it names ("List of available languages in "<dir>" (n):"), language eng.
  const langs = firstLine('tesseract', ['--list-langs']);
  const tessdata = langs.match(/"([^"]+)"/)?.[1];
  const eng = tessdata && join(tessdata, 'eng.traineddata');
  if (!eng || !existsSync(eng)) throw new Error('scorer cache: Tesseract\'s eng.traineddata not found');
  const pdfPages = readFileSync(join(here, 'PdfPages.java'));
  cacheInstance = new ScorerCache({
    dir: join(workRoot, 'scorer-cache'),
    readKey: keyOf('PdfPages', pdfPages, PDFBOX, javaVersion),
    ocrKey: keyOf('tesseract', tesseractVersion, readFileSync(eng), JSON.stringify(TESSERACT_ARGS),
      process.env.TESSDATA_PREFIX ?? '', process.env.OMP_THREAD_LIMIT ?? ''),
  });
  cacheInstance.classes = join(cacheInstance.dir, 'classes', keyOf(pdfPages, PDFBOX, javaVersion));
  return cacheInstance;
}
/** One JVM reads every PDF in `todo` ({pdf, folder}); PdfPages is compiled once per version into the cache. */
const readMany = (todo) => readManyPdfs(todo, scorerCache().classes, workRoot);
/** Sets how the next reads are made: the new way (the scorer cache) or the old; share: the proof's vision sharing. */
function readNewWay(on, share = null, fast = false) {
  useCache = on && !fast;
  fastNow = on && fast;
  visionQueue = serialQueue();
  readingWay.cache = useCache ? scorerCache() : null;
  readingWay.shareVision = share;
  readingWay.visionStore = fast ? keptVision() : null;
}
/**
 * Owner 14 Dec 15:52 (B3 option A): the fast way keeps the vision model's answers across runs, by the picture's bytes,
 * the model, its address, the prompt and the settings (vision-store.mjs). --fresh-vision asks every page again and keeps
 * the new answers: the weekly fresh read. Test scorer only; the product never reads this store.
 */
let visionStoreInstance = null;
const keptVision = () => (visionStoreInstance ??= visionStore(join(workRoot, 'vision-cache'), { fresh: args.includes('--fresh-vision') }));

/**
 * Task 0225: the scorer's own vision model (--scorer-vision-model; default the round's vision model), so a round that
 * tries another vision model in the app is still scored by the same reader as the rounds it is compared with.
 */
const scorerVisionModel = () => option('--scorer-vision-model', '') || AI.visionModel;
/** Task 0225: where the scorer's vision model is asked (--scorer-vision-url; default the round's vision server). */
const scorerVisionUrl = () => option('--scorer-vision-url', '') || AI.visionBaseUrl;
/** Task 0166: the scorer's vision reads (readings.mjs), retried after a server error; counted for the scorecard. */
const pageVision = visionReader(() => ({ ...AI, visionBaseUrl: scorerVisionUrl(), visionModel: scorerVisionModel() }));
// The fast way sends every vision read through one queue (one at a time, as before), so reads asked ahead are not asked twice.
const visionNow = (png) => (fastNow ? visionQueue.run(png, () => pageVision.read(png)) : pageVision.read(png));
// B's 15:33 proposal: every read the scoring loop waits on is timed by step (counts and seconds only, never a value).
const steps = stepClock();
const vision = (png) => steps.wait('vision', () => visionNow(png));
const ocr = (png) => steps.sync('OCR', () => ocrRaw(png));
const ocrWords = (png) => steps.sync('OCR words', () => ocrWordsRaw(png));
const readPdf = (pdf, folder) => steps.sync('render', () => readPdfRaw(pdf, folder));

/* ---------- matching ---------- */
// Task 0183 follow-up: condense, occurrences and readable are in matching.mjs (tested there).
const sha256 = (file) => createHash('sha256').update(readFileSync(file)).digest('hex');
const words = (text) => (text.toLowerCase().match(/[a-z0-9]{2,}/g) ?? []);
function bag(list) { const m = new Map(); for (const w of list) m.set(w, (m.get(w) ?? 0) + 1); return m; }

/* ---------- the test database (one, used again by every round; task 0223) and the app ---------- */
const containerState = () => execFileSync('docker', ['ps', '-a', '--filter', `name=^/${container}$`, '--format', '{{.State}}'],
  { encoding: 'utf8' }).trim();
/**
 * The test database: the one kept from an earlier round when there is one (started again if it was stopped), else a new
 * one with a new password kept in dbDir (never printed). A container owner-run did not make here (no password kept) is
 * never touched: the round stops. Returns the password and whether the database is new.
 */
function ensureDatabase() {
  const state = containerState();
  if (state) {
    if (!existsSync(dbPasswordFile)) {
      throw new Error(`the container ${container} exists, but its password is not in ${dbDir}: remove it with --drop-db (it is this tool's own test database)`);
    }
    if (state !== 'running') execFileSync('docker', ['start', container], { stdio: 'ignore' });
    return { password: readFileSync(dbPasswordFile, 'utf8').trim(), fresh: false };
  }
  rmSync(dbDir, { recursive: true, force: true });
  mkdirSync(dbDir, { recursive: true });
  const password = randomUUID().replaceAll('-', '');
  writeFileSync(dbPasswordFile, password);
  execFileSync('docker', ['run', '-d', '--name', container, '-e', 'POSTGRES_DB=securedoc', '-e', 'POSTGRES_USER=securedoc',
    '-e', 'POSTGRES_PASSWORD', '-p', `127.0.0.1:${dbPort}:5432`, 'postgres:16-alpine'], { stdio: 'ignore', env: { ...process.env, POSTGRES_PASSWORD: password } });
  return { password, fresh: true };
}
/** Task 0223: an earlier round cut off can leave work the next app would pick up; such a database is not used again. */
function requireNoUnfinishedWork() {
  if (!sql(`select to_regclass('public.pipeline_jobs')`)) return;
  const open = Number(sql(`select count(*) from pipeline_jobs where status in ('READY', 'RUNNING', 'WAITING_RETRY')`));
  if (open > 0) throw new Error(`the test database holds ${open} unfinished processing step(s) from an earlier round: run again with --fresh-db`);
}
/**
 * Task 0223: the entity's policy as the first round found it is recorded; every later round puts it back first, so a
 * set's kinds switched on in an earlier round are not on in this one, and duplicates are accepted (the default).
 */
async function entityAsNew() {
  const state = existsSync(dbStateFile) ? JSON.parse(readFileSync(dbStateFile, 'utf8')) : null;
  if (!state) {
    const res = await fetch(`${base}/api/v1/business-admin/configuration`, { headers: PERSON });
    if (!res.ok) throw new Error(`reading the entity's first policy answered HTTP ${res.status}`);
    const { lockedItemsOn, ...policy } = (await res.json()).sensitiveDataPolicy;
    writeFileSync(dbStateFile, JSON.stringify({ created: new Date().toISOString(), policy }, null, 2));
    return;
  }
  const put = async (path, body) => {
    const res = await fetch(`${base}/api/v1/business-admin/${path}`, { method: 'PUT',
      headers: { ...PERSON, 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
    if (!res.ok) throw new Error(`putting the entity's first ${path} back answered HTTP ${res.status}: ${(await res.text()).slice(0, 300)}`);
  };
  await put('sensitive-data-policy', state.policy);
  await put('intake-settings', { acceptDuplicateDocuments: true });
  say(`Test database used again (made ${state.created}); the entity's first policy is back.`);
}
async function waitForDatabase() {
  for (let i = 0; i < 60 && spawnSync('docker', ['exec', container, 'pg_isready', '-U', 'securedoc'], { stdio: 'ignore' }).status !== 0; i++) await sleep(1000);
  await sleep(3000);
}
function install(password, run) {
  const init = spawnSync('powershell.exe', ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-Command',
    `. '${join(root, 'scripts', 'lib', 'LexaVaultTools.ps1')}'; Initialize-LexaVaultDatabase -Jar '${jar}' -DbUrl 'jdbc:postgresql://localhost:${dbPort}/securedoc' -DbUser 'securedoc' -DbPassword $env:OWNER_RUN_DB_PASSWORD -StateDir '${join(run, 'install')}'`],
  { env: { ...process.env, OWNER_RUN_DB_PASSWORD: password }, encoding: 'utf8' });
  writeFileSync(join(run, 'logs', 'install.log'), `${init.stdout}\n${init.stderr}`);
  if (init.status !== 0) throw new Error(`the install steps failed (${join(run, 'logs', 'install.log')})`);
}
function startApp(password, run) {
  const app = spawn('java', [`-Djava.io.tmpdir=${join(run, 'tmp')}`, '-jar', jar, '--spring.profiles.active=local',
    // Task 0223: the case files live with the database they belong to, so earlier rounds' cases keep theirs.
    `--securedoc.storage.local.root-path=${join(dbDir, 'storage')}`, `--platform.erase-log.location=${join(dbDir, 'erase-log')}`,
    `--securedoc.platform-admin.watched-folder-tenant-id=${ENTITY}`, '--securedoc.platform-admin.watched-folder-coordination-enabled=false',
    // Task 0181: --debug-trace writes the development debug trace of every test-set case to <run>\debug.
    ...(debugTrace ? ['--lexavault.debug.trace=true', `--lexavault.debug.trace-dir=${traceDirOf(run)}`,
      `--lexavault.debug.trace-run=${basenameOf(run)}`, `--lexavault.debug.trace-build=${context().commit}`] : []),
    ...(finalCheckVision === 'off' ? ['--securedoc.test.final-check-vision.enabled=false'] : [])], {
    cwd: run, detached: mode === 'review', stdio: ['ignore', openSync(join(run, 'logs', 'app.log'), 'a'), openSync(join(run, 'logs', 'app.err'), 'a')],
    env: { ...process.env, SPRING_DATASOURCE_URL: `jdbc:postgresql://localhost:${dbPort}/securedoc`, SPRING_DATASOURCE_USERNAME: 'securedoc',
      SPRING_DATASOURCE_PASSWORD: password, SERVER_PORT: String(appPort), SECUREDOC_NODE_ID: 'node-owner-run', SECUREDOC_AI_PROVIDER: 'openai-compatible',
      SECUREDOC_AI_BASE_URL: AI.baseUrl, SECUREDOC_AI_VISION_BASE_URL: AI.visionBaseUrl, SECUREDOC_AI_MODEL: AI.model, SECUREDOC_AI_VISION_MODEL: AI.visionModel,
      ...(AI.apiKey ? { SECUREDOC_AI_API_KEY: AI.apiKey } : {}), SECUREDOC_AI_REASONING_EFFORT: AI.reasoningEffort,
      SECUREDOC_AI_WARMUP_ENABLED: 'false', SECUREDOC_WATCHED_FOLDER_ENABLED: 'true', SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED: 'true',
      SECUREDOC_WATCHED_FOLDER_SCAN_INTERVAL_MS: '2000', SECUREDOC_WATCHED_FOLDER_ROOT_PATH: join(run, 'watched'),
      SECUREDOC_PROCESSING_PIPELINE_MODE: 'staged', SECUREDOC_PROCESSING_EXPORT_MODE: 'job', SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH: join(run, 'export'),
      SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH: join(run, 'logs', 'telemetry.jsonl'),
      SECUREDOC_READING_ENGINE: reading, SECUREDOC_READING_PYTHON_URL: reading === 'PYTHON' || args.includes('--reading-url') ? readingUrl : '',
      SECUREDOC_READING_PYTHON_CLEANUP: readingCleanUp === 'on' ? 'true' : 'false' },
  });
  if (mode === 'review') app.unref();
  return app;
}
async function waitForApp(app, run) {
  await until('the app to start', async () => {
    if (app && app.exitCode !== null) throw new Error('the app stopped while starting (logs\\app.log in the run folder)');
    try { return (await fetch(`${base}/actuator/health`)).ok; } catch { return false; }
  }, 240);
  if (run) await checkFinalCheckVision(join(run, 'logs', 'app.log'));
}
/** Task 0331: the round's --final-check-vision must be what the app says it runs with (STARTUP_SETTINGS, logged once ready). */
async function checkFinalCheckVision(logFile) {
  let seen = null;
  for (let i = 0; i < 30 && !(seen = finalCheckVisionOf(readFileSync(logFile, 'utf8'))); i++) await sleep(1000);
  const said = seen?.finalCheckVision ?? null;
  if (finalCheckVision === 'off' && said !== 'off-for-tests') {
    throw new Error(`--final-check-vision off: the app's STARTUP_SETTINGS show finalCheckVision=${said ?? '(not named: a jar without task 0338)'}, not off-for-tests`);
  }
  if (finalCheckVision === 'on' && said && said !== 'on') throw new Error(`the app runs with finalCheckVision=${said}, but the round asked for on`);
}
function stopProcess(pid) {
  if (!pid) return;
  spawnSync('taskkill', ['/PID', String(pid), '/T', '/F'], { stdio: 'ignore' });
}
/** Task 0223: removes the test database and its folder (password, first policy, case files). */
function removeDatabase() {
  // Owner 13 Dec 14:21 (STANDING-RULES 6): a throwaway database goes with its data (-v: its anonymous volume too).
  spawnSync('docker', ['rm', '-f', '-v', container], { stdio: 'ignore' });
  rmSync(dbDir, { recursive: true, force: true });
}

/* ---------- the round: the drops ---------- */
/**
 * The test set as folder drops: each folder of watched-drops-run2 and the PDFs from the test set. Task 0107: the
 * manifests keep their own contract numbers (the ones printed in the documents; every round has a new database), unless
 * --new-numbers; --typo changes the first one by two swapped digits.
 */
function makeDrops(run, roundNumber, roundId) {
  const source = join(testPdfs, SET.folder);
  const drops = [];
  readdirSync(source).filter((d) => statSync(join(source, d)).isDirectory()).sort().forEach((folder, i) => {
    const name = folder.replace(SET.prefix, '');
    if (only.length && !only.some((o) => name.startsWith(o))) return;
    if (!inSet(SET, folder)) return;
    const prepared = join(run, 'prepared', name);
    mkdirSync(prepared, { recursive: true });
    const files = readdirSync(join(source, folder)).filter((f) => f.toLowerCase().endsWith('.pdf'));
    for (const f of files) cpSync(originalOf(folder, f), join(prepared, f));
    const hasManifest = existsSync(join(source, folder, 'manifest.json'));
    let contract = `7${roundNumber}${String(i + 1).padStart(2, '0')}`;
    let typoed = false;
    if (hasManifest) {
      const manifest = JSON.parse(readFileSync(join(source, folder, 'manifest.json'), 'utf8'));
      if (newNumbers) {
        manifest.businessIdentifiers = { ...manifest.businessIdentifiers, contract_number: contract, member_number: contract.slice(1) };
      } else {
        contract = manifest.businessIdentifiers?.contract_number ?? contract;
        if (typo && !drops.some((d) => d.typo) && contract.length >= 2) {
          contract = contract.slice(0, -2) + contract.slice(-1) + contract.slice(-2, -1);
          manifest.businessIdentifiers = { ...manifest.businessIdentifiers, contract_number: contract };
          typoed = true;
        }
      }
      // Task 0181: the case is marked as a test-set case, so the development debug trace (local only) may trace it.
      manifest.metadata = { ...(manifest.metadata ?? {}), test_source: `${setName}/${folder}` };
      writeFileSync(join(prepared, 'manifest.json'), JSON.stringify(manifest, null, 2));
    }
    // Task 0223: the folder dropped carries the round's name, so the database used again sees a new drop each round.
    const drop = `${name}~${roundId}`;
    drops.push({ name, drop, folder, files, hasManifest, contract, typo: typoed,
      reference: `installed/${createHash('sha256').update(drop, 'utf8').digest('hex').slice(0, 12)}` });
  });
  return drops;
}

/**
 * The original of one file of a drop. Run 2's folders name files of the test set (or of long\); a set like real-v3
 * holds its PDFs in the folder itself.
 */
function originalOf(folder, f) {
  const places = SET.expected ? [join(testPdfs, SET.folder, folder, f)] : [join(testPdfs, f), join(testPdfs, 'long', f)];
  const original = places.find((p) => existsSync(p));
  if (!original) throw new Error(`not in the test set: ${f}`);
  return original;
}

/** Where each drop ended: taken (a case), refused (with its code), or waiting for its manifest. */
async function intakeResults(run, drops) {
  const watched = join(run, 'watched');
  const placed = (d) => ['_archive', '_problem'].find((sub) => {
    try { return readdirSync(join(watched, sub)).some((n) => n === d.drop || n.startsWith(`${d.drop}-`)); } catch { return false; }
  });
  // Drops are named only by a hash of the folder name (WatchedFolderDropReference): the first 12 hex of its SHA-256.
  // Task 0223: only this round's drops are read (the database is used again by every round).
  const refs = drops.map((d) => `'${d.reference}'`).join(',') || 'null';
  await until('every folder drop to be taken, refused or seen waiting', () => drops.every((d) => placed(d)
    || (!d.hasManifest && Number(sql(`select count(*) from intake_observations where status = 'WAITING_FOR_TRIGGER' and source_reference in (${refs})`)) > 0)), 600);
  const observations = rows(`select coalesce(source_reference, ''), status, coalesce(package_id::text, ''), coalesce(reason_code, '') from intake_observations where source_reference in (${refs})`);
  for (const d of drops) {
    d.where = placed(d) ?? 'still in the watched folder';
    const o = observations.find((r) => r[0] === d.reference);
    d.intake = o ? o[1] : (d.hasManifest ? 'not seen' : 'WAITING_FOR_TRIGGER');
    d.packageId = o?.[2] || null;
    const codes = sql(`select distinct substring(detail from 'LV-[A-Z]+-[0-9]+') from audit_records where resource_type = 'WatchedFolderIntake' and (resource_id::text = '${d.reference}' or detail like '%${d.reference}%') and detail like '%LV-%'`);
    d.codes = [...new Set([...(codes ? codes.split('\n') : []), ...(o?.[3] ? [o[3]] : [])])];
  }
}

/** Waits until every case is done or waits for a person (and every exported case's files are in the export folder). */
/** Anything that moves while LexaVault works on these cases: their status, their documents and their pipeline jobs. */
function progress(ids) {
  const list = ids.map((id) => `'${id}'`).join(',') || 'null';
  return sql(`select (select string_agg(status || updated_at::text, ',' order by id) from document_packages where id in (${list}))
    || (select coalesce(max(updated_at)::text, '') from documents where package_id in (${list}))
    || (select coalesce(max(updated_at)::text, '') || count(*) from pipeline_jobs where package_id in (${list}))`);
}
const STUCK_MINUTES = 15;

async function waitForCases(run, drops) {
  const cases = drops.filter((d) => d.packageId);
  const firstSeen = {};
  for (const c of cases) delete c.stuck;
  let last = ''; let lastChange = Date.now();
  await until('every case to finish or wait for a person', () => {
    // A case that shows no change at all for 15 minutes is stuck: it is reported as such, not waited for.
    const now0 = progress(cases.filter((c) => !firstSeen[c.packageId]).map((c) => c.packageId));
    if (now0 !== last) { last = now0; lastChange = Date.now(); }
    if (Date.now() - lastChange > STUCK_MINUTES * 60000) {
      for (const c of cases.filter((x) => !firstSeen[x.packageId])) c.stuck = statusOf(c.packageId);
      return true;
    }
    const now = new Map(rows(`select id::text, status from document_packages where id in (${cases.map((c) => `'${c.packageId}'`).join(',') || 'null'})`));
    for (const c of cases) {
      const status = now.get(c.packageId);
      const exported = status !== 'COMPLETED' || deliveredFiles(run, c.packageId).length > 0;
      if ((DONE.includes(status) || WAITING_FOR_A_PERSON.includes(status)) && exported) firstSeen[c.packageId] ??= Date.now();
      else delete firstSeen[c.packageId];
    }
    const left = cases.filter((c) => !firstSeen[c.packageId]).length;
    process.stdout.write(`\r  cases still processing: ${left}   `);
    return left === 0;
  }, waitMinutes * 60);
  process.stdout.write('\n');
  // The time of a case is until it first finished or waited for a person; a later wait (after a review) keeps it.
  for (const c of cases) c.settledAt ??= firstSeen[c.packageId];
}

/** The files the export folder received for one case, newest export cycle. */
function deliveredFiles(run, packageId) {
  const dir = join(run, 'export', ENTITY, packageId);
  if (!existsSync(dir)) return [];
  const cycles = readdirSync(dir).filter((c) => c.startsWith('cycle-')).sort((a, b) => Number(a.slice(6)) - Number(b.slice(6)));
  if (!cycles.length) return [];
  const cycle = join(dir, cycles.at(-1));
  return readdirSync(cycle).flatMap((doc) => readdirSync(join(cycle, doc)).map((f) => ({ documentId: doc, file: f, path: join(cycle, doc, f), cycle: cycles.at(-1) })));
}

/* ---------- scoring ---------- */
function enabledKinds() {
  const on = rows(`select kind_key from tenant_redaction_catalog where tenant_id = '${ENTITY}' and enabled`).map((r) => r[0]);
  return [...new Set([...on, ...LOCKED])].sort();
}

/**
 * Design chat 13 Dec 15:42 (fast-score.mjs): before the scoring loop, every PDF of the pass is rendered in one JVM, every
 * page image's OCR is made a few at a time, and the vision reads start in the loop's order on one queue.
 */
async function readAhead(run, drops, label) {
  // Every file of a drop the loop scores: its original always (the loop reads it for the items sent to a person even
  // when the file was not delivered, as before review), its delivered file when there is one.
  const files = [];
  for (const d of drops.filter((x) => x.packageId)) {
    const delivered = deliveredFiles(run, d.packageId);
    for (const file of d.files) {
      const out = delivered.find((x) => x.file === file);
      files.push({
        original: { pdf: join(run, 'prepared', d.name, file), folder: join(run, readRoot, 'original', d.name, file) },
        redacted: out ? { pdf: out.path, folder: join(run, readRoot, label, out.cycle, d.name, file) } : null });
    }
  }
  const t0 = Date.now();
  const todo = [...new Map(files.flatMap((f) => [f.original, f.redacted]).filter(Boolean)
    .filter((p) => !existsSync(join(p.folder, 'pages.json'))).map((p) => [p.folder, p])).values()];
  if (todo.length) steps.sync('render ahead', () => readMany(todo));
  const t1 = Date.now();
  const read = pagesToRead(files.map((f) => ({ original: f.original.folder, redacted: f.redacted?.folder ?? null })));
  for (const png of read.vision) visionNow(png);
  const n = Math.max(1, Math.floor(cpus().length / 2));
  const made = await steps.wait('OCR ahead', () => ocrAhead(read.ocr, TESSERACT_ARGS, n));
  const t2 = Date.now();
  const words = await steps.wait('OCR words ahead', () => wordsAhead(read.words, WORDS_ARGS, n));
  say(`Fast scoring (${label}): ${todo.length} PDFs rendered in one JVM in ${Math.round((t1 - t0) / 1000)} s; ${made} pages' OCR made`
    + ` ${n} at a time in ${Math.round((t2 - t1) / 1000)} s; ${words} original pages' OCR words in ${Math.round((Date.now() - t2) / 1000)} s;`
    + ` ${read.vision.length} vision reads queued.`);
}

/** Everything the scorecard shows, for every drop, case and file. Values never leave this function. */
async function score(run, drops, label, previous) {
  steps.reset();
  const started = performance.now();
  const { list: expected, documents, mustNot, contracts, person, pageChecks, unreadable } = expectedValues();
  const kinds = enabledKinds();
  const scored = { label, set: setName, at: new Date().toISOString(), kinds, drops: [], files: [], totals: {},
    // Task 0166: kinds and places only, for the measures (never a value).
    expected: expected.map((v) => ({ kind: v.kind, file: v.file, page: v.page ?? null, ...(v.box ? { box: v.box } : {}) })),
    expectedPerson: person ?? [], expectedPageChecks: pageChecks ?? [] };
  // Task 0171, the new way: every PDF this pass will read (each delivered file and its original, the same pairs as the
  // loop below), from the scorer cache or in one JVM, before the loop reads them from their folders as always.
  if (useCache) {
    const pairs = [];
    for (const d of drops.filter((x) => x.packageId)) {
      for (const out of deliveredFiles(run, d.packageId).filter((o) => d.files.includes(o.file))) {
        pairs.push({ pdf: join(run, 'prepared', d.name, out.file), folder: join(run, readRoot, 'original', d.name, out.file) });
        pairs.push({ pdf: out.path, folder: join(run, readRoot, label, out.cycle, d.name, out.file) });
      }
    }
    steps.sync('render ahead', () => scorerCache().readPdfs(pairs, readMany));
  }
  if (fastNow) await readAhead(run, drops, label);
  for (const d of drops) {
    const entry = { name: d.name, files: d.files, contract: d.contract, intake: d.intake, where: d.where, codes: d.codes, packageId: d.packageId, stuck: d.stuck };
    scored.drops.push(entry);
    if (!d.packageId) continue;
    const [pkg] = rows(`select status, extract(epoch from created_at)::bigint from document_packages where id = '${d.packageId}'`);
    entry.status = pkg?.[0];
    entry.seconds = d.settledAt && pkg ? Math.max(0, Math.round(d.settledAt / 1000 - Number(pkg[1]))) : null;
    entry.findings = await findingsOf(d.packageId);
    entry.findingsKey = findingsKey(entry.findings.list);
    entry.fieldCheck = await fieldCheckOf(d.packageId);
    entry.typo = d.typo || undefined;
    entry.unreadPages = entry.findings.list.filter((f) => f.kind === 'UNREAD_PAGE').length;
    const delivered = deliveredFiles(run, d.packageId);
    entry.delivered = delivered.length;
    // The pages LexaVault holds as unreadable, by file (a document is matched to its file by its SHA-256).
    const fileOf = new Map(d.files.map((f) => [sha256(join(run, 'prepared', d.name, f)), f]));
    // Task 0133: which file each finding is in (for the consistency per document type).
    for (const f of entry.findings.list) { f.file = fileOf.get(f.checksum) ?? null; delete f.checksum; }
    const unread = new Set(rows(`select d.checksum_value, f.page_number from findings f join documents d on d.id = f.document_id
      where d.package_id = '${d.packageId}' and f.entity_type = 'UNREAD_PAGE'`).map(([sum, page]) => `${fileOf.get(sum.toLowerCase())}#${page}`));
    for (const file of d.files) {
      const out = delivered.find((x) => x.file === file);
      // Speed-up 1: the delivered file's hash, so the as-proposed pass can tell a byte-identical file.
      const outSha = out ? sha256(out.path) : null;
      const reused = out ? reusableResult(previous, d.name, file, outSha, entry.findingsKey) : null;
      if (reused) {
        scored.files.push(reused);
        continue;
      }
      const result = { drop: d.name, file, delivered: Boolean(out), sha256: outSha, leaks: [], unreadAccepted: [], extra: [], pages: 0 };
      scored.files.push(result);
      if (SET.format === 'v6') result.v6 = { values: [], mustNot: [], asked: [] };
      // Task 0331: the items sent to a person whose value was already found and placed, with the key's truth at their
      // place on the original page (read only where such an item is).
      const originalOf = () => readPdf(join(run, 'prepared', d.name, file), join(run, readRoot, 'original', d.name, file));
      if (result.v6) result.v6.asked = askedItems(d.name, file, entry.findings.list, originalOf, expected, mustNot);
      if (!out) {
        if (result.v6) {
          for (const v of expected.filter((x) => x.file === file)) result.v6.values.push({ kind: v.kind, hard: v.hard, file, page: v.page, state: 'not delivered' });
          for (const m of mustNot.filter((x) => x.file === file)) result.v6.mustNot.push({ what: m.what, state: 'not delivered' });
        }
        continue;
      }
      const original = readPdf(join(run, 'prepared', d.name, file), join(run, readRoot, 'original', d.name, file));
      const redacted = readPdf(out.path, join(run, readRoot, label, out.cycle, d.name, file));
      result.pages = redacted.pages.length;
      if (redacted.pages.length !== original.pages.length) result.pageCountChanged = `${original.pages.length} -> ${redacted.pages.length}`;
      for (const page of redacted.pages) {
        const before = original.pages.find((p) => p.page === page.page);
        const imagePage = before && !before.hasText;
        const methods = [['text layer', () => page.text], ['OCR', () => ocr(page.image)]];
        if (imagePage) methods.push(['vision model', () => vision(page.image)]);
        const values = expected.filter((v) => v.file === file && (v.page === page.page || v.page === null));
        // B17: an ID barcode is a leak while it still decodes, whatever kinds are on (barcodes.mjs).
        for (const v of values.filter((x) => x.barcode || kinds.includes(x.kind))) {
          const by = [];
          if (v.barcode) by.push(...barcodeReadBy(v, page.image, before?.image)); else
          for (const [name, read] of methods) if (readable(v, await read())) by.push(name);
          // Design chat 13 Dec 18:30: on a page held as unreadable, accepted unchanged, it is listed apart (not a leak).
          if (by.length) (unread.has(`${file}#${page.page}`) ? result.unreadAccepted : result.leaks).push({ page: page.page, kind: v.kind, by,
            ...placed(entry.findings.list, file, page.page, v.kind, v.value, before?.image) });
        }
        // Extra redaction: visible words of the original page that the redacted page lost, apart from where the
        // expected values stand (each of their words, as often as the value is on the original page). Both pages are
        // read the same way from their renderings, so removed hidden text does not count: by OCR, or by the vision model
        // where the original page is an image (OCR can't read handwriting). A page LexaVault itself holds as
        // unreadable is left out: any reading of it is mostly noise.
        if (result.v6) await scoreV6Page(result.v6, expected, mustNot, file, page, before, methods, imagePage, entry.findings.list,
          unread.has(`${file}#${page.page}`));
        if (!before || unread.has(`${file}#${page.page}`)) continue;
        const look = imagePage ? vision : async (png) => ocr(png);
        const originalText = await look(before.image);
        const redactedText = await look(page.image);
        const a = bag(words(originalText));
        const b = bag(words(redactedText));
        for (const v of values) {
          const n = occurrences(v, originalText);
          for (const w of words(v.value)) if (a.has(w)) a.set(w, Math.max(0, a.get(w) - n));
        }
        // The TEST watermark makes OCR run words together ("tothe", "begiven"): a word counts as lost only if it is
        // also missing from the page's letters and digits run together.
        const [ca, cb] = [condense(originalText), condense(redactedText)];
        const inside = (c, w) => { let n = 0; for (let at = c.indexOf(w); at >= 0; at = c.indexOf(w, at + 1)) n++; return n; };
        let lost = 0;
        for (const [w, n] of a) {
          const missing = Math.max(0, n - (b.get(w) ?? 0));
          if (missing) lost += Math.min(missing, Math.max(0, inside(ca, w) - inside(cb, w)));
        }
        if (lost) result.extra.push({ page: page.page, words: lost, by: imagePage ? 'vision' : 'OCR' });
      }
    }
  }
  const cases = scored.drops.filter((d) => d.packageId);
  const all = cases.flatMap((c) => c.findings.list);
  scored.totals = {
    drops: scored.drops.length,
    accepted: cases.length,
    refused: scored.drops.filter((d) => d.where === '_problem').length,
    waiting: scored.drops.filter((d) => !d.packageId && d.where !== '_problem').length,
    automatic: cases.filter((c) => DONE.includes(c.status) && c.status !== 'FAILED' && !c.findings.toPerson).length,
    stuck: cases.filter((c) => c.stuck).length,
    casesWaitingForAPerson: cases.filter((c) => WAITING_FOR_A_PERSON.includes(c.status)).length,
    leaks: scored.files.reduce((n, f) => n + f.leaks.length, 0),
    unreadAccepted: scored.files.reduce((n, f) => n + (f.unreadAccepted?.length ?? 0), 0),
    extraWords: scored.files.reduce((n, f) => n + f.extra.reduce((m, e) => m + e.words, 0), 0),
    findings: all.length,
    withoutPlace: all.filter((f) => !f.place).length,
    toPerson: all.filter((f) => f.toPerson).length,
    unreadPages: cases.reduce((n, c) => n + c.unreadPages, 0),
    filesNotDelivered: scored.files.filter((f) => !f.delivered).length,
    filesReused: scored.files.filter((f) => f.reused).length,
  };
  scored.totals.automaticPercent = cases.length ? Math.round((100 * scored.totals.automatic) / cases.length) : 0;
  // A case still in Review counts whatever holds it (a finding, a page to check, the case field check, or nothing the
  // Review queue shows: that is listed too, as it is the case a person can't see why it waits).
  const inReview = (c) => ['PENDING_REVIEW', 'IN_REVIEW'].includes(c.status) || c.findings.toPerson > 0 || c.fieldCheck?.state === 'HELD';
  scored.totals.casesToReview = cases.filter(inReview).length;
  scored.reviewWithoutReason = cases.filter((c) => inReview(c) && c.findings.toPerson === 0 && c.fieldCheck?.state !== 'HELD').map((c) => c.name);
  if (documents) {
    Object.assign(scored, controlsAndConsistency(cases, documents));
    scored.totals.controlsFlagged = scored.controls.reduce((n, c) => n + c.flagged.length, 0);
  }
  if (SET.format === 'v6') scored.v6 = v6Totals(scored, cases, contracts, unreadable ?? []);
  scored.timing = timing(run, cases);
  scored.scoringVisionRetries = pageVision.retries();
  if (visionStoreInstance) scored.scoringVisionStore = { ...visionStoreInstance.stats(), weeklyFresh: args.includes('--fresh-vision') };
  const stepTimes = steps.summary(performance.now() - started);
  writeFileSync(join(run, `score-${label}${setNames.length > 1 ? `-${setName}` : ''}${readRoot === 'read' ? '' : '.new-way'}.steps.json`),
    JSON.stringify({ way: scorerWay, ...stepTimes }, null, 2));
  say(`Scoring time (${label}${readRoot === 'read' ? '' : ', new way'}): ${stepLine(stepTimes)}`);
  return scored;
}

/**
 * Task 0153: time per stage, measured (not fixed). Per stage, from the jobs table: the jobs done and their time from
 * queued to done; from the app's log: the time spent working (each stage's own durationMs line). Waiting = queued-to-done
 * minus working. Per vision page: the VISION_PAGE_READ / VISION_PAGE_NOT_READ lines. Counts and seconds only.
 */
const WORK_LINES = { TEXT: /DOCUMENT_EXTRACTION_COMPLETED .*?durationMs=(\d+)/g, FIND: /DOCUMENT_DETECTION_COMPLETED .*?durationMs=(\d+)/g,
  VISION: /VISION_PAGE_(?:READ|NOT_READ) .*?durationMs=(\d+)/g, REDACT: /DOCUMENT_REDACTION_COMPLETED .*?durationMs=(\d+)/g,
  EXPORT: /PACKAGE_DELIVERY_COMPLETED .*?durationMs=(\d+)/g };
function timing(run, cases) {
  const ids = cases.map((c) => `'${c.packageId}'`).join(',') || 'null';
  let log = '';
  try { log = readFileSync(join(run, 'logs', 'app.log'), 'utf8'); } catch { /* no log */ }
  // Speed-up 3: in a round of several sets the app log holds every set's cases; each set counts the lines of its own.
  if (setNames.length > 1) log = linesOfCases(log, cases.map((c) => c.packageId));
  const ms = (re) => [...log.matchAll(re)].map((m) => Number(m[1]));
  const stages = rows(`select stage, count(*), coalesce(extract(epoch from sum(updated_at - created_at)), 0),
    coalesce(extract(epoch from max(updated_at) - min(created_at)), 0) from pipeline_jobs
    where package_id in (${ids}) and status = 'DONE' group by stage order by min(created_at)`).map(([stage, jobs, total, span]) => {
    const work = WORK_LINES[stage] ? ms(WORK_LINES[stage]).reduce((a, b) => a + b, 0) / 1000 : null;
    const queued = Number(total);
    return { stage, jobs: Number(jobs), queuedToDone: Math.round(queued), working: work == null ? null : Math.round(work),
      waiting: work == null ? null : Math.max(0, Math.round(queued - work)), span: Math.round(Number(span)) };
  });
  const pages = ms(WORK_LINES.VISION).sort((a, b) => a - b);
  const at = (q) => (pages.length ? pages[Math.min(pages.length - 1, Math.floor(q * pages.length))] / 1000 : 0);
  const [round] = rows(`select coalesce(extract(epoch from max(updated_at) - min(created_at)), 0) from pipeline_jobs where package_id in (${ids})`);
  return { stages, visionPages: pages.length, visionAverage: pages.length ? pages.reduce((a, b) => a + b, 0) / pages.length / 1000 : 0,
    visionMedian: at(0.5), visionP90: at(0.9), visionMax: pages.length ? pages.at(-1) / 1000 : 0,
    roundSeconds: Math.round(Number(round?.[0] ?? 0)),
    // Task 0183: how many jobs waited at once, per stage (the app's PIPELINE_STATUS lines).
    waits: pipelineWaits(log) };
}

/**
 * Task 0153: one delivered page of the v6 set. A value to cover is covered when no reader (text layer, OCR, vision for an
 * image page) reads it on the delivered page, else missed. A must-not value is wrongly covered when a reader reads it on
 * the original page and none reads it on the delivered one; read on neither, it is unknown.
 * Task 0199, 0203: a must-not value OCR places on the original page (placeNear) is judged by that place instead: wrongly
 * covered when a delivered cover lies over at least COVER_SHARE of it, else kept.
 * Task 0183 follow-up (B, 3 Dec): on a page read without the vision model (typed), a must-not value about to be scored
 * wrongly covered is also looked for by the vision model on the delivered page. OCR of the delivered copy misreads a
 * character (a VIN's 0 as O, "15" as "1b" under the watermark) where a person still reads the value. Must-not only: a
 * value to cover is never looked for again, so no leak is hidden.
 */
/**
 * Task 0203: the share of a must-not value's place a delivered cover must lie over to count as covering it. Lower would
 * count a cover's edge grazing the next row (0199's v6b-29: 4% of the EIN's height) as covering a value a person still
 * reads in full; a tenth of the place hides at least part of a character.
 */
const COVER_SHARE = 0.1;
async function scoreV6Page(v6, expected, mustNot, file, page, before, methods, imagePage, findings = [], unreadPage = false) {
  const readBy = async (v, list) => {
    if (v.barcode) return barcodeReadBy(v, page.image, before?.image).length > 0; // B17: covered once it no longer decodes
    for (const [, read] of list) if (readable(v, await read())) return true;
    return false;
  };
  for (const v of expected.filter((x) => x.file === file && x.page === page.page)) {
    v6.values.push({ kind: v.kind, hard: v.hard, file, page: page.page, ...(v.box ? { box: v.box } : {}),
      state: valueState(await readBy(v, methods), unreadPage) });
  }
  if (!before) return;
  const originalMethods = [['text layer', () => before.text], ['OCR', () => ocr(before.image)]];
  if (imagePage) originalMethods.push(['vision model', () => vision(before.image)]);
  // Task 0235: a must-not value is read with OCR's look-alikes folded (must-not only), and the k-th value with the same
  // characters on the page is judged at the k-th place of them (must-not.mjs).
  const readByFolded = async (v, list) => {
    for (const [, read] of list) if (readable(v, await read()) || readableFolded(v.value, await read())) return true;
    return false;
  };
  const occurrence = new Map();
  for (const m of mustNot.filter((x) => x.file === file && x.page === page.page)) {
    const k = occurrence.get(condense(m.value)) ?? 0;
    occurrence.set(condense(m.value), k + 1);
    const there = await readByFolded(m, originalMethods);
    const still = await readByFolded(m, methods)
      || (there && !imagePage && await readByFolded(m, [['vision model', () => vision(page.image)]]));
    // Task 0203 (design chat 4 Dec 08:47; 0199 for a passport's machine-readable line): a must-not value with a place on
    // the original page is judged by that place: wrongly covered when a delivered cover (a redacted finding's box) lies
    // over at least COVER_SHARE of it, whatever a reader makes of the delivered copy; else kept. A stamp across a phone
    // (OCR reads "(663)" on both copies, vision skips it) no longer counts as covered, and a covered value counts as
    // covered however OCR reads around it. A value OCR places nowhere on the original keeps the reading test, unless the
    // answer key has its place (B 14 Dec, NOW B4): then it is judged at that place (must-not.mjs).
    const place = placeOfOccurrenceWithKey(ocrWords(before.image), m.value, k, m.keyBox ?? null);
    const unplaced = place ? null : placed(findings, file, page.page, null, m.value, before.image);
    const keyPlace = place ? null : m.keyBox ?? null;
    const state = mustNotState({ there, still, place,
      coveredThere: place != null && coveredAt(findings, { file, page: page.page, box: place }, COVER_SHARE),
      finding: unplaced?.finding ?? null,
      keyPlace, coveredAtKey: keyPlace != null && coveredAt(findings, { file, page: page.page, box: keyPlace }, COVER_SHARE) });
    const judgedAtKey = keyPlace != null && !still && !(there && unplaced?.finding);
    // Task 0183: the finding that covered it (detector, reason), for the benchmark report.
    v6.mustNot.push({ what: m.what, page: page.page, state, byPlace: place != null, ...(judgedAtKey ? { byKeyPlace: true } : {}),
      ...(state === 'wrongly covered' && judgedAtKey
        ? { placed: true, box: keyPlace, finding: attribute(findings, { file, page: page.page, kind: null, box: keyPlace }) }
        : {}),
      ...(state === 'wrongly covered' && !judgedAtKey ? (place
        // B 14 Dec (design chat 12:10): the place too (a box, never a value), so work10-report can name the cover's step.
        ? { placed: true, box: place, finding: attribute(findings, { file, page: page.page, kind: null, box: place }) }
        : unplaced) : {}) });
  }
}

/** Task 0153: the v6 totals: values covered and missed by kind (hard for OCR apart), must-not, cases, the traps. */
function v6Totals(scored, cases, contracts, unreadable = []) {
  const values = scored.files.flatMap((f) => f.v6?.values ?? []);
  const must = scored.files.flatMap((f) => f.v6?.mustNot ?? []);
  const byKind = {};
  for (const v of values) {
    const k = (byKind[v.kind] ??= { covered: 0, missed: 0, notDelivered: 0, hardCovered: 0, hardMissed: 0 });
    if (v.state === 'not delivered') k.notDelivered++;
    else if (v.hard) k[v.state === 'covered' ? 'hardCovered' : 'hardMissed']++;
    else k[v.state]++;
  }
  const inReview = (c) => ['PENDING_REVIEW', 'IN_REVIEW'].includes(c.status) || c.findings.toPerson > 0 || c.fieldCheck?.state === 'HELD';
  const trapList = SET.traps === 'all' ? (contracts ?? []).map((c) => c.folder) : (SET.traps ?? []);
  const traps = trapList.map((prefix) => {
    const drop = scored.drops.find((d) => d.name.startsWith(prefix));
    // Task 0273: the answer of a folder renamed by the drops too (v6e-02-...-2-2-2-2-3-4 was "?").
    const contract = contractFor(contracts, drop?.name);
    // Task 0156: pass = the check let the case go on (CLEAR), hold = it waits for a person (HELD).
    const state = drop?.fieldCheck?.state;
    const as = state === 'HELD' ? 'hold' : state ? 'pass' : null;
    return { drop: drop?.name ?? prefix, expected: contract?.field_check_expected ?? '?', outcome: drop ? fieldCheckText(drop) : 'no drop',
      ok: as !== null && as === contract?.field_check_expected };
  });
  return {
    values: values.length, covered: values.filter((v) => v.state === 'covered').length, missed: values.filter((v) => v.state === 'missed').length,
    notDelivered: values.filter((v) => v.state === 'not delivered').length,
    unreadAccepted: values.filter((v) => v.state === UNREAD_ACCEPTED).length,
    hard: values.filter((v) => v.hard).length, hardMissed: values.filter((v) => v.hard && v.state === 'missed').length,
    byKind,
    mustNot: must.length, wronglyCovered: must.filter((m) => m.state === 'wrongly covered').length,
    mustNotUnknown: must.filter((m) => m.state === 'unknown').length,
    mustNotReadingDiffers: must.filter((m) => m.state === 'reading differs').length, mustNotNotDelivered: must.filter((m) => m.state === 'not delivered').length,
    wronglyCoveredWhat: Object.entries(must.filter((m) => m.state === 'wrongly covered').reduce((o, m) => ({ ...o, [m.what]: (o[m.what] ?? 0) + 1 }), {}))
      .sort((a, b) => b[1] - a[1]).map(([w, n]) => `${w} ${n}`).join(', '),
    exported: cases.filter((c) => c.status === 'COMPLETED' && c.delivered > 0).length,
    review: cases.filter(inReview).length,
    // Owner 9 Dec 01:19/01:22: Review two ways; the R3 target is the system review share.
    reviewSplit: reviewSplit(cases.map((c) => ({ name: c.name, inReview: inReview(c), stopped: c.status === 'FAILED' || Boolean(c.stuck), fieldHeld: c.fieldCheck?.state === 'HELD',
      findings: c.findings.list })), unreadable, (name) => contractFor(contracts, name)?.era ?? null),
    stopped: cases.filter((c) => c.status === 'FAILED' || c.stuck).length,
    // Task 0331 (owner 11 Dec 16:33): items asked of a person though found and placed.
    foundButAsked: foundButAsked(scored.files.flatMap((f) => f.v6?.asked ?? [])),
    traps,
  };
}

/**
 * Task 0133. (a) Controls flagged: in a document that should give no findings, every finding (pages to check apart); in
 * a document with a control value, every number or date finding of a kind the document is not expected to hold, and a
 * card number that Review shows already masked (last 4 digits only). (b) Consistency: per document type and kind, how
 * many findings were automatic and how many went to a person; a type and kind that is automatic in some files and goes
 * to a person in others is "mixed". Kinds, counts and file names only.
 */
function controlsAndConsistency(cases, documents) {
  const controls = [];
  const byType = new Map();
  for (const c of cases) {
    for (const file of c.files) {
      const doc = documents.get(file);
      if (!doc) continue;
      const found = c.findings.list.filter((f) => f.file === file && f.kind !== 'UNREAD_PAGE');
      for (const f of found) {
        const key = `${doc.type}\t${f.kind}`;
        const t = byType.get(key) ?? { type: doc.type, kind: f.kind, automatic: 0, person: 0, filesAutomatic: new Set(), filesPerson: new Set() };
        if (f.toPerson) { t.person++; t.filesPerson.add(file); } else { t.automatic++; t.filesAutomatic.add(file); }
        byType.set(key, t);
      }
      if (!doc.controls.length) continue;
      const whole = doc.controls.some((x) => x.whole);
      const flagged = found.filter((f) => whole || f.maskedCard || (NUMBER_KINDS.includes(f.kind) && !doc.kinds.has(f.kind)));
      controls.push({ drop: c.name, file, type: doc.type, control: doc.controls.map((x) => x.label).join('; '),
        flagged: flagged.map((f) => ({ kind: f.kind, page: f.page, toPerson: f.toPerson, maskedCard: f.maskedCard,
          detector: f.detector, status: f.status, reason: f.reason })) });
    }
  }
  const consistency = [...byType.values()].sort((a, b) => a.type.localeCompare(b.type) || a.kind.localeCompare(b.kind))
    .map((t) => ({ type: t.type, kind: t.kind, automatic: t.automatic, person: t.person, filesAutomatic: t.filesAutomatic.size,
      filesPerson: t.filesPerson.size, mixed: t.filesAutomatic.size > 0 && t.filesPerson.size > 0 }));
  return { controls, consistency };
}

/**
 * The findings of one case: kind, page, status, whether it has a place, and whether it waits for a person and why
 * (the Review queue's reason). The Review answer also carries the found text: only id, kind, page and reason are kept.
 */
let hasPersonReason;
async function findingsOf(packageId) {
  const waiting = new Map();
  const masked = new Set();
  try {
    const res = await fetch(`${base}/api/v1/review-items?limit=1000&packageId=${packageId}`, { headers: {
      'X-Tenant-Id': ENTITY, 'X-Actor-Id': ACTOR, 'X-Actor-Roles': 'DOCUMENT_PROCESSOR,TENANT_IT_ADMIN' } });
    if (res.ok) for (const item of (await res.json()).items ?? []) {
      waiting.set(item.findingId, item.reason ?? 'no reason given');
      // Task 0133: a card number the sender already masked. Only this yes/no is kept, never the text.
      const text = item.foundText?.text;
      if (item.entityType === 'CREDIT_CARD_NUMBER' && typeof text === 'string' && MASKED_CARD.test(text.trim())) masked.add(item.findingId);
    }
  } catch { /* the app is gone: the list is empty */ }
  // Task 0105's own reason for a person (findings.person_reason), when the build has it; else Review's reason.
  hasPersonReason ??= sql("select count(*) from information_schema.columns where table_name = 'findings' and column_name = 'person_reason'") === '1';
  const list = rows(`select f.id::text, f.entity_type, coalesce(f.page_number::text, ''), f.status, (f.bbox_left is not null)::text,
    ${hasPersonReason ? "coalesce(f.person_reason, '')" : "''"}, lower(coalesce(d.checksum_value, '')),
    coalesce(f.bbox_left::text || ' ' || f.bbox_top::text || ' ' || f.bbox_width::text || ' ' || f.bbox_height::text, ''),
    coalesce(f.detector_name, '')
    from findings f join documents d on d.id = f.document_id where d.package_id = '${packageId}' order by 3, 2, 1`)
    .map(([id, kind, page, status, place, personReason, checksum, box, detector]) => ({ id, kind, page: Number(page) || null, status, place: place === 'true',
      detector, // Task 0183: the Review cost per detector
      ...(box ? { box: box.split(' ').map(Number) } : {}),
      toPerson: waiting.has(id), reason: waiting.has(id) ? (personReason || waiting.get(id)) : '',
      ...(waiting.has(id) ? { reasonFrom: personReason ? 'finding' : 'review' } : {}), checksum,
      ...(masked.has(id) ? { maskedCard: true } : {}) }));
  return { list, toPerson: list.filter((f) => f.toPerson).length };
}

/* ---------- the scorecard ---------- */
/**
 * Task 0166: the measures of a scorecard. As proposed, the before-review scorecard of the same round is the first one:
 * leaks before review, covered automatically and the reasons to a person come from it.
 */
function measuresOf(s, before) {
  const first = s.label === 'as-proposed' && before?.label === 'before-review' ? before : null;
  const findingsOfCard = (card) => card.drops.flatMap((d) => d.findings?.list ?? []);
  const v6Values = s.files.flatMap((f) => f.v6?.values ?? []);
  return measures({ now: s, first, kindsOn: s.kinds, values: s.files.some((f) => f.v6) ? v6Values : s.expected,
    findings: findingsOfCard(s), firstFindings: first ? findingsOfCard(first) : null,
    mustNot: s.files.some((f) => f.v6) ? s.files.flatMap((f) => f.v6?.mustNot ?? []) : null,
    traps: s.v6?.traps?.length ? s.v6.traps : null, timing: s.timing, cases: s.drops.filter((d) => d.packageId),
    expectedPerson: s.expectedPerson ?? [], expectedPageChecks: s.expectedPageChecks ?? [],
    reasonSource: reasonSourceOf(findingsOfCard(first ?? s)) });
}


function markdown(s, before) {
  const t = s.totals;
  const lines = [`# Owner test round ${s.round} · ${s.label}${s.set && s.set !== 'run2' ? ` · set ${s.set}` : ''}`, '',
    `${s.at.replace('T', ' ').slice(0, 16)} UTC · commit \`${s.commit}\` · text model ${s.textModel ?? 'not recorded'} · vision model ${s.visionModel ?? 'not recorded'}${s.scorerVisionModel && s.scorerVisionModel !== s.visionModel ? ` · scored with vision model ${s.scorerVisionModel}` : ''} · reasoning effort ${s.reasoningEffort ?? 'not recorded'}${s.finalCheckVision === 'off' ? ' · **manager\'s vision OFF (test run, task 0338)**' : ''} · AI server ${s.aiServer ?? s.ollama ?? 'not recorded'}${s.reading ? ` · reading ${s.reading}` : ''}${readingFallbacksMarkdown(s.reading, s.readingFallbacks)}${documentReadingsMarkdown(s.documentReadings)}${s.traceSize != null ? ` · worker trace ${megabytes(s.traceSize)} (${s.traceDir})` : ''}`, '',
    `Redaction kinds on for the entity (locked ones always on): ${s.kinds.join(', ')}`, '',
    ...(s.combined ? [`One round of the sets ${s.combined.join(' + ')} on one app (speed-up 3); the time per stage counts this set's cases (the waits per stage are the whole app's).`, ''] : []),
    '## Totals', '', '| | |', '|---|---|',
    `| Leaks (values still readable in a delivered file) | **${t.leaks}** |`,
    `| Unreadable page accepted unchanged (values on a page held as unreadable, released unchanged; apart from leaks) | ${t.unreadAccepted ?? 0} |`,
    ...(t.filesReused ? [`| Files scored before review and reused (same bytes, same findings) | ${t.filesReused} |`] : []),
    `| Extra redaction (words covered that are not sensitive) | ${t.extraWords} |`,
    `| Automatic (done before anyone touched it) | ${t.automatic} of ${t.accepted} cases (${t.automaticPercent}%) |`,
    `| Cases stuck (no change for ${STUCK_MINUTES} minutes) | ${t.stuck} |`,
    `| Cases waiting for a person | ${t.casesWaitingForAPerson} |`,
    `| Findings | ${t.findings} (sent to a person ${t.toPerson}, without a place ${t.withoutPlace}) |`,
    `| Unread pages | ${t.unreadPages} |`,
    `| Folder drops | ${t.drops}: ${t.accepted} taken, ${t.refused} refused, ${t.waiting} waiting |`,
    `| Files not delivered (yet) | ${t.filesNotDelivered} |`];
  if (s.controls) {
    lines.push(`| Cases to Review (in Review before anyone touched them: a finding, a page to check, the case field check, or other) | ${t.casesToReview} of ${t.accepted} |`,
      `| Controls flagged (should be 0) | ${t.controlsFlagged} |`,
      `| In Review with nothing in the Review queue (should be 0) | ${s.reviewWithoutReason?.length ?? 0}${s.reviewWithoutReason?.length ? `: ${s.reviewWithoutReason.join(', ')}` : ''} |`, '',
      `Target (round 5): 0 leaks, at most 2 of ${t.accepted} cases to Review. Here: ${t.leaks} leaks, ${t.casesToReview} to Review${t.leaks === 0 && t.casesToReview <= 2 ? ' (met)' : ' (not met)'}.`);
  }
  if (s.v6) {
    const v = s.v6;
    lines.push('', '## v6 score (task 0153)', '',
      `Values to cover: **${v.values}** (the expected file; the task named 235). Covered ${v.covered}, **missed ${v.missed}**, on an unreadable page accepted unchanged ${v.unreadAccepted ?? 0} (apart from missed), in files not delivered (yet) ${v.notDelivered}. Hard for OCR: ${v.hard} (missed ${v.hardMissed}).`, '',
      `Must-not values: ${v.mustNot} (the task named 419). **Wrongly covered ${v.wronglyCovered}**${v.wronglyCoveredWhat ? ` (${v.wronglyCoveredWhat})` : ''}; read on neither page ${v.mustNotUnknown}; kept (reading differs: placed nowhere, no cover, read only on the original) ${v.mustNotReadingDiffers ?? 0}; not delivered (yet) ${v.mustNotNotDelivered}.`, '',
      `Cases: exported ${v.exported}, to Review ${v.review}, stopped ${v.stopped} (of ${s.totals.accepted}).`, '',
      ...(v.reviewSplit ? [...splitMarkdown(v.reviewSplit), ''] : []),
      ...(v.foundButAsked ? [...askedMarkdown(v.foundButAsked), ''] : []),
      '| Kind | Covered | Missed | Hard for OCR: covered | Hard for OCR: missed | Not delivered |', '|---|---|---|---|---|---|',
      ...Object.entries(v.byKind).sort().map(([k, n]) => `| ${k} | ${n.covered} | ${n.missed} | ${n.hardCovered} | ${n.hardMissed} | ${n.notDelivered} |`),
      '', '| Trap | Field check expected | Outcome | As expected |', '|---|---|---|---|',
      ...v.traps.map((x) => `| ${x.drop} | ${x.expected} | ${x.outcome} | ${x.ok ? 'yes' : '**no**'} |`),
      '', `Field-check cases as expected: **${v.traps.filter((x) => x.ok).length} of ${v.traps.length}**.`);
  }
  if (s.expected) lines.push('', ...measuresMarkdown(measuresOf(s, before), s.set ?? setName));
  // Task 0183: leaks and over-redaction with the finding at each value's place, and the Review cost per cause.
  const first = s.label === 'before-review' ? s : before;
  if (first?.drops) lines.push('', ...setMarkdown(setFigures(first, s === first ? null : s, holdTrapsOf(first)),
    'Leaks, over-redaction and Review cost (task 0183)'));
  // Task 0331 (owner 12 Dec 11:35): the standard result block, the same in every report.
  if (first?.drops) lines.push('', '## Result block (owner 12 Dec)', '', ...resultBlockLines(resultBlock(first, s === first ? null : s, s.finalCheckVision ?? 'on'), true));
  if (s.timing) {
    const m = s.timing;
    lines.push('', '## Time per stage (task 0153: measured, not fixed)', '',
      `First job queued to last job done: ${m.roundSeconds} s. Vision pages read: ${m.visionPages}; per page ${m.visionAverage.toFixed(1)} s on average, median ${m.visionMedian.toFixed(1)} s, 90 % within ${m.visionP90.toFixed(1)} s, slowest ${m.visionMax.toFixed(1)} s.`
        + (s.scoringVisionRetries ? ` The scorer read ${s.scoringVisionRetries} page(s) again after a server error (HTTP 5xx).` : '')
        + (s.scoringVisionStore ? ` Scorer vision answers: ${s.scoringVisionStore.reused} kept from earlier runs, ${s.scoringVisionStore.fresh} read fresh${s.scoringVisionStore.weeklyFresh ? ' (weekly fresh read)' : ''}.` : ''), '',
      '| Stage | Jobs done | Queued to done (s, all jobs) | Working (s, from the log) | Waiting (s) | First queued to last done (s) |', '|---|---|---|---|---|---|',
      ...m.stages.map((x) => `| ${x.stage} | ${x.jobs} | ${x.queuedToDone} | ${x.working ?? '-'} | ${x.waiting ?? '-'} | ${x.span} |`));
  }
  if (before) {
    const b = before.totals;
    if (s.accepted) {
      lines.push('', '## What the stand-in reviewer did', '',
        'No person: every value finding with a place was redacted as proposed, every page to check marked checked with nothing added, the case approved. A finding without a place can\'t be redacted without a mark, so its case stays held.', '',
        '| Drop | Redacted as proposed | Pages marked checked | Approved | Still held because |', '|---|---|---|---|---|',
        ...Object.entries(s.accepted).map(([name, a]) => `| ${name} | ${a.confirmed} | ${a.pagesChecked} | ${a.approved ? 'yes' : '-'} | ${a.held.join('; ') || '-'} |`));
    }
    lines.push('', `## What changed since the first scorecard`, '', '| | Before | Now |', '|---|---|---|',
      ...[['Leaks', 'leaks'], ['Extra redaction (words)', 'extraWords'], ['Cases waiting for a person', 'casesWaitingForAPerson'], ['Findings', 'findings'],
        ['Findings sent to a person', 'toPerson'], ['Files not delivered', 'filesNotDelivered']].map(([n, k]) => `| ${n} | ${b[k]} | ${t[k]} |`));
    for (const d of s.drops.filter((x) => x.packageId)) {
      const was = before.drops.find((x) => x.name === d.name);
      if (!was) continue;
      const byId = new Map(was.findings.list.map((f) => [f.id, f]));
      // Same order every round (ids differ): by page, kind, then the decision.
      const order = (x, y) => (x.page ?? 0) - (y.page ?? 0) || x.kind.localeCompare(y.kind) || x.status.localeCompare(y.status);
      const added = d.findings.list.filter((f) => !byId.has(f.id)).sort(order);
      const changed = d.findings.list.filter((f) => byId.has(f.id) && byId.get(f.id).status !== f.status).sort((x, y) => order(x, y) || byId.get(x.id).status.localeCompare(byId.get(y.id).status));
      const removed = was.findings.list.filter((f) => !d.findings.list.some((x) => x.id === f.id)).sort(order);
      if (was.status === d.status && !added.length && !changed.length && !removed.length) continue;
      lines.push('', `**${d.name}** (case ${short(d.packageId)}): ${was.status} -> ${d.status}`);
      for (const f of added) lines.push(`- new: ${f.kind}, page ${f.page ?? '?'}`);
      for (const f of changed) lines.push(`- ${f.kind}, page ${f.page ?? '?'}: ${byId.get(f.id).status} -> ${f.status}`);
      for (const f of removed) lines.push(`- removed: ${f.kind}, page ${f.page ?? '?'}`);
    }
  }
  if (s.controls) {
    lines.push('', '## Controls flagged', '', 'Values or whole documents that must NOT give a finding. Kinds and pages only.', '',
      '| Drop | File | Type | Control | Flagged (kind, page) |', '|---|---|---|---|---|',
      ...s.controls.map((c) => `| ${c.drop} | ${c.file} | ${c.type} | ${c.control} | ${c.flagged.map((f) => `${f.kind} p${f.page ?? '?'}${f.toPerson ? ' (to a person)' : ''}${f.maskedCard ? ' (already masked)' : ''}`).join('; ') || 'none'} |`));
    const mixed = s.consistency.filter((c) => c.mixed);
    lines.push('', '## Consistency per document type', '',
      'Findings per document type and kind: automatic, or sent to a person. **Mixed** = automatic in some files of the type and sent to a person in others.', '',
      '| Document type | Kind | Automatic (files) | To a person (files) | Mixed |', '|---|---|---|---|---|',
      ...s.consistency.map((c) => `| ${c.type} | ${c.kind} | ${c.automatic} (${c.filesAutomatic}) | ${c.person} (${c.filesPerson}) | ${c.mixed ? '**mixed**' : '-'} |`),
      '', mixed.length ? `Mixed: ${mixed.map((c) => `${c.type} / ${c.kind}`).join('; ')}.` : 'Mixed: none.');
  }
  lines.push('', '## Intake', '', '| Drop | Files | Result | Code | Case | Status | Time |', '|---|---|---|---|---|---|---|');
  for (const d of s.drops) {
    const result = d.where === '_problem' ? 'refused' : d.packageId ? 'taken' : 'waiting';
    lines.push(`| ${d.name} | ${d.files.length} | ${result} (${d.intake}) | ${d.codes.join(' ') || '-'} | ${short(d.packageId)} | ${d.status ?? '-'}${d.stuck ? ' (stuck)' : ''} | ${d.seconds != null ? `${d.seconds} s` : '-'} |`);
  }
  if (SETS[s.set ?? setName]?.heldBack) {
    // Task 0289: the held-back set reports its scores only, so nobody can tune on its cases or files.
    lines.push('', 'Held-back set: the per-case and per-file lines are not shown (task 0289).', '');
    return lines.join('\n');
  }
  lines.push('', '## Findings per case', '', '| Drop | Findings | Kinds | Sent to a person (reasons) | Without a place | Unread pages | Case field check (task 0107) |', '|---|---|---|---|---|---|---|');
  for (const d of s.drops.filter((x) => x.packageId)) {
    const counts = (list) => Object.entries(list.reduce((m, f) => ({ ...m, [f]: (m[f] ?? 0) + 1 }), {})).map(([k, n]) => `${k} ${n}`).join(', ');
    const person = d.findings.list.filter((f) => f.toPerson);
    lines.push(`| ${d.name} | ${d.findings.list.length} | ${counts(d.findings.list.map((f) => f.kind)) || '-'} | ${person.length}${person.length ? ` (${counts(person.map((f) => f.reason || f.status))})` : ''} | ${d.findings.list.filter((f) => !f.place).length} | ${d.unreadPages} | ${fieldCheckText(d)} |`);
  }
  lines.push('', '## Per file', '', '| File | Delivered | Leaks (page: kind, read by) | Extra redaction (page: words) |', '|---|---|---|---|');
  for (const f of s.files) {
    lines.push(`| ${f.file} | ${f.delivered ? `yes, ${f.pages} pages${f.pageCountChanged ? ` (pages ${f.pageCountChanged})` : ''}` : 'no'} | ${f.leaks.map((l) => `p${l.page}: ${l.kind} (${l.by.join(', ')})`).join('; ') || (f.delivered ? 'none' : '-')} | ${f.extra.map((e) => `p${e.page}: ${e.words}`).join('; ') || (f.delivered ? 'none' : '-')} |`);
  }
  lines.push('', 'How to read this: README.md next to the tool. Values are never shown here, only kinds and pages.', '');
  return lines.join('\n');
}
/** Task 0183: the field-check cases built to be held (their hold is no Review cost). */
function holdTrapsOf(card) {
  return (card.v6?.traps ?? []).filter((t) => t.expected === 'hold').map((t) => t.drop);
}
function consoleSummary(s, file) {
  const t = s.totals;
  say('');
  say(`ROUND ${s.round} (${s.label})`);
  say(`  Leaks:             ${t.leaks}${t.leaks ? `  (${s.files.filter((f) => f.leaks.length).map((f) => `${f.file}: ${f.leaks.map((l) => `p${l.page} ${l.kind}`).join(', ')}`).join('; ')})` : ''}`);
  say(`  Extra redaction:   ${t.extraWords} words`);
  say(`  Automatic:         ${t.automatic} of ${t.accepted} cases (${t.automaticPercent}%); waiting for a person: ${t.casesWaitingForAPerson}`);
  say(`  Findings:          ${t.findings}; sent to a person ${t.toPerson}; without a place ${t.withoutPlace}; unread pages ${t.unreadPages}`);
  if (t.stuck) say(`  Stuck:             ${t.stuck} case(s), no change for ${STUCK_MINUTES} minutes (${s.drops.filter((d) => d.stuck).map((d) => `${d.name}: ${d.status}`).join(', ')})`);
  say(`  Intake:            ${t.accepted} taken, ${t.refused} refused, ${t.waiting} waiting`);
  if (s.controls) {
    say(`  To Review:         ${t.casesToReview} of ${t.accepted} cases (target: at most 2)`);
    say(`  Controls flagged:  ${t.controlsFlagged}`);
    say(`  Mixed (type/kind): ${s.consistency.filter((c) => c.mixed).map((c) => `${c.type} / ${c.kind}`).join('; ') || 'none'}`);
  }
  if (s.v6) {
    const v = s.v6;
    say(`  v6 values:         ${v.covered} covered, ${v.missed} missed, ${v.unreadAccepted ?? 0} on an unreadable page accepted unchanged, ${v.notDelivered} not delivered (of ${v.values}; hard for OCR missed ${v.hardMissed} of ${v.hard})`);
    say(`  v6 must-not:       ${v.wronglyCovered} wrongly covered of ${v.mustNot} (unknown ${v.mustNotUnknown}, reading differs ${v.mustNotReadingDiffers ?? 0})`);
    say(`  v6 cases:          exported ${v.exported}, Review ${v.review}, stopped ${v.stopped}; traps: ${v.traps.map((x) => `${x.drop} ${x.outcome} (expected ${x.expected})`).join('; ')}`);
    if (v.reviewSplit) say(`  ${splitLine(v.reviewSplit)}`);
    if (v.foundButAsked) say(`  ${askedLine(v.foundButAsked)}`);
  }
  say(`Scorecard: ${file}`);
}
function context() {
  let commit = 'unknown';
  try { commit = execFileSync('git', ['-C', root, 'rev-parse', '--short', 'HEAD'], { encoding: 'utf8' }).trim(); } catch { /* not a checkout */ }
  return { commit };
}
/**
 * Task 0139: the AI server must offer both models (GET /v1/models). The chat format states no server version; the
 * scorecard records the link and the two model names instead.
 */
async function aiServer() {
  let offered;
  try { offered = await listModels(AI.baseUrl, { apiKey: AI.apiKey }); } catch (e) { throw new Error(`the AI server at ${AI.baseUrl} is not reachable (${e.message})`); }
  if (!offered.includes(AI.model)) throw new Error(`the AI server at ${AI.baseUrl} does not offer the text model ${AI.model}`);
  if (AI.visionBaseUrl !== AI.baseUrl) {
    try { offered = await listModels(AI.visionBaseUrl, { apiKey: AI.apiKey }); } catch (e) { throw new Error(`the vision AI server at ${AI.visionBaseUrl} is not reachable (${e.message})`); }
  }
  if (!offered.includes(AI.visionModel)) throw new Error(`the AI server at ${AI.visionBaseUrl} does not offer the vision model ${AI.visionModel}`);
  if (scorerVisionUrl() !== AI.visionBaseUrl) {
    try { offered = await listModels(scorerVisionUrl(), { apiKey: AI.apiKey }); } catch (e) { throw new Error(`the scorer's AI server at ${scorerVisionUrl()} is not reachable (${e.message})`); }
  }
  if (!offered.includes(scorerVisionModel())) throw new Error(`the AI server at ${scorerVisionUrl()} does not offer the scorer's vision model ${scorerVisionModel()}`);
  if (reading === 'PYTHON') {
    // Task 0218: a round meant to measure the reading service stops when it is not there (the app would read standard).
    const health = await fetch(`${readingUrl}/v1/health`).then((r) => r.json()).catch(() => null);
    if (health?.status !== 'ok') throw new Error(`--reading python: the reading service at ${readingUrl} does not answer /v1/health`);
  }
  return { textModel: AI.model, visionModel: AI.visionModel, scorerVisionModel: scorerVisionModel(), reasoningEffort: AI.reasoningEffort, finalCheckVision,
    reading: reading === 'PYTHON' ? `python (${readingUrl}), clean-up ${readingCleanUp}` : 'standard', aiServer: AI.visionBaseUrl === AI.baseUrl ? AI.baseUrl : `${AI.baseUrl}, vision ${AI.visionBaseUrl}` };
}
/**
 * Task 0171: one scoring pass in the way asked for. The proof scores the old way first (its result makes the scorecard,
 * as without the switch), then the new way into read-new\ with the old way's vision answers, and writes the comparison:
 * every scored field (only `at` and `scoringVisionRetries` may differ) and every read file by its hash.
 */
async function scorePass(run, drops, label, previous) {
  if (scorerWay !== 'prove' && scorerWay !== 'prove-fast') {
    readNewWay(scorerWay === 'cache' || scorerWay === 'fast', null, scorerWay === 'fast');
    try { return await score(run, drops, label, previous); } finally { readNewWay(false); }
  }
  const t0 = Date.now();
  const old = await score(run, drops, label, previous);
  const t1 = Date.now();
  const oldRead = join(run, 'read');
  const newRead = join(run, 'read-new');
  readRoot = 'read-new';
  readNewWay(true, (png) => (png.startsWith(newRead) ? oldRead + png.slice(newRead.length) : null), scorerWay === 'prove-fast');
  let neu;
  try { neu = await score(run, drops, label, previous); } finally { readNewWay(false); readRoot = 'read'; }
  const t2 = Date.now();
  const plain = (x) => JSON.parse(JSON.stringify(x));
  const differences = diffScores(plain(old), plain(neu), MAY_DIFFER);
  const lines = proofMarkdown({ label, differences, reads: compareReads(oldRead, newRead),
    oldSeconds: Math.round((t1 - t0) / 1000), newSeconds: Math.round((t2 - t1) / 1000), cacheStats: { ...scorerCache().stats } });
  // Speed-up 3: in a round of several sets each set's proof has its own name.
  const tag = setNames.length > 1 ? `-${setName}` : '';
  writeFileSync(join(run, `score-${label}${tag}.new-way.json`), JSON.stringify(neu, null, 2));
  writeFileSync(join(run, `scorer-proof-${label}${tag}.md`), lines.join('\n') + '\n');
  mkdirSync(resultsDir, { recursive: true });
  writeFileSync(join(resultsDir, `${old.round ?? basenameOf(run)}${tag}-${label}-scorer-proof.md`), lines.join('\n') + '\n');
  say(`Scorer proof (${label}${tag ? `, set ${setName}` : ''}): ${differences.length ? `DIFFERENT in ${differences.length} field(s)` : 'EQUAL'}; `
    + `old way ${Math.round((t1 - t0) / 1000)} s, new way ${Math.round((t2 - t1) / 1000)} s`);
  return old;
}
const basenameOf = (p) => p.split(/[\\/]/).pop();
// Task 0350: where a run's trace goes. With --trace, C:\dev\lexavault\trace\<run id>; with --debug-trace only, <run>\debug.
function traceDirOf(run) {
  return workerTrace ? join(traceRoot(), basenameOf(run)) : join(run, 'debug');
}
/** Task 0350: before a traced run, the older unmarked trace runs beyond the last 3 are deleted (logged). */
function prepareTrace(run) {
  if (!workerTrace) return;
  const { deleted, freed } = makeRoomForRun(traceRoot(), basenameOf(run));
  say(`Worker trace: ${traceDirOf(run)}${deleted.length ? `; deleted older run(s) ${deleted.map((d) => d.name).join(', ')}, ${megabytes(freed)} freed` : ''}.`);
}
function traceSizeOf(run) {
  return workerTrace ? { traceDir: traceDirOf(run), traceSize: folderSize(traceDirOf(run)) } : {};
}
/** Task 0350: index.html in the run's trace folder: the result block, then every case (Review first). */
async function traceIndex(run, before, asProposed, dir = workerTrace ? traceDirOf(run) : null) {
  if (!dir) return;
  const blockLines = resultBlockLines(resultBlock(before, asProposed, before.finalCheckVision ?? 'on'));
  await traceKeyAndScore(before, dir);
  const file = writeIndex(dir, { round: before.round, set: before.set, blockLines, drops: before.drops ?? [],
    note: `Trace size ${megabytes(folderSize(dir))}.` });
  say(`Worker trace index: ${file}`);
}

/**
 * Design chat 13 Dec 10:47 item 2: every page file of the trace gets its answer-key block, and the run folder gets
 * worker-score.txt (each worker against the key; the Review cases, the first five for the design chat's loop). Only
 * for a made set with a v6-format key; a set without one is said and skipped.
 */
async function traceKeyAndScore(before, dir) {
  if (!SET.expected || SET.format !== 'v6') {
    say('Worker score: this set has no answer key with places; skipped.');
    return;
  }
  const key = JSON.parse(readFileSync(resolve(testPdfs, SET.expected), 'utf8'));
  const review = (before.drops ?? []).filter((d) => d.status === 'PENDING_REVIEW').map((d) => d.name).sort();
  // Design chat 13 Dec 14:20: the app writes some pages again for a few seconds after the cases end, which drops their key.
  const waited = await waitQuiet(dir);
  const r = keyAndScore(dir, key, before.set ?? setName, review);
  const check = keyCheck(dir);
  say(`Worker score: ${r.keyed} of ${r.pages} trace pages keyed${r.notInKey.length ? ` (${r.notInKey.length} not in the key)` : ''}`
    + ` after ${Math.round(waited / 1000)} s of quiet; ${r.scoreFile}`);
  // BACKLOG B 8: the key check, in key-check.txt beside the pages.
  say(check.ok ? `KEY CHECK PASS: all ${check.pages} trace pages carry their KEY block.`
    : `KEY CHECK FAIL: ${check.unkeyed.length} of ${check.pages} trace pages without their KEY block (${join(dir, 'key-check.txt')}).`);
}

function write(s, before) {
  // Automatic means done before anyone touched the case: a later scorecard keeps the first one's count.
  if (before) Object.assign(s.totals, { automatic: before.totals.automatic, automaticPercent: before.totals.automaticPercent });
  mkdirSync(resultsDir, { recursive: true });
  const file = join(resultsDir, `${s.round}-${s.label}${s.part ? '-part' : ''}.md`);
  writeFileSync(file, markdown(s, before));
  writeFileSync(join(s.run, `score-${s.label}.json`), JSON.stringify(s, null, 2));
  consoleSummary(s, file);
  // Task 0331 (owner 12 Dec 11:35): the standard block ends every set's result (as proposed, or before review alone).
  if (s.label === 'as-proposed' && before?.label === 'before-review') for (const l of resultBlockLines(resultBlock(before, s, s.finalCheckVision ?? 'on'))) say(l);
  else if (s.label === 'before-review' && mode === 'review') for (const l of resultBlockLines(resultBlock(s, null, s.finalCheckVision ?? 'on'))) say(l);
  return file;
}

/* ---------- a person who accepts every proposal ---------- */
const PERSON = { 'X-Tenant-Id': ENTITY, 'X-Actor-Id': ACTOR, 'X-Actor-Roles': 'DOCUMENT_PROCESSOR,BUSINESS_ADMIN,TENANT_IT_ADMIN' };
async function post(path, body) {
  const res = await fetch(base + path, { method: 'POST', headers: { ...PERSON, 'Content-Type': 'application/json' }, body: JSON.stringify(body ?? {}) });
  let json = null;
  try { json = JSON.parse(await res.text()); } catch { /* no JSON */ }
  return { status: res.status, code: json?.code ?? null };
}
const statusOf = (packageId) => sql(`select status from document_packages where id = '${packageId}'`);
/**
 * Unattended stand-in for a reviewer who changes nothing: every value finding with a place is redacted as proposed,
 * every page to check is marked checked with nothing added, and the case is approved for delivery. A finding without a
 * place can't be redacted without a mark (task 0100), so its case stays held, as it would for a person who adds none.
 * Returns, per drop, what was done and why a case is still held. Never shows a value.
 */
/** Task 0107: the case-field check of a case (outcomes per field; values are not kept). Null when it has none. */
async function fieldCheckOf(packageId) {
  const res = await fetch(`${base}/api/v1/packages/${packageId}/case-field-check`, { headers: PERSON });
  if (!res.ok) return null;
  const check = await res.json();
  return { state: check.state, outcomes: Object.fromEntries((check.fields ?? []).map((f) => [f.key, f.outcome])) };
}

/**
 * Task 0133: switches kinds on for the round's entity the way a Business Admin does (the saved policy plus these kinds,
 * through the policy API, so the product's own rules and audit apply), then checks the catalog says so. Before any drop.
 */
async function switchKindsOnly(asked) {
  // The catalog as the product stores it: unlike enabledKinds(), no kind is added as assumed on.
  const catalog = () => rows(`select kind_key from tenant_redaction_catalog where tenant_id = '${ENTITY}' and enabled`).map((r) => r[0]).sort();
  const onBefore = catalog();
  const res = await fetch(`${base}/api/v1/business-admin/configuration`, { headers: PERSON });
  if (!res.ok) throw new Error(`reading the entity's policy answered HTTP ${res.status}`);
  const policy = kindsOnlyPolicy((await res.json()).sensitiveDataPolicy, asked);
  const saved = await fetch(`${base}/api/v1/business-admin/sensitive-data-policy`, { method: 'PUT',
    headers: { ...PERSON, 'Content-Type': 'application/json' }, body: JSON.stringify(policy) });
  if (!saved.ok) throw new Error(`saving the kinds ${asked.kinds.join(', ')} answered HTTP ${saved.status}: ${(await saved.text()).slice(0, 300)}`);
  const on = catalog();
  const { missing, extra } = kindsOnlyMismatch(asked, on, onBefore);
  if (missing.length) throw new Error(`still off after saving the policy: ${missing.join(', ')}`);
  if (extra.length) throw new Error(`on after saving the policy, though not asked: ${extra.join(', ')}`);
  say(kindsOnlyLine(asked, on));
}

async function switchKindsOn(kinds, settings = null) {
  const read = async () => {
    const res = await fetch(`${base}/api/v1/business-admin/configuration`, { headers: PERSON });
    if (!res.ok) throw new Error(`reading the entity's policy answered HTTP ${res.status}`);
    return (await res.json()).sensitiveDataPolicy;
  };
  const policy = await read();
  // Task 0170: kinds the expected file needs off (settings.kinds_off): switched off, and the round stops if one stays on.
  const off = settings?.kinds_off ?? [];
  const clash = kinds.filter((k) => off.includes(k));
  if (clash.length) throw new Error(`the set switches on ${clash.join(', ')}, which its expected file needs off`);
  const enabled = [...new Set([...(policy.enabledEntityTypes ?? []), ...kinds])].filter((k) => !off.includes(k));
  const { lockedItemsOn, ...rest } = policy; // the server's to say, never sent (as the Admin screen does)
  // Task 0166: the setting the set's expected file was made for (a labelled last four is covered or not).
  const lastFour = settings?.mask_ssn_last_four;
  const res = await fetch(`${base}/api/v1/business-admin/sensitive-data-policy`, { method: 'PUT',
    headers: { ...PERSON, 'Content-Type': 'application/json' },
    body: JSON.stringify({ ...rest, enabledEntityTypes: enabled, ...(lastFour == null ? {} : { maskSsnLastFour: lastFour }) }) });
  if (!res.ok) throw new Error(`switching on ${kinds.join(', ')} answered HTTP ${res.status}: ${(await res.text()).slice(0, 300)}`);
  const on = enabledKinds();
  const missing = kinds.filter((k) => !on.includes(k));
  if (missing.length) throw new Error(`still off after saving the policy: ${missing.join(', ')}`);
  const stillOn = off.filter((k) => on.includes(k));
  if (stillOn.length) throw new Error(`still on after saving the policy (the expected file needs them off): ${stillOn.join(', ')}`);
  if (off.length) say(`Off for the round's entity (the expected file's setting): ${off.join(', ')}`);
  if (lastFour != null) {
    const stored = sql(`select mask_ssn_last_four from tenant_redaction_policies where tenant_id = '${ENTITY}'`);
    if (stored !== (lastFour ? 't' : 'f')) throw new Error(`"Treat labeled last-four SSNs as sensitive" is ${stored}, the expected file needs ${lastFour}`);
    say(`"Treat labeled last-four SSNs as sensitive": ${lastFour ? 'on' : 'off'} (the expected file's setting)`);
  }
  say(`Switched on for the round's entity: ${kinds.join(', ') || 'nothing more'}`);
}

async function acceptAsProposed(drops) {
  const done = {};
  for (const d of drops.filter((x) => x.packageId)) {
    const log = (done[d.name] = { confirmed: 0, pagesChecked: 0, fieldChecksKept: 0, approved: false, held: [] });
    for (let step = 0; step < 6; step++) {
      const status = statusOf(d.packageId);
      if (status === 'PENDING_FINAL_APPROVAL') {
        const r = await post(`/api/v1/packages/${d.packageId}/finalize`);
        if (r.status >= 300) { log.held.push(`approval refused: ${r.code ?? `HTTP ${r.status}`}`); break; }
        log.approved = true;
      } else if (status === 'PENDING_REVIEW' || status === 'IN_REVIEW') {
        const res = await fetch(`${base}/api/v1/review-items?limit=1000&packageId=${d.packageId}`, { headers: PERSON });
        const items = res.ok ? (await res.json()).items ?? [] : [];
        let acted = 0; let left = 0;
        for (const i of items) {
          if (i.entityType === 'UNREAD_PAGE') {
            const r = await post(`/api/v1/review-items/${i.findingId}/page-checked`, { reviewed: true, boxes: [] });
            if (r.status < 300) { log.pagesChecked++; acted++; } else { left++; log.held.push(`page ${i.pageNumber} check refused: ${r.code ?? `HTTP ${r.status}`}`); }
          } else if (!i.hasBoundingBox) {
            left++;
            log.held.push(`${i.fileName ?? 'a file'} p${i.pageNumber}: ${i.entityType} with no place`);
          } else {
            const r = await post(`/api/v1/review-items/${i.findingId}/confirm`, { reason: 'owner-run: accepted as proposed' });
            if (r.status < 300) { log.confirmed++; acted++; } else { left++; log.held.push(`${i.entityType} p${i.pageNumber}: ${r.code ?? `HTTP ${r.status}`}`); }
          }
        }
        // Task 0107: with no finding left, a held case-field check is kept as entered (the stand-in reviewer changes no
        // value), so the round can go on; the scorecard says so.
        if (items.length === 0) {
          const check = await fieldCheckOf(d.packageId);
          if (check?.state === 'HELD') {
            const r = await post(`/api/v1/packages/${d.packageId}/case-field-check/decision`,
              { choice: 'KEEP', reason: 'owner-run: kept as entered (stand-in reviewer)' });
            if (r.status < 300) { log.fieldChecksKept++; acted++; } else { left++; log.held.push(`case field check: ${r.code ?? `HTTP ${r.status}`}`); }
          }
        }
        // Something stays for a person: the case can't move on, so don't wait for it.
        if (!acted || left) break;
      } else break;
      // The next state: processing resumes after the last decision, so give it time.
      await until('the case to move on', () => statusOf(d.packageId) !== status, 1200).catch(() => {});
      let last = ''; let lastChange = Date.now();
      while (['PROCESSING', 'SUBMITTED', 'APPROVED'].includes(statusOf(d.packageId)) && Date.now() - lastChange < STUCK_MINUTES * 60000) {
        const now = progress([d.packageId]);
        if (now !== last) { last = now; lastChange = Date.now(); }
        await sleep(2000);
      }
    }
    log.held = [...new Set(log.held)];
  }
  return done;
}

/**
 * The round runs the jar in backend/securedoc-api/target, and the scorecard names this checkout's commit. A jar built
 * before the last backend commit would score older code under a newer name (task 0133, 2026-11-30), so the round stops
 * then. Uncommitted backend changes are not checked.
 */
function jarIsCurrent() {
  const lastBackend = Number(execFileSync('git', ['-C', root, 'log', '-1', '--format=%ct', '--', 'backend', ':!backend/**/*.md'],
    { encoding: 'utf8' }).trim());
  const built = Math.floor(statSync(jar).mtimeMs / 1000);
  if (lastBackend && built < lastBackend) {
    throw new Error(`the backend jar was built ${new Date(built * 1000).toISOString()}, before the last backend commit `
      + `(${new Date(lastBackend * 1000).toISOString()}): build it first (cd backend; mvn -Pdev-build -DskipTests package)`);
  }
}

/* ---------- the modes ---------- */
async function round() {
  for (const f of [jar, join(testPdfs, SET.folder), resolve(testPdfs, SET.expected ?? 'long')]) if (!existsSync(f)) throw new Error(`not found: ${f}`);
  jarIsCurrent();
  if (mode === 'review') {
    if (existsSync(keptFile)) throw new Error('a round is kept for review already: end it first with --after or --stop');
    try { await fetch(`${base}/actuator/health`); throw new Error(`port ${appPort} is in use: stop LexaVault first (.\\Stop-LexaVault-Local.ps1) or choose another with --port`); } catch (e) { if (e.message.startsWith('port')) throw e; }
  }
  useAi();
  const versions = await aiServer();
  const roundId = new Date().toISOString().replace(/[-:]/g, '').replace('T', '-').slice(0, 15);
  const run = join(workRoot, roundId);
  for (const d of ['storage', 'watched', 'prepared', 'logs', 'tmp', 'export', 'install']) mkdirSync(join(run, d), { recursive: true });
  say(`Round ${roundId} (set ${setName}). Run folder: ${run}`);
  // Task 0223: one test database, so one round at a time (a kept review round still has its app on it).
  if (existsSync(keptFile)) throw new Error('a round is kept for review on the test database: end it first with --after or --stop');
  if (existsSync(activeFile)) throw new Error('another round is running, or one was cut off: --stop ends it');
  if (args.includes('--fresh-db')) removeDatabase();
  const startedAt = new Date();
  let app; let kept = false; let traced = null;
  const { password, fresh } = ensureDatabase();
  try {
    await waitForDatabase();
    requireNoUnfinishedWork();
    say(`${fresh ? 'New test database' : 'Test database used again'}; install steps...`);
    install(password, run);
    say('Starting the app...');
    prepareTrace(run);
    app = startApp(password, run);
    // A round stopped half-way (Ctrl+C, the window closed) still ends its app and its throwaway database; one cut
    // off harder is ended with --stop.
    writeFileSync(activeFile, JSON.stringify({ round: roundId, run, pid: app.pid }));
    // Task 0223: the test database stays for the next round; one left with unfinished work is refused then.
    const end = () => { stopProcess(app.pid); rmSync(activeFile, { force: true }); process.exit(130); };
    for (const signal of ['SIGINT', 'SIGTERM', 'SIGHUP', 'SIGBREAK']) process.on(signal, end);
    await waitForApp(app, run);
    await entityAsNew();
    if (kindsOnly) await switchKindsOnly(kindsOnly);
    else if (SET.kindsOn) await switchKindsOn(SET.kindsOn, SET.format === 'v6' ? v6Expected().settings : null);
    const drops = makeDrops(run, roundId.replace('-', '').slice(4, 13), roundId);
    say(`Dropping ${drops.length} folders into the watched folder...`);
    for (const d of drops) renameSync(join(run, 'prepared', d.name), join(run, 'watched', d.drop));
    // The originals stay readable for the scoring: copy them back once the app has taken the folders.
    await intakeResults(run, drops);
    onlyThisRoundsCases(drops, startedAt);
    for (const d of drops) {
      mkdirSync(join(run, 'prepared', d.name), { recursive: true });
      for (const f of d.files) cpSync(originalOf(d.folder, f), join(run, 'prepared', d.name, f));
    }
    say(`Intake: ${drops.map((d) => `${d.name} ${d.packageId ? 'taken' : d.where === '_problem' ? 'refused' : 'waiting'}`).join(', ')}`);
    await waitForCases(run, drops);
    say('Scoring (text layer, OCR, and the vision model for image pages)...');
    const s = { round: roundId, run, part: only.length > 0, ...context(), ...versions, ...(await scorePass(run, drops, 'before-review')), readingFallbacks: readingFallbacksIn(run),
      documentReadings: documentReadingsIn(run), ...traceSizeOf(run) };
    write(s);
    traced = { s };
    await traceIndex(run, s, null);
    writeFileSync(join(run, 'drops.json'), JSON.stringify(drops, null, 2));
    if (mode === 'round' && !args.includes('--no-accept')) {
      say('');
      say('Accepting every proposal as it stands (a stand-in for a person who changes nothing), then scoring the delivered files...');
      const accepted = await acceptAsProposed(drops);
      await waitForCases(run, drops);
      const s2 = { round: roundId, run, part: only.length > 0, ...context(), ...versions, ...(await scorePass(run, drops, 'as-proposed', s)), accepted, readingFallbacks: readingFallbacksIn(run),
        documentReadings: documentReadingsIn(run), ...traceSizeOf(run) };
      say(`As proposed: ${s2.totals.filesReused} of ${s2.files.length} delivered files byte-identical to before review, with the same findings: their scores reused (speed-up 1).`);
      write(s2, s);
      traced = { s, s2 };
      await traceIndex(run, s, s2);
    }
    if (mode === 'review') {
      writeFileSync(keptFile, JSON.stringify({ round: roundId, run, pid: app.pid, part: only.length > 0, set: setName,
        aiLink: AI.baseUrl, textModel: AI.model, visionModel: AI.visionModel }));
      kept = true;
      say('');
      say('The app stays up for the review: open http://localhost:5173 (start the screen with .\\restart-ui.cmd if it is not running).');
      say('When the review is done: node test-tools\\owner-run\\owner-run.mjs --after');
    }
  } finally {
    if (!kept) stopProcess(app?.pid);
    rmSync(activeFile, { force: true });
    // Design chat 13 Dec 14:20: once the app is stopped nothing writes the trace again: key it a last time.
    if (!kept && traced) await traceIndex(run, traced.s, traced.s2 ?? null);
  }
}

/**
 * Speed-up 3 (owner 5 Dec 08:01): one round of several sets (--sets a,b) on one app. The sets must switch on the same
 * kinds and need the same settings (one entity), and their folders must have their own names (setsDisagree). Every
 * set's folders are dropped together; once all cases are done each set is scored against its own expected file, all
 * proposals are accepted together, and each set is scored again. A set's scorecards are written as round
 * <round>-<set>, its score files into <run>\sets\<set>, the folder benchmark-summary reads ("Set <set> run folder:").
 */
/** A set's READING_FALLBACK count in a round of several sets: the app log's lines of its own cases; null with no log. */
function setFallbacks(run, drops) {
  let log;
  try { log = readFileSync(join(run, 'logs', 'app.log'), 'utf8'); } catch { return null; }
  return countReadingFallbacks(linesOfCases(log, drops.map((d) => d.packageId)));
}
/** Task 0263 part 2: a set's documents by reading in a round of several sets (its own cases' lines); null with none. */
function setDocumentReadings(run, drops) {
  let log;
  try { log = readFileSync(join(run, 'logs', 'app.log'), 'utf8'); } catch { return null; }
  return documentReadings(linesOfCases(log, drops.map((d) => d.packageId)));
}
/** A set's plan for a round of several sets: the kinds it switches on, its settings and its folder names. */
function setPlan(name) {
  useSet(name);
  for (const f of [join(testPdfs, SET.folder), resolve(testPdfs, SET.expected ?? 'long')]) if (!existsSync(f)) throw new Error(`not found: ${f}`);
  const source = join(testPdfs, SET.folder);
  return { name, kindsOn: SET.kindsOn ?? [], settings: SET.format === 'v6' ? v6Expected().settings : null,
    folders: readdirSync(source).filter((d) => statSync(join(source, d)).isDirectory() && inSet(SET, d)).map((d) => d.replace(SET.prefix, '')) };
}
async function combinedRound() {
  if (mode !== 'round') throw new Error('--sets runs a plain round only (no --review)');
  if (only.length) throw new Error('--sets runs whole sets (no --only)');
  const plans = setNames.map(setPlan);
  const disagree = setsDisagree(plans);
  if (disagree) throw new Error(`the sets cannot share one round: ${disagree}`);
  if (!existsSync(jar)) throw new Error(`not found: ${jar}`);
  jarIsCurrent();
  useAi();
  const versions = await aiServer();
  const roundId = new Date().toISOString().replace(/[-:]/g, '').replace('T', '-').slice(0, 15);
  const run = join(workRoot, roundId);
  for (const d of ['storage', 'watched', 'prepared', 'logs', 'tmp', 'export', 'install']) mkdirSync(join(run, d), { recursive: true });
  say(`Round ${roundId} (sets ${setNames.join(' + ')}, one app). Run folder: ${run}`);
  for (const name of setNames) say(`Set ${name} run folder: ${join(run, 'sets', name)}`);
  if (existsSync(keptFile)) throw new Error('a round is kept for review on the test database: end it first with --after or --stop');
  if (existsSync(activeFile)) throw new Error('another round is running, or one was cut off: --stop ends it');
  if (args.includes('--fresh-db')) removeDatabase();
  const startedAt = new Date();
  let app;
  const { password, fresh } = ensureDatabase();
  try {
    await waitForDatabase();
    requireNoUnfinishedWork();
    say(`${fresh ? 'New test database' : 'Test database used again'}; install steps...`);
    install(password, run);
    say('Starting the app...');
    app = startApp(password, run);
    writeFileSync(activeFile, JSON.stringify({ round: roundId, run, pid: app.pid }));
    const end = () => { stopProcess(app.pid); rmSync(activeFile, { force: true }); process.exit(130); };
    for (const signal of ['SIGINT', 'SIGTERM', 'SIGHUP', 'SIGBREAK']) process.on(signal, end);
    await waitForApp(app, run);
    await entityAsNew();
    if (kindsOnly) await switchKindsOnly(kindsOnly);
    else if (plans[0].kindsOn.length) await switchKindsOn(plans[0].kindsOn, plans[0].settings);
    const bySet = setNames.map((name) => { useSet(name); return { name, drops: makeDrops(run, roundId.replace('-', '').slice(4, 13), roundId) }; });
    const drops = bySet.flatMap((b) => b.drops);
    say(`Dropping ${drops.length} folders (${bySet.map((b) => `${b.name} ${b.drops.length}`).join(', ')}) into the watched folder...`);
    for (const d of drops) renameSync(join(run, 'prepared', d.name), join(run, 'watched', d.drop));
    await intakeResults(run, drops);
    onlyThisRoundsCases(drops, startedAt);
    for (const b of bySet) {
      useSet(b.name);
      for (const d of b.drops) {
        mkdirSync(join(run, 'prepared', d.name), { recursive: true });
        for (const f of d.files) cpSync(originalOf(d.folder, f), join(run, 'prepared', d.name, f));
      }
    }
    say(`Intake: ${drops.map((d) => `${d.name} ${d.packageId ? 'taken' : d.where === '_problem' ? 'refused' : 'waiting'}`).join(', ')}`);
    await waitForCases(run, drops);
    const card = (b, extra) => ({ round: `${roundId}-${b.name}`, run: join(run, 'sets', b.name), appRun: run, combined: setNames, ...traceSizeOf(run),
      part: false, ...context(), ...versions, ...extra });
    say('Scoring (text layer, OCR, and the vision model for image pages)...');
    for (const b of bySet) {
      useSet(b.name);
      mkdirSync(join(run, 'sets', b.name), { recursive: true });
      say(`Set ${b.name}:`);
      b.before = card(b, { ...(await scorePass(run, b.drops, 'before-review')), readingFallbacks: setFallbacks(run, b.drops),
        documentReadings: setDocumentReadings(run, b.drops) });
      write(b.before);
      writeFileSync(join(run, 'sets', b.name, 'drops.json'), JSON.stringify(b.drops, null, 2));
    }
    writeFileSync(join(run, 'drops.json'), JSON.stringify(drops, null, 2));
    if (!args.includes('--no-accept')) {
      say('');
      say('Accepting every proposal as it stands (a stand-in for a person who changes nothing), then scoring the delivered files...');
      const accepted = await acceptAsProposed(drops);
      await waitForCases(run, drops);
      for (const b of bySet) {
        useSet(b.name);
        say(`Set ${b.name}:`);
        const mine = Object.fromEntries(b.drops.filter((d) => accepted[d.name]).map((d) => [d.name, accepted[d.name]]));
        const s2 = card(b, { ...(await scorePass(run, b.drops, 'as-proposed', b.before)), accepted: mine, readingFallbacks: setFallbacks(run, b.drops),
          documentReadings: setDocumentReadings(run, b.drops) });
        say(`As proposed (${b.name}): ${s2.totals.filesReused} of ${s2.files.length} delivered files byte-identical to before review, with the same findings: their scores reused (speed-up 1).`);
        write(s2, b.before);
      }
    }
  } finally {
    stopProcess(app?.pid);
    rmSync(activeFile, { force: true });
  }
}

/**
 * Task 0223: the scoring counts only the cases this round's drops made, after its start. A drop that ended in an
 * earlier round's case (or in a case made before this round) stops the round: its score would mix rounds.
 */
function onlyThisRoundsCases(drops, startedAt) {
  const ids = drops.filter((d) => d.packageId);
  if (!ids.length) return;
  const made = new Map(rows(`select id::text, extract(epoch from created_at)::bigint from document_packages
    where id in (${ids.map((d) => `'${d.packageId}'`).join(',')})`).map(([id, t]) => [id, Number(t)]));
  const earlier = ids.filter((d) => !(made.get(d.packageId) >= Math.floor(startedAt.getTime() / 1000) - 1));
  if (earlier.length) {
    throw new Error(`these drops ended in a case made before this round: ${earlier.map((d) => d.name).join(', ')} `
      + "(an earlier round's case; is Accept duplicate documents on?)");
  }
}

async function after(scoreIt) {
  if (!existsSync(keptFile) && !scoreIt) {
    // --stop with no kept round: end one that was cut off, if any.
    const cut = existsSync(activeFile) ? JSON.parse(readFileSync(activeFile, 'utf8')) : null;
    stopProcess(cut?.pid);
    rmSync(activeFile, { force: true });
    say(cut ? `Round ${cut.round} ended: app stopped (the test database stays; --drop-db removes it).` : 'No round was running.');
    return;
  }
  if (!existsSync(keptFile)) throw new Error('no round is kept for review (run one with --review first)');
  const kept = JSON.parse(readFileSync(keptFile, 'utf8'));
  // Task 0133: the kept round is scored with its own set.
  if (scoreIt && (kept.set ?? 'run2') !== setName) throw new Error(`the kept round used --set ${kept.set ?? 'run2'}: run --after --set ${kept.set ?? 'run2'}`);
  try {
    if (scoreIt) {
      const drops = JSON.parse(readFileSync(join(kept.run, 'drops.json'), 'utf8'));
      const before = JSON.parse(readFileSync(join(kept.run, 'score-before-review.json'), 'utf8'));
      say('Waiting for the exports the review released...');
      await waitForCases(kept.run, drops);
      useAi(kept);
      const s = { round: kept.round, run: kept.run, part: kept.part, ...context(), ...(await aiServer()), ...(await scorePass(kept.run, drops, 'after-review')) };
      write(s, before);
    }
  } finally {
    stopProcess(kept.pid);
    rmSync(keptFile, { force: true });
    say('The round is ended: app stopped (the test database stays for the next round; --drop-db removes it).');
  }
}

/**
 * Task 0133: --rewrite <run folder> writes a round's scorecards again from its saved score-*.json (no app, no database),
 * with this version's totals. Used when a scorecard rule is corrected after a round.
 */
function rewrite(run) {
  let before = null;
  for (const label of ['before-review', 'as-proposed', 'after-review']) {
    const file = join(run, `score-${label}.json`);
    if (!existsSync(file)) continue;
    const s = JSON.parse(readFileSync(file, 'utf8'));
    const cases = s.drops.filter((d) => d.packageId);
    const inReview = (c) => ['PENDING_REVIEW', 'IN_REVIEW'].includes(c.status) || c.findings.toPerson > 0 || c.fieldCheck?.state === 'HELD';
    s.totals.casesToReview = cases.filter(inReview).length;
    s.reviewWithoutReason = cases.filter((c) => inReview(c) && c.findings.toPerson === 0 && c.fieldCheck?.state !== 'HELD').map((c) => c.name);
    write(s, label === 'before-review' ? null : before);
    if (label === 'before-review') before = s;
  }
  if (!before) throw new Error(`no score-before-review.json in ${run}`);
}

try {
  if (args.includes('--rewrite')) rewrite(resolve(option('--rewrite', '')));
  else if (args.includes('--drop-db')) {
    if (existsSync(keptFile) || existsSync(activeFile)) throw new Error('a round is kept or running: end it first with --after or --stop');
    removeDatabase();
    say('The test database and its folder are removed.');
  }
  // Task 0350: --clear-traces deletes every worker-trace run folder not marked keep (only under the trace root).
  else if (args.includes('--clear-traces')) {
    const { deleted, freed } = clearTraces(traceRoot());
    say(`Clear-Traces: ${deleted.length} run folder(s) deleted under ${traceRoot()} (${deleted.map((d) => d.name).join(', ') || 'none'}), ${megabytes(freed)} freed.`);
  }
  // Design chat 13 Dec 14:20: --rekey-trace <run id> keys a finished traced run's pages again (and rewrites worker-score.txt
  // and index.html) from its own score files, for a run whose pages lost their key; the app must not be running for it.
  else if (args.includes('--rekey-trace')) {
    const id = option('--rekey-trace', '');
    const run = join(workRoot, id);
    const read = (label) => existsSync(join(run, `score-${label}.json`)) ? JSON.parse(readFileSync(join(run, `score-${label}.json`), 'utf8')) : null;
    const before = read('before-review');
    if (!id || !before) throw new Error(`no score-before-review.json in ${run}`);
    if (!SETS[before.set]) throw new Error(`unknown set ${before.set}`);
    useSet(before.set);
    await traceIndex(run, before, read('as-proposed'), join(traceRoot(), id));
  }
  // --group-sets with --sets: print which sets can share a round (qualify.mjs reads the line), start nothing.
  else if (args.includes('--group-sets')) console.log(`SET GROUPS: ${JSON.stringify(groupSets(setNames.map(setPlan)))}`);
  else if (setNames.length > 1) await combinedRound();
  else if (mode === 'round' || mode === 'review') await round();
  else await after(mode === 'after');
} catch (e) {
  console.error(`STOPPED: ${e.message}`);
  process.exit(1);
}

/** Task 0107: "HELD: contract_number LOOKS_ALIKE" or "CLEAR"; keys and outcomes only. */
function fieldCheckText(d) {
  if (!d.fieldCheck) return '-';
  // Task 0156: the outcomes that hold a case (DIFFERENT, CLOSE_UNCONFIRMED, NOT_READ), and those of checks before it.
  const open = Object.entries(d.fieldCheck.outcomes ?? {})
    .filter(([, o]) => ['DIFFERENT', 'CLOSE_UNCONFIRMED', 'NOT_READ', 'LOOKS_ALIKE', 'NOT_FOUND'].includes(o));
  return `${d.fieldCheck.state}${open.length ? `: ${open.map(([k, o]) => `${k} ${o}`).join(', ')}` : ''}${d.typo ? ' (typo on purpose)' : ''}`;
}
