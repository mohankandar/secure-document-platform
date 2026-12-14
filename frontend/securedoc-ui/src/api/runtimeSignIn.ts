/**
 * Task 0277 (design chat 7 Dec 04:55): the screens' sign-in settings are set at install time, not at build time.
 *
 * The installer writes `config.json` next to the screens (`ui/config.json`, the same file on every UI server). It holds
 * only public values: the login system's address (issuer), the screens' client id, and optionally the scope and the
 * address the login system sends the browser back to. Before the first screen, the app reads it.
 *
 * - No file (404, or a server's fallback page instead of JSON): the build-time values are used, as before.
 * - A file that is wrong in any way: sign-in is refused with a plain message. It never falls back to the build-time
 *   values then, so a mistyped setting can never send people to another login system.
 */

export type SignInSettings = { issuer: string; clientId: string; scope: string; redirectUri: string };

export type SignInState =
  | { kind: 'none' }
  | { kind: 'set'; settings: SignInSettings }
  | { kind: 'invalid'; reason: string };

const KEYS = new Set(['oidcIssuer', 'oidcClientId', 'oidcScope', 'oidcRedirectUri']);
const CLIENT_ID = /^[A-Za-z0-9._~:-]{1,200}$/;
// RFC 6749 3.3 scope tokens, separated by single spaces.
const SCOPE = /^[\x21\x23-\x5B\x5D-\x7E]+( [\x21\x23-\x5B\x5D-\x7E]+)*$/;
const LOOPBACK = new Set(['localhost', '127.0.0.1', '[::1]']);

function address(value: unknown, field: string): URL | string {
  if (typeof value !== 'string' || value.length === 0 || value.length > 2048) return `${field} missing or too long`;
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    return `${field} is not an address`;
  }
  if (url.protocol !== 'https:' && !(url.protocol === 'http:' && LOOPBACK.has(url.hostname))) {
    return `${field} must use https (http only on this computer)`;
  }
  if (url.username || url.password || url.hash) return `${field} must not hold a user, password or fragment`;
  return url;
}

/** Checks the file's text; `origin` is the screens' own origin (the browser is sent back only there). */
export function parseSignInSettings(text: string, origin: string): SignInState {
  let data: unknown;
  try {
    data = JSON.parse(text);
  } catch {
    return { kind: 'invalid', reason: 'not JSON' };
  }
  if (typeof data !== 'object' || data === null || Array.isArray(data)) return { kind: 'invalid', reason: 'not an object' };
  const record = data as Record<string, unknown>;
  const unknown = Object.keys(record).filter((key) => !KEYS.has(key));
  if (unknown.length > 0) return { kind: 'invalid', reason: `unknown setting ${unknown.sort()[0]}` };

  const issuer = address(record.oidcIssuer, 'oidcIssuer');
  if (typeof issuer === 'string') return { kind: 'invalid', reason: issuer };
  if (issuer.search) return { kind: 'invalid', reason: 'oidcIssuer must not hold a query' };
  const clientId = record.oidcClientId;
  if (typeof clientId !== 'string' || !CLIENT_ID.test(clientId)) return { kind: 'invalid', reason: 'oidcClientId missing or not allowed' };

  let scope = 'openid profile email';
  if (record.oidcScope !== undefined) {
    if (typeof record.oidcScope !== 'string' || !SCOPE.test(record.oidcScope) || !record.oidcScope.split(' ').includes('openid')) {
      return { kind: 'invalid', reason: 'oidcScope must be scope words including openid' };
    }
    scope = record.oidcScope;
  }

  let redirectUri = `${origin}/`;
  if (record.oidcRedirectUri !== undefined) {
    const back = address(record.oidcRedirectUri, 'oidcRedirectUri');
    if (typeof back === 'string') return { kind: 'invalid', reason: back };
    if (back.origin !== origin) return { kind: 'invalid', reason: 'oidcRedirectUri must be on this address' };
    redirectUri = back.toString();
  }
  return { kind: 'set', settings: { issuer: issuer.toString().replace(/\/$/, ''), clientId, scope, redirectUri } };
}

type Fetch = (input: string, init?: RequestInit) => Promise<Response>;

/** Reads `config.json` next to the screens. Never throws: an unreadable file is 'invalid'. */
export async function loadSignInSettings(fetchImpl: Fetch, base: string, origin: string): Promise<SignInState> {
  let response: Response;
  try {
    response = await fetchImpl(`${base.endsWith('/') ? base : `${base}/`}config.json`, { cache: 'no-store', credentials: 'same-origin' });
  } catch {
    return { kind: 'invalid', reason: 'config.json could not be read' };
  }
  if (response.status === 404) return { kind: 'none' };
  if (!response.ok) return { kind: 'invalid', reason: `config.json answered HTTP ${response.status}` };
  // A server that answers every address with the screens' page (a single-page fallback) has no file.
  if ((response.headers.get('content-type') || '').toLowerCase().includes('text/html')) return { kind: 'none' };
  return parseSignInSettings(await response.text(), origin);
}

/** What the sign-in screen says when the install-time settings are wrong. */
export const SIGN_IN_SETTINGS_MESSAGE =
  'Sign-in is not set up correctly for this installation. Ask your IT administrator to check the screens’ sign-in settings (config.json).';
