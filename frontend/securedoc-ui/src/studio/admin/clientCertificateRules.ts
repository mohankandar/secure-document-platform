/**
 * Task 0309: a connection's client certificates in plain words. Pure functions, tested without a browser. The screen
 * shows public values only (subject, issuer, fingerprint, validity) and the references IT wrote; never a key or a
 * password.
 */
import { lvLabel } from '../lvCodes.ts';
import type { ClientCertificate, ClientCertificateTestResult, IntegrationAuthenticationType, IntegrationDirection, IntegrationProviderType } from '../../types/index.ts';

type Shape = { direction: IntegrationDirection; providerType: IntegrationProviderType; authenticationType: IntegrationAuthenticationType; clientCertificateAlso?: boolean };

const DAY = 86400000;

/** LexaVault presents a certificate on the web connections it calls itself: its sign-in is one, or it adds one. */
export const presentsClientCertificate = (c: Shape) =>
  c.direction === 'OUTBOUND' && c.providerType === 'HTTP_API' && (c.authenticationType === 'MTLS' || !!c.clientCertificateAlso);

/** "Also present a client certificate" goes with a sign-in that is not one already (the server refuses the rest). */
export const mayAlsoPresent = (c: Shape) =>
  c.direction === 'OUTBOUND' && c.providerType === 'HTTP_API' && c.authenticationType !== 'NONE' && c.authenticationType !== 'MTLS';

/** Task 0309b part 2: senders sign in on a push API or scanner connection; only those accept sender certificates. */
export const receivesFromSenders = (c: { direction: IntegrationDirection; providerType: IntegrationProviderType }) =>
  c.direction === 'INBOUND' && (c.providerType === 'PUSH_API' || c.providerType === 'SCANNER');

/** Task 0309b part 2: a pasted sender certificate looks right before it is sent (the server reads it again). */
export function pastedCertificateProblem(text: string): string | null {
  const t = text.trim();
  if (!t) return null;
  if (t.includes('PRIVATE KEY')) return 'That holds a private key. Paste only the sender\'s certificate.';
  const n = (t.match(/-----BEGIN CERTIFICATE-----/g) ?? []).length;
  if (n === 0) return 'Paste a certificate in PEM form: it starts with -----BEGIN CERTIFICATE-----.';
  if (n > 1) return 'Paste one certificate at a time.';
  return null;
}

/** The SHA-256 fingerprint as certificate tools show it: upper-case pairs joined by colons. */
export const fingerprint = (sha256: string) => (sha256.toUpperCase().match(/../g) ?? []).join(':');

export interface Slots { current?: ClientCertificate; next?: ClientCertificate; retired: ClientCertificate[] }

export function slots(list: ClientCertificate[]): Slots {
  return {
    current: list.find((c) => c.state === 'CURRENT'),
    next: list.find((c) => c.state === 'NEXT'),
    retired: list.filter((c) => c.state === 'RETIRED').sort((a, b) => (b.retiredAt ?? '').localeCompare(a.retiredAt ?? '')),
  };
}

/** How the certificate's dates read now, with the same 30, 7 and 1 day warnings IT gets by message. */
export function validity(c: Pick<ClientCertificate, 'validFrom' | 'validTo'>, now: number): { tone: 'ok' | 'warn' | 'danger'; text: string } {
  const from = Date.parse(c.validFrom);
  const to = Date.parse(c.validTo);
  if (now < from) {
    const days = Math.ceil((from - now) / DAY);
    return { tone: 'warn', text: `Not valid yet: starts in ${days} day${days === 1 ? '' : 's'}` };
  }
  if (now >= to) return { tone: 'danger', text: 'Ended: LexaVault can no longer use it' };
  const left = Math.ceil((to - now) / DAY);
  const words = `Ends in ${left} day${left === 1 ? '' : 's'}`;
  return { tone: left <= 7 ? 'danger' : left <= 30 ? 'warn' : 'ok', text: words };
}

/** The switch time offered for a new next certificate: when it becomes valid, or nothing (switch by hand) if it already is. */
export const defaultSwitchAt = (validFrom: string, now: number): string | null => (Date.parse(validFrom) > now ? validFrom : null);

/** An ISO time as a value for a datetime-local field, in the browser's own time zone. */
export function toLocalInput(iso: string): string {
  const d = new Date(iso);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
}

/** A datetime-local value back to an ISO time; empty or unreadable gives null (no time chosen). */
export function fromLocalInput(v: string): string | null {
  if (!v) return null;
  const t = new Date(v).getTime();
  return Number.isNaN(t) ? null : new Date(t).toISOString();
}

export function testNextText(r: ClientCertificateTestResult): { tone: 'ok' | 'danger'; text: string } {
  if (r.works) return { tone: 'ok', text: 'The next certificate works with this address. You can switch to it.' };
  return { tone: 'danger', text: `The next certificate didn't work: ${lvLabel(r.lvCode)}. Keep the current one until the other side accepts it.` };
}

/** The history's change kinds in words. */
const CHANGE_WORDS: Record<string, string> = {
  KEYSTORE_SET: 'Keystore added', KEYSTORE_RENEWED: 'Keystore renewed', UPLOADED: 'Certificate added',
  SWITCH_SCHEDULED: 'Switch time set', SWITCHED: 'Switched to the next certificate', SWITCHED_AT_TIME: 'Switched at the set time',
  NEXT_DISCARDED: 'Next certificate discarded', ADDED: 'Certificate added',
  REQUIRED: 'Required from senders', NOT_REQUIRED: 'No longer required from senders',
};
export const changeWord = (kind: string) => CHANGE_WORDS[kind] ?? kind.charAt(0) + kind.slice(1).toLowerCase().replace(/_/g, ' ');
