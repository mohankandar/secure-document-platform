// Tests for the replay gate's pure parts (node --test test-tools/replay-gate/covers.test.mjs). Made-up traces.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { checkHoldsOfPage, compareRuns, compareStops, entriesOfPage, lineOf, pageChecksNote, pageChecksOfPage, pageRecord, reasonOf, sourceOf, summaryOf } from './covers.mjs';

const SECRET = '123-45-6789';

function trace(steps, rows = ['SSN', SECRET]) {
  return { steps: [{ step: 'reading.ocr', data: { rows } }, ...steps] };
}
const cover = (box, extra = {}) => ({
  step: 'finding',
  data: { kind: 'SSN', value: SECRET, decision: 'COVER', labelWords: 'SSN', detector: 'own-label-rule', box, ...extra },
});
const dropped = (at, reason = 'OTHER_LABEL') => ({
  step: 'rules.decision',
  data: { kind: 'SSN', value: SECRET, at, decision: 'DROP', outcome: `Outcome[decision=DROP, reason=${reason}, labelWords=null]` },
});

test('a record holds kinds, outcomes and places, never a value or label words', () => {
  const t = trace([cover([0.1, 0.2, 0.1, 0.01]), dropped([5, 16]),
    { step: 'vision.proposal', data: { kind: 'SSN', box: [0.3, 0.4, 0.1, 0.01], wordsInBox: SECRET, decision: 'DROP' } }]);
  const text = JSON.stringify(pageRecord('a.pdf', 1, t));
  assert.ok(!text.includes(SECRET), text);
  assert.ok(!text.includes('labelWords'), text);
  assert.equal(entriesOfPage(t).length, 3);
});

test('Verify\'s own steps are not part of what Find decided', () => {
  const t = trace([cover([0.1, 0.2, 0.1, 0.01]), { step: 'finalCheck.rules.decision', data: { kind: 'SSN', at: [1, 2], decision: 'DROP' } }]);
  assert.deepEqual(entriesOfPage(t).map((e) => e.outcome), ['cover']);
});

test('a person item and a visible value keep their reasons', () => {
  const t = trace([cover([0.1, 0.2, 0.1, 0.01], { decision: 'PERSON', reason: 'NO_OWN_LABEL' }), dropped([5, 16], 'WEAK_SHAPE')]);
  assert.deepEqual(entriesOfPage(t).map((e) => [e.outcome, e.reason]), [['person', 'NO_OWN_LABEL'], ['visible', 'WEAK_SHAPE']]);
});

test('the reader is named by kind of reader, not by model', () => {
  assert.equal(sourceOf('ai:some-model:9b+own-label-rule'), 'ai+rule');
  assert.equal(sourceOf('ai:some-model:9b'), 'ai');
  assert.equal(sourceOf('vision'), 'vision');
  assert.equal(sourceOf('own-label-rule-mrz-word'), 'rule');
  assert.equal(reasonOf('Outcome[decision=DROP, reason=null, labelWords=null]'), null);
});

test('the same decisions on the same reading are no change', () => {
  const a = [pageRecord('a.pdf', 1, trace([cover([0.1, 0.2, 0.1, 0.01]), dropped([5, 16])]))];
  const b = [pageRecord('a.pdf', 1, trace([dropped([5, 16]), cover([0.1002, 0.2, 0.1, 0.01])]))];
  assert.deepEqual(compareRuns(a, b), []);
});

test('a cover that becomes visible is one changed line, not a removal and an addition', () => {
  const a = [pageRecord('a.pdf', 1, trace([cover([0.1, 0.2, 0.1, 0.01])]))];
  const b = [pageRecord('a.pdf', 1, trace([{ step: 'vision.proposal', data: { kind: 'SSN', box: [0.1, 0.2, 0.1, 0.01], decision: 'DROP' } }]))];
  const changes = compareRuns(a, b);
  assert.equal(changes.length, 1);
  assert.equal(changes[0].change, 'changed');
  assert.match(lineOf(changes[0]), /SSN cover by rule, .* -> SSN visible by vision/);
});

test('added, removed and moved covers are each listed', () => {
  const a = [pageRecord('a.pdf', 1, trace([cover([0.1, 0.2, 0.1, 0.01]), cover([0.5, 0.6, 0.1, 0.01])]))];
  const b = [pageRecord('a.pdf', 1, trace([cover([0.12, 0.2, 0.1, 0.01]), cover([0.5, 0.9, 0.1, 0.01], { kind: 'CREDIT_CARD_NUMBER' })]))];
  assert.deepEqual(compareRuns(a, b).map((c) => c.change).sort(), ['added', 'moved', 'removed']);
});

test('a changed reading is flagged on the page\'s changes', () => {
  const a = [pageRecord('a.pdf', 1, trace([cover([0.1, 0.2, 0.1, 0.01])]))];
  const b = [pageRecord('a.pdf', 1, trace([], ['SSN', 'l23-45-6789']))];
  const [c] = compareRuns(a, b);
  assert.equal(c.readingChanged, true);
  assert.match(lineOf(c), /removed SSN cover .*\[reading changed\]/);
});

test('a page in only one run is reported', () => {
  const a = [pageRecord('a.pdf', 1, trace([]))];
  const b = [pageRecord('a.pdf', 2, trace([]))];
  assert.deepEqual(compareRuns(a, b).map((c) => c.change), ['page missing after', 'page missing before']);
});

test('each page counts its values per kind and outcome', () => {
  const t = trace([cover([0.1, 0.2, 0.1, 0.01]), cover([0.5, 0.6, 0.1, 0.01]), dropped([5, 16]),
    cover([0.1, 0.7, 0.1, 0.01], { kind: 'CVV', decision: 'PERSON', reason: 'NO_OWN_LABEL' })]);
  assert.deepEqual(pageRecord('a.pdf', 1, t).counts, { SSN: { cover: 2, visible: 1 }, CVV: { person: 1 } });
});

test('a whole identity page held for a person, and an AI value with no place, are person entries', () => {
  const t = trace([{ step: 'idPage.held', data: { signs: '[TITLE]', reason: 'ID_PAGE_TO_PERSON' } },
    { step: 'ai.notPlaced', data: { kind: 'SSN', confidence: 0.7, detector: 'ai:m', decision: 'PERSON' } }]);
  assert.deepEqual(entriesOfPage(t).map((e) => [e.kind, e.outcome, e.source, e.wholePage]),
    [['ID_PAGE', 'person', 'rule', true], ['SSN', 'person', 'ai', true]]);
});

test('an identity page no longer held for a person is a removal', () => {
  const held = { step: 'idPage.held', data: { signs: '[TITLE]', reason: 'ID_PAGE_TO_PERSON' } };
  const a = [pageRecord('a.pdf', 1, trace([held, cover([0.1, 0.2, 0.1, 0.01])]))];
  const b = [pageRecord('a.pdf', 1, trace([cover([0.1, 0.2, 0.1, 0.01])]))];
  const changes = compareRuns(a, b);
  assert.equal(changes.length, 1);
  assert.match(lineOf(changes[0]), /removed ID_PAGE person \(ID_PAGE_TO_PERSON\) by rule, whole page/);
});

test('a cover that shrinks, even by less than the move tolerance, is listed', () => {
  const a = [pageRecord('a.pdf', 1, trace([cover([0.1, 0.2, 0.1, 0.01])]))];
  const shrunk = [pageRecord('a.pdf', 1, trace([cover([0.103, 0.2, 0.094, 0.01])]))];
  const changes = compareRuns(a, shrunk);
  assert.deepEqual(changes.map((c) => c.change), ['moved']);
});

test('a cover that grows a little, or is redrawn at the rounding, is the same place', () => {
  const a = [pageRecord('a.pdf', 1, trace([cover([0.1, 0.2, 0.1, 0.01])]))];
  const grown = [pageRecord('a.pdf', 1, trace([cover([0.097, 0.199, 0.106, 0.012])]))];
  const redrawn = [pageRecord('a.pdf', 1, trace([cover([0.1004, 0.2, 0.0997, 0.01])]))];
  assert.deepEqual(compareRuns(a, grown), []);
  assert.deepEqual(compareRuns(a, redrawn), []);
});

test('the summary counts the changes that come with a changed reading apart', () => {
  const a = [pageRecord('a.pdf', 1, trace([cover([0.1, 0.2, 0.1, 0.01])])), pageRecord('b.pdf', 1, trace([cover([0.1, 0.2, 0.1, 0.01])]))];
  const b = [pageRecord('a.pdf', 1, trace([])), pageRecord('b.pdf', 1, trace([], ['other words']))];
  assert.equal(summaryOf(compareRuns(a, b)), '2 changes, 1 of them on 1 page whose reading changed');
  assert.equal(summaryOf([]), 'no change');
});

test('a file whose redacted copy Verify stops, or no longer stops, is a change', () => {
  const before = [{ file: 'a.pdf', code: 'REDACTION_VALUE_IN_OUTPUT_TEXT' }, { file: 'b.pdf', code: 'REDACTION_REGION_NOT_COVERED' }];
  const after = [{ file: 'b.pdf', code: 'REDACTION_REGION_NOT_COVERED' }, { file: 'c.pdf', code: 'REDACTION_REGION_NOT_COVERED' }];
  assert.deepEqual(compareStops(before, after).map(lineOf),
    ['a.pdf: Verify no longer stops it (REDACTION_VALUE_IN_OUTPUT_TEXT)', 'c.pdf: Verify now stops it (REDACTION_REGION_NOT_COVERED)']);
  assert.deepEqual(compareStops(before, before), []);
});

test('a person item with no box of its own is placed on the whole page', () => {
  const t = trace([cover(null, { kind: 'DATE_OF_BIRTH', decision: 'PERSON', reason: 'CHARACTERS_UNSURE' })]);
  assert.deepEqual(entriesOfPage(t).map((e) => [e.kind, e.outcome, e.reason, e.wholePage]),
    [['DATE_OF_BIRTH', 'person', 'CHARACTERS_UNSURE', true]]);
});

test('the final check\'s holds are kept apart from the entries, once each per code and place, never with a value', () => {
  const held = (moment) => ({ step: 'finalCheck.held', data: { kind: 'DOB', reason: 'CHARACTERS_UNSURE', reader: 'VISION', moment, box: [0.5, 0.2, 0.1, 0.02] } });
  const t = trace([held('BEFORE_REVIEW'), held('BEFORE_KEEPING'), { step: 'finalCheck.held', data: { kind: 'ID', reason: 'X', box: null } }]);
  const record = pageRecord('a.pdf', 1, t);
  assert.deepEqual(record.entries, [], 'the gate compares Find\'s decisions only');
  assert.deepEqual(record.checkHolds, [
    { code: 'DOB', kinds: ['DATE_OF_BIRTH'], outcome: 'person', reason: 'CHARACTERS_UNSURE', source: 'final-check', box: [0.5, 0.2, 0.1, 0.02] },
    { code: 'ID', kinds: ['ITIN', 'EIN', 'DRIVERS_LICENSE_NUMBER', 'PASSPORT_NUMBER', 'NATIONAL_ID_NUMBER'], outcome: 'person', reason: 'X', source: 'final-check', wholePage: true },
  ]);
  assert.equal(JSON.stringify(checkHoldsOfPage(t)).includes(SECRET), false);
});

const pageCheck = (reason, detector = 'slanted-page-check') => ({ step: 'pageCheck', data: { reason, detector } });
// The document trace of a tree that records page checks: one marker per document, page checks or none.
const traced = { steps: [{ step: 'pageChecksTraced', data: { pageChecks: 0 } }] };
const rec = (file, page, t) => pageRecord(file, page, t, traced);

test('every page check the document ends with is in the record, with its reason and maker, on the whole page', () => {
  const t = trace([pageCheck('SLANTED_TEXT_TO_PERSON'), pageCheck('AI_NOT_READ', 'ai-page-check'),
    pageCheck('SLANTED_TEXT_TO_PERSON'), cover([0.1, 0.2, 0.1, 0.01])]);
  assert.deepEqual(pageChecksOfPage(t), [
    { kind: 'PAGE_CHECK', outcome: 'person', reason: 'SLANTED_TEXT_TO_PERSON', source: 'slanted-page-check', wholePage: true },
    { kind: 'PAGE_CHECK', outcome: 'person', reason: 'AI_NOT_READ', source: 'ai-page-check', wholePage: true },
  ]);
  const record = rec('a.pdf', 1, t);
  assert.equal(record.pageChecks.length, 2);
  assert.equal(record.entries.length, 1, 'page checks are kept apart from the entries');
});

test('a page check that appears or goes away is a change of its own', () => {
  const a = [rec('a.pdf', 1, trace([cover([0.1, 0.2, 0.1, 0.01])])),
    rec('a.pdf', 2, trace([pageCheck('AI_NOT_READ', 'ai-page-check')]))];
  const b = [rec('a.pdf', 1, trace([pageCheck('SLANTED_TEXT_TO_PERSON'), cover([0.1, 0.2, 0.1, 0.01])])),
    rec('a.pdf', 2, trace([]))];
  const lines = compareRuns(a, b).map(lineOf);
  assert.deepEqual(lines, [
    'a.pdf p1: added PAGE_CHECK person (SLANTED_TEXT_TO_PERSON) by slanted-page-check, whole page',
    'a.pdf p2: removed PAGE_CHECK person (AI_NOT_READ) by ai-page-check, whole page',
  ]);
});

test('the same page checks are no change; a different reason is a removal and an addition', () => {
  const a = [rec('a.pdf', 1, trace([pageCheck('SLANTED_TEXT_TO_PERSON')]))];
  assert.deepEqual(compareRuns(a, [rec('a.pdf', 1, trace([pageCheck('SLANTED_TEXT_TO_PERSON')]))]), []);
  const changed = compareRuns(a, [rec('a.pdf', 1, trace([pageCheck('ID_PAGE_TO_PERSON', 'id-page-check')]))]);
  assert.deepEqual(changed.map((c) => c.change), ['removed', 'added']);
});

test('a record made before page checks were recorded is not compared on them, and the compare says so', () => {
  const old = [{ file: 'a.pdf', page: 1, reading: null, counts: {}, entries: [], checkHolds: [] }];
  const now = [rec('a.pdf', 1, trace([pageCheck('SLANTED_TEXT_TO_PERSON')], []))];
  now[0].reading = null;
  assert.deepEqual(compareRuns(old, now), []);
  assert.equal(pageChecksNote(old, now), 'page checks not compared: the before record has none recorded (1 page check after)');
  assert.equal(pageChecksNote(now, old), 'page checks not compared: the after record has none recorded (1 page check before)');
  assert.equal(pageChecksNote(now, now), null);
});

test('a page traced on a tree that does not record page checks has none recorded, not zero', () => {
  const t = trace([cover([0.1, 0.2, 0.1, 0.01])]);
  assert.equal('pageChecks' in pageRecord('a.pdf', 1, t), false, 'no document trace');
  assert.equal('pageChecks' in pageRecord('a.pdf', 1, t, { steps: [] }), false, 'a document trace without the marker');
  assert.deepEqual(pageRecord('a.pdf', 1, t, traced).pageChecks, [], 'marker, no page check: recorded, zero');
  const old = [pageRecord('a.pdf', 1, t)];
  const now = [rec('a.pdf', 1, trace([pageCheck('SLANTED_TEXT_TO_PERSON'), cover([0.1, 0.2, 0.1, 0.01])]))];
  assert.deepEqual(compareRuns(old, now), [], 'never counted as added against a record without them');
  assert.match(pageChecksNote(old, now), /the before record has none recorded/);
});
