import { test, expect, type Page } from '@playwright/test';
import { APPROVAL_CASE, FINDINGS, PAGE_PNG, REDACTING_CASE, REVIEW_CASE } from './harness';
import { answer, openAt } from './states0089';
import { reviewCasesOf, reviewItemsFor } from '../e2eReview';

/**
 * Task 0280: the owner's test of next 930977ea (7 Dec 12:40-12:43) and the Review flow the owner decided at 13:13.
 * (1) Opened from a case, Review shows only that case; from the Review tab, every waiting case. (2) A decision is saved at
 * once. (4) After a case's last decision opened from that case: its Done card, with a live status line, Follow this case
 * and Back to Cases; no jump. (5) From the Review tab: task 0286 (owner 8 Dec 09:41) no Done card, one toast
 * '<contract> saved · back in processing' and the next waiting case at once; with none left, "All clear: nothing waiting
 * for you" (never while others wait: D1). One message only (0286 b). D2: the Reason list never leaves the page off
 * the value. D3: the Cases page's folded groups open with their rows.
 */

/* ---------- D1, (1), (2), (4), (5) ---------- */

const LINKED = APPROVAL_CASE.packageId;
const NUMBER = APPROVAL_CASE.businessIdentifiers.find((i) => i.primary)!.value;
const printed = { value: 'LN-3092', cleaned: 'LN-3092', entered: false, documents: 1, typed: 1, scanned: 0, offered: true, firstDocumentId: 'doc-2', firstPage: 1 };
const CHECK = {
  state: 'HELD', batchNumber: 1, nextStep: 'EXPORT',
  fields: [{ key: 'loan_number', label: 'Loan number', type: 'TEXT', required: true, primary: true, sensitive: false, hidden: false, notPrinted: false,
    correctable: true, outcome: 'DIFFERENT', entered: NUMBER, found: null, documentsWithValue: 1, documentsRead: 1,
    places: [{ documentId: 'doc-2', page: 1 }], values: [{ ...printed, value: NUMBER, cleaned: NUMBER, entered: true }, printed] }],
  documents: [{ documentId: 'doc-2', fileName: `${NUMBER}-closing.pdf`, pageCount: 1 }],
};
const json = (body: unknown) => ({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });

/**
 * The linked case holds only its field check, listed first; `findings` belong to another case. Deciding the check takes it
 * off every list; the case then moves on: in review for a moment, then redacting, then exported.
 */
async function fieldCheckCase(page: Page, findings: readonly typeof FINDINGS[number][]) {
  let decidedAt = 0;
  const others = reviewCasesOf(findings);
  await answer(page, `/packages/${LINKED}/case-field-check`, CHECK);
  await answer(page, `/packages/${LINKED}/case-field-check/marks?*`, [{ left: 0.3, top: 0.2, width: 0.25, height: 0.04 }]);
  await page.route((url) => url.pathname === '/api/v1/review-cases', (route) => route.fulfill(json({
    ...others, cases: [...(decidedAt ? [] : [{ packageId: LINKED, priority: 'NORMAL', openFindings: 0, fieldCheckHeld: true }]), ...others.cases],
    totalCases: others.totalCases + (decidedAt ? 0 : 1), totalFieldChecks: decidedAt ? 0 : 1,
  })));
  await page.route((url) => url.pathname === '/api/v1/case-field-checks/held', (route) => route.fulfill(json(decidedAt ? [] : [LINKED])));
  await page.route((url) => url.pathname === '/api/v1/review-items',
    (route) => route.fulfill(json(reviewItemsFor(new URL(route.request().url()), findings, 0.8))));
  await page.route((url) => url.pathname === `/api/v1/packages/${LINKED}`, (route) => {
    const since = decidedAt ? Date.now() - decidedAt : -1;
    const status = since < 0 || since < 1500 ? 'PENDING_REVIEW' : since < 5000 ? 'PROCESSING' : 'COMPLETED';
    return route.fulfill(json({ ...APPROVAL_CASE, status }));
  });
  await page.route(`**/api/v1/packages/${LINKED}/case-field-check/decision`, async (route) => {
    decidedAt = Date.now();
    await route.fulfill(json({ kind: 'DECIDED', otherCaseId: null, resumed: true }));
  });
}

async function saveTheCheck(page: Page) {
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows the right value');
  await panel.getByRole('button', { name: /Use printed value/ }).click();
}

const toasts = (page: Page) => page.locator('.cf-toasts .cf-toast');

test('0280 (1, 4), D1: opened from a case, only that case; after its last decision its Done card stays, following the case', async ({ page }) => {
  test.slow();
  await openAt(page, 'processor', `/review?case=${LINKED}`, (p) => fieldCheckCase(p, FINDINGS));
  const queue = page.getByRole('navigation', { name: 'Cases in Review' });
  await expect(queue.locator('.cf-queue-case-head')).toContainText(NUMBER);
  await expect(queue.locator('.cf-queue-case-line')).toHaveCount(0);
  await expect(page.getByText('1 field check needs a decision')).toBeVisible();

  await saveTheCheck(page);
  const done = page.getByTestId('review-done');
  await expect(done.getByRole('heading')).toHaveText(`Case ${NUMBER}: decision saved.`);
  // Task 0286 (b): the Done card alone says it; no toast with it.
  await expect(toasts(page)).toHaveCount(0);
  const status = done.getByTestId('done-status');
  await expect(status.locator('[aria-current="step"]')).toHaveText('Redacting', { timeout: 8_000 });
  await expect(status.locator('[aria-current="step"]')).toHaveText('Exported ✓', { timeout: 10_000 });
  await expect(done.getByRole('link', { name: 'Follow this case' })).toHaveAttribute('href', `/case/${LINKED}`);
  await expect(done.getByRole('link', { name: 'Back to Cases' })).toHaveAttribute('href', '/');
  // No jump to another case and never "nothing": the other case's findings are not opened from here.
  await expect(page.getByTestId('decision-info')).toHaveCount(0);
  await expect(page.getByText(/All clear|Nothing left to decide/)).toHaveCount(0);
  await expect(page.getByText('Nothing waiting in this case.')).toBeVisible();
  await expect(queue.locator('.cf-queue-case-line')).toHaveCount(0);
});

test('0286 (owner 09:41; replaces 0280 (5) "the Done card for a moment"): from the Review tab, one toast and the next waiting case at once; header and list agree', async ({ page }) => {
  test.slow();
  await openAt(page, 'processor', '/review', (p) => fieldCheckCase(p, FINDINGS));
  const queue = page.getByRole('navigation', { name: 'Cases in Review' });
  await expect(queue.locator('.cf-queue-case-line')).toHaveCount(1);
  await expect(page.getByText('4 findings · 1 field check need a decision')).toBeVisible();
  await saveTheCheck(page);
  // One message, and the next case opens on its first finding with no Done card between.
  await expect(toasts(page)).toHaveText([`${NUMBER} saved · back in processing`], { timeout: 3_000 });
  await expect(page.getByTestId('decision-info')).toBeVisible({ timeout: 3_000 });
  await expect(page.getByTestId('review-done')).toHaveCount(0);
  await expect(toasts(page)).toHaveCount(1);
  await expect(page.getByText('4 findings need a decision')).toBeVisible();
  await expect(queue.locator('.cf-queue-case-head')).toContainText('4 findings');
  await expect(queue).not.toContainText('field check');
  await expect(page.getByText(/All clear|Nothing left to decide/)).toHaveCount(0);
});

test('0280 (5), 0286: from the Review tab, after the last waiting case: one toast, then "All clear: nothing waiting for you" and Back to Cases', async ({ page }) => {
  await openAt(page, 'processor', '/review', (p) => fieldCheckCase(p, []));
  await saveTheCheck(page);
  await expect(toasts(page)).toHaveText([`${NUMBER} saved · back in processing`], { timeout: 3_000 });
  await expect(page.getByText('All clear: nothing waiting for you')).toBeVisible({ timeout: 3_000 });
  await expect(page.getByTestId('review-done')).toHaveCount(0);
  await expect(page.getByText('The queue is clear.')).toBeVisible();
  await expect(page.getByRole('link', { name: 'Back to Cases' })).toBeVisible();
});

test('0280 (1): a case opened from its link with nothing waiting says so; it never shows another case', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${LINKED}`, (p) => Promise.all([
    answer(p, '/review-cases', reviewCasesOf(FINDINGS, [])),
    answer(p, '/case-field-checks/held', []),
    answer(p, '/review-items?*', { totalItems: 0, items: [], autoRedactThreshold: 0.8 }),
  ]));
  await expect(page.getByTestId('review-done').getByRole('heading')).toHaveText(`Case ${NUMBER}: nothing waiting for you.`);
  await expect(page.getByText('Nothing waiting in this case.')).toBeVisible();
  await expect(page.getByTestId('decision-info')).toHaveCount(0);
});

/* ---------- D3 ---------- */

const minsAgo = (m: number) => new Date(Date.now() - m * 60_000).toISOString();
const inMotion = (n: number) => ({
  ...REDACTING_CASE, packageId: `c9c9c9c9-0000-4000-8000-${String(280000 + n).padStart(12, '0')}`,
  businessIdentifiers: REDACTING_CASE.businessIdentifiers.map((i) => (i.primary ? { ...i, value: `LN-${28000 + n}` } : i)),
  createdAt: minsAgo(30 + n), updatedAt: minsAgo(1),
});

test('0280 D3: cases that started after Cases opened show when In progress is opened; no pill over the header', async ({ page }) => {
  let list: unknown[] = [REVIEW_CASE];
  await openAt(page, 'supervisor', '/', (p) => p.route((url) => url.pathname === '/api/v1/packages', (route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(list) })));
  await expect(page.locator('section[data-group="you"] a.cf-case')).toHaveCount(1);
  // The owner's test starts six cases while the page is open.
  list = [REVIEW_CASE, ...Array.from({ length: 6 }, (_, n) => inMotion(n))];
  const motion = page.locator('section[data-group="motion"]');
  await expect(motion.locator('.cf-group-count')).toHaveText('6', { timeout: 15_000 });
  await page.getByTestId('group-motion').click();
  await expect(motion.locator('a.cf-case')).toHaveCount(6);
  await expect(page.getByTestId('new-cases-pill')).toHaveCount(0);
  // Folded and opened again: still all six.
  await page.getByTestId('group-motion').click();
  await page.getByTestId('group-motion').click();
  await expect(motion.locator('a.cf-case')).toHaveCount(6);
});

test('0280 D3: an open group still keeps a newcomer behind the pill (task 0108)', async ({ page }) => {
  let list: unknown[] = [REVIEW_CASE, inMotion(0)];
  await openAt(page, 'supervisor', '/', (p) => p.route((url) => url.pathname === '/api/v1/packages', (route) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(list) })));
  await page.getByTestId('group-motion').click();
  const motion = page.locator('section[data-group="motion"]');
  await expect(motion.locator('a.cf-case')).toHaveCount(1);
  list = [REVIEW_CASE, inMotion(0), inMotion(1)];
  await expect(page.getByTestId('new-cases-pill')).toHaveText('1 new case · Show', { timeout: 15_000 });
  await expect(motion.locator('a.cf-case')).toHaveCount(1);
});

/* ---------- D2 ---------- */

/** The linked case's field check alone, its page full size, so that zoomed in the viewer can scroll. */
async function fieldCheckPage(page: Page) {
  await answer(page, '/review-cases', reviewCasesOf([], [LINKED]));
  await answer(page, '/case-field-checks/held', [LINKED]);
  await answer(page, '/review-items?*', { totalItems: 0, items: [], autoRedactThreshold: 0.8 });
  await answer(page, `/packages/${LINKED}/case-field-check`, CHECK);
  await answer(page, `/packages/${LINKED}/case-field-check/marks?*`, [{ left: 0.3, top: 0.2, width: 0.25, height: 0.04 }]);
  await page.route(`**/api/v1/packages/${LINKED}/case-field-check/page?*`,
    (route) => route.fulfill({ status: 200, contentType: 'image/png', body: PAGE_PNG }));
}

test('0280 D2: the viewer stays on the value while the Reason is picked by keys, and comes back to it after any pick', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await openAt(page, 'processor', `/review?case=${LINKED}`, fieldCheckPage);
  const viewer = page.locator('.cf-fc-page');
  const value = viewer.locator('.cf-box[data-kind="detected"]');
  const canvas = viewer.locator('.cf-viewer-canvas');
  await expect(viewer.locator('.cf-zoom-value')).toHaveText('150%');
  await expect(value).toBeInViewport();
  const reason = page.getByRole('complementary', { name: 'Decision' }).getByRole('combobox', { name: /^Reason/ });

  // Keys on the Reason list change the reason, never the page behind it.
  const before = await canvas.evaluate((c) => c.scrollTop);
  await reason.focus();
  for (const key of ['ArrowDown', 'ArrowDown', 'ArrowUp', 'PageDown', 'End', 'Home']) await page.keyboard.press(key);
  expect(await canvas.evaluate((c) => c.scrollTop)).toBe(before);
  await expect(value).toBeInViewport();

  // The page moved away (as a wheel over the open list can do): a pick brings the value back.
  await canvas.evaluate((c) => { c.scrollTop = c.scrollHeight / 2; });
  await expect(value).not.toBeInViewport();
  await reason.selectOption('Document shows the right value');
  await expect(value).toBeInViewport();
  await canvas.evaluate((c) => { c.scrollTop = c.scrollHeight; });
  await reason.selectOption('Case was entered with a typo');
  await expect(value).toBeInViewport();
});

/* ---------- Owner 13:19: the way back from Review opened from a case ---------- */

const REVIEW_NUMBER = REVIEW_CASE.businessIdentifiers.find((i) => i.primary)!.value;

/** Cases filtered to the case, its panel opened, then Review from the panel. */
async function reviewFromCase(page: Page) {
  await openAt(page, 'processor', '/');
  await page.getByRole('textbox', { name: 'Filter cases' }).fill(REVIEW_NUMBER);
  await page.locator('a.cf-case', { hasText: REVIEW_NUMBER }).click();
  await expect(page).toHaveURL(new RegExp(`/case/${REVIEW_CASE.packageId}$`));
  await page.locator(`a[href="/review?case=${REVIEW_CASE.packageId}"]`).click();
  await expect(page).toHaveURL(new RegExp(`/review\\?case=${REVIEW_CASE.packageId}$`));
}

/** Back on Cases with the case's panel open and the filter as it was left. */
async function backOnTheCase(page: Page) {
  await expect(page).toHaveURL(new RegExp(`/case/${REVIEW_CASE.packageId}$`));
  await expect(page.getByRole('complementary', { name: 'Case panel' })).toBeVisible();
  await expect(page.getByRole('textbox', { name: 'Filter cases' })).toHaveValue(REVIEW_NUMBER);
}

test('0280 (owner 13:19): opened from a case, "← Cases › <contract>" above the title; the contract goes back to the case, filter kept', async ({ page }) => {
  await reviewFromCase(page);
  const back = page.getByRole('navigation', { name: 'Back' });
  await expect(back.getByRole('link', { name: '← Cases' })).toHaveAttribute('href', '/');
  await expect(back.getByRole('link', { name: REVIEW_NUMBER })).toHaveAttribute('href', `/case/${REVIEW_CASE.packageId}`);
  await back.getByRole('link', { name: REVIEW_NUMBER }).click();
  await backOnTheCase(page);
});

test('0280 (owner 13:19): "← Cases" goes to Cases as it was left', async ({ page }) => {
  await reviewFromCase(page);
  await page.getByRole('navigation', { name: 'Back' }).getByRole('link', { name: '← Cases' }).click();
  await expect(page).toHaveURL(/\/$/);
  await expect(page.getByRole('textbox', { name: 'Filter cases' })).toHaveValue(REVIEW_NUMBER);
});

test('0280 (owner 13:19): the browser\'s Back and Esc take the same step back', async ({ page }) => {
  await reviewFromCase(page);
  await page.goBack();
  await backOnTheCase(page);
  await page.locator(`a[href="/review?case=${REVIEW_CASE.packageId}"]`).click();
  await expect(page.getByRole('navigation', { name: 'Back' })).toBeVisible();
  await page.locator('body').click({ position: { x: 5, y: 5 } });
  await page.keyboard.press('Escape');
  await backOnTheCase(page);
});

test('0280 (owner 13:19): from the Review tab there is no back link (the tab bar is the way back)', async ({ page }) => {
  await openAt(page, 'processor', '/review');
  await expect(page.getByRole('heading', { name: 'Review', level: 1 })).toBeVisible();
  await expect(page.getByRole('navigation', { name: 'Back' })).toHaveCount(0);
});
