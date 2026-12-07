import { test } from 'node:test';
import assert from 'node:assert/strict';
import { HOUR_UNITS, KEEP_AT_MOST_HOURS, MINUTE_UNITS, checkedInDocuments, durationText, enterableInReview, exportNote, fieldRule, keepPeriodError, notEnterableIssue, pickUnit, requiredAtExport, requiredAtExportIssue, splitValueLines, toBase, valueLines } from './adminRules.ts';

test('a stored duration shows in the largest unit it is a whole number of', () => {
  assert.equal(pickUnit(168, HOUR_UNITS).name, 'days');
  assert.equal(pickUnit(336, HOUR_UNITS).name, 'days');
  assert.equal(pickUnit(36, HOUR_UNITS).name, 'hours');
  assert.equal(pickUnit(12, HOUR_UNITS).name, 'hours');
  assert.equal(pickUnit(240, MINUTE_UNITS).name, 'hours');
  assert.equal(pickUnit(90, MINUTE_UNITS).name, 'minutes');
  assert.equal(pickUnit(2880, MINUTE_UNITS).name, 'days');
  assert.equal(pickUnit(Number.NaN, HOUR_UNITS).name, 'hours');
});

test('what is typed is stored only when it is a whole number of the stored unit', () => {
  const days = HOUR_UNITS[1];
  const hours = MINUTE_UNITS[1];
  assert.equal(toBase(7, days), 168);
  assert.equal(toBase(1.5, days), 36);
  assert.ok(Number.isNaN(toBase(0.01, days)));
  assert.equal(toBase(1.5, hours), 90);
  assert.ok(Number.isNaN(toBase(0.5, HOUR_UNITS[0])));
  assert.ok(Number.isNaN(toBase(Number.NaN, days)));
});

test('durations read in plain words', () => {
  assert.equal(durationText(720, HOUR_UNITS), '30 days');
  assert.equal(durationText(24, HOUR_UNITS), '1 day');
  assert.equal(durationText(72, HOUR_UNITS), '3 days');
  assert.equal(durationText(60, MINUTE_UNITS), '1 hour');
  assert.equal(durationText(90, MINUTE_UNITS), '90 minutes');
});

const field = (p: Partial<Parameters<typeof fieldRule>[0]>) => ({
  validationType: 'TEXT', exactLength: null, minLength: null, maxLength: null, caseNormalization: 'PRESERVE', stripSeparators: false, allowedValues: [], ...p,
});

test('case field rules are spelled out', () => {
  assert.equal(fieldRule(field({ validationType: 'TEXT', customPattern: '[A-Za-z0-9]+', minLength: 6, maxLength: 12, caseNormalization: 'UPPER', stripSeparators: true })),
    'Letters and numbers · 6–12 characters · saved in capitals · spaces and dashes removed');
  assert.equal(fieldRule(field({ maxLength: 120 })), 'Text · up to 120 characters');
  assert.equal(fieldRule(field({ validationType: 'DROPDOWN', allowedValues: ['CA', 'NV', 'AZ', 'OR', ' '], caseNormalization: 'UPPER' })),
    'One of 4 allowed values · saved in capitals');
  assert.equal(fieldRule(field({ validationType: 'NUMBER', customPattern: '[0-9]+', exactLength: 12 })), 'Numbers only · exactly 12 characters');
  assert.equal(fieldRule(field({ validationType: 'MONEY', currency: 'USD', multiValue: true, sensitive: true })), 'Amount in USD · several values · sensitive');
  assert.equal(fieldRule(field({ minLength: 1 })), 'Text · at least 1 character');
  assert.equal(fieldRule(field({ minLength: 4, maxLength: 4 })), 'Text · exactly 4 characters');
  assert.equal(fieldRule(field({ validationType: 'EMAIL', caseNormalization: 'LOWER' })), 'Email address · saved in lower case');
  assert.equal(fieldRule(field({ validationType: 'SOMETHING_NEW' })), 'Text');
  for (const t of ['TEXT', 'NUMBER', 'DECIMAL', 'MONEY', 'DATE', 'DATE_TIME', 'EMAIL', 'UUID', 'DROPDOWN', 'ADDRESS', 'CUSTOM_PATTERN']) {
    assert.doesNotMatch(fieldRule(field({ validationType: t, allowedValues: ['A'] })), /[A-Z]{3,}/, `${t} shows no code`);
  }
});

test('0113 (U10): allowed values are edited as "code = name" lines; the codes stay, in order', () => {
  assert.deepEqual(valueLines(['000', '001', '002'], { '000': 'Club', '002': 'Asia Pacific' }), ['000 = Club', '001', '002 = Asia Pacific']);
  assert.deepEqual(splitValueLines(['000 = Club', ' 001 ', '002 =  Asia Pacific ', '', '003 =']), {
    allowedValues: ['000', '001', '002', '003'],
    allowedValueNames: { '000': 'Club', '002': 'Asia Pacific' },
  });
});

test('task 0115/0141: no keep period goes above 7 days; there is no keep time for stopped cases', () => {
  const limits = { maxOriginals: KEEP_AT_MOST_HOURS };
  assert.equal(KEEP_AT_MOST_HOURS, 168);
  assert.equal(keepPeriodError({ originalRetentionHours: 168 }, limits), null);
  assert.equal(keepPeriodError({ originalRetentionHours: 1 }, limits), null);
  assert.equal(keepPeriodError({ originalRetentionHours: 169 }, limits), 'Originals can be kept for up to 7 days.');
});

// Task 0268 (owner 18:49/18:51, design chat 20:47): required at intake or at export.
const f = (p: Partial<Parameters<typeof requiredAtExport>[0]> = {}) => ({ label: 'Loan reference', primary: false, required: false, validationType: 'TEXT', ...p });

test('0268: the main ID and a field required at intake are always required at export, with their notes', () => {
  assert.equal(requiredAtExport(f({ primary: true })), true);
  assert.equal(exportNote(f({ primary: true, required: true })), 'always');
  assert.equal(requiredAtExport(f({ required: true, requiredAtExport: false })), true, 'intake implies export');
  assert.equal(exportNote(f({ required: true })), 'from intake');
  assert.equal(requiredAtExport(f({ requiredAtExport: true })), true);
  assert.equal(exportNote(f({ requiredAtExport: true })), null, 'export alone: the box is free');
  assert.equal(requiredAtExport(f()), false, 'neither: optional');
});

test('0268: a list code is never checked in documents; the admin can switch the check off for others', () => {
  assert.equal(checkedInDocuments(f({ validationType: 'DROPDOWN' })), false);
  assert.equal(checkedInDocuments(f({ notPrintedInDocuments: true })), false);
  assert.equal(checkedInDocuments(f()), true);
});

test('0268: required at export only, but not checked in documents, is refused with a plain reason', () => {
  assert.match(requiredAtExportIssue(f({ requiredAtExport: true, notPrintedInDocuments: true }))!, /^Loan reference: required at export needs Checked in documents\. LexaVault can only fill it from the documents\./);
  assert.ok(requiredAtExportIssue(f({ requiredAtExport: true, validationType: 'DROPDOWN' })), 'a list code too');
  assert.equal(requiredAtExportIssue(f({ required: true, validationType: 'DROPDOWN' })), null, 'required at intake: the value comes with the case');
  assert.equal(requiredAtExportIssue(f({ requiredAtExport: true })), null);
  assert.equal(requiredAtExportIssue(f({ notPrintedInDocuments: true })), null);
});

test('0268 Q3: an address, a list or several values required at export only is refused, as the server refuses it', () => {
  assert.equal(enterableInReview(f()), true);
  for (const kind of [{ validationType: 'ADDRESS' }, { validationType: 'DROPDOWN' }, { multiValue: true }]) {
    assert.equal(enterableInReview(f(kind)), false, JSON.stringify(kind));
    assert.match(notEnterableIssue(f({ ...kind, requiredAtExport: true }))!, /^Loan reference: can't be required at export only\. An address, a list or a field with several values can't be entered in Review\. Make it required at intake instead\.$/);
    assert.equal(notEnterableIssue(f({ ...kind, required: true })), null, 'required at intake: the value comes with the case');
    assert.equal(notEnterableIssue(f(kind)), null, 'not required at all');
  }
  assert.equal(notEnterableIssue(f({ requiredAtExport: true })), null, 'a plain text field is fine');
});
