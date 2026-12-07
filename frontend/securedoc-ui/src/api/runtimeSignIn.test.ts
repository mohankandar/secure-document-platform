import { test } from 'node:test';
import assert from 'node:assert/strict';
import { loadSignInSettings, parseSignInSettings } from './runtimeSignIn.ts';

// Task 0277: the screens' sign-in settings set at install time (ui/config.json).
const ORIGIN = 'https://lexavault.example.internal';
const good = { oidcIssuer: 'https://login.example.internal/realms/acme/', oidcClientId: 'lexavault-web' };

function parse(value: unknown) {
  return parseSignInSettings(JSON.stringify(value), ORIGIN);
}

function reason(value: unknown): string {
  const state = parse(value);
  assert.equal(state.kind, 'invalid', JSON.stringify(state));
  return state.kind === 'invalid' ? state.reason : '';
}

test('issuer and client id are enough; scope and the way back have the defaults', () => {
  assert.deepEqual(parse(good), { kind: 'set', settings: {
    issuer: 'https://login.example.internal/realms/acme', clientId: 'lexavault-web',
    scope: 'openid profile email', redirectUri: `${ORIGIN}/` } });
});

test('a scope with openid and a way back on this address are taken', () => {
  const state = parse({ ...good, oidcScope: 'openid email', oidcRedirectUri: `${ORIGIN}/signed-in` });
  assert.equal(state.kind, 'set');
  if (state.kind === 'set') {
    assert.equal(state.settings.scope, 'openid email');
    assert.equal(state.settings.redirectUri, `${ORIGIN}/signed-in`);
  }
});

test('http only on this computer', () => {
  assert.equal(parseSignInSettings(JSON.stringify({ ...good, oidcIssuer: 'http://localhost:8180/realms/x' }), 'http://localhost:5173').kind, 'set');
  assert.match(reason({ ...good, oidcIssuer: 'http://login.example.internal/realms/acme' }), /https/);
});

test('anything wrong is refused, never half taken', () => {
  assert.match(parseSignInSettings('{ not json', ORIGIN).kind === 'invalid' ? 'invalid' : '', /invalid/);
  assert.match(reason([good]), /not an object/);
  assert.match(reason({ ...good, oidcClientID: 'typo' }), /unknown setting oidcClientID/);
  assert.match(reason({ oidcClientId: 'lexavault-web' }), /oidcIssuer/);
  assert.match(reason({ ...good, oidcIssuer: 'not an address' }), /not an address/);
  assert.match(reason({ ...good, oidcIssuer: 'https://user:pw@login.example.internal/' }), /user, password/);
  assert.match(reason({ ...good, oidcIssuer: 'https://login.example.internal/?a=1' }), /query/);
  assert.match(reason({ ...good, oidcClientId: '' }), /oidcClientId/);
  assert.match(reason({ ...good, oidcClientId: 'two words' }), /oidcClientId/);
  assert.match(reason({ ...good, oidcScope: 'profile email' }), /openid/);
  assert.match(reason({ ...good, oidcScope: 'openid  email' }), /oidcScope/);
  assert.match(reason({ ...good, oidcRedirectUri: 'https://elsewhere.example/' }), /on this address/);
  assert.match(reason({ ...good, oidcRedirectUri: `${ORIGIN}/#x` }), /fragment/);
});

function answer(status: number, body: string, contentType = 'application/json') {
  return async () => new Response(status === 204 ? null : body, { status, headers: { 'content-type': contentType } });
}

test('no file means the build-time values; a fallback page counts as no file', async () => {
  assert.deepEqual(await loadSignInSettings(answer(404, ''), '/', ORIGIN), { kind: 'none' });
  assert.deepEqual(await loadSignInSettings(answer(200, '<!doctype html>', 'text/html; charset=utf-8'), '/', ORIGIN), { kind: 'none' });
});

test('the file next to the screens is read, without the browser cache', async () => {
  let asked = '';
  let init: RequestInit | undefined;
  const state = await loadSignInSettings(async (input, options) => {
    asked = input;
    init = options;
    return new Response(JSON.stringify(good), { status: 200, headers: { 'content-type': 'application/json' } });
  }, '/app', ORIGIN);
  assert.equal(asked, '/app/config.json');
  assert.equal(init?.cache, 'no-store');
  assert.equal(state.kind, 'set');
});

test('a file that cannot be read refuses sign-in', async () => {
  assert.equal((await loadSignInSettings(answer(500, ''), '/', ORIGIN)).kind, 'invalid');
  assert.equal((await loadSignInSettings(answer(403, ''), '/', ORIGIN)).kind, 'invalid');
  assert.equal((await loadSignInSettings(async () => { throw new TypeError('offline'); }, '/', ORIGIN)).kind, 'invalid');
  assert.equal((await loadSignInSettings(answer(200, '{"oidcIssuer": 1}'), '/', ORIGIN)).kind, 'invalid');
});
