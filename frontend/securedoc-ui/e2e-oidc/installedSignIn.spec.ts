import { test, expect, type Page, type Route } from '@playwright/test';

/**
 * Task 0277: the screens' sign-in settings set at install time (ui/config.json, written by the installer) instead of at
 * build time. The dev server of this suite is built with the build-time values of the sign-in race tests
 * (idp.test/realms/signin-race, client signin-race-web); config.json is answered by a request mock.
 */

const BUILD_ISSUER = 'http://idp.test/realms/signin-race';
const INSTALLED_ISSUER = 'https://login.installed.test/realms/acme';
const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*', 'Access-Control-Allow-Methods': 'GET,POST,OPTIONS' };

type Seen = { discovery: string[]; authorize: URL[] };

/** Both login systems answer discovery; the authorize address is recorded and the browser is held there. */
async function mockLoginSystems(page: Page): Promise<Seen> {
  const seen: Seen = { discovery: [], authorize: [] };
  for (const issuer of [BUILD_ISSUER, INSTALLED_ISSUER]) {
    await page.route(`${issuer}/**`, async (route: Route) => {
      const url = new URL(route.request().url());
      if (route.request().method() === 'OPTIONS') return route.fulfill({ status: 204, headers: cors });
      if (url.pathname.endsWith('/.well-known/openid-configuration')) {
        seen.discovery.push(issuer);
        return route.fulfill({ status: 200, headers: cors, contentType: 'application/json', body: JSON.stringify({
          issuer, authorization_endpoint: `${issuer}/protocol/openid-connect/auth`, token_endpoint: `${issuer}/protocol/openid-connect/token`,
        }) });
      }
      if (url.pathname.endsWith('/protocol/openid-connect/auth')) {
        seen.authorize.push(url);
        return route.fulfill({ status: 200, contentType: 'text/html', body: '<html><body>login page</body></html>' });
      }
      return route.fulfill({ status: 404, headers: cors });
    });
  }
  await page.route('**/api/v1/**', (route: Route) => route.fulfill({ status: 401, contentType: 'application/json', body: '{}' }));
  return seen;
}

async function serveConfig(page: Page, body: string, contentType = 'application/json') {
  await page.route('**/config.json', (route: Route) => route.fulfill({ status: 200, contentType, body }));
}

async function clickSignIn(page: Page) {
  await page.goto('/');
  await page.getByRole('button', { name: /^sign in$/i }).click();
}

test('the installed settings send the browser to the installed login system with the installed client', async ({ page, baseURL }) => {
  const seen = await mockLoginSystems(page);
  await serveConfig(page, JSON.stringify({ oidcIssuer: INSTALLED_ISSUER, oidcClientId: 'installed-web', oidcScope: 'openid email' }));

  await clickSignIn(page);

  await expect.poll(() => seen.authorize.length).toBe(1);
  const authorize = seen.authorize[0];
  expect(authorize.origin + authorize.pathname).toBe(`${INSTALLED_ISSUER}/protocol/openid-connect/auth`);
  expect(authorize.searchParams.get('client_id')).toBe('installed-web');
  expect(authorize.searchParams.get('scope')).toBe('openid email');
  expect(authorize.searchParams.get('redirect_uri')).toBe(`${new URL(baseURL!).origin}/`);
  expect(seen.discovery).toEqual([INSTALLED_ISSUER]);
});

test('wrong installed settings refuse sign-in with a plain message and never use the build values', async ({ page }) => {
  const seen = await mockLoginSystems(page);
  // A typo in a setting name: refused, not half taken.
  await serveConfig(page, JSON.stringify({ oidcIssuer: INSTALLED_ISSUER, oidcClientID: 'installed-web' }));

  await clickSignIn(page);

  await expect(page.getByText('Sign-in is not set up correctly for this installation.', { exact: false })).toBeVisible();
  expect(seen.discovery).toEqual([]);
  expect(seen.authorize).toEqual([]);
});

test('without config.json the build-time settings are used, as before', async ({ page }) => {
  const seen = await mockLoginSystems(page);
  // No mock for config.json: the dev server itself answers that there is no such file.

  await clickSignIn(page);

  await expect.poll(() => seen.authorize.length).toBe(1);
  expect(seen.authorize[0].origin + seen.authorize[0].pathname).toBe(`${BUILD_ISSUER}/protocol/openid-connect/auth`);
  expect(seen.authorize[0].searchParams.get('client_id')).toBe('signin-race-web');
});

test('a fallback page instead of config.json counts as no file', async ({ page }) => {
  const seen = await mockLoginSystems(page);
  await serveConfig(page, '<!doctype html><html><body>app</body></html>', 'text/html');

  await clickSignIn(page);

  await expect.poll(() => seen.authorize.length).toBe(1);
  expect(seen.authorize[0].searchParams.get('client_id')).toBe('signin-race-web');
});
