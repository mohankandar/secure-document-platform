import assert from 'node:assert/strict';
import test from 'node:test';
import {
  pastedCertificateProblem, receivesFromSenders,
  changeWord, defaultSwitchAt, fingerprint, fromLocalInput, mayAlsoPresent, presentsClientCertificate, slots, testNextText, toLocalInput, validity,
} from './clientCertificateRules.ts';
import type { ClientCertificate } from '../../types/index.ts';

const NOW = Date.parse('2026-12-09T12:00:00Z');
const day = (n: number) => new Date(NOW + n * 86400000).toISOString();

const cert = (state: ClientCertificate['state'], extra: Partial<ClientCertificate> = {}): ClientCertificate => ({
  id: `${state}-1`, state, subject: 'CN=lexavault', issuer: 'CN=ca', serial: '01', sha256: 'ab'.repeat(32), validFrom: day(-10), validTo: day(100),
  keystoreReference: 'file:LEXAVAULT_SECRET_X_KS', keystoreAlias: '1', addedBy: 'it', addedAt: day(-10), ...extra,
});

test('only outbound web connections present a certificate, by sign-in or by the extra switch', () => {
  const web = { direction: 'OUTBOUND', providerType: 'HTTP_API' } as const;
  assert.equal(presentsClientCertificate({ ...web, authenticationType: 'MTLS' }), true);
  assert.equal(presentsClientCertificate({ ...web, authenticationType: 'API_KEY', clientCertificateAlso: true }), true);
  assert.equal(presentsClientCertificate({ ...web, authenticationType: 'API_KEY' }), false);
  // An inbound source's MTLS is about the sender's certificate, not LexaVault's.
  assert.equal(presentsClientCertificate({ direction: 'INBOUND', providerType: 'PUSH_API', authenticationType: 'MTLS' }), false);
  assert.equal(presentsClientCertificate({ direction: 'OUTBOUND', providerType: 'FILE_SHARE', authenticationType: 'MTLS' }), false);
});

test('the extra certificate goes only with a sign-in that is not one already', () => {
  const web = { direction: 'OUTBOUND', providerType: 'HTTP_API' } as const;
  assert.equal(mayAlsoPresent({ ...web, authenticationType: 'OAUTH2_CLIENT_CREDENTIALS' }), true);
  assert.equal(mayAlsoPresent({ ...web, authenticationType: 'NONE' }), false);
  assert.equal(mayAlsoPresent({ ...web, authenticationType: 'MTLS' }), false);
  assert.equal(mayAlsoPresent({ direction: 'INBOUND', providerType: 'PUSH_API', authenticationType: 'API_KEY' }), false);
});

test('fingerprints read like certificate tools show them', () => {
  assert.equal(fingerprint('0a1b2c'), '0A:1B:2C');
  assert.equal(fingerprint('ab'.repeat(32)).split(':').length, 32);
});

test('slots: one current, one next, the retired newest first', () => {
  const s = slots([cert('RETIRED', { id: 'old', retiredAt: day(-5) }), cert('NEXT'), cert('CURRENT'), cert('RETIRED', { id: 'newer', retiredAt: day(-1) })]);
  assert.equal(s.current?.state, 'CURRENT');
  assert.equal(s.next?.state, 'NEXT');
  assert.deepEqual(s.retired.map((c) => c.id), ['newer', 'old']);
  assert.deepEqual(slots([]), { current: undefined, next: undefined, retired: [] });
});

test('validity warns at 30 and 7 days, like the messages', () => {
  assert.deepEqual(validity({ validFrom: day(-1), validTo: day(100) }, NOW), { tone: 'ok', text: 'Ends in 100 days' });
  assert.equal(validity({ validFrom: day(-1), validTo: day(30) }, NOW).tone, 'warn');
  assert.equal(validity({ validFrom: day(-1), validTo: day(7) }, NOW).tone, 'danger');
  assert.equal(validity({ validFrom: day(-1), validTo: day(1) }, NOW).text, 'Ends in 1 day');
  assert.deepEqual(validity({ validFrom: day(-100), validTo: day(-1) }, NOW), { tone: 'danger', text: 'Ended: LexaVault can no longer use it' });
  assert.deepEqual(validity({ validFrom: day(3), validTo: day(100) }, NOW), { tone: 'warn', text: 'Not valid yet: starts in 3 days' });
});

test('the switch time offered is when the next certificate becomes valid', () => {
  assert.equal(defaultSwitchAt(day(3), NOW), day(3));
  assert.equal(defaultSwitchAt(day(-1), NOW), null);
});

test('local time fields round-trip; empty means no time', () => {
  const iso = '2026-12-20T15:30:00.000Z';
  assert.equal(fromLocalInput(toLocalInput(iso)), iso);
  assert.equal(fromLocalInput(''), null);
  assert.equal(fromLocalInput('not a time'), null);
});

test('the next certificate test in words, with its LV code', () => {
  assert.equal(testNextText({ works: true }).tone, 'ok');
  const r = testNextText({ works: false, lvCode: 'LV-CFG-017' });
  assert.equal(r.tone, 'danger');
  assert.match(r.text, /Client certificate refused · LV-CFG-017/);
});

test('history kinds in words', () => {
  assert.equal(changeWord('SWITCHED_AT_TIME'), 'Switched at the set time');
  assert.equal(changeWord('NEXT_DISCARDED'), 'Next certificate discarded');
  assert.equal(changeWord('SOMETHING_NEW'), 'Something new');
});

test('0309b part 2: only push API and scanner connections take sender certificates; a paste is checked before sending', () => {
  assert.equal(receivesFromSenders({ direction: 'INBOUND', providerType: 'PUSH_API' }), true);
  assert.equal(receivesFromSenders({ direction: 'INBOUND', providerType: 'SCANNER' }), true);
  assert.equal(receivesFromSenders({ direction: 'INBOUND', providerType: 'WATCHED_FOLDER' }), false);
  assert.equal(receivesFromSenders({ direction: 'OUTBOUND', providerType: 'HTTP_API' }), false);
  const cert = '-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----';
  assert.equal(pastedCertificateProblem(''), null);
  assert.equal(pastedCertificateProblem(cert), null);
  assert.match(pastedCertificateProblem('hello')!, /PEM form/);
  assert.match(pastedCertificateProblem(cert + '\n' + cert)!, /one certificate at a time/);
  assert.match(pastedCertificateProblem('-----BEGIN PRIVATE KEY-----\n' + cert)!, /private key/);
  assert.equal(changeWord('REQUIRED'), 'Required from senders');
});
