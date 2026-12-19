import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import test from 'node:test';
import { bulkProgressText, bulkStateText, priorityName, priorityRank } from './words.ts';
import { fileURLToPath } from 'node:url';
import { SENSITIVITY_LEVELS, caseSensitivityLine, documentSensitivityNote, problemReason, sensitivityChoice, sensitivityName } from './words.ts';
import { readdirSync } from 'node:fs';
import { join } from 'node:path';
import { LV_CODES } from './lvErrorCodes.generated.ts';
import { MANUAL_WORDS, NAV, SENSITIVE_TYPES, brandHomeName, SENSITIVE_TYPES_HEADING, STAGE_NAMES, CASE_SEARCH_FALLBACK, firstThatFits, caseSearchPlaceholder, caseSearchPlaceholders, dashboardColumnName, fieldNameInSentence, findSensitiveType, sensitiveTypeName, screenTitle } from './words.ts';

const here = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(here, '..', '..', '..', '..');

/**
 * The redaction catalog (task 0062), read from the backend's kinds list (task 0317, `kinds.properties`): every kind a
 * policy can turn on (all but the AI-only person name, which has its own place), or the ones off for a new entity.
 */
function catalogKinds(which: 'policy' | 'off' = 'policy'): string[] {
  const source = readFileSync(resolve(repoRoot, 'backend', 'securedoc-domain', 'src', 'main', 'resources', 'detection',
    'kinds', 'kinds.properties'), 'utf8').replace(/\\\r?\n\s*/g, '');
  const value = (key: string) => source.match(new RegExp(`^${key.replace(/\./g, '\\.')}=(.*)$`, 'm'))?.[1].trim();
  const order = (value('kinds.order') ?? '').split('|').map((k) => k.trim()).filter(Boolean);
  return order.filter((kind) => which === 'off'
    ? value(`kind.${kind}.default`) === 'off'
    : value(`kind.${kind}.detection`) !== 'ai');
}

test('every sensitive type the policy can enable has a name in the vocabulary', () => {
  const types = catalogKinds();
  assert.equal(types.length, 12, `expected the catalog, found ${types.join(', ')}`);
  for (const type of types) {
    const known = findSensitiveType(type);
    assert.ok(known, `${type} has no name in words.ts`);
    assert.ok(known.detects.length > 0, `${type} has no description for the policy screen`);
  }
});

test('task 0043: every opt-in pattern kind has a name, a plural and a one-line "off by default" description', () => {
  const kinds = catalogKinds('off');
  assert.deepEqual([...kinds].sort(), ['BANK_ACCOUNT_NUMBER', 'CARD_EXPIRY', 'DRIVERS_LICENSE_NUMBER', 'ITIN', 'PASSPORT_NUMBER']);
  for (const kind of kinds) {
    const known = findSensitiveType(kind);
    assert.ok(known, `${kind} has no name in words.ts`);
    assert.ok(known.plural.length > 0);
    assert.ok(known.detects.endsWith('Off by default.'), `${kind}: the policy screen says it starts off`);
    assert.ok(!known.detects.includes('\n'), `${kind}: one line`);
  }
  // Task 0317: a kind with no code constant is named, but not a switch on today's policy card (0322 draws it).
  assert.equal(sensitiveTypeName('CARD_EXPIRY'), 'Card expiry date');
  assert.ok(!SENSITIVE_TYPES.some((t) => t.key === 'CARD_EXPIRY'), 'not offered on today\'s policy card');
  assert.equal(sensitiveTypeName('BANK_ROUTING_NUMBER'), 'Bank routing number');
  assert.equal(sensitiveTypeName('ITIN'), 'ITIN');
  assert.equal(sensitiveTypeName('DRIVERS_LICENSE_NUMBER'), 'Driver’s license number');
  // The four V1 kinds come first, in their old order.
  assert.deepEqual(SENSITIVE_TYPES.slice(0, 4).map((t) => t.key), ['SSN', 'DATE_OF_BIRTH', 'CREDIT_CARD_NUMBER', 'CREDIT_SCORE']);
});

test('one plain name per sensitive type, whatever spelling the server sends', () => {
  for (const spelling of ['SSN', 'Ssn', 'ssn', 'US_SSN', 'Us SSN']) assert.equal(sensitiveTypeName(spelling), 'Social Security Number');
  assert.equal(sensitiveTypeName('DATE_OF_BIRTH'), 'Date of birth');
  assert.equal(sensitiveTypeName('Date Of Birth'), 'Date of birth');
  assert.equal(sensitiveTypeName('CREDIT_CARD_NUMBER'), 'Credit card number');
  assert.equal(sensitiveTypeName('CREDIT_SCORE'), 'Credit score');
  assert.equal(sensitiveTypeName('MEDICAL_RECORD'), 'Medical record', 'an unknown type is sentence case, never a raw code');
  const names = SENSITIVE_TYPES.map((t) => t.name);
  assert.equal(new Set(names).size, names.length, 'names are unique');
});

test('stage and place names follow the spec', () => {
  assert.equal(STAGE_NAMES.intake, 'New');
  assert.equal(STAGE_NAMES.stopped, 'Stopped');
  assert.equal(NAV.cases, 'Cases');
  assert.equal(NAV.newCase, 'New case');
});

test('two field names that end in the same word say it once (U019)', () => {
  const fields = [
    { label: 'Contract Number', primary: true, searchable: true },
    { label: 'Member Number', primary: false, searchable: true },
  ];
  assert.equal(caseSearchPlaceholder(fields), 'Filter by contract or member number');
  assert.equal(caseSearchPlaceholder(fields, true), 'Contract or member number, or an action…');
  // A shared word only when both names have more than one word, and the last words match exactly.
  assert.equal(caseSearchPlaceholder([{ label: 'Number', primary: true }, { label: 'Member number', searchable: true }]),
    'Filter by number or member number');
  assert.equal(caseSearchPlaceholder([{ label: 'Loan number', primary: true }, { label: 'SSN last 4', searchable: true }]),
    'Filter by loan number or SSN last 4');
});

test('the filter tries the full wording, then the main field alone, then "Filter cases" (owner\'s U019 answer 1)', () => {
  const loan = [
    { label: 'Loan number', primary: true, searchable: true },
    { label: 'Borrower name', primary: false, searchable: true },
  ];
  assert.deepEqual(caseSearchPlaceholders(loan), ['Filter by loan number or borrower name', 'Filter by loan number', 'Filter cases']);
  assert.deepEqual(caseSearchPlaceholders([{ label: 'Loan number', primary: true }]), ['Filter by loan number', 'Filter cases']);
  assert.deepEqual(caseSearchPlaceholders([{ label: 'Borrower name', searchable: true }]), ['Filter by borrower name', 'Filter cases']);
  assert.deepEqual(caseSearchPlaceholders([]), ['Filter cases']);
  assert.deepEqual(caseSearchPlaceholders(undefined), ['Filter cases']);
});

test('the filter placeholder is the first text that fits; unknown widths fall back to the last (U019, U020)', () => {
  const texts = ['Filter by loan number or borrower name', 'Filter by loan number', CASE_SEARCH_FALLBACK];
  const widths: Record<string, number> = { [texts[0]]: 249.5, [texts[1]]: 140, [texts[2]]: 80 };
  const widthOf = (t: string) => widths[t] ?? null;
  assert.equal(firstThatFits(texts, widthOf, 280), texts[0]);
  assert.equal(firstThatFits(texts, widthOf, 249.5), texts[0]);
  assert.equal(firstThatFits(texts, widthOf, 249), texts[1]);
  assert.equal(firstThatFits(texts, widthOf, 100), 'Filter cases');
  assert.equal(firstThatFits(texts, () => null, 280), 'Filter cases');
  assert.equal(firstThatFits(texts, widthOf, Number.NaN), 'Filter cases');
  assert.equal(firstThatFits(texts, widthOf, null), 'Filter cases');
});

test('search placeholders use the configured field labels, never "contract"', () => {
  const fields = [
    { label: 'Loan number', primary: true, searchable: true },
    { label: 'Borrower name', primary: false, searchable: true },
  ];
  assert.equal(caseSearchPlaceholder(fields), 'Filter by loan number or borrower name');
  assert.equal(caseSearchPlaceholder(fields, true), 'Loan number or borrower name, or an action…');
  assert.equal(caseSearchPlaceholder([{ label: 'Borrower Name', primary: true }, { label: 'SSN last 4', searchable: true }]),
    'Filter by borrower name or SSN last 4');
  assert.equal(caseSearchPlaceholder([]), 'Filter cases');
  assert.equal(caseSearchPlaceholder(undefined, true), 'A case or an action…');
  for (const text of [caseSearchPlaceholder(fields), caseSearchPlaceholder([]), caseSearchPlaceholder([], true)]) {
    assert.doesNotMatch(text, /contract/i);
  }
});

test('field names inside a sentence are lower case; acronyms and mixed-case words keep their spelling', () => {
  assert.equal(fieldNameInSentence('Loan number'), 'loan number');
  assert.equal(fieldNameInSentence(' Borrower Name '), 'borrower name');
  assert.equal(fieldNameInSentence('Contract ID'), 'contract ID');
  assert.equal(fieldNameInSentence('MERS number'), 'MERS number');
  assert.equal(fieldNameInSentence('eNote reference'), 'eNote reference');
  assert.equal(fieldNameInSentence("Owner's name"), "owner's name");
});

test('sensitive types are never called entities (an entity is only a legal entity)', () => {
  assert.equal(SENSITIVE_TYPES_HEADING, 'Sensitive types');
  assert.doesNotMatch(SENSITIVE_TYPES_HEADING, /entit/i);
});

test('Columns on Cases: LexaVault columns by key in sentence case, case fields as configured', () => {
  const sys = (key: string, label: string) => dashboardColumnName({ key, label, kind: 'SYSTEM' });
  assert.equal(sys('intakeSource', 'Intake Source'), 'Intake source');
  assert.equal(sys('exportStatus', 'Export Status'), 'Export status');
  assert.equal(sys('lastUpdated', 'Last Updated'), 'Last updated');
  assert.equal(sys('exportCycles', 'Export Cycles'), 'Export cycles');
  // The key decides, not the label the server sends.
  assert.equal(sys('received', 'RECEIVED AT'), 'Received');
  // An unknown LexaVault column falls back to its label in sentence case.
  assert.equal(sys('newColumn', 'Delivery Folder'), 'Delivery folder');
  // A configured case field is shown exactly as configured.
  assert.equal(dashboardColumnName({ key: 'identifier:x', label: 'Loan Number ABA', kind: 'IDENTIFIER' }), 'Loan Number ABA');
});

test('Cases groups and case actions take their words from words.ts, not their own spelling (U018 follow-up)', () => {
  const desk = readFileSync(resolve(here, 'Desk.tsx'), 'utf8');
  for (const word of ['Needs you', 'Stopped', 'Delivered', 'Exported']) {
    assert.doesNotMatch(desk, new RegExp(`'${word}'|>${word}\b`), `Desk.tsx spells "${word}" itself`);
  }
  const data = readFileSync(resolve(here, 'data.ts'), 'utf8');
  for (const word of ['Process again', 'Continue manually']) {
    assert.doesNotMatch(data, new RegExp(`'${word}'`), `data.ts spells "${word}" itself`);
  }
});

test('the brand link is named after the application, or "LexaVault home" when branding sends no name', () => {
  assert.equal(brandHomeName('Acme Redact'), 'Acme Redact home');
  assert.equal(brandHomeName('  Acme  '), 'Acme home');
  for (const missing of [undefined, null, '', '   ']) assert.equal(brandHomeName(missing), 'LexaVault home', String(missing));
});

test("U021: the Continue manually touch note is the owner's wording", () => {
  assert.equal(MANUAL_WORDS.touchNote, 'Marking values by hand works best on a computer.');
});

test('U026: every screen has its own page title, the product name last', () => {
  assert.equal(screenTitle('/', 'LexaVault'), 'Cases · LexaVault');
  assert.equal(screenTitle('/case/abc', 'LexaVault'), 'Case · Cases · LexaVault');
  assert.equal(screenTitle('/intake', 'LexaVault'), 'New case · LexaVault');
  assert.equal(screenTitle('/help/error-codes/LV-INT-001', 'LexaVault'), 'Error codes · Help · LexaVault');
  assert.equal(screenTitle('/review', 'LexaVault'), 'Review · LexaVault');
  assert.equal(screenTitle('/reports', 'LexaVault'), 'Reports · LexaVault');
  assert.equal(screenTitle('/admin/policy', 'LexaVault'), 'Redaction & retention · Admin · LexaVault');
  assert.equal(screenTitle('/admin/audit', 'LexaVault'), 'Audit trail · Admin · LexaVault');
  assert.equal(screenTitle('/admin', 'LexaVault'), 'Admin · LexaVault');
  assert.equal(screenTitle('/support/incidents', 'Northwind'), 'Support · Northwind');
  assert.equal(screenTitle('/support/incidents/x', 'LexaVault'), 'Problem · Support · LexaVault');
  assert.equal(screenTitle('/technical-exceptions/x', 'LexaVault'), 'Problem · Support · LexaVault');
  assert.equal(screenTitle('/packages/x/manual-processing', 'LexaVault'), 'Continue manually · LexaVault');
  assert.equal(screenTitle('/somewhere', 'LexaVault'), 'LexaVault');
  // Task 0029
  assert.equal(screenTitle('/waiting', 'LexaVault'), 'Waiting for you · LexaVault');
  assert.equal(screenTitle('/support/export', 'LexaVault'), 'Export · Support · LexaVault');
});

/* ---------- Task 0021: sensitivity levels ---------- */

test('0021: each level has its plain name, and nothing sent is Standard', () => {
  assert.deepEqual([...SENSITIVITY_LEVELS], ['STANDARD', 'CONFIDENTIAL', 'HIGHLY_CONFIDENTIAL']);
  assert.equal(sensitivityName('STANDARD'), 'Standard');
  assert.equal(sensitivityName('CONFIDENTIAL'), 'Confidential');
  assert.equal(sensitivityName('HIGHLY_CONFIDENTIAL'), 'Highly Confidential');
  assert.equal(sensitivityName(null), 'Standard');
  assert.equal(sensitivityName(undefined), 'Standard');
  assert.equal(sensitivityName(''), 'Standard');
});

test('0023 A4: a level choice starts at Standard when nothing (or nothing known) is saved', () => {
  assert.equal(sensitivityChoice(null), 'STANDARD');
  assert.equal(sensitivityChoice(undefined), 'STANDARD');
  assert.equal(sensitivityChoice(''), 'STANDARD');
  assert.equal(sensitivityChoice('TOP_SECRET'), 'STANDARD');
  assert.equal(sensitivityChoice('confidential'), 'STANDARD');
  assert.equal(sensitivityChoice('STANDARD'), 'STANDARD');
  assert.equal(sensitivityChoice('CONFIDENTIAL'), 'CONFIDENTIAL');
  assert.equal(sensitivityChoice('HIGHLY_CONFIDENTIAL'), 'HIGHLY_CONFIDENTIAL');
});

test('0021/0022: the case panel line is the owner’s wording with the case’s own level, Standard when none was sent', () => {
  assert.equal(caseSensitivityLine('HIGHLY_CONFIDENTIAL'), 'Sensitivity: Highly Confidential, as sent by the source system');
  assert.equal(caseSensitivityLine('CONFIDENTIAL'), 'Sensitivity: Confidential, as sent by the source system');
  assert.equal(caseSensitivityLine(undefined), 'Sensitivity: Standard, as sent by the source system');
});

test('0021: a document shows its own level only when it differs from the case level', () => {
  assert.equal(documentSensitivityNote('CONFIDENTIAL', 'CONFIDENTIAL'), null);
  assert.equal(documentSensitivityNote(undefined, 'STANDARD'), null);
  assert.equal(documentSensitivityNote('STANDARD', undefined), null);
  assert.equal(documentSensitivityNote('HIGHLY_CONFIDENTIAL', 'CONFIDENTIAL'), 'Highly Confidential');
  assert.equal(documentSensitivityNote('STANDARD', 'CONFIDENTIAL'), 'Standard');
});

test('0021: a refused level reads as LV-DLV-003 in Support', () => {
  const reason = problemReason('DELIVERY_SENSITIVITY_REFUSED');
  assert.equal(reason.known, true);
  assert.equal(reason.title, 'Destination refused the sensitivity level');
  // Task 0025: the code is in the label ("title · code"), no longer written into the sentence.
  assert.equal(reason.code, 'LV-DLV-003');
  assert.equal(reason.label, 'Destination refused the sensitivity level · LV-DLV-003');
  assert.equal(reason.sentence, 'The destination doesn\'t accept the case\'s or a document\'s sensitivity level.');
});

test('0021: the level appears only in the case panel, New case, the watched-folder setting and (0081) Reports (no badge elsewhere)', () => {
  const studio = resolve(here);
  const allowed = new Set(['CaseDrawer.tsx', 'Intake.tsx', join('admin', 'IntegrationsArea.tsx'), 'words.ts', join('reports', 'Reports.tsx'), join('reports', 'DailyTab.tsx')]);
  const pattern = /sensitivityName|caseSensitivityLine|documentSensitivityNote|SENSITIVITY_NAMES|sensitivityLevel|effectiveSensitivityLevel/;
  const offenders: string[] = [];
  const walk = (dir: string, rel: string) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const path = join(dir, entry.name);
      const relPath = rel ? join(rel, entry.name) : entry.name;
      if (entry.isDirectory()) { walk(path, relPath); continue; }
      if (!/\.tsx?$/.test(entry.name) || /\.test\.ts$/.test(entry.name)) continue;
      if (!allowed.has(relPath) && pattern.test(readFileSync(path, 'utf8'))) offenders.push(relPath);
    }
  };
  walk(studio, '');
  // UploadCapture and ScanCapture only pass the New case choice on (gate.sensitivity); they show nothing.
  assert.deepEqual(offenders.filter((f) => f !== 'UploadCapture.tsx' && f !== 'ScanCapture.tsx'), []);
});

/* ---------- Task 0023 C1/C3: new processing and redaction-check codes ---------- */

test('0023 C1/C3 / 0025: each processing and redaction-check code reads as its LV code from the registry, with no internal code or content', () => {
  // Task 0025: the hand-written words were replaced by the registry; the redaction-check refusals share LV-RED-002 and
  // their exact reason stays under Technical details.
  const expected: Record<string, string> = {
    PROCESSING_DISPATCH_EXHAUSTED: 'LV-PRC-008',
    PROCESSING_LICENSE_DENIED: 'LV-LIC-001',
    REDACTION_LOCATION_MISSING: 'LV-RED-001',
    REDACTION_SOURCE_PAGES_UNKNOWN: 'LV-RED-002',
    REDACTION_PAGE_COUNT_MISMATCH: 'LV-RED-002',
    REDACTION_TARGETS_NOT_APPLIED: 'LV-RED-002',
    REDACTION_OUTPUT_EMPTY: 'LV-RED-002',
    REDACTION_TEXT_LAYER_REMAINS: 'LV-RED-002',
    REDACTION_ANNOTATIONS_REMAIN: 'LV-RED-002',
    REDACTION_HIDDEN_CONTENT_REMAINS: 'LV-RED-002',
    REDACTION_REGION_NOT_COVERED: 'LV-RED-002',
    REDACTION_OUTPUT_UNPARSABLE: 'LV-RED-002',
  };
  for (const [code, lv] of Object.entries(expected)) {
    const reason = problemReason(code);
    assert.equal(reason.known, true, code);
    assert.equal(reason.code, lv, code);
    assert.equal(reason.title, LV_CODES[lv].title, code);
    assert.equal(reason.sentence, LV_CODES[lv].description, code);
    assert.equal(reason.label, `${LV_CODES[lv].title} · ${lv}`, code);
    assert.doesNotMatch(`${reason.label} ${reason.sentence}`, /[A-Z]{3,}_/, code);
    assert.equal(problemReason(code.toLowerCase()).code, lv, `${code} in lower case`);
  }
  assert.equal(problemReason('REDACTION_LOCATION_MISSING').label, 'A finding has no location · LV-RED-001');
});

test('0025: the screen words for codes come only from the registry (no second list, no MODEL_TIMEOUT)', () => {
  const source = readFileSync(join(resolve(here), 'words.ts'), 'utf8');
  assert.doesNotMatch(source, /PROBLEM_REASONS|MODEL_TIMEOUT|OCR_TIMEOUT/);
  for (const gone of ['MODEL_TIMEOUT']) {
    assert.equal(problemReason(gone).known, false, gone);
    assert.equal(problemReason(gone).code, 'LV-SYS-001', gone);
  }
});

test('task 0079: Bulk is named, comes last, and a migration says how far it is', () => {
  assert.deepEqual(['URGENT', 'NORMAL', 'LOW', 'BULK', undefined, 'x'].map(priorityName), ['Urgent', 'Normal', 'Low', 'Bulk', 'Normal', 'Normal']);
  assert.deepEqual(['URGENT', 'NORMAL', 'LOW', 'BULK'].map(priorityRank), [0, 1, 2, 3]);
  assert.equal(bulkProgressText({ open: true, done: 12400, waiting: 27597, failed: 3, perOpenHour: 119.6 }), '12,400 of 40,000 done · about 120 an hour while open · 3 stopped');
  assert.equal(bulkProgressText({ open: false, done: 0, waiting: 5, failed: 0, perOpenHour: null }), '0 of 5 done');
  assert.equal(bulkStateText({ open: false, waiting: 5 }), 'Its cases wait for the next time below.');
  assert.equal(bulkStateText({ open: true, waiting: 5 }), 'Its cases may run now.');
});

test('task 0099: a page the final check held says so, with its kinds; the second check keeps its words', async () => {
  const { secondCheckBanner, isFinalCheck } = await import('./words.ts');
  assert.equal(secondCheckBanner(['FINAL', 'CARD', 'CVV'], 2), 'Still readable in the finished file on page 2: card number, card security code');
  assert.equal(secondCheckBanner(['FINAL'], 1), 'Still readable in the finished file on page 1');
  assert.equal(secondCheckBanner(['SSN'], 3), 'Second check found something on page 3: SSN');
  assert.equal(secondCheckBanner(null, 3), null);
  assert.equal(isFinalCheck(['FINAL', 'PIN']), true);
  assert.equal(isFinalCheck(['PIN']), false);
});

test('task 0119: a page the final check could not read says so, not that something is still readable', async () => {
  const { secondCheckBanner, finalCheckReason, finalCheckWhy, FINAL_CHECK_WORDS } = await import('./words.ts');
  assert.equal(secondCheckBanner(['FINAL', 'UNREAD'], 5), 'The final check could not read page 5');
  assert.equal(finalCheckReason(['FINAL', 'UNREAD']), 'UNREAD');
  assert.match(finalCheckWhy(['FINAL', 'UNREAD']), /could not read this page \(handwriting or a poor scan\)\. Please confirm it is clean\./);
  // A value found and the page unread: a value is still readable.
  assert.equal(finalCheckReason(['FINAL', 'DOB', 'UNREAD']), 'FOUND');
  assert.equal(secondCheckBanner(['FINAL', 'DOB', 'UNREAD'], 5), 'Still readable in the finished file on page 5: date of birth');
  assert.equal(finalCheckWhy(['FINAL', 'CARD']), FINAL_CHECK_WORDS.why);
  assert.equal(finalCheckReason(['SSN']), null);
  assert.equal(finalCheckReason(null), null);
});

test('task 0116: the Cases banner says since when processing waits for the AI server and how many cases', async () => {
  const { processingPauseBanner } = await import('./words.ts');
  assert.equal(processingPauseBanner('21:40', 37), 'Processing paused since 21:40: AI server unreachable · 37 cases waiting. Cases go on by themselves when it is back.');
  assert.match(processingPauseBanner('21:40', 1), /· 1 case waiting\./);
  // Task 0142: a storage outage names its code.
  assert.equal(processingPauseBanner('21:40', 2, 'STORAGE_UNAVAILABLE'), 'Processing paused since 21:40: document storage not usable (LV-SYS-002) · 2 cases waiting. Cases go on by themselves when it is back.');
  assert.match(processingPauseBanner('21:40', 1, 'STORAGE_NODES_SETTLING'), /a LexaVault server is starting \(LV-SYS-016\)/);
  assert.match(processingPauseBanner('21:40', 1, 'AI_SERVER_UNREACHABLE'), /AI server unreachable/);
});

test('0131: each page-check reason has its own plain sentence; an AI error code keeps the general words', async () => {
  const { pageCheckLabel, pageCheckWhy, PAGE_CHECK_WORDS, UNREAD_PAGE_WORDS } = await import('./words.ts');
  assert.equal(pageCheckWhy('GROUP_INCOMPLETE'),
    'A date of birth was found but no Social Security number: check the page for one. Mark it if it is there.');
  assert.equal(pageCheckLabel('GROUP_INCOMPLETE'), 'Check for a Social Security number');
  const reasons = ['GROUP_INCOMPLETE', 'TEXT_NOT_READABLE', 'ITEM_NOT_PLACED', 'READ_IN_PART', 'VISION_OFF'];
  const whys = new Set(reasons.map((r) => pageCheckWhy(r)));
  assert.equal(whys.size, reasons.length, 'one sentence per reason');
  for (const r of reasons) {
    assert.notEqual(pageCheckWhy(r), UNREAD_PAGE_WORDS.why, r);
    assert.ok(PAGE_CHECK_WORDS[r].why.length < 260, `${r} stays short`);
  }
  // A page the model read is never called unreadable.
  assert.doesNotMatch(pageCheckWhy('GROUP_INCOMPLETE'), /could not be read/);
  assert.doesNotMatch(pageCheckLabel('GROUP_INCOMPLETE'), /Unreadable/);
  assert.equal(pageCheckWhy('LV-AI-002'), UNREAD_PAGE_WORDS.why);
  assert.equal(pageCheckWhy(null), UNREAD_PAGE_WORDS.why);
  assert.equal(pageCheckLabel(undefined), UNREAD_PAGE_WORDS.label);
});

test('an item the vision model could not place is shown as "Place unknown", in the label, the sentence and the reason', async () => {
  const { pageCheckLabel, pageCheckWhy, reviewReason } = await import('./words.ts');
  assert.equal(pageCheckLabel('ITEM_NOT_PLACED'), 'Place unknown: check by hand');
  assert.match(pageCheckWhy('ITEM_NOT_PLACED'), /its place is unknown/);
  assert.match(reviewReason({ entityType: 'UNREAD_PAGE', pageCheck: 'ITEM_NOT_PLACED' } as never), /its place is unknown/);
});

test('ID page wording: every page check the backend sends has its own sentence and label, or is on the named general list', async () => {
  const { pageCheckLabel, pageCheckWhy, reviewReason, UNREAD_PAGE_WORDS } = await import('./words.ts');
  const app = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..', '..', '..', 'backend', 'securedoc-application', 'src', 'main', 'java',
    'com', 'securedoc', 'platform', 'application');
  const words = readFileSync(resolve(app, 'review', 'ReviewReasonWords.java'), 'utf8');
  const block = /PAGE_CHECK = Map\.ofEntries\(([\s\S]*?)\);/.exec(words);
  assert.ok(block, 'ReviewReasonWords.PAGE_CHECK found');
  const codes = [...block[1].matchAll(/Map\.entry\("([A-Z_]+)"/g)].map((m) => m[1]);
  const idPage = /REASON = "([A-Z_]+)"/.exec(readFileSync(resolve(app, 'detection', 'service', 'IdPages.java'), 'utf8'));
  assert.ok(idPage, 'IdPages.REASON found');
  codes.push(idPage[1]);
  assert.ok(codes.includes('ID_PAGE_TO_PERSON'));
  // These keep the general "could not read" words on purpose: the page was not read, or the AI's answer could not be used.
  const general = new Set(['UNREAD', 'PAGE_CHECK', 'AI_ANSWER_NOT_USABLE', 'AI_NOT_CONFIGURED', 'AI_EMPTY_ON_LONG_PAGE', 'AI_EMPTY_WITH_INSTRUCTIONS']);
  const fallback = reviewReason({ entityType: 'UNREAD_PAGE', pageCheck: 'NOT_A_CODE' });
  for (const code of codes.filter((c) => !general.has(c))) {
    assert.notEqual(reviewReason({ entityType: 'UNREAD_PAGE', pageCheck: code }), fallback, `${code} has its own sentence`);
    assert.notEqual(pageCheckWhy(code), UNREAD_PAGE_WORDS.why, `${code} has its own why`);
    assert.notEqual(pageCheckLabel(code), UNREAD_PAGE_WORDS.label, `${code} has its own label`);
  }
  assert.equal(reviewReason({ entityType: 'UNREAD_PAGE', pageCheck: 'ID_PAGE_TO_PERSON' }), 'This page looks like an ID card. Please check it.');
  assert.equal(pageCheckLabel('ID_PAGE_TO_PERSON'), 'ID page: check by hand');
  assert.doesNotMatch(pageCheckWhy('ID_PAGE_TO_PERSON'), /could not be read/);
  assert.ok(codes.includes('BOX_ON_LETTERS'));
  assert.equal(pageCheckLabel('BOX_ON_LETTERS'), 'Value not under its box: check by hand');
  assert.doesNotMatch(pageCheckWhy('BOX_ON_LETTERS'), /could not be read/);
  assert.ok(codes.includes('SLANTED_TEXT_TO_PERSON'));
  assert.equal(pageCheckLabel('SLANTED_TEXT_TO_PERSON'), 'Slanted text: check by hand');
  assert.doesNotMatch(pageCheckWhy('SLANTED_TEXT_TO_PERSON'), /could not be read/);
  assert.ok(codes.includes('READING_DOUBTFUL'));
  assert.equal(pageCheckLabel('READING_DOUBTFUL'), 'Poor reading: check by hand');
});
