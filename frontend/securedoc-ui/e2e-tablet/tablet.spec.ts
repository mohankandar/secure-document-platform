import { test, expect, type Locator, type Page, type Route } from '@playwright/test';
import { crc32, deflateSync } from 'node:zlib';
import { capabilitiesFor } from '../e2e-oidc/policyCapabilities';
import { VAULT, chipProblems, exportApi, exportCases, panelLineProblems } from '../e2e-oidc/exportFixtures';
import { reportTabsAnswer } from '../e2e-oidc/dailyReportFixture';

/**
 * UI task U021: the tablet-friendly screens work by touch in WebKit (Safari's engine) with iPad settings, at the five
 * sizes in playwright.tablet.config.ts. Cases → Approve and Review → Redact are done by tap only; every control a person
 * taps on those screens is at least 44 × 44 px; nothing scrolls sideways.
 *
 * Same harness as e2e-oidc: the real app on the Vite dev server (OIDC mode), identity provider and API mocked.
 * Run: npm run test:tablet.
 */

const ISSUER = 'http://idp.test/realms/signin-race';
const ENTITY = { tenantId: 'c5c5c5c5-0000-4000-8000-00000000000c', name: 'Tablet Entity', slug: 'tablet-entity', roles: ['DOCUMENT_SUPERVISOR'] };
const CAPS = capabilitiesFor(...ENTITY.roles);

const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*', 'Access-Control-Allow-Methods': 'GET,POST,OPTIONS' };
const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url');
const fakeJwt = () => `${encode({ alg: 'none', typ: 'JWT' })}.${encode({ sub: 'tablet-user', exp: Math.floor(Date.now() / 1000) + 3600 })}.signature`;

/** WebKit cannot fulfil a mocked request with a redirect, so the sign-in page sends the browser back with a script. */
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
      back.searchParams.set('code', 'tablet-code');
      back.searchParams.set('state', url.searchParams.get('state') || '');
      return route.fulfill({ status: 200, contentType: 'text/html', body: `<script>location.replace(${JSON.stringify(back.toString())})</script>` });
    }
    if (url.pathname.endsWith('/protocol/openid-connect/token')) {
      return route.fulfill({ status: 200, headers: cors, contentType: 'application/json', body: JSON.stringify({
        access_token: fakeJwt(), id_token: fakeJwt(), refresh_token: 'tablet-refresh', token_type: 'Bearer', expires_in: 3600,
      }) });
    }
    return route.fulfill({ status: 404, headers: cors });
  });
}

function caseFor(loan: string, status: string, n: string, name: string) {
  return {
    packageId: `c5c5c5c5-0000-4000-8000-00000000${n}`, tenantId: ENTITY.tenantId, packageType: 'MANUAL_UPLOAD', status,
    documentCount: 1, createdAt: '2026-11-18T12:00:00Z', updatedAt: '2026-11-18T12:00:00Z', documents: [],
    businessIdentifiers: [
      { key: 'loan_number', label: 'Loan number', value: loan, primary: true, searchable: true, displayable: true, displayOrder: 1 },
      { key: 'borrower_name', label: 'Borrower name', value: name, primary: false, searchable: true, displayable: true, displayOrder: 2 },
    ],
  };
}
const REVIEW_CASE = caseFor('LN-3001', 'PENDING_REVIEW', '0001', 'Maria Alvarez');
const APPROVAL_CASE = caseFor('LN-3002', 'PENDING_FINAL_APPROVAL', '0002', 'James Okafor');
const STOPPED_CASE = caseFor('LN-3003', 'FAILED', '0003', 'Priya Natarajan');
const CASES = [REVIEW_CASE, APPROVAL_CASE, STOPPED_CASE];

const finding = (id: string, type: string, text: string) => ({
  findingId: id, packageId: REVIEW_CASE.packageId, documentId: 'doc-1', fileName: 'Closing_Disclosure.pdf', entityType: type, reviewTaskId: 't1',
  confidence: 0.62, pageNumber: 1, hasBoundingBox: true, boundingBox: { left: 0.2, top: 0.3, width: 0.2, height: 0.03 },
  reason: 'LOW_CONFIDENCE', foundText: { text, before: 'Borrower SSN: ', after: '' },
});

/** A blank page the size the backend renders a US Letter page at (144 DPI): 1224 × 1584, 8-bit grey. */
function blankPagePng(width = 1224, height = 1584): Buffer {
  const chunk = (type: string, data: Buffer) => {
    const length = Buffer.alloc(4); length.writeUInt32BE(data.length);
    const body = Buffer.concat([Buffer.from(type, 'ascii'), data]);
    const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(body) >>> 0);
    return Buffer.concat([length, body, crc]);
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0); header.writeUInt32BE(height, 4);
  header[8] = 8; header[9] = 0;
  const rows = Buffer.alloc((width + 1) * height, 0xff);
  for (let y = 0; y < height; y += 1) rows[y * (width + 1)] = 0;
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), chunk('IHDR', header), chunk('IDAT', deflateSync(rows)), chunk('IEND', Buffer.alloc(0))]);
}
const PAGE_PNG = blankPagePng();

type Calls = { approvals: string[]; confirmed: string[] };

/** The Reports headline numbers (five tiles); every other report section is empty. */
function reports() {
  const zeroes = (keys: string[]) => Object.fromEntries(keys.map((k) => [k, 0]));
  return {
    generatedAt: '2026-11-18T20:00:00Z',
    period: { from: '2026-10-19T00:00:00Z', to: '2026-11-18T00:00:00Z', previousFrom: '2026-09-19T00:00:00Z', previousTo: '2026-10-19T00:00:00Z', source: 'ALL', outcome: 'ALL' },
    executive: {
      ...zeroes(['previousBatches', 'completed', 'previousCompleted', 'previousDelivered', 'periodIntakeDelivered', 'previousPeriodIntakeDelivered', 'completionRate', 'periodIntakeDeliveryRate']),
      batches: 512, documents: 1873, pages: 14220, delivered: 463, deliveryRate: 0.9, medianDeliveryHours: 2.4, p95DeliveryHours: 9.8,
      straightThroughRate: 0.68, reviewRate: 0.29, currentBacklog: 23, currentAttention: 4, oldestBacklogHours: 30.5,
      trend: [{ bucket: '2026-11-17T00:00:00Z', received: 12, delivered: 10 }, { bucket: '2026-11-18T00:00:00Z', received: 14, delivered: 11 }],
    },
    intake: zeroes(['totalBatches', 'manual', 'api', 'watchedFolder', 'scanner', 'waitingForTrigger', 'duplicateObservations', 'rejectedObservations']),
    processing: zeroes(['processing', 'needsReview', 'needsApproval', 'completed', 'technicalAttention', 'rejected']),
    export: zeroes(['exportedPackages', 'successfulExportCycles', 'pendingFinalApproval']),
    retention: zeroes(['originalsDueWithin24Hours', 'redactedCopiesDueWithin24Hours', 'technicalHoldsDueWithin24Hours', 'originalsOverdue', 'redactedCopiesOverdue', 'purgedPackages']),
    timing: zeroes(['medianTurnaroundHours', 'p95TurnaroundHours', 'medianActiveProcessingHours', 'p95ActiveProcessingHours', 'medianReviewWaitHours',
      'medianReviewHandlingHours', 'turnaroundSamples', 'activeProcessingSamples', 'reviewWaitSamples', 'reviewHandlingSamples']),
    backlog: zeroes(['underOneHour', 'oneToFourHours', 'fourToTwentyFourHours', 'oneToThreeDays', 'overThreeDays', 'oldestHours']),
    usage: zeroes(['packages', 'documents', 'pages', 'averageDocumentsPerPackage', 'averagePagesPerPackage', 'reviewedPackages', 'straightThroughPackages', 'reprocessedPackages']),
    serviceLevel: {
      deliveryTargetMinutes: 240, deliveryTargetPercent: 95, deliveryWithinTargetRate: 91, deliveryEligible: 463, deliveryBreaches: 42,
      straightThroughTargetPercent: 70, straightThroughActualPercent: 68,
      reviewWaitTargetMinutes: 60, reviewWaitTargetPercent: 80, reviewWithinTargetRate: 83, reviewEligible: 148, reviewBreaches: 25,
    },
    dimensions: [],
    timeSaved: { casesDelivered: 512, casesNoPerson: 348, percentNoPerson: 67, pagesChecked: 14220, documentsChecked: 1873, itemsRedacted: 3912, itemTypes: ['Social Security Number', 'Date of birth', 'Credit card number', 'Credit score'], pagesNoPerson: 9690, minutesPerPage: 1, minutesSaved: 9690 },
  };
}

async function mockApi(page: Page, calls: Calls, roles: string[] = ENTITY.roles) {
  let items = [finding('f1', 'SSN', '412-55-0193'), finding('f2', 'SSN', '518-22-7741'), finding('f3', 'SSN', '623-11-0042'), finding('f4', 'DATE_OF_BIRTH', '03/14/1979')];
  await page.route('**/api/v1/**', async (route: Route) => {
    const request = route.request();
    const url = new URL(request.url());
    const json = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    if (url.pathname === '/api/v1/me/tenants') return json([{ ...ENTITY, roles }]);
    if (url.pathname === '/api/v1/me') {
      return json({ username: 'tablet.user', roles, tenantName: ENTITY.name, tenantSlug: ENTITY.slug, authenticationMode: 'OIDC',
        capabilities: roles === ENTITY.roles ? CAPS : capabilitiesFor(...roles) });
    }
    if (url.pathname === '/api/v1/operations/reports') return json(reports());
    if (url.pathname.startsWith('/api/v1/operations/reports/')) { const answer = reportTabsAnswer(url.pathname.slice('/api/v1'.length)); if (answer) return json(answer); }
    if (url.pathname === '/api/v1/packages') return json(CASES);
    const one = CASES.find((c) => url.pathname === `/api/v1/packages/${c.packageId}`);
    if (one) return json(one);
    if (url.pathname.endsWith('/approve-delivery') && request.method() === 'POST') {
      calls.approvals.push(url.pathname);
      return json({ packageId: APPROVAL_CASE.packageId, status: 'COMPLETED' });
    }
    if (url.pathname.includes('/lifecycle')) {
      return json({ packageId: '', successfulExportCycles: 0, maximumExportCycles: 3, canReprocess: false, finalApprovalRequired: true, finalApprovalGranted: false });
    }
    const decision = url.pathname.match(/^\/api\/v1\/review-items\/([^/]+)\/(confirm|dismiss)$/);
    if (decision && request.method() === 'POST') {
      if (decision[2] === 'confirm') calls.confirmed.push(decision[1]);
      items = items.filter((i) => i.findingId !== decision[1]);
      return json({ findingId: decision[1], packageId: REVIEW_CASE.packageId, status: decision[2] === 'confirm' ? 'CONFIRMED' : 'DISMISSED', processingResumed: false });
    }
    if (url.pathname.endsWith('/page-preview')) {
      return route.fulfill({ status: 200, contentType: 'image/png', headers: { 'X-Review-Page-Number': '1' }, body: PAGE_PNG });
    }
    if (url.pathname === '/api/v1/review-items') return json({ totalItems: items.length, items, autoRedactThreshold: 0.85 });
    if (url.pathname.endsWith('/manual-fallback/eligibility')) return json({ eligible: true, reason: '' });
    if (url.pathname.endsWith('/manual-fallback') || url.pathname.endsWith('/manual-fallback/start')) {
      return json({ packageId: STOPPED_CASE.packageId, status: 'MANUAL_FALLBACK', documents: [{ documentId: 'doc-1', fileName: 'Title_Commitment.pdf', pageCount: 2 }],
        regions: [], enabledEntityTypes: ['SSN'] });
    }
    return json({});
  });
}

async function signIn(page: Page, calls: Calls = { approvals: [], confirmed: [] }) {
  await mockIdentityProvider(page);
  await mockApi(page, calls);
  await page.goto('/');
  await page.getByRole('button', { name: /sign in/i }).first().tap();
  await page.locator('li.cf-case-row').first().waitFor();
}

const row = (page: Page, loan: string) => page.locator('li.cf-case-row').filter({ hasText: loan });

async function expectTappable(target: Locator) {
  // A control is measured where it rests: the case card slides in (0108), and mid-slide its box can read 43.9999 px.
  // Spinners never end, so only animations that end are waited for.
  await target.page().evaluate(() => Promise.all(document.getAnimations()
    .filter((a) => a.effect?.getComputedTiming().iterations !== Infinity)
    .map((a) => a.finished.catch(() => undefined))));
  const box = await target.boundingBox();
  expect(box, 'the control is on screen').not.toBeNull();
  expect(box!.width, 'at least 44 px wide').toBeGreaterThanOrEqual(44);
  expect(box!.height, 'at least 44 px high').toBeGreaterThanOrEqual(44);
}

/** Every visible control in the top bar and the main area, as "name WxH" for those under 44 px. */
async function smallControls(page: Page) {
  return page.evaluate(() => {
    const out: string[] = [];
    for (const el of document.querySelectorAll('header button, header a[href], main button, main a[href], main summary, main select, main input:not([type=hidden]):not(.cf-sr)')) {
      // A field inside its label is tapped anywhere on the label.
      const b = (el.tagName === 'INPUT' && el.closest('label') ? el.closest('label')! : el).getBoundingClientRect();
      if (b.width === 0 || b.height === 0 || getComputedStyle(el).visibility === 'hidden') continue;
      if (b.width < 44 || b.height < 44) out.push(`${(el.textContent || el.getAttribute('aria-label') || el.tagName).trim().slice(0, 30)} ${Math.round(b.width)}x${Math.round(b.height)}`);
    }
    return out;
  });
}
const sideways = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);

test('the device is a touch device: coarse pointer, no hover, IBM Plex loaded', async ({ page }) => {
  await signIn(page);
  const facts = await page.evaluate(async () => {
    await document.fonts.ready;
    return { coarse: matchMedia('(pointer: coarse)').matches, hoverNone: matchMedia('(hover: none)').matches, plex: document.fonts.check('14px "IBM Plex Sans"') };
  });
  expect(facts).toEqual({ coarse: true, hoverNone: true, plex: true });
});

// Task 0108: rows carry no next-step text or button (the case card has the one next step); rows are 52 px by touch.
test('Cases: identifier and stage stay visible; rows 52 px, every control 44 px; nothing scrolls sideways', async ({ page }) => {
  await signIn(page);
  const approval = row(page, 'LN-3002');
  await expect(approval.locator('.cf-case-primary')).toBeVisible();
  await expect(approval.locator('.cf-stage')).toBeVisible();
  await expect(approval.getByRole('button')).toHaveCount(0);
  expect((await approval.locator('a.cf-case').boundingBox())!.height).toBeGreaterThanOrEqual(52);
  await expect(page.locator('.cf-hint')).toBeHidden();
  expect(await smallControls(page)).toEqual([]);
  expect(await sideways(page)).toBe(0);
});

test('Cases → Approve by tap: the row opens the card, its button asks, Confirm approves', async ({ page }) => {
  const calls: Calls = { approvals: [], confirmed: [] };
  await signIn(page, calls);
  await row(page, 'LN-3002').getByRole('link').tap();
  const panel = page.getByRole('complementary', { name: 'Case panel' });
  const approve = panel.getByRole('button', { name: 'Approve delivery' });
  await expectTappable(approve);
  await approve.tap();
  const confirm = panel.getByRole('button', { name: 'Confirm' });
  await expectTappable(confirm);
  await expectTappable(panel.getByRole('button', { name: 'Cancel' }));
  await confirm.tap();
  await expect.poll(() => calls.approvals.length).toBe(1);
});

test('Case panel → Approve delivery by tap, with every panel control 44 px', async ({ page }) => {
  const calls: Calls = { approvals: [], confirmed: [] };
  await signIn(page, calls);
  await row(page, 'LN-3002').getByRole('link').tap();
  const panel = page.getByRole('complementary', { name: 'Case panel' });
  await expect(panel).toBeVisible();
  await expectTappable(panel.getByRole('button', { name: /close/i }).first());
  for (const summary of await panel.locator('summary').all()) if (await summary.isVisible()) await expectTappable(summary);
  const approve = panel.getByRole('button', { name: 'Approve delivery' });
  await expectTappable(approve);
  await approve.tap();
  // The panel asks in place, with the same question as the row's dialog.
  const ask = panel.getByRole('group', { name: 'Release redacted documents?' });
  await expect(ask).toBeVisible();
  const confirm = ask.getByRole('button', { name: 'Confirm' });
  await expectTappable(confirm);
  await expectTappable(ask.getByRole('button', { name: 'Cancel' }));
  expect(await sideways(page)).toBe(0);
  await confirm.tap();
  await expect.poll(() => calls.approvals.length).toBe(1);
});

test('Review → Redact by tap, then Redact all like this by tap', async ({ page }) => {
  const calls: Calls = { approvals: [], confirmed: [] };
  await signIn(page, calls);
  await page.getByRole('link', { name: /^Review/ }).first().tap();
  const decision = page.getByRole('complementary', { name: 'Decision' });
  await expect(decision).toContainText('412-55-0193');
  expect(await smallControls(page)).toEqual([]);
  expect(await sideways(page)).toBe(0);

  // Portrait up to 1024 px: the decision is under the page; wider or landscape: beside it. Never all three squeezed.
  const view = page.viewportSize()!;
  const viewer = await page.locator('.cf-viewer').boundingBox();
  const panel = await decision.boundingBox();
  if (view.width <= 1024 && view.height > view.width) expect(panel!.y).toBeGreaterThanOrEqual(viewer!.y + viewer!.height);
  else expect(panel!.x).toBeGreaterThanOrEqual(viewer!.x + viewer!.width);

  const redact = decision.getByRole('button', { name: /^Redact/ }).first();
  await expectTappable(redact);
  await redact.tap();
  await expect.poll(() => calls.confirmed).toEqual(['f1']);

  // Two more SSNs wait in the case: Redact all asks first, then redacts both.
  const all = decision.getByRole('button', { name: /Redact all 2 like this/ });
  await expectTappable(all);
  await all.tap();
  const dialog = page.getByRole('dialog', { name: 'Redact 2 Social Security Number findings?' });
  await expect(dialog).toBeVisible();
  const confirm = dialog.getByRole('button', { name: 'Redact', exact: true });
  await expectTappable(confirm);
  await confirm.tap();
  await expect.poll(() => [...calls.confirmed].sort()).toEqual(['f1', 'f2', 'f3']);
  await expect(decision).toContainText('Date of birth');
});

test('Review: the queue item, Keep visible and zoom are all tappable without hover', async ({ page }) => {
  await signIn(page);
  await page.getByRole('link', { name: /^Review/ }).first().tap();
  const queue = page.getByRole('navigation', { name: 'Findings queue' });
  const dob = queue.locator('.cf-queue-item').filter({ hasText: 'Date of birth' });
  await expectTappable(dob);
  await dob.tap();
  const decision = page.getByRole('complementary', { name: 'Decision' });
  await expect(decision).toContainText('03/14/1979');
  await expectTappable(decision.getByRole('button', { name: /^Keep visible/ }));
  for (const name of ['Zoom out', 'Zoom in', 'Fit']) await expectTappable(page.getByRole('button', { name, exact: true }));
});

test('Continue manually: the touch note shows at the top and nothing scrolls sideways', async ({ page }) => {
  await signIn(page);
  await page.evaluate((p) => { window.history.pushState({}, '', p); window.dispatchEvent(new PopStateEvent('popstate')); }, `/packages/${STOPPED_CASE.packageId}/manual-processing`);
  await expect(page.getByRole('heading', { name: 'Continue manually', level: 1 })).toBeVisible();
  await expect(page.getByText('Marking values by hand works best on a computer.')).toBeVisible();
  expect(await sideways(page)).toBe(0);
});

test('Safari: the account menu opens by tap, its items are 44 px, and it closes by tapping the button again', async ({ page }) => {
  await signIn(page);
  const button = page.locator('.cf-acct-button');
  await expectTappable(button);
  await button.tap();
  const menu = page.getByRole('menu', { name: 'Account' });
  await expect(menu).toBeVisible();
  for (const item of await menu.locator('[role^="menuitem"]').all()) if (await item.isVisible()) await expectTappable(item);
  await expect(menu.getByText('Sign out')).toBeVisible();
  await button.tap();
  await expect(menu).toBeHidden();
});

test('Safari: on New case, "choose files" opens the file picker and the picked PDF is listed; a dropdown can be chosen', async ({ page }) => {
  await signIn(page);
  // Registered after signIn so it takes precedence over the catch-all API mock.
  await page.route('**/api/v1/intake/identifier-definitions', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify([
    { key: 'loan_number', label: 'Loan number', required: true, primary: true, searchable: true, extractable: false, displayable: true, displayOrder: 1, validationType: 'TEXT', customPattern: '[A-Za-z0-9]+', caseNormalization: 'UPPER', stripSeparators: false, allowedValues: [] },
    { key: 'property_state', label: 'Property state', required: false, primary: false, searchable: false, extractable: false, displayable: true, displayOrder: 2, validationType: 'DROPDOWN', caseNormalization: 'UPPER', stripSeparators: false, allowedValues: ['FL', 'GA', 'TX'] },
  ]) }));
  await page.getByRole('link', { name: 'New case' }).first().tap();
  await expect(page.getByRole('heading', { name: 'New case', level: 1 })).toBeVisible();

  const state = page.getByLabel(/^Property state/);
  await expectTappable(state);
  await state.selectOption('GA');
  await expect(state).toHaveValue('GA');

  const choose = page.getByRole('button', { name: 'choose files' });
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), choose.tap()]);
  expect(chooser.isMultiple()).toBe(true);
  await chooser.setFiles({ name: 'Closing_Disclosure.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-1.7\n1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] >>\nendobj\ntrailer\n<< /Root 1 0 R >>\n%%EOF\n', 'latin1') });
  await expect(page.getByText('Closing_Disclosure.pdf')).toBeVisible();
  // The hit area of the underlined "choose files" is 44 px high, though the word keeps its look.
  const hit = await choose.evaluate((el) => { const r = el.getBoundingClientRect(); const a = getComputedStyle(el, '::after'); return r.height + parseFloat(a.top) * -1 + parseFloat(a.bottom) * -1; });
  expect(hit).toBeGreaterThanOrEqual(44);
  expect(await sideways(page)).toBe(0);
});

for (const [who, roles] of [['Report viewer', ['REPORT_VIEWER']], ['Business Administrator', ['BUSINESS_ADMIN']]] as const) {
  test(`Reports (${who}): the five headline tiles fill their rows; on a portrait tablet they sit 3 + 2`, async ({ page }, info) => {
    await mockIdentityProvider(page);
    await mockApi(page, { approvals: [], confirmed: [] }, [...roles]);
    await page.goto('/');
    await page.getByRole('button', { name: /sign in/i }).first().tap();
    await page.locator('#cf-main h1').first().waitFor();
    await page.evaluate(() => { window.history.pushState({}, '', '/reports'); window.dispatchEvent(new PopStateEvent('popstate')); });
    await expect(page.getByRole('heading', { name: 'How the work is going' })).toBeVisible();
    const stats = page.locator('dl.cf-rp-stats');
    await expect(stats.locator('.cf-rp-stat')).toHaveCount(5);
    const { rows, gaps } = await stats.evaluate((dl) => {
      const box = dl.getBoundingClientRect();
      const tops = new Map<number, DOMRect[]>();
      for (const el of dl.querySelectorAll(':scope > .cf-rp-stat')) {
        const r = el.getBoundingClientRect();
        const key = Math.round(r.top);
        tops.set(key, [...(tops.get(key) || []), r]);
      }
      const ordered = [...tops.entries()].sort((a, b) => a[0] - b[0]).map(([, rs]) => rs);
      // How far each row's last tile stops short of the box's right edge (0 when the row is filled).
      return { rows: ordered.map((rs) => rs.length), gaps: ordered.map((rs) => Math.round(box.right - Math.max(...rs.map((r) => r.right)))) };
    });
    for (const gap of gaps) expect(gap, 'every row of tiles reaches the right edge').toBeLessThanOrEqual(2);
    const { width, height } = info.project.use.viewport!;
    if (width <= 1024 && height > width) expect(rows).toEqual([3, 2]);
    expect(await sideways(page)).toBe(0);
  });
}

test('Reports (Business Administrator): the three tabs by tap, with no sideways scroll; wide tables scroll in their own box', async ({ page }, info) => {
  await signInAs(page, ['BUSINESS_ADMIN'], '/reports');
  for (const name of ['Daily intake and delivery', 'Operations', 'Overview']) {
    const one = page.getByRole('tab', { name });
    await one.tap();
    await expect(one).toHaveAttribute('aria-selected', 'true');
    expect((await one.boundingBox())!.height).toBeGreaterThanOrEqual(44);
    await expect(page.locator('.cf-rp-body')).toBeVisible();
    expect(await sideways(page)).toBe(0);
  }
  await page.getByRole('tab', { name: 'Daily intake and delivery' }).tap();
  const tiles = page.locator('.cf-dr-tile');
  await expect(tiles).toHaveCount(4);
  const { width, height } = info.project.use.viewport!;
  if (width <= 1024 && height > width) {
    const tops = await tiles.evaluateAll((els) => els.map((e) => Math.round(e.getBoundingClientRect().top)));
    expect(new Set(tops).size, '2 + 2').toBe(2);
  }
});

/** U022: sign in as `role` and open a page by its address, the way the Reports test above does. */
async function signInAs(page: Page, roles: string[], path: string, routes?: () => Promise<void>) {
  await mockIdentityProvider(page);
  await mockApi(page, { approvals: [], confirmed: [] }, roles);
  // Registered after the catch-all API mock, so they take precedence.
  if (routes) await routes();
  await page.goto('/');
  await page.getByRole('button', { name: /sign in/i }).first().tap();
  await page.locator('#cf-main h1').first().waitFor();
  await page.evaluate((p) => { window.history.pushState({}, '', p); window.dispatchEvent(new PopStateEvent('popstate')); }, path);
}

test('Reports (Business Administrator): the Compliance report dialog works by tap and creates a PDF', async ({ page }) => {
  const bodies: unknown[] = [];
  await signInAs(page, ['BUSINESS_ADMIN'], '/reports');
  // Registered after sign-in so it takes precedence over the catch-all API mock.
  await page.route('**/api/v1/compliance-reports', (route) => {
    bodies.push(route.request().postDataJSON());
    return route.fulfill({ status: 200, contentType: 'application/pdf', body: Buffer.from('%PDF-1.7\n%%EOF\n', 'latin1'),
      headers: { 'Content-Disposition': 'attachment; filename="compliance-report-tablet-entity-2026-07-01-2026-09-30.pdf"' } });
  });
  await expect(page.getByRole('heading', { name: 'How the work is going' })).toBeVisible();
  const open = page.getByRole('button', { name: 'Compliance report', exact: true });
  await expectTappable(open);
  await open.tap();
  const dialog = page.getByRole('dialog', { name: 'Compliance report' });
  await expect(dialog).toBeVisible();
  for (const name of ['Last month', 'Last quarter', 'Last year', 'Custom', 'Cancel', 'Create PDF']) {
    await expectTappable(dialog.getByRole('button', { name, exact: true }));
  }
  // Custom by tap: the two date fields are 44 px too, then back to Last month.
  await dialog.getByRole('button', { name: 'Custom' }).tap();
  for (const label of ['From', 'To']) {
    const box = await dialog.getByLabel(label).boundingBox();
    expect(box!.height, `${label} is at least 44 px high`).toBeGreaterThanOrEqual(44);
  }
  await dialog.getByRole('button', { name: 'Last month' }).tap();
  await expect(dialog.getByRole('button', { name: 'Last month' })).toHaveAttribute('aria-pressed', 'true');
  expect(await sideways(page)).toBe(0);

  const download = page.waitForEvent('download');
  await dialog.getByRole('button', { name: 'Create PDF' }).tap();
  const file = await download;
  expect(file.suggestedFilename()).toBe('compliance-report-tablet-entity-2026-07-01-2026-09-30.pdf');
  await file.delete();
  await expect(dialog).toBeHidden();
  await expect(page.getByText('Compliance report downloaded.')).toBeVisible();
  expect(bodies).toHaveLength(1);
  expect(bodies[0]).toMatchObject({ period: 'LAST_MONTH', includeFullAuditTrail: false });
  expect(typeof (bodies[0] as { timeZone: unknown }).timeZone).toBe('string');
});

test('Admin › Audit trail (IT Administrator): the page and the dialog do not scroll sideways', async ({ page }) => {
  await signInAs(page, ['TENANT_IT_ADMIN'], '/admin/audit', async () => {
    await page.route('**/api/v1/audit-records**', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));
    await page.route('**/api/v1/integrations', (route) => route.fulfill({ status: 200, contentType: 'application/json', body: '[]' }));
  });
  const open = page.getByRole('button', { name: 'Compliance report', exact: true });
  await expect(open).toBeVisible();
  expect(await sideways(page)).toBe(0);
  await open.tap();
  const dialog = page.getByRole('dialog', { name: 'Compliance report' });
  await expect(dialog.getByRole('checkbox', { name: /Include full audit trail/ })).toBeChecked();
  expect(await sideways(page)).toBe(0);
  await dialog.getByRole('button', { name: 'Cancel' }).tap();
  await expect(dialog).toBeHidden();
});

test('Admin › Integrations (IT Administrator): a destination with its profile can be set up and does not scroll sideways', async ({ page }) => {
  const json = (body: unknown) => ({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  await signInAs(page, ['TENANT_IT_ADMIN'], '/admin/integrations', async () => {
    for (const path of ['derived-deliveries/attention', 'business-admin/routing-rules', 'integrations']) await page.route(`**/api/v1/${path}`, (route) => route.fulfill(json([])));
    await page.route('**/api/v1/platform-admin/overview', (route) => route.fulfill(json({ generatedAt: '2026-11-25T10:00:00Z', providers: [], watchedFolder: { enabled: false, schedulingEnabled: false },
      resilience: { maxAttempts: 3, initialBackoffMs: 1000, packageProcessingMaxAttempts: 3, aiSecondaryEnabled: false } })));
    await page.route('**/api/v1/integrations/destination-profiles', (route) => route.fulfill(json([{ file: 'archive.json', name: 'records-archive-v1', version: '1.0.0',
      description: 'A made-up archive', signInTypes: ['OAUTH2_CLIENT_CREDENTIALS'], fields: [], takesFields: true, otherFields: true, carriesLevel: true, carriesCaseLevel: false,
      notes: ['Register one client for LexaVault in your login server.'], problems: [] }])));
  });
  await page.getByRole('button', { name: 'Add a connection' }).tap();
  const sheet = page.getByRole('dialog', { name: 'Add a connection' });
  await sheet.getByText('Send documents', { exact: true }).tap();
  await sheet.getByRole('button', { name: 'Next' }).tap();
  await sheet.getByLabel('Destination’s profile').selectOption('archive.json');
  await sheet.getByLabel('How LexaVault proves who it is').selectOption('OAUTH2_CLIENT_CREDENTIALS');
  for (const label of ['Destination’s profile', 'Where the token comes from', 'Client ID', 'Other field names', 'A case above Standard']) {
    await expect(sheet.getByLabel(label)).toBeVisible();
  }
  expect(await sideways(page)).toBe(0);
});

test('Admin › Redaction & retention (Business Administrator): the Sensitive data card, its preview and the confirm step do not scroll sideways', async ({ page }) => {
  const policy = { enabledEntityTypes: ['SSN', 'DATE_OF_BIRTH', 'CREDIT_CARD_NUMBER', 'CREDIT_SCORE'], autoRedactThreshold: 0.8, reviewMode: 'UNCERTAIN_ONLY', maskSsnLastFour: true };
  const json = (body: unknown) => ({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  await signInAs(page, ['BUSINESS_ADMIN'], '/admin/policy', async () => {
    await page.route('**/api/v1/business-admin/configuration', (route) => route.fulfill(json({
      identifiers: [], dashboardColumns: [], sensitiveDataPolicy: policy,
      lifecyclePolicy: { originalRetentionHours: 72, redactedCacheHours: 168, neverExportedHoldHours: 336, finalApprovalRequired: false, maximumSuccessfulExportCycles: 3, maximumRedactedCacheHours: 720 },
      documentIntelligence: { mode: 'OBSERVE', activeBundleVersion: 'b1', lastKnownGoodBundleVersion: 'b1', configurationVersion: 1, baselineDiscoveryRequired: false,
        availableBundles: [{ version: 'b1', status: 'PROMOTED', modelVersion: 'm', promptVersion: 'p', detectorVersion: 'd', ocrRulesVersion: 'o', profileVersion: 'none', validationRulesVersion: 'v', thresholdsVersion: 't', description: '', promotedAt: '2026-11-01T15:00:00Z' }] },
      reportingConfiguration: { dimensions: [], deliveryTargetMinutes: 240, deliveryTargetPercent: 95, straightThroughTargetPercent: 70, reviewWaitTargetMinutes: 60, reviewWaitTargetPercent: 80, minutesPerPage: 1 },
    })));
    await page.route('**/api/v1/business-admin/sensitive-data-policy/estimate**', (route) => route.fulfill(json({
      windowDays: 30, cases: 512, enoughData: true,
      current: { reviewMode: 'UNCERTAIN_ONLY', threshold: 0.8, preset: 'BALANCED', casesToPerson: 148, findingsToPerson: 340 },
      proposed: { reviewMode: 'UNCERTAIN_ONLY', threshold: 0.7, preset: 'LIGHT', casesToPerson: 96, findingsToPerson: 205 },
    })));
  });
  const card = page.getByRole('region', { name: 'Sensitive data' });
  await expect(card.getByRole('radio', { name: /^Balanced In use/ })).toBeChecked();
  expect(await sideways(page)).toBe(0);
  await card.getByText('Light', { exact: true }).tap();
  await expect(card.getByRole('status').locator('.cf-sp-change')).toHaveText(['▼ 52 fewer', '▼ 135 fewer']);
  await card.getByText('Fine-tune by hand').tap();
  await expect(card.getByLabel(/Auto-redact when confidence is at least/)).toBeVisible();
  expect(await sideways(page)).toBe(0);
  const save = card.getByRole('button', { name: 'Save Light' });
  await expectTappable(save);
  await save.tap();
  const dialog = page.getByRole('alertdialog', { name: 'A person would check fewer findings' });
  await expect(dialog).toBeVisible();
  for (const name of ['Keep Balanced', 'Save Light']) await expectTappable(dialog.getByRole('button', { name }));
  expect(await sideways(page)).toBe(0);
  await dialog.getByRole('button', { name: 'Keep Balanced' }).tap();
  await expect(dialog).toBeHidden();
  await expect(card.getByRole('radio', { name: /^Balanced In use/ })).toBeChecked();
});

test('Reports (Business Administrator): U024 "What LexaVault did for you" wraps its tiles (2 + 2 on a portrait tablet), and the panel opens and closes by tap', async ({ page }, info) => {
  await signInAs(page, ['BUSINESS_ADMIN'], '/reports');
  const section = page.getByRole('region', { name: 'What LexaVault did for you' });
  await expect(section).toBeVisible();
  const tiles = section.locator('.cf-rp-did-tile');
  await expect(tiles).toHaveCount(4);
  // The tiles wrap inside the section: none sticks out, and nothing scrolls sideways.
  const outside = await section.evaluate((s) => {
    const box = s.getBoundingClientRect();
    return [...s.querySelectorAll('.cf-rp-did-tile')].filter((t) => t.getBoundingClientRect().right > box.right + 1).length;
  });
  expect(outside).toBe(0);
  expect(await sideways(page)).toBe(0);
  // U026 step 0 (owner's answer to U024): on a portrait tablet the four tiles sit 2 + 2, each row filled.
  const { width, height } = info.project.use.viewport!;
  if (width <= 1024 && height > width) {
    const rows = await section.evaluate((s) => {
      const tops = new Map<number, number>();
      for (const t of s.querySelectorAll('.cf-rp-did-tile')) { const k = Math.round(t.getBoundingClientRect().top); tops.set(k, (tops.get(k) ?? 0) + 1); }
      return [...tops.entries()].sort((a, b) => a[0] - b[0]).map(([, n]) => n);
    });
    expect(rows).toEqual([2, 2]);
    // U026 proof picture (not committed): U026_PROOF=1 npm run test:tablet
    if (process.env.U026_PROOF) await section.screenshot({ path: `../../compare/U026/ipad-tiles-2x2-${width}x${height}.png` });
  }
  const link = section.getByRole('button', { name: 'How is this worked out?' });
  await expectTappable(link);
  await link.tap();
  const panel = page.getByRole('dialog', { name: 'How "Review time saved" is worked out' });
  await expect(panel).toBeVisible();
  await expect(panel).toBeFocused();
  await expect(panel.getByRole('cell').nth(5)).toHaveText('≈ 161 h');
  const box = (await panel.boundingBox())!;
  expect(box.width).toBeLessThanOrEqual(460);
  expect(await sideways(page)).toBe(0);
  const close = panel.getByRole('button', { name: 'Close' });
  await expectTappable(close);
  await close.tap();
  await expect(panel).toHaveCount(0);
  await expect(link).toBeFocused();
});

test('Admin (Business Administrator): U024 the minutes per page field in Report targets works by touch', async ({ page }) => {
  const json = (body: unknown) => ({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  await signInAs(page, ['BUSINESS_ADMIN'], '/admin/policy', async () => {
    await page.route('**/api/v1/business-admin/configuration', (route) => route.fulfill(json({
      identifiers: [], dashboardColumns: [],
      sensitiveDataPolicy: { enabledEntityTypes: ['SSN'], autoRedactThreshold: 0.8, reviewMode: 'UNCERTAIN_ONLY', maskSsnLastFour: true },
      lifecyclePolicy: { originalRetentionHours: 72, redactedCacheHours: 168, neverExportedHoldHours: 336, finalApprovalRequired: false, maximumSuccessfulExportCycles: 3, maximumRedactedCacheHours: 720 },
      documentIntelligence: { mode: 'OFF', activeBundleVersion: null, lastKnownGoodBundleVersion: null, configurationVersion: 1, baselineDiscoveryRequired: false, availableBundles: [] },
      reportingConfiguration: { dimensions: [], deliveryTargetMinutes: 240, deliveryTargetPercent: 95, straightThroughTargetPercent: 70, reviewWaitTargetMinutes: 60, reviewWaitTargetPercent: 80, minutesPerPage: 1 },
    })));
  });
  const card = page.getByRole('region', { name: 'Report targets' });
  await expect(card).toBeVisible();
  const field = card.getByRole('spinbutton', { name: /^A person takes .*minutes to check one page by hand$/ });
  await expect(field).toHaveValue('1');
  await field.tap();
  await field.fill('0.4');
  await expect(card.getByText('Enter a number from 0.5 to 30, in steps of 0.5.')).toBeVisible();
  await expect(card.getByRole('button', { name: 'Save changes' })).toBeDisabled();
  await card.getByRole('button', { name: 'Reset' }).tap();
  await expect(field).toHaveValue('1');
  expect(await sideways(page)).toBe(0);
});

test('Admin (Business Administrator): U026 the "?" help opens by tap, has a 44 px tap area, and closes by a tap outside', async ({ page }) => {
  const json = (body: unknown) => ({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  await signInAs(page, ['BUSINESS_ADMIN'], '/admin/policy', async () => {
    await page.route('**/api/v1/business-admin/configuration', (route) => route.fulfill(json({
      identifiers: [], dashboardColumns: [],
      sensitiveDataPolicy: { enabledEntityTypes: ['SSN'], autoRedactThreshold: 0.8, reviewMode: 'UNCERTAIN_ONLY', maskSsnLastFour: true },
      lifecyclePolicy: { originalRetentionHours: 72, redactedCacheHours: 24, neverExportedHoldHours: 168, finalApprovalRequired: false, maximumSuccessfulExportCycles: 3, maximumRedactedCacheHours: 72 },
      documentIntelligence: { mode: 'OFF', activeBundleVersion: null, lastKnownGoodBundleVersion: null, configurationVersion: 1, baselineDiscoveryRequired: false, availableBundles: [] },
      reportingConfiguration: { dimensions: [], deliveryTargetMinutes: 240, deliveryTargetPercent: 95, straightThroughTargetPercent: 70, reviewWaitTargetMinutes: 60, reviewWaitTargetPercent: 80, minutesPerPage: 1 },
    })));
  });
  const button = page.getByRole('button', { name: 'About Keeping and deleting', exact: true });
  await expect(button).toBeVisible();
  // The ring stays 20 px; on a coarse pointer its tap area grows to 44 px.
  const hit = await button.evaluate((el) => { const r = el.getBoundingClientRect(); const a = getComputedStyle(el, '::after'); return Math.min(r.width - 2 * parseFloat(a.left), r.height - 2 * parseFloat(a.top)); });
  expect(hit).toBeGreaterThanOrEqual(44);
  await button.tap();
  const note = page.locator(`[id="${await button.getAttribute("aria-controls")}"]`);
  await expect(note).toContainText('How long LexaVault keeps each copy');
  if (process.env.U026_PROOF) await page.screenshot({ path: `../../compare/U026/ipad-help-open-${page.viewportSize()!.width}x${page.viewportSize()!.height}.png` });
  const box = (await note.locator('.cf-help-note').boundingBox())!;
  expect(box.x).toBeGreaterThanOrEqual(0);
  expect(box.x + box.width).toBeLessThanOrEqual(page.viewportSize()!.width);
  expect(await sideways(page)).toBe(0);
  await page.getByRole('heading', { name: 'Administration', level: 1 }).tap();
  await expect(note).toBeEmpty();
  await button.tap();
  await expect(note).not.toBeEmpty();
  await button.tap();
  await expect(note).toBeEmpty();
});

/* ---------- Task 0029: Waiting for you and the case panel's resend, by tap ---------- */

async function exportRoutes(page: Page) {
  const cases = exportCases('c5c5c5c5');
  const api = exportApi(cases);
  const full = cases.map((c) => ({ ...caseFor(c.loan, c.status, c.packageId.slice(-4), 'Borrower'), packageId: c.packageId, exportState: c.exportState,
    documents: (c.documents ?? []).map((d, i) => ({ documentId: d, fileName: `Document_${i + 1}.pdf` })) }));
  const json = (body: unknown) => ({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  await page.route('**/api/v1/export-jobs/waiting-for-you', (route) => route.fulfill(json(api.waiting)));
  await page.route('**/api/v1/export-jobs/resend-all', (route) => route.fulfill(json({ destinationId: VAULT, queued: 3, jobIds: [] })));
  await page.route(/\/api\/v1\/packages\/[^/]+\/export-jobs$/, (route) => route.fulfill(json(api.caseExport(new URL(route.request().url()).pathname.split('/')[4]))));
  // Task 0111: the case list is asked with a query (?dashboard=true&offset=…).
  await page.route(/\/api\/v1\/packages(\/[^/?]+)?(\?.*)?$/, (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/v1/packages') return route.fulfill(json([...full, ...CASES]));
    const one = full.find((c) => path.endsWith(c.packageId));
    return one ? route.fulfill(json(one)) : route.fallback();
  });
  return full;
}

test('Waiting for you (Supervisor): rows open the case by tap, Resend all asks and queues by tap; 44 px; nothing scrolls sideways', async ({ page }) => {
  let full: Awaited<ReturnType<typeof exportRoutes>> = [];
  await signInAs(page, ENTITY.roles, '/', async () => { full = await exportRoutes(page); });
  const item = page.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: /^Waiting for you/ });
  await item.tap();
  await expect(page.getByRole('heading', { level: 1, name: 'Waiting for you' })).toBeVisible();
  await expect(page.getByTestId('waiting-row').first()).toContainText('LN-7004');
  expect(await smallControls(page)).toEqual([]);
  expect(await sideways(page)).toBe(0);

  await page.getByRole('button', { name: 'Resend all 3' }).tap();
  const dialog = page.getByRole('dialog', { name: 'Resend 3 cases to Document vault?' });
  await expect(dialog).toBeVisible();
  await expectTappable(dialog.getByRole('button', { name: 'Resend 3 cases' }));
  await expectTappable(dialog.getByRole('button', { name: 'Not now' }));
  expect(await sideways(page)).toBe(0);
  await dialog.getByRole('button', { name: 'Resend 3 cases' }).tap();
  await expect(page.locator('.cf-toast')).toContainText('3 cases queued for Document vault.');

  await page.getByTestId('waiting-row').first().tap();
  const panel = page.getByRole('complementary', { name: 'Case panel' });
  await expect(panel).toContainText('Document vault refused this case');
  await expectTappable(panel.getByRole('button', { name: 'Resend this case' }));
  expect(full.length).toBeGreaterThan(0);
});

/* ---------- Task 0030: status chips on one line; "Exported" for finished cases ---------- */

test('Cases (Supervisor): every status chip is on one line and whole, with and without the case panel; finished cases read Exported', async ({ page }) => {
  let full: Awaited<ReturnType<typeof exportRoutes>> = [];
  await signInAs(page, ENTITY.roles, '/', async () => { full = await exportRoutes(page); });
  const paused = full.find((c) => c.exportState === 'DESTINATION_PAUSED')!;
  // Task 0108: In progress and Exported today are one line each until tapped.
  for (const key of ['motion', 'delivered']) {
    const line = page.getByTestId(`group-${key}`);
    if ((await line.getAttribute('aria-expanded')) === 'false') await line.tap();
  }
  await expect(page.locator(`#cf-row-${paused.packageId} .cf-case-stage`)).toHaveText('Exporting · destination paused');
  expect(await chipProblems(page)).toEqual([]);
  expect(await sideways(page)).toBe(0);
  await expect(page.locator('.cf-desk-main')).not.toContainText('Delivered');

  await page.locator(`#cf-row-${paused.packageId} a.cf-case`).tap();
  const panel = page.getByRole('complementary', { name: 'Case panel' });
  await expect(panel.locator('.cf-export-step .cf-eyebrow')).toHaveText('Exporting · destination paused');
  expect(await chipProblems(page)).toEqual([]);
  expect(await panelLineProblems(page)).toEqual([]);
  expect(await sideways(page)).toBe(0);
});

test('Help › Error codes (task 0082): search, areas and entries by tap, 44 px; nothing scrolls sideways', async ({ page }) => {
  await signInAs(page, ['REPORT_VIEWER'], '/help/error-codes');
  await expect(page.getByRole('heading', { level: 1, name: 'Error codes' })).toBeVisible();
  expect(await smallControls(page)).toEqual([]);
  for (const link of [page.locator('.cf-help-areas a').first(), page.locator('details[data-code] > summary').first()]) await expectTappable(link);
  const entry = page.locator('details[data-code="LV-INT-001"]');
  await entry.locator('summary').tap();
  await expect(entry).toHaveAttribute('open', '');
  await page.getByRole('textbox', { name: 'Find a code or words' }).fill('LV-SYS-006');
  await expect(page.locator('details[data-code]')).toHaveCount(1);
  await expectTappable(page.locator('details[data-code="LV-SYS-006"] a.cf-lv-link').first());
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});
