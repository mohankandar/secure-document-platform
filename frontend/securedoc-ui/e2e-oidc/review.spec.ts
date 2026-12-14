import { test, expect, type Page, type Route, type TestInfo } from '@playwright/test';
import { writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { capabilitiesFor } from './policyCapabilities';
import { crc32, deflateSync } from 'node:zlib';
import { reviewCasesOf, reviewItemsFor } from '../e2eReview';

/**
 * Review (task 0186, the owner's design of 1 Dec): the cases in Review, the open one's items under a heading per page,
 * masked values, reasons that pinpoint the issue, buttons that never move. Task 0258 (U2): one row per page on the left;
 * the page's findings, numbered, in the panel's "On this page" list; "Redact the remaining N" in one call; no F key.
 *
 * Same harness as caseRows.spec.ts: the real app on the Vite dev server (OIDC mode), identity provider and API mocked.
 */

const ISSUER = 'http://idp.test/realms/signin-race';
const ENTITY = { tenantId: 'c4c4c4c4-0000-4000-8000-00000000000c', name: 'Review Entity', slug: 'review-entity', roles: ['DOCUMENT_PROCESSOR'] };
const PROCESSOR = capabilitiesFor(...ENTITY.roles);

const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*', 'Access-Control-Allow-Methods': 'GET,POST,OPTIONS' };
const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url');
const fakeJwt = () => `${encode({ alg: 'none', typ: 'JWT' })}.${encode({ sub: 'review-user', exp: Math.floor(Date.now() / 1000) + 3600 })}.signature`;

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
      back.searchParams.set('code', 'review-code');
      back.searchParams.set('state', url.searchParams.get('state') || '');
      return route.fulfill({ status: 302, headers: { Location: back.toString() } });
    }
    if (url.pathname.endsWith('/protocol/openid-connect/token')) {
      return route.fulfill({ status: 200, headers: cors, contentType: 'application/json', body: JSON.stringify({
        access_token: fakeJwt(), id_token: fakeJwt(), refresh_token: 'review-refresh', token_type: 'Bearer', expires_in: 3600,
      }) });
    }
    return route.fulfill({ status: 404, headers: cors });
  });
}

/** A blank page the size the backend renders a US Letter page at (144 DPI): 1224 × 1584. */
function blankPagePng(width = 1224, height = 1584): Buffer {
  const chunk = (type: string, data: Buffer) => {
    const length = Buffer.alloc(4); length.writeUInt32BE(data.length);
    const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
    const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(body) >>> 0);
    return Buffer.concat([length, body, crc]);
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0); header.writeUInt32BE(height, 4);
  header[8] = 8; header[9] = 0; // 8-bit greyscale
  const rows = Buffer.alloc((width + 1) * height, 0xff);
  for (let y = 0; y < height; y += 1) rows[y * (width + 1)] = 0; // filter byte per row
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), chunk('IHDR', header), chunk('IDAT', deflateSync(rows)), chunk('IEND', Buffer.alloc(0))]);
}
const PAGE_PNG = blankPagePng();

const CASE_A = caseFor('LN204881', '0001', [{ key: 'borrower_name', label: 'Borrower name', value: 'Maria Alvarez', primary: false, searchable: true, displayable: true, displayOrder: 2 }]);
const CASE_B = caseFor('LN204885', '0002', [{ key: 'borrower_name', label: 'Borrower name', value: 'Daniel Kim', primary: false, searchable: true, displayable: false, displayOrder: 2 }]);

function caseFor(loan: string, n: string, more: object[] = []) {
  return {
    packageId: `c4c4c4c4-0000-4000-8000-00000000${n}`, tenantId: ENTITY.tenantId, packageType: 'MANUAL_UPLOAD', status: 'PENDING_REVIEW',
    documentCount: 1, createdAt: '2026-11-18T12:00:00Z', updatedAt: '2026-11-18T12:00:00Z', documents: [],
    businessIdentifiers: [{ key: 'loan_number', label: 'Loan number', value: loan, primary: true, searchable: true, displayable: true, displayOrder: 1 }, ...more],
  };
}

const BOX = { left: 0.2, top: 0.3, width: 0.2, height: 0.03 };
type FinishBody = { documentId: string; pageNumber: number; findingIds: string[]; nothingElseReadable: boolean };

const finding = (id: string, pkg: string, type: string, text: string | null, hasBox = true): Record<string, unknown> & { findingId: string; packageId: string; entityType: string } => ({
  findingId: id, packageId: pkg, documentId: `doc-${pkg.slice(-1)}`, fileName: 'Closing_Disclosure.pdf', entityType: type,
  confidence: 0.62, pageNumber: 1, hasBoundingBox: hasBox, boundingBox: hasBox ? BOX : null, reason: hasBox ? 'LOW_CONFIDENCE' : 'LOCATION_UNCERTAIN',
  foundText: text === null ? null : { text, before: 'Borrower SSN: ', after: '' },
});

function queueItems() {
  return [
    finding('f1', CASE_A.packageId, 'SSN', '412-55-0193'),
    finding('f2', CASE_A.packageId, 'SSN', '518-22-7741'),
    finding('f3', CASE_A.packageId, 'US_SSN', '623-11-0042', false), // same type (alias), place not found
    finding('f4', CASE_A.packageId, 'DATE_OF_BIRTH', '03/14/1979'),
    finding('f5', CASE_B.packageId, 'SSN', '701-33-9184'), // same type, other case
    finding('f6', CASE_B.packageId, 'CREDIT_SCORE', '712'), // shorter than 8: masked in full
  ];
}

/** Task 0101: how a page preview is answered; a page by default. */
type PreviewAnswer = 'page' | 'fail' | 'broken';

async function mockApi(page: Page, confirmed: string[], dismissed: string[], initial = queueItems(), refused: Record<string, { status: number; body: object }> = {}, preview: (findingId: string) => PreviewAnswer = () => 'page', finished: FinishBody[] = []) {
  let items = initial;
  await page.route('**/api/v1/**', async (route: Route) => {
    const request = route.request();
    const url = new URL(request.url());
    const json = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    if (url.pathname === '/api/v1/me/tenants') return json([ENTITY]);
    if (url.pathname === '/api/v1/me') {
      return json({ username: 'review.user', roles: ENTITY.roles, tenantName: ENTITY.name, tenantSlug: ENTITY.slug, authenticationMode: 'OIDC', capabilities: PROCESSOR });
    }
    if (url.pathname === '/api/v1/packages') return json([CASE_A, CASE_B]);
    if (url.pathname === '/api/v1/review-items/finish-page' && request.method() === 'POST') {
      const body = JSON.parse(request.postData() || '{}') as FinishBody;
      finished.push(body);
      const already = (refused.finish?.body as { alreadyDecided?: number } | undefined)?.alreadyDecided ?? 0;
      const checks = items.filter((i) => body.findingIds.includes(i.findingId) && i.entityType === 'UNREAD_PAGE').length;
      items = items.filter((i) => !body.findingIds.includes(i.findingId));
      return json({ packageId: CASE_A.packageId, covered: body.findingIds.length - checks - already, alreadyDecided: already, pagesChecked: checks, processingResumed: false });
    }
    const decision = url.pathname.match(/^\/api\/v1\/review-items\/([^/]+)\/(confirm|dismiss)$/);
    if (decision && request.method() === 'POST') {
      const refusal = refused[decision[1]];
      if (refusal) {
        // Someone else's decision took the finding off the server's queue; any other refusal leaves it there.
        if ((refusal.body as { errorCode?: string }).errorCode === 'REVIEW_ALREADY_DECIDED') items = items.filter((i) => i.findingId !== decision[1]);
        return json(refusal.body, refusal.status);
      }
      (decision[2] === 'confirm' ? confirmed : dismissed).push(decision[1]);
      const item = items.find((i) => i.findingId === decision[1])!;
      items = items.filter((i) => i.findingId !== decision[1]);
      return json({ findingId: decision[1], packageId: item.packageId, status: decision[2] === 'confirm' ? 'CONFIRMED' : 'DISMISSED', processingResumed: false });
    }
    if (url.pathname.endsWith('/page-preview')) {
      const previewOf = url.pathname.split('/')[4]; // /api/v1/review-items/<id>/page-preview
      const previewRefusal = refused[`preview:${previewOf}`];
      if (previewRefusal) { items = items.filter((i) => i.findingId !== previewOf); return json(previewRefusal.body, previewRefusal.status); }
      const answer = preview(previewOf);
      if (answer === 'fail') return json({ errorCode: 'LV-SYS-001', message: 'SERVER-TEXT-MARKER' }, 500);
      return route.fulfill({ status: 200, contentType: 'image/png', headers: { 'X-Review-Page-Number': '1' }, body: answer === 'broken' ? Buffer.from('not a picture') : PAGE_PNG });
    }
    if (url.pathname === '/api/v1/review-cases') return json(reviewCasesOf(items));
    if (url.pathname === '/api/v1/review-items') return json(reviewItemsFor(url, items));
    // Task 0280: no case's field check is held (Review shows a case's Done card only once it knows this).
    if (url.pathname === '/api/v1/case-field-checks/held') return json([]);
    return json({});
  });
}

async function openReview(page: Page, confirmed: string[] = [], dismissed: string[] = [], items = queueItems(), refused: Record<string, { status: number; body: object }> = {}, preview?: (findingId: string) => PreviewAnswer, finished?: FinishBody[]) {
  await mockIdentityProvider(page);
  await mockApi(page, confirmed, dismissed, items, refused, preview, finished);
  await page.goto('/');
  await page.getByRole('button', { name: /sign in/i }).first().click();
  await page.getByRole('link', { name: /^Review/ }).first().click();
  await expect(page.getByRole('heading', { name: 'Review', level: 1 })).toBeVisible();
}

const queue = (page: Page) => page.getByRole('navigation', { name: 'Cases in Review' });
const panel = (page: Page) => page.getByRole('complementary', { name: 'Decision' });
/** Task 0258 (U2): the page's findings are listed in the panel, "On this page"; the open ones are the current and the open. */
const onThisPage = (page: Page) => panel(page).getByTestId('on-this-page');
const openItems = (page: Page) => onThisPage(page).locator('.cf-onpage-item:is([data-state="open"], [data-state="now"])');
const current = (page: Page) => onThisPage(page).locator('.cf-onpage-item[aria-current="true"]');
const onPageItem = (page: Page, text: string) => onThisPage(page).locator('.cf-onpage-item').filter({ hasText: text });

test('0186: no full value anywhere; the list and the panel show the last 4 only, short values not at all', async ({ page }) => {
  await openReview(page);
  await expect(panel(page).locator('.cf-found-line')).toContainText('••••0193');
  await expect(onThisPage(page)).toContainText('••••0193');
  await expect(onThisPage(page)).toContainText('••••7741');
  for (const full of ['412-55-0193', '518-22-7741', '623-11-0042', '03/14/1979', '701-33-9184', 'Borrower SSN']) {
    await expect(page.locator('body')).not.toContainText(full);
  }
  await expect(onThisPage(page)).toContainText('place not found');
  // Task 0258 (U3): the left list has no finding rows.
  await expect(queue(page)).not.toContainText('0193');
  // The other case is one line; opened, its short value shows no digit.
  await queue(page).locator('.cf-queue-case-line', { hasText: 'LN204885' }).click();
  const score = openItems(page).filter({ hasText: 'Credit score' });
  await expect(score).toBeVisible();
  await expect(score).not.toContainText('712');
  const stored = await page.evaluate(() => JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage }));
  expect(stored).not.toContain('0193');
});

test('0186: the open case lists its items under a heading per page; another case is one line with its counts', async ({ page }) => {
  await openReview(page);
  // Task 0258 (U3): the open case's own row is its header (number and counts), with no grey line repeating its fields;
  // the member and the other fields head the page view instead.
  await expect(queue(page).locator('.cf-queue-case-head')).toContainText('LN204881');
  await expect(queue(page).locator('.cf-queue-case-head')).toContainText('4 findings');
  await expect(queue(page).locator('.cf-queue-case-title')).toHaveCount(0);
  await expect(page.locator('.cf-view-case')).toContainText('Maria Alvarez');
  await expect(queue(page).locator('.cf-queue-page-title')).toHaveText('Closing_Disclosure.pdf · page 1 4');
  // The count stands at the end of the page's row, on the same line.
  // Task 0258: the row is 44 px high (tablet tap size); the count stands on the same line as the page's name.
  const title = await queue(page).locator('.cf-queue-page-title .cf-queue-entity').boundingBox();
  const count = await queue(page).locator('.cf-queue-page-title .cf-queue-meta').boundingBox();
  expect(count!.x).toBeGreaterThan(title!.x + 20);
  expect(count!.y).toBeLessThan(title!.y + 12);
  await expect(openItems(page)).toHaveCount(4);
  const other = queue(page).locator('.cf-queue-case-line');
  await expect(other).toHaveCount(1);
  await expect(other).toContainText('LN204885');
  await expect(other).toContainText('2 findings');
  await expect(queue(page)).not.toContainText('Daniel Kim');
  await expect(page.getByText('6 findings need a decision')).toBeVisible();
  await expect(panel(page).locator('.cf-eyebrow')).toHaveText('Page 1 · finding 1 of 4');
  await expect(page.locator('.cf-doc-meta')).toContainText('Closing_Disclosure.pdf · page 1 · 4 open on this page');
});

test('0186: the reason pinpoints the issue from its code and the label; how it was read; never a percentage', async ({ page }) => {
  await openReview(page, [], [], [
    { ...finding('r1', CASE_A.packageId, 'SSN', '412-55-0193'), reasonCode: 'NO_OWN_LABEL', labelWords: 'Buyer', reader: 'OCR' },
    { ...finding('r2', CASE_A.packageId, 'SSN', '518-22-7741'), reasonCode: 'A_CODE_FROM_LATER', reader: 'VISION' },
  ]);
  await expect(panel(page)).toContainText('Has the Social Security Number form, but the label beside it, “Buyer”, is not a Social Security Number label.');
  await expect(panel(page).locator('.cf-found-line')).toContainText('· scan');
  await expect(panel(page)).not.toContainText('%');
  await onPageItem(page, '7741').click();
  await expect(panel(page).locator('.cf-found-line')).toContainText('· photo');
  await expect(panel(page)).not.toContainText('A_CODE_FROM_LATER');
  await expect(panel(page).locator('.cf-decision-reason')).not.toBeEmpty();
});

test('0186: the decision buttons stay at the same spot for a finding, an unplaced finding and a page check', async ({ page }) => {
  await openReview(page, [], [], [
    { ...finding('b1', CASE_A.packageId, 'SSN', '412-55-0193'), reasonCode: 'TWO_LABELS_CLAIM', labelWords: 'A very long label that would take a lot of room in the panel' },
    finding('b2', CASE_A.packageId, 'SSN', null, false),
    { ...finding('b3', CASE_A.packageId, 'UNREAD_PAGE', null, false), confidence: 0, pageNumber: 2, pageCheck: 'TEXT_NOT_READABLE' },
  ]);
  const actions = panel(page).getByTestId('decision-actions');
  // Where the buttons sit in the panel, and on the page (not the window, which may scroll to the chosen item).
  const at = () => actions.evaluate((el) => {
    const box = el.getBoundingClientRect();
    const aside = el.closest('aside')!.getBoundingClientRect();
    return [Math.round(box.left - aside.left), Math.round(box.top - aside.top), Math.round(box.left + window.scrollX)];
  });
  const first = await at();
  // Task 0258 (U2): the unplaced finding is opened from "On this page"; the page check, on page 2, with J.
  await onPageItem(page, 'place not found').click();
  await expect(panel(page).locator('.cf-eyebrow')).toHaveText('Page 1 · finding 2 of 2');
  expect(await at()).toEqual(first);
  await page.keyboard.press('j');
  await expect(panel(page).locator('.cf-eyebrow')).toHaveText('Item 3 of 3');
  expect(await at()).toEqual(first);
});

test('single Redact and Keep visible need no confirmation; the last decision on a page finishes it', async ({ page }) => {
  const confirmed: string[] = [];
  const dismissed: string[] = [];
  await openReview(page, confirmed, dismissed, [finding('f1', CASE_A.packageId, 'SSN', '412-55-0193'), finding('f2', CASE_A.packageId, 'SSN', '518-22-7741')]);
  await page.keyboard.press('r');
  await expect.poll(() => confirmed).toEqual(['f1']);
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(openItems(page)).toHaveCount(1);
  await page.keyboard.press('v');
  await expect.poll(() => dismissed).toEqual(['f2']);
  await expect(page.locator('[aria-live="polite"]').filter({ hasText: 'Closing_Disclosure.pdf · page 1 finished' })).toHaveCount(1);
});

test('0258: Redact the remaining 3 covers the placed ones in one call, asks nothing, and leaves a value without a place; F does nothing', async ({ page }) => {
  const finished: FinishBody[] = [];
  await openReview(page, [], [], queueItems(), {}, undefined, finished);
  // Nothing defaults to Keep, and there is no Finish button or F key.
  await page.keyboard.press('f');
  await page.waitForTimeout(300);
  await expect(page.getByRole('dialog')).toHaveCount(0);
  expect(finished).toEqual([]);
  await expect(panel(page).getByRole('button', { name: /Finish this page/ })).toHaveCount(0);

  await panel(page).getByRole('button', { name: 'Redact the remaining 3 on this page' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.locator('.cf-toast')).toContainText('Page 1 finished: 3 values covered.');
  expect(finished).toEqual([{ documentId: 'doc-1', pageNumber: 1, findingIds: ['f1', 'f2', 'f4'], nothingElseReadable: false }]);
  await expect(openItems(page)).toHaveCount(1);
  await expect(openItems(page)).toContainText('place not found');
});

test('0186: finishing a page with a page check needs the tick, and closes the check with the page', async ({ page }) => {
  const finished: FinishBody[] = [];
  const items = [finding('f1', CASE_A.packageId, 'SSN', '412-55-0193'), finding('f2', CASE_A.packageId, 'SSN', '518-22-7741'),
    { ...finding('pc', CASE_A.packageId, 'UNREAD_PAGE', null, false), confidence: 0, pageCheck: 'ITEM_NOT_PLACED' }];
  await openReview(page, [], [], items, {}, undefined, finished);
  // Task 0258: with a page check on the page, the remaining link asks for the tick first.
  await panel(page).getByRole('button', { name: 'Redact the remaining 2 on this page' }).click();
  const dialog = page.getByRole('dialog', { name: 'Finish Closing_Disclosure.pdf page 1: redact 2?' });
  const go = dialog.getByRole('button', { name: 'Redact 2 and finish' });
  await expect(go).toBeDisabled();
  await dialog.getByRole('checkbox', { name: 'I looked over the whole page; nothing else is readable' }).check();
  await go.click();
  await expect.poll(() => finished).toEqual([{ documentId: 'doc-1', pageNumber: 1, findingIds: ['f1', 'f2', 'pc'], nothingElseReadable: true }]);
  // 0286 (owner 8 Dec 09:41; replaces 0280 (5) "the Done card for a moment"): from the Review tab, one toast for the case
  // and no Done card, then all clear (the words changed from 'Nothing left to decide').
  await expect(page.locator('.cf-toast').filter({ hasText: / saved · back in processing$/ })).toHaveCount(1);
  await expect(page.getByText('All clear: nothing waiting for you')).toBeVisible({ timeout: 5_000 });
  await expect(page.getByTestId('review-done')).toHaveCount(0);
});

test('0186: no "Redact all like this", no "Keep all", no meter; Shift R does nothing', async ({ page }) => {
  const confirmed: string[] = [];
  await openReview(page, confirmed);
  await page.keyboard.press('Shift+R');
  await page.waitForTimeout(300);
  await expect(page.getByRole('dialog')).toHaveCount(0);
  expect(confirmed).toEqual([]);
  await expect(page.getByRole('button', { name: /like this|keep visible all|keep all/i })).toHaveCount(0);
  await expect(page.locator('.cf-review-meter')).toHaveCount(0);
  await expect(page.getByText(/decided this session/)).toHaveCount(0);
});

test('0186: the page\'s other open values are dashed on the page, and a click opens one', async ({ page }) => {
  await openReview(page);
  await expect(page.locator('.cf-box[data-kind="other"]')).toHaveCount(2); // f2 and f4 have a place; f3 has none
  const others = page.locator('.cf-box-hit');
  await expect(others).toHaveCount(2);
  const tap = (await others.first().boundingBox())!;
  expect(Math.min(tap.width, tap.height)).toBeGreaterThanOrEqual(44); // a tablet tap target
  // Task 0258 (U2): each box carries its number, as in "On this page".
  await expect(page.locator('.cf-box[data-kind="other"] .cf-mark-no')).toHaveText(['2', '3']);
  await others.last().click(); // the fixtures share one place: the last one is on top
  await expect(current(page)).toContainText('Date of birth');
});

test('U019: an empty queue says so, with no meter', async ({ page }) => {
  await openReview(page, [], [], []);
  await expect(page.getByText('The queue is clear.')).toBeVisible();
  await expect(page.locator('.cf-review-meter')).toHaveCount(0);
});

test('zoom: minus, percentage, plus and Fit', async ({ page }) => {
  await openReview(page);
  const value = page.locator('.cf-zoom-value');
  // Task 0258 (U5): a placed finding opens zoomed to it; Fit first, to measure from it.
  await page.getByRole('button', { name: 'Fit' }).click();
  await expect(value).toHaveText(/^\d+%$/);
  const fit = Number((await value.textContent())!.replace('%', ''));
  await page.getByRole('button', { name: 'Zoom in' }).click();
  const zoomed = Number((await value.textContent())!.replace('%', ''));
  expect(zoomed).toBeGreaterThan(fit);
  const width = await page.locator('.cf-page').evaluate((el) => el.clientWidth);
  expect(width).toBe(Math.round((1224 / 1.5) * zoomed / 100));
  await page.getByRole('button', { name: 'Zoom out' }).click();
  await expect(value).not.toHaveText(`${zoomed}%`);
  await page.getByRole('button', { name: 'Fit' }).click();
  await expect(value).toHaveText(`${fit}%`);
});

/*
 * Task 0023 D5 (inventory #160): the backend answers a decision someone else already made with HTTP 409 and errorCode
 * REVIEW_ALREADY_DECIDED. The person moves on with fixed words (never the server's text); any other refusal keeps the
 * finding and shows the failure line.
 */
const ALREADY = { status: 409, body: { errorCode: 'REVIEW_ALREADY_DECIDED', message: 'SERVER-TEXT-MARKER', correlationId: 'c-1' } };

test('0023 D5: a finding someone else already decided moves the person to the next one with a clear message', async ({ page }) => {
  await openReview(page, [], [], queueItems(), { f1: ALREADY });
  await expect(current(page)).toContainText('0193');
  await page.keyboard.press('r');
  await expect(page.locator('.cf-toast')).toHaveText('Someone else already decided this finding. Moved to the next one.');
  await expect(openItems(page)).toHaveCount(3);
  await expect(current(page)).toContainText('7741');
  await expect(page.getByText('SERVER-TEXT-MARKER')).toHaveCount(0);
  await expect(panel(page).getByText(/could not be saved/)).toHaveCount(0);
});

test('0023 D5: Keep visible on an already decided finding moves on the same way', async ({ page }) => {
  const dismissed: string[] = [];
  await openReview(page, [], dismissed, queueItems(), { f1: ALREADY });
  await page.keyboard.press('v');
  await expect(page.locator('.cf-toast')).toHaveText('Someone else already decided this finding. Moved to the next one.');
  await expect(openItems(page)).toHaveCount(3);
  expect(dismissed).toEqual([]);
});

for (const [what, refusal] of [
  ['a 409 with another code', { status: 409, body: { errorCode: 'CONFLICT', message: 'Review item is no longer pending' } }],
  ['a 400 validation error', { status: 400, body: { errorCode: 'VALIDATION_ERROR', message: 'Review item is no longer pending' } }],
] as const) {
  test(`0023 D5: ${what} is not "already decided": the finding stays and the failure is shown`, async ({ page }) => {
    await openReview(page, [], [], queueItems(), { f1: refusal });
    await page.keyboard.press('r');
    await expect(panel(page).getByRole('alert').or(panel(page).locator('.cf-notice[data-tone="danger"]')).first()).toBeVisible();
    await expect(page.getByText('Someone else already decided this finding.', { exact: false })).toHaveCount(0);
    await expect(openItems(page)).toHaveCount(4);
    await expect(current(page)).toContainText('0193');
  });
}

test('0023 D5: Redact the remaining counts a value someone else already decided', async ({ page }) => {
  const finished: FinishBody[] = [];
  await openReview(page, [], [], queueItems(), { finish: { status: 200, body: { alreadyDecided: 1 } } }, undefined, finished);
  await panel(page).getByRole('button', { name: 'Redact the remaining 3 on this page' }).click();
  await expect(page.locator('.cf-toast')).toContainText('Page 1 finished: 2 values covered. 1 was already decided by someone else.');
  await expect(openItems(page)).toHaveCount(1);
});

test('0023 D5: a page preview answered with REVIEW_ALREADY_DECIDED moves the person on with the same message', async ({ page }) => {
  await openReview(page, [], [], queueItems(), { 'preview:f1': ALREADY });
  await expect(page.locator('.cf-toast')).toHaveText('Someone else already decided this finding. Moved to the next one.');
  await expect(openItems(page)).toHaveCount(3);
  await expect(current(page)).toContainText('7741');
  await expect(page.getByText('SERVER-TEXT-MARKER')).toHaveCount(0);
});

/** Task 0064/0131/0186: a page that was not read asks for the whole page, in its own words. */
test('a page that was not read asks for the whole page; Nothing readable needs the tick; Mark a value shows how', async ({ page }) => {
  const items = [
    { ...finding('v3', CASE_A.packageId, 'UNREAD_PAGE', null, false), confidence: 0, pageNumber: 4, foundBy: ['PAGE_CHECK'], pageCheck: 'TEXT_NOT_READABLE' },
  ];
  await openReview(page, [], [], items);
  await expect(panel(page)).toContainText('The text on this page could not be read; the photo reading alone is not enough.');
  await expect(panel(page).locator('.cf-found-line')).toHaveCount(0);
  await expect(panel(page).getByRole('button', { name: /^Nothing readable/ })).toBeDisabled();
  await expect(panel(page).getByRole('button', { name: /^Keep visible/ })).toHaveCount(0);
  await panel(page).getByRole('button', { name: /^Mark a value/ }).click();
  await expect(panel(page)).toContainText('Drag across the page to mark each thing to redact');
  await expect(queue(page)).not.toContainText('%');
});

test('task 0083: a page the second check sent says so, with kinds only', async ({ page }) => {
  const check = (id: string, pageNumber: number, secondCheck: string[]) =>
    ({ ...finding(id, CASE_A.packageId, 'UNREAD_PAGE', null, false), confidence: 0, pageNumber, foundBy: ['PAGE_CHECK'], secondCheck });
  await openReview(page, [], [], [check('s1', 3, ['SSN', 'ROUTING']), check('s2', 4, ['UNREAD']), check('s3', 5, ['A_NEW_KIND'])]);
  await queue(page).locator('[id="cf-q-doc-1:3"]').click();
  await expect(panel(page).getByText('Second check found something on page 3: SSN, bank routing number')).toBeVisible();
  await expect(panel(page).getByRole('button', { name: /^Nothing readable/ })).toBeDisabled();
  await expect(panel(page).getByRole('button', { name: /^Keep visible/ })).toHaveCount(0);
  if (process.env.PROOF_DIR) await page.screenshot({ path: `${process.env.PROOF_DIR}/second-check.png` });
  await queue(page).locator('[id="cf-q-doc-1:4"]').click();
  await expect(panel(page).getByText('Second check could not read page 4')).toBeVisible();
  await queue(page).locator('[id="cf-q-doc-1:5"]').click();
  await expect(panel(page).getByText('Second check found something on page 5', { exact: true })).toBeVisible();
  await expect(panel(page)).not.toContainText('A_NEW_KIND');
});

test('task 0074: a page to check takes several marks, needs the confirmation, and sends the boxes', async ({ page }) => {
  const sent: { id: string; body: { reviewed: boolean; boxes: { left: number; top: number; width: number; height: number }[] } }[] = [];
  const confirmed: string[] = [];
  const dismissed: string[] = [];
  const items = [
    { ...finding('p1', CASE_A.packageId, 'UNREAD_PAGE', null, false), confidence: 0, pageNumber: 2, foundBy: ['PAGE_CHECK'] },
    { ...finding('p2', CASE_A.packageId, 'UNREAD_PAGE', null, false), confidence: 0, pageNumber: 5, foundBy: ['PAGE_CHECK'] },
  ];
  await openReview(page, confirmed, dismissed, items);
  await page.route('**/api/v1/review-items/*/page-checked', async (route) => {
    const id = new URL(route.request().url()).pathname.split('/')[4];
    sent.push({ id, body: JSON.parse(route.request().postData() || '{}') });
    items.splice(items.findIndex((i) => i.findingId === id), 1);
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ findingId: id, packageId: CASE_A.packageId, status: 'DISMISSED', processingResumed: items.length === 0 }) });
  });
  await queue(page).locator('[id="cf-q-doc-1:2"]').click();
  const done = panel(page).locator('.cf-decide').first();
  await expect(done).toBeDisabled();
  const surface = page.locator('.cf-page');
  await surface.locator('img').evaluate((img: HTMLImageElement) => img.decode());
  const area = (await surface.boundingBox())!;
  for (const [x, y] of [[0.1, 0.1], [0.5, 0.4]]) {
    await page.mouse.move(area.x + area.width * x, area.y + area.height * y);
    await page.mouse.down();
    await page.mouse.move(area.x + area.width * (x + 0.2), area.y + area.height * (y + 0.1), { steps: 4 });
    await page.mouse.up();
  }
  await expect(page.locator('.cf-box[data-kind="drawn"]')).toHaveCount(2);
  await expect(done).toHaveText(/Redact 2 marks/);
  await expect(done).toBeDisabled();
  // The keys don't get round the confirmation.
  await queue(page).locator('[id="cf-q-doc-1:2"]').focus();
  await page.keyboard.press('r');
  await expect(panel(page)).toContainText('Tick “I have reviewed this page” first.');
  expect(sent).toEqual([]);
  if (process.env.PROOF_DIR) await page.screenshot({ path: `${process.env.PROOF_DIR}/page-to-check-marks.png` });
  await panel(page).getByRole('checkbox', { name: 'I have reviewed this page' }).check();
  await done.click();
  await expect.poll(() => sent.length).toBe(1);
  expect(sent[0].id).toBe('p1');
  expect(sent[0].body.reviewed).toBe(true);
  expect(sent[0].body.boxes).toHaveLength(2);
  expect(sent[0].body.boxes[0].left).toBeCloseTo(0.1, 1);
  // The second page starts with no mark and no tick, and a page with nothing to redact needs the tick too.
  await expect(page.locator('.cf-doc-meta')).toContainText('page 5');
  await expect(page.locator('.cf-box[data-kind="drawn"]')).toHaveCount(0);
  await expect(panel(page).getByRole('checkbox', { name: 'I have reviewed this page' })).not.toBeChecked();
  await expect(done).toBeDisabled();
  await panel(page).getByRole('checkbox', { name: 'I have reviewed this page' }).check();
  await expect(done).toHaveText(/Nothing readable/);
  await done.click();
  // Task 0371: no box closes the page only with the statement, as finishing a page asks; Cancel sends nothing.
  const ask = page.getByRole('dialog', { name: 'Nothing readable on page 5?' });
  await expect(ask).toBeVisible();
  await ask.getByRole('button', { name: 'Cancel' }).click();
  await expect(ask).toHaveCount(0);
  expect(sent.length).toBe(1);
  await done.click();
  await expect(ask.getByRole('button', { name: 'Nothing readable' })).toBeDisabled();
  await ask.getByRole('checkbox', { name: NOTHING_ELSE }).check();
  await ask.getByRole('button', { name: 'Nothing readable' }).click();
  await expect.poll(() => sent.length).toBe(2);
  expect(sent[1].body.boxes).toEqual([]);
  expect(sent[1].body.nothingElseReadable).toBe(true);
  expect(confirmed).toEqual([]);
  expect(dismissed).toEqual([]);
});

/*
 * Task 0173 (owner round-7 test, 1 Dec): ticking "I have reviewed this page" leaves focus on the box, an input, and
 * Review dropped every key while focus was in an input: R did nothing although the button worked. A checkbox is not a
 * typing field; R now completes the page check exactly as the button does.
 */
/** Task 0371: the words of the statement (the same as finishing a page). */
const NOTHING_ELSE = 'I looked over the whole page; nothing else is readable';

/** Task 0371: R with no mark asks first; nothing is sent until the statement is ticked and confirmed. */
async function stateNothingReadable(page: Page, pageNumber: number) {
  const ask = page.getByRole('dialog', { name: `Nothing readable on page ${pageNumber}?` });
  await expect(ask).toBeVisible();
  await ask.getByRole('checkbox', { name: NOTHING_ELSE }).check();
  await ask.getByRole('button', { name: 'Nothing readable' }).click();
}

async function openPageChecks(page: Page) {
  const sent: { id: string; reviewed: boolean; boxes: unknown[]; nothingElseReadable?: boolean }[] = [];
  const confirmed: string[] = [];
  const dismissed: string[] = [];
  const items = [
    { ...finding('p1', CASE_A.packageId, 'UNREAD_PAGE', null, false), confidence: 0, pageNumber: 2, foundBy: ['PAGE_CHECK'] },
    { ...finding('p2', CASE_A.packageId, 'UNREAD_PAGE', null, false), confidence: 0, pageNumber: 5, foundBy: ['PAGE_CHECK'] },
  ];
  await openReview(page, confirmed, dismissed, items);
  await page.route('**/api/v1/review-items/*/page-checked', async (route) => {
    const id = new URL(route.request().url()).pathname.split('/')[4];
    const body = JSON.parse(route.request().postData() || '{}');
    sent.push({ id, reviewed: body.reviewed, boxes: body.boxes, nothingElseReadable: body.nothingElseReadable });
    items.splice(items.findIndex((i) => i.findingId === id), 1);
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ findingId: id, packageId: CASE_A.packageId, status: 'DISMISSED', processingResumed: items.length === 0 }) });
  });
  await expect(page.locator('.cf-doc-meta')).toContainText('page 2');
  return { sent, confirmed, dismissed, tick: panel(page).getByRole('checkbox', { name: 'I have reviewed this page' }) };
}

test('task 0173: R after ticking the box with the mouse or with Space completes the page check, as the button does', async ({ page }) => {
  const { sent, confirmed, dismissed, tick } = await openPageChecks(page);
  await tick.click();
  await expect(tick).toBeChecked();
  await expect(tick).toBeFocused();
  await page.keyboard.press('r');
  await stateNothingReadable(page, 2); // task 0371
  await expect.poll(() => sent).toEqual([{ id: 'p1', reviewed: true, boxes: [], nothingElseReadable: true }]);
  // The next page, ticked with the keyboard.
  await expect(page.locator('.cf-doc-meta')).toContainText('page 5');
  await expect(tick).not.toBeChecked();
  await tick.focus();
  await page.keyboard.press('Space');
  await expect(tick).toBeChecked();
  await page.keyboard.press('r');
  await stateNothingReadable(page, 5); // task 0371
  await expect.poll(() => sent.map((s) => s.id)).toEqual(['p1', 'p2']);
  expect(sent[1]).toEqual({ id: 'p2', reviewed: true, boxes: [], nothingElseReadable: true });
  expect(confirmed).toEqual([]);
  expect(dismissed).toEqual([]);
});

test('task 0173: after ticking, V and Shift R send nothing; J and K move', async ({ page }) => {
  const { sent, confirmed, dismissed, tick } = await openPageChecks(page);
  await tick.click();
  await expect(tick).toBeFocused();
  // V on a page check is "Mark a value": it shows how to mark and sends nothing. Shift R does nothing.
  await page.keyboard.press('Shift+R');
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await page.keyboard.press('v');
  await expect(page.locator('.cf-doc-meta')).toContainText('page 2');
  // J and K move through the case's items.
  await tick.focus();
  await page.keyboard.press('j');
  await expect(page.locator('.cf-doc-meta')).toContainText('page 5');
  await tick.focus();
  await page.keyboard.press('Space');
  await expect(tick).toBeChecked();
  await page.keyboard.press('k');
  await expect(page.locator('.cf-doc-meta')).toContainText('page 2');
  await page.waitForTimeout(300);
  expect(sent).toEqual([]);
  expect(confirmed).toEqual([]);
  expect(dismissed).toEqual([]);
});

test('task 0173: R in a text field in the decision panel still types "r" and does nothing else', async ({ page }) => {
  const { sent, confirmed, dismissed, tick } = await openPageChecks(page);
  await tick.click();
  // Review has no text field of its own: one is put into the decision panel, inside the key zone.
  await panel(page).evaluate((el) => {
    const field = document.createElement('input');
    field.type = 'text';
    field.setAttribute('aria-label', 'Probe field');
    el.appendChild(field);
  });
  const field = panel(page).getByRole('textbox', { name: 'Probe field' });
  await field.focus();
  await page.keyboard.type('rvjkf');
  await page.keyboard.press('Shift+R');
  await expect(field).toHaveValue('rvjkfR');
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.locator('.cf-doc-meta')).toContainText('page 2');
  await page.waitForTimeout(300);
  expect(sent).toEqual([]);
  expect(confirmed).toEqual([]);
  expect(dismissed).toEqual([]);
});

/*
 * Task 0101 (owner test U1): the page showed once, then only its alt text or a spinner after moving between findings,
 * cases or leaving Review. The dev server runs React.StrictMode, which mounts every component twice: a page already in
 * the cache got its object URL revoked by the first unmount while the second still showed it.
 */
const pageImage = (page: Page) => page.locator('.cf-viewer .cf-page img');

async function expectPageShown(page: Page) {
  await expect(pageImage(page)).toBeVisible();
  await expect.poll(() => pageImage(page).evaluate((el: HTMLImageElement) => (el.complete ? el.naturalWidth : -1))).toBe(1224);
  await expect(page.getByText('The page could not be loaded.')).toHaveCount(0);
}

/** The page viewer only (no found value in a picture), attached; also saved as a file when LV_SHOTS_DIR is set (the report). */
async function shot(page: Page, testInfo: TestInfo, name: string) {
  const body = await page.locator('.cf-viewer').screenshot();
  await testInfo.attach(name, { body, contentType: 'image/png' });
  if (process.env.LV_SHOTS_DIR) writeFileSync(join(process.env.LV_SHOTS_DIR, name + '.png'), body);
}

const itemWith = onPageItem;

test('0101 U1: the page shows every time, between findings and cases and after leaving Review, 10 rounds', async ({ page }, testInfo) => {
  await openReview(page);
  for (let round = 1; round <= 10; round += 1) {
    await expectPageShown(page);
    await itemWith(page, '7741').click(); // next finding, same document
    await expectPageShown(page);
    await itemWith(page, '0193').click(); // back: the page is in the cache now
    await expectPageShown(page);
    await queue(page).locator('.cf-queue-case-line', { hasText: 'LN204885' }).click(); // the other case's document
    await expectPageShown(page);
    await queue(page).locator('.cf-queue-case-line', { hasText: 'LN204881' }).click();
    await itemWith(page, '0193').click();
    await expectPageShown(page);
    // Leave the case's findings and come back.
    await page.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: /^Cases/ }).click();
    await expect(page.getByRole('heading', { name: 'Review', level: 1 })).toHaveCount(0);
    await page.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: /^Review/ }).click();
    await expect(page.getByRole('heading', { name: 'Review', level: 1 })).toBeVisible();
  }
  await expectPageShown(page);
  await shot(page, testInfo, '0101-page-after-10-rounds');
});

test('0101: a page that fails to load says so with Try again, never its alt text', async ({ page }, testInfo) => {
  let calls = 0;
  await openReview(page, [], [], queueItems(), {}, () => (calls++ === 0 ? 'fail' : 'page'));
  await expect(page.getByText('The page could not be loaded.')).toBeVisible();
  await expect(pageImage(page)).toHaveCount(0);
  await expect(page.getByText('Page 1 of Closing_Disclosure.pdf')).toHaveCount(0);
  await shot(page, testInfo, '0101-page-failed');
  await page.getByRole('button', { name: 'Try again' }).click();
  await expectPageShown(page);
});

test('0101: an image the browser cannot show says so with Try again, never its alt text', async ({ page }) => {
  let calls = 0;
  await openReview(page, [], [], queueItems(), {}, () => (calls++ === 0 ? 'broken' : 'page'));
  await expect(page.getByText('The page could not be loaded.')).toBeVisible();
  await expect(pageImage(page)).toHaveCount(0);
  await page.getByRole('button', { name: 'Try again' }).click();
  await expectPageShown(page);
});

/** Task 0258 (U2): the page is stepped through finding by finding; each decision moves on and the page keeps its numbers. */
test('0258 U2: each decision moves to the next finding; the boxes and "On this page" show what was decided', async ({ page }) => {
  const confirmed: string[] = [];
  const dismissed: string[] = [];
  await openReview(page, confirmed, dismissed);
  await expect(queue(page).locator('.cf-queue-page-title')).toHaveCount(1);
  await expect(onThisPage(page).locator('.cf-onpage-item')).toHaveCount(4);
  await expect(panel(page).locator('.cf-eyebrow')).toHaveText('Page 1 · finding 1 of 4');
  await page.keyboard.press('r');
  await expect.poll(() => confirmed).toEqual(['f1']);
  await expect(panel(page).locator('.cf-eyebrow')).toHaveText('Page 1 · finding 2 of 4');
  await expect(onThisPage(page).locator('.cf-onpage-item').first()).toHaveAttribute('data-state', 'redacted');
  await expect(onThisPage(page).locator('.cf-onpage-item').first()).toContainText('✓ redacted');
  await expect(page.locator('.cf-box[data-kind="redacted"]')).toHaveCount(1);
  await page.keyboard.press('v');
  await expect.poll(() => dismissed).toEqual(['f2']);
  await expect(page.locator('.cf-box[data-kind="kept"]')).toHaveCount(1);
  await expect(onThisPage(page).locator('.cf-onpage-item').nth(1)).toContainText('kept');
  await expect(current(page)).toContainText('Date of birth');
});

/** Task 0258 (U6): the proposed box can be resized and moved; Redact covers exactly the adjusted box. */
test('0258 U6: resizing and moving the yellow box changes what Redact covers, with no extra click', async ({ page }) => {
  const sent: { boundingBox: { left: number; top: number; width: number; height: number } | null }[] = [];
  page.on('request', (r) => { if (r.method() === 'POST' && r.url().endsWith('/confirm')) sent.push(JSON.parse(r.postData() || '{}')); });
  await openReview(page, [], [], [finding('f1', CASE_A.packageId, 'SSN', '412-55-0193'), finding('f2', CASE_A.packageId, 'SSN', '518-22-7741')]);
  const box = page.getByTestId('box-edit');
  await expect(box.locator('.cf-handle')).toHaveCount(8);
  const pageBox = (await page.locator('.cf-page').boundingBox())!;
  const drag = async (from: { x: number; y: number }, dx: number, dy: number) => {
    await page.mouse.move(from.x, from.y);
    await page.mouse.down();
    await page.mouse.move(from.x + dx / 2, from.y + dy / 2);
    await page.mouse.move(from.x + dx, from.y + dy);
    await page.mouse.up();
  };
  const east = (await box.locator('.cf-handle[data-handle="e"]').boundingBox())!;
  await drag({ x: east.x + east.width / 2, y: east.y + east.height / 2 }, pageBox.width * 0.1, 0);
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await page.keyboard.press('r');
  await expect.poll(() => sent.length).toBe(1);
  const wider = sent[0].boundingBox!;
  expect(wider.left).toBeCloseTo(0.2, 2);
  expect(wider.width).toBeCloseTo(0.3, 2);
  expect(wider.height).toBeCloseTo(0.03, 2);

  // The next finding: move its box by its middle.
  const middle = (await box.boundingBox())!;
  await drag({ x: middle.x + middle.width / 2, y: middle.y + middle.height / 2 }, pageBox.width * 0.05, pageBox.height * 0.1);
  await page.keyboard.press('r');
  await expect.poll(() => sent.length).toBe(2);
  const moved = sent[1].boundingBox!;
  expect(moved.left).toBeCloseTo(0.25, 2);
  expect(moved.top).toBeCloseTo(0.4, 2);
  expect(moved.width).toBeCloseTo(0.2, 2);
});

/** Task 0258 (owner 6 Dec 09:06): a finding the AI couldn't place has no one-click Keep. */
test('0258 safety: an unplaced finding is kept visible only after the tick, and the tick is sent', async ({ page }) => {
  const bodies: Record<string, unknown>[] = [];
  page.on('request', (r) => { if (r.method() === 'POST' && r.url().endsWith('/dismiss')) bodies.push(JSON.parse(r.postData() || '{}')); });
  const dismissed: string[] = [];
  await openReview(page, [], dismissed, [finding('u1', CASE_A.packageId, 'SSN', null, false), finding('f2', CASE_A.packageId, 'SSN', '518-22-7741')]);
  await onPageItem(page, 'place not found').click();
  const keep = panel(page).getByRole('button', { name: /^Keep visible/ });
  await expect(keep).toBeDisabled();
  await page.keyboard.press('v');
  await page.waitForTimeout(300);
  expect(dismissed).toEqual([]);
  await panel(page).getByRole('checkbox', { name: 'I checked, there is no Social Security Number here' }).check();
  await keep.click();
  await expect.poll(() => dismissed).toEqual(['u1']);
  expect(bodies[0]).toMatchObject({ checkedNoValue: true });
});

/** Task 0258 (U7): a dark crosshair with a white outline, and no hint text. */
test('0258 U7: the page shows the dark crosshair, with no hint line for a placed finding', async ({ page }) => {
  await openReview(page);
  // The findings page draws at any zoom (owner's test 17:51, V1; Space+drag pans, its own test).
  await expect(canvasOf(page)).toHaveAttribute('data-mode', 'draw');
  await expect(canvasOf(page)).not.toHaveAttribute('data-pan', 'true');
  const cursor = await page.locator('.cf-page').evaluate((el) => getComputedStyle(el).cursor);
  expect(cursor).toContain('data:image/svg+xml');
  expect(cursor).toContain('crosshair');
  await expect(panel(page).locator('.cf-decision-hint')).toHaveCount(0);
});

/** Task 0258 (U5): the page viewer. */
const zoomValue = (page: Page) => page.locator('.cf-viewer .cf-zoom-value');
const canvasOf = (page: Page) => page.locator('.cf-viewer .cf-viewer-canvas');
/** A point of the page's visible part (inside the viewer and the window), as fractions of that part. */
async function pagePoint(page: Page, fx: number, fy: number) {
  const p = (await page.locator('.cf-viewer .cf-page').boundingBox())!;
  const c = (await canvasOf(page).boundingBox())!;
  const windowHeight = page.viewportSize()!.height;
  const left = Math.max(p.x, c.x);
  const right = Math.min(p.x + p.width, c.x + c.width - 16); // not on the scrollbar
  const top = Math.max(p.y, c.y, 0);
  const bottom = Math.min(p.y + p.height, c.y + c.height - 16, windowHeight);
  return { x: left + (right - left) * fx, y: top + (bottom - top) * fy };
}
const scrollOf = (page: Page) => canvasOf(page).evaluate((el) => ({ left: el.scrollLeft, top: el.scrollTop }));
const wheel = (page: Page, at: { x: number; y: number }, init: WheelEventInit) => canvasOf(page).evaluate((el, a) => {
  el.dispatchEvent(new WheelEvent('wheel', { bubbles: true, cancelable: true, clientX: a.x, clientY: a.y, ...a.init }));
}, { ...at, init });

test('0258 U5: a placed finding opens zoomed to it; one with no place opens at Fit', async ({ page }) => {
  await openReview(page, [], [], [finding('f1', CASE_A.packageId, 'SSN', '412-55-0193'), finding('u1', CASE_A.packageId, 'SSN', null, false)]);
  await expect(zoomValue(page)).toHaveText('150%');
  await expect(canvasOf(page)).not.toHaveAttribute('data-pan', 'true');
  // The finding is in view: its box sits inside the viewer.
  const view = (await canvasOf(page).boundingBox())!;
  const box = (await page.getByTestId('box-edit').boundingBox())!;
  expect(box.x).toBeGreaterThanOrEqual(view.x);
  expect(box.x + box.width).toBeLessThanOrEqual(view.x + view.width);
  await onPageItem(page, 'place not found').click();
  await expect(page.locator('.cf-viewer').getByRole('button', { name: 'Fit', exact: true })).toHaveAttribute('aria-pressed', 'true');
});

/** Owner's test 17:51 (V1, replaces the 14:36 rule "zoomed, a drag pans; Shift+drag draws"). */
test('0258 V1: zoomed, a drag still draws (crosshair); Space+drag pans (hand) and draws nothing', async ({ page }) => {
  await openReview(page, [], [], [finding('f1', CASE_A.packageId, 'SSN', '412-55-0193')]);
  await expect(zoomValue(page)).toHaveText('150%');
  const pageEl = page.locator('.cf-viewer .cf-page');
  expect(await pageEl.evaluate((el) => getComputedStyle(el).cursor)).toContain('crosshair');
  const start = await pagePoint(page, 0.6, 0.75); // away from the yellow box, which opens in the middle
  await page.mouse.move(start.x, start.y);
  await page.mouse.down();
  await page.mouse.move(start.x + 40, start.y + 15);
  await page.mouse.move(start.x + 80, start.y + 30);
  await page.mouse.up();
  await expect(page.getByRole('button', { name: 'Clear mark' })).toBeVisible();
  await page.getByRole('button', { name: 'Clear mark' }).click();
  await expect(page.getByRole('button', { name: 'Clear mark' })).toHaveCount(0);

  const before = await scrollOf(page);
  const from = await pagePoint(page, 0.9, 0.25);
  await page.mouse.move(from.x, from.y);
  await page.keyboard.down('Space');
  await expect(canvasOf(page)).toHaveAttribute('data-pan', 'true');
  expect(await pageEl.evaluate((el) => getComputedStyle(el).cursor)).toBe('grab');
  await page.mouse.down();
  await page.mouse.move(from.x - 40, from.y - 30);
  await page.mouse.move(from.x - 80, from.y - 60);
  await page.mouse.up();
  await page.keyboard.up('Space');
  const after = await scrollOf(page);
  expect(after.left - before.left).toBeGreaterThan(60);
  expect(after.top - before.top).toBeGreaterThan(40);
  await expect(page.getByRole('button', { name: 'Clear mark' })).toHaveCount(0);
  await expect(canvasOf(page)).not.toHaveAttribute('data-pan', 'true');
});

test('0258 V1: Space on a focused button still presses it; it never pans', async ({ page }) => {
  await openReview(page, [], [], [finding('f1', CASE_A.packageId, 'SSN', '412-55-0193')]);
  await expect(zoomValue(page)).toHaveText('150%');
  const at = await pagePoint(page, 0.5, 0.5);
  await page.mouse.move(at.x, at.y); // the pointer rests on the page
  const fit = page.locator('.cf-viewer').getByRole('button', { name: 'Fit', exact: true });
  await fit.focus();
  await page.keyboard.press('Space');
  await expect(fit).toHaveAttribute('aria-pressed', 'true');
  await expect(canvasOf(page)).not.toHaveAttribute('data-pan', 'true');
});

/** Owner's test 17:51 (V4, V5): switching cases keeps the list on screen; only the page area shows the loader. */
test('0258 V4/V5: opening another case keeps the list; the page area shows the loader until its items come', async ({ page }) => {
  await openReview(page);
  await expect(onThisPage(page)).toBeVisible();
  let release!: () => void;
  const held = new Promise<void>((resolve) => { release = resolve; });
  await page.route((url) => url.pathname === '/api/v1/review-items' && url.searchParams.get('packageId') === CASE_B.packageId,
    async (route) => { await held; await route.fallback(); });
  await page.evaluate(() => {
    const w = window as unknown as { __listGone?: boolean };
    w.__listGone = false;
    new MutationObserver(() => {
      if (!document.querySelector('nav[aria-label="Cases in Review"]')) w.__listGone = true;
    }).observe(document.body, { childList: true, subtree: true });
  });
  await queue(page).locator('.cf-queue-case-line', { hasText: 'LN204885' }).click();
  await expect(page.locator('.cf-viewer').getByRole('status', { name: 'Loading the case' })).toBeVisible();
  await expect(queue(page)).toContainText('LN204881');
  await expect(queue(page)).toContainText('LN204885');
  await expect(queue(page).getByRole('status')).toHaveCount(0);
  release();
  await expect(openItems(page).filter({ hasText: 'Credit score' })).toBeVisible();
  await expect(page.getByRole('status', { name: 'Loading the case' })).toHaveCount(0);
  expect(await page.evaluate(() => (window as unknown as { __listGone?: boolean }).__listGone)).toBe(false);
});

test('0258 U5: Ctrl+wheel zooms around the cursor; Shift+wheel scrolls sideways', async ({ page }) => {
  await openReview(page, [], [], [finding('f1', CASE_A.packageId, 'SSN', '412-55-0193')]);
  await expect(zoomValue(page)).toHaveText('150%');
  const at = await pagePoint(page, 0.6, 0.4);
  const fractionAt = async () => {
    const box = (await page.locator('.cf-viewer .cf-page').boundingBox())!;
    return { fx: (at.x - box.x) / box.width, fy: (at.y - box.y) / box.height };
  };
  const was = await fractionAt();
  await wheel(page, at, { deltaY: -100, ctrlKey: true });
  await expect(zoomValue(page)).toHaveText('200%');
  const now = await fractionAt();
  expect(Math.abs(now.fx - was.fx)).toBeLessThan(0.02);
  expect(Math.abs(now.fy - was.fy)).toBeLessThan(0.02);

  const before = await scrollOf(page);
  await wheel(page, at, { deltaY: 80, shiftKey: true });
  const after = await scrollOf(page);
  expect(after.left - before.left).toBeGreaterThan(40);
  expect(after.top).toBe(before.top);
});

test('0258 U5: a double-click zooms on the point; another returns to Fit', async ({ page }) => {
  await openReview(page, [], [], [finding('u1', CASE_A.packageId, 'SSN', null, false)]);
  const fitButton = page.locator('.cf-viewer').getByRole('button', { name: 'Fit', exact: true });
  await expect(fitButton).toHaveAttribute('aria-pressed', 'true');
  const at = await pagePoint(page, 0.7, 0.6);
  await page.mouse.dblclick(at.x, at.y);
  await expect(zoomValue(page)).toHaveText('200%');
  await page.mouse.dblclick(at.x, at.y);
  await expect(fitButton).toHaveAttribute('aria-pressed', 'true');
});

test('0258 U5: Expand widens the viewer, the list folds away, the panel stays; Esc returns', async ({ page }) => {
  await openReview(page);
  const viewer = page.locator('.cf-viewer');
  const narrow = (await viewer.boundingBox())!.width;
  const expand = viewer.getByRole('button', { name: 'Expand' });
  await expand.click();
  await expect(expand).toHaveAttribute('aria-pressed', 'true');
  await expect(queue(page)).toBeHidden();
  await expect(panel(page)).toBeVisible();
  expect((await viewer.boundingBox())!.width).toBeGreaterThan(narrow + 100);
  await page.keyboard.press('Escape');
  await expect(queue(page)).toBeVisible();
  await expect(expand).toHaveAttribute('aria-pressed', 'false');
});
