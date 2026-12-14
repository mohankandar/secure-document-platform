import { test, expect, type Page, type Route } from '@playwright/test';
import { capabilitiesFor } from './policyCapabilities';
import { reportTabsAnswer } from './dailyReportFixture';

/**
 * Task 0262 (U9, owner 2026-12-06): the branded loader. The LexaVault mark draws in (bars from the left, staggered,
 * 1.2 s a cycle) when a page wait passes 300 ms; a faster load shows nothing; with reduced motion the mark only pulses.
 * Same harness as reports.spec.ts: the real app on the Vite dev server, the identity provider and the API mocked.
 */

const ISSUER = 'http://idp.test/realms/signin-race';
const ENTITY = { tenantId: 'c6c6c6c6-0000-4000-8000-00000000000d', name: 'Loader Entity', slug: 'loader-entity' };
const CAPS = capabilitiesFor('BUSINESS_ADMIN');

const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*', 'Access-Control-Allow-Methods': 'GET,POST,OPTIONS' };
const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url');
const fakeJwt = () => `${encode({ alg: 'none', typ: 'JWT' })}.${encode({ sub: 'loader-user', exp: Math.floor(Date.now() / 1000) + 3600 })}.signature`;

async function mockIdentityProvider(page: Page) {
  await page.route(`${ISSUER}/**`, async (route: Route) => {
    const request = route.request();
    const url = new URL(request.url());
    if (request.method() === 'OPTIONS') return route.fulfill({ status: 204, headers: cors });
    if (url.pathname.endsWith('/.well-known/openid-configuration')) {
      return route.fulfill({ status: 200, headers: cors, contentType: 'application/json', body: JSON.stringify({
        issuer: ISSUER, authorization_endpoint: `${ISSUER}/protocol/openid-connect/auth`,
        token_endpoint: `${ISSUER}/protocol/openid-connect/token`, end_session_endpoint: `${ISSUER}/protocol/openid-connect/logout`,
      }) });
    }
    if (url.pathname.endsWith('/protocol/openid-connect/auth')) {
      const back = new URL(url.searchParams.get('redirect_uri') || '/');
      back.searchParams.set('code', 'loader-code');
      back.searchParams.set('state', url.searchParams.get('state') || '');
      return route.fulfill({ status: 302, headers: { Location: back.toString() } });
    }
    if (url.pathname.endsWith('/protocol/openid-connect/token')) {
      return route.fulfill({ status: 200, headers: cors, contentType: 'application/json', body: JSON.stringify({
        access_token: fakeJwt(), id_token: fakeJwt(), refresh_token: 'loader-refresh', token_type: 'Bearer', expires_in: 3600,
      }) });
    }
    return route.fulfill({ status: 404, headers: cors });
  });
}

/**
 * Once armed (after sign-in), the Daily report's answer waits for `hold` before it is sent; `asked.at` is when the
 * browser asked (this machine's clock). The Daily tab is asked for only when it is opened (this user's start page is
 * Reports, whose Overview is already loaded by then).
 */
type Asked = { at: number; armed?: boolean };
async function mockApi(page: Page, hold: () => Promise<void>, asked: Asked) {
  await page.route('**/api/v1/**', async (route: Route) => {
    const url = new URL(route.request().url());
    const json = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    if (url.pathname === '/api/v1/me/tenants') return json([{ ...ENTITY, roles: ['BUSINESS_ADMIN'] }]);
    if (url.pathname === '/api/v1/me') {
      return json({ username: 'loader.user@example.test', roles: ['BUSINESS_ADMIN'], tenantName: ENTITY.name, tenantSlug: ENTITY.slug,
        authenticationMode: 'OIDC', capabilities: CAPS });
    }
    if (url.pathname === '/api/v1/operations/reports/daily' && asked.armed) {
      if (!asked.at) asked.at = Date.now();
      await hold();
    }
    if (url.pathname.startsWith('/api/v1/operations/reports/')) { const part = reportTabsAnswer(url.pathname.slice('/api/v1'.length)); if (part) return json(part); }
    return json({});
  });
}

/** Notes, in the page, when a loader is first drawn (Date.now(), comparable with the route handler's clock). */
async function watchForLoader(page: Page) {
  await page.addInitScript(() => {
    const w = window as unknown as { __loaderAt?: number };
    new MutationObserver(() => {
      if (!w.__loaderAt && document.querySelector('.cf-loader')) w.__loaderAt = Date.now();
    }).observe(document, { childList: true, subtree: true });
  });
}
const loaderAt = (page: Page) => page.evaluate(() => (window as unknown as { __loaderAt?: number }).__loaderAt ?? 0);

async function signIn(page: Page, hold: () => Promise<void>, asked: Asked) {
  await mockIdentityProvider(page);
  await mockApi(page, hold, asked);
  await watchForLoader(page);
  await page.goto('/');
  await page.getByRole('button', { name: /sign in/i }).first().click();
  await expect(page.getByRole('navigation', { name: 'Workspace' })).toBeVisible();
  // The start and the home page may show the loader on a slow first load; watch only from here on.
  await expect(page.locator('.cf-loader')).toHaveCount(0);
  await page.evaluate(() => { (window as unknown as { __loaderAt?: number }).__loaderAt = 0; });
  asked.armed = true;
}
async function openReports(page: Page) {
  await page.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: 'Reports' }).click();
  await page.getByRole('tab', { name: 'Daily intake and delivery' }).click();
}
const held = () => { let release!: () => void; const wait = new Promise<void>((r) => { release = r; }); return { wait: () => wait, release }; };

test('0262 U9: a slow page load draws the LexaVault mark after 300 ms, the bars drawing in from the left', async ({ page }) => {
  const gate = held();
  const asked = { at: 0 };
  await signIn(page, gate.wait, asked);
  expect(await loaderAt(page)).toBe(0);
  await openReports(page);
  const loader = page.getByRole('status', { name: 'Loading reports' });
  await expect(loader).toBeVisible();
  expect(asked.at).toBeGreaterThan(0);
  expect(await loaderAt(page) - asked.at).toBeGreaterThanOrEqual(200);

  const bars = loader.locator('.cf-loader-mark > span');
  await expect(bars).toHaveCount(3);
  const style = await bars.evaluateAll((spans) => spans.map((s) => {
    const c = getComputedStyle(s);
    return { name: c.animationName, duration: c.animationDuration, delay: c.animationDelay, ease: c.animationTimingFunction,
      origin: c.transformOrigin, background: c.backgroundColor, width: s.getBoundingClientRect().width };
  }));
  expect(style.map((s) => s.name)).toEqual(['cf-loader-draw', 'cf-loader-draw', 'cf-loader-draw']);
  expect(style.map((s) => s.duration)).toEqual(['1.2s', '1.2s', '1.2s']);
  expect(style.map((s) => s.delay)).toEqual(['0s', '0.08s', '0.14s']);
  expect(new Set(style.map((s) => s.ease))).toEqual(new Set(['cubic-bezier(0.23, 1, 0.32, 1)']));
  expect(style.every((s) => s.origin.startsWith('0px'))).toBe(true);
  // Black, yellow, black: the mark of the top bar.
  const mark = await page.evaluate(() => getComputedStyle(document.querySelector('.cf')!).getPropertyValue('--cf-mark').trim());
  expect(mark.toLowerCase()).toBe('#f4d03f');
  expect(style[1].background).toBe('rgb(244, 208, 63)');
  expect(style[0].background).toBe(style[2].background);
  expect(style[0].background).not.toBe(style[1].background);

  gate.release();
  await expect(page.getByRole('heading', { name: 'How the work is going' })).toBeVisible();
  await expect(page.locator('.cf-loader')).toHaveCount(0);
});

test('0262 U9: a load under 300 ms never shows the loader (no flash)', async ({ page }) => {
  const asked = { at: 0 };
  await signIn(page, () => new Promise((r) => setTimeout(r, 100)), asked);
  await openReports(page);
  await expect(page.getByRole('heading', { name: 'How the work is going' })).toBeVisible();
  await page.waitForTimeout(500);
  expect(asked.at).toBeGreaterThan(0);
  expect(await loaderAt(page)).toBe(0);
});

test('0262 U9: with reduced motion the mark stands still and only pulses', async ({ page }) => {
  await page.emulateMedia({ reducedMotion: 'reduce' });
  const gate = held();
  await signIn(page, gate.wait, { at: 0 });
  await openReports(page);
  const loader = page.getByRole('status', { name: 'Loading reports' });
  await expect(loader).toBeVisible();
  const still = await loader.locator('.cf-loader-mark > span').evaluateAll((spans) => spans.map((s) => {
    const c = getComputedStyle(s);
    return `${c.animationName} ${c.transform} ${c.opacity}`;
  }));
  expect(still).toEqual(['none none 1', 'none none 1', 'none none 1']);
  expect(await loader.locator('.cf-loader-mark').evaluate((m) => getComputedStyle(m).animationName)).toBe('cf-loader-pulse');
  gate.release();
  await expect(page.locator('.cf-loader')).toHaveCount(0);
});

test('0262 U9: app start waits for the workspace with the mark on the page colour', async ({ page }) => {
  const gate = held();
  // Hold the workspace's own code (loaded on demand after sign-in).
  await page.route(/\/src\/studio\/CaseFileApp\.tsx/, async (route) => { await gate.wait(); await route.fallback(); });
  await mockIdentityProvider(page);
  await mockApi(page, async () => undefined, { at: 0, armed: true });
  await page.goto('/');
  await page.getByRole('button', { name: /sign in/i }).first().click();
  const loader = page.getByRole('status', { name: 'Loading workspace' });
  await expect(loader).toBeVisible();
  await expect(loader.locator('.cf-loader-mark > span')).toHaveCount(3);
  const screen = await page.locator('.cf-loader-page').evaluate((el) => {
    const box = el.getBoundingClientRect();
    return { background: getComputedStyle(el).backgroundColor, height: box.height, viewport: window.innerHeight };
  });
  expect(screen.height).toBeGreaterThanOrEqual(screen.viewport);
  const theme = await page.evaluate(() => document.documentElement.dataset.theme);
  expect(screen.background).toBe(theme === 'dark' ? 'rgb(13, 14, 16)' : 'rgb(242, 243, 244)');
  gate.release();
  await expect(page.getByRole('navigation', { name: 'Workspace' })).toBeVisible();
  await expect(page.locator('.cf-loader')).toHaveCount(0);
});
