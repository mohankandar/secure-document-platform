import { test, expect, type Page } from '@playwright/test';
import { DELIVERED_CASE, REVIEW_CASE } from './harness';
import { answer, openAt } from './states0089';
import { scan } from './scan';
import { reviewCasesOf } from '../e2eReview';

/**
 * Task 0258 (round 10 UI, part 1: U1, U3, U4, U8): Needs you folds and keeps its count; the case field check as drawn
 * (canvas 0ac6c1d0 Main): the document in the centre, the field cards, Reason and buttons in the right panel, the buttons
 * locked until a reason is typed, the scan line on "Use printed number", Reject as a link with its confirmation.
 */

/* ---------- U1: Needs you ---------- */

test('0258 U1: Needs you starts open, folds, and keeps its count while folded', async ({ page }) => {
  await openAt(page, 'processor', '/');
  const line = page.getByTestId('group-you');
  await expect(line).toHaveAttribute('aria-expanded', 'true');
  const you = page.locator('section[data-group="you"]');
  await expect(you.locator('a.cf-case')).not.toHaveCount(0);
  await line.click();
  await expect(line).toHaveAttribute('aria-expanded', 'false');
  await expect(you.locator('a.cf-case')).toHaveCount(0);
  await expect(page.getByTestId('needs-you-count')).toBeVisible();
  await line.click();
  await expect(you.locator('a.cf-case')).not.toHaveCount(0);
  // In progress and Exported today still start folded.
  await expect(page.getByTestId('group-delivered')).toHaveAttribute('aria-expanded', 'false');
});

test('0258 U1: with nothing waiting, Needs you is one line: "Needs you: 0, all clear"', async ({ page }) => {
  await openAt(page, 'processor', '/', (p) => answer(p, '/packages', [DELIVERED_CASE]));
  await expect(page.getByTestId('needs-you-clear')).toHaveText('Needs you: 0, all clear');
  await expect(page.getByText('Nothing needs you right now')).toHaveCount(0);
  await expect(page.getByTestId('group-you')).toHaveCount(0);
});

/* ---------- U4 and U8: the case field check ---------- */

const NUMBER = REVIEW_CASE.businessIdentifiers.find((i) => i.primary)!.value;
const value = (over: Record<string, unknown>) => ({
  value: 'LN-3002', cleaned: 'LN-3002', entered: false, documents: 1, typed: 1, scanned: 0, offered: true, firstDocumentId: 'doc-1', firstPage: 1, ...over,
});
const check = (found: Record<string, unknown>) => ({
  state: 'HELD', batchNumber: 1, nextStep: 'EXPORT',
  fields: [
    { key: 'loan_number', label: 'Loan number', type: 'TEXT', required: true, primary: true, sensitive: false, hidden: false, notPrinted: false,
      correctable: true, outcome: 'DIFFERENT', entered: NUMBER, found: null, documentsWithValue: 1, documentsRead: 1,
      places: [{ documentId: 'doc-1', page: 1 }], values: [value({ value: NUMBER, cleaned: NUMBER, entered: true }), value(found)] },
    { key: 'borrower_name', label: 'Borrower name', type: 'TEXT', required: false, primary: false, sensitive: false, hidden: false, notPrinted: false,
      correctable: true, outcome: 'MATCHES', entered: 'Maria Alvarez', found: null, documentsWithValue: 1, documentsRead: 1, places: [] },
    { key: 'entity', label: 'Service entity', type: 'DROPDOWN', required: true, primary: false, sensitive: false, hidden: false, notPrinted: true,
      correctable: false, outcome: 'NOT_CHECKED', entered: '001', found: null, documentsWithValue: 0, documentsRead: 1, places: [] },
  ],
  documents: [{ documentId: 'doc-1', fileName: `${NUMBER}-01-note.pdf`, pageCount: 1 }],
});
const heldCheck = (body: unknown) => (p: Page) => Promise.all([
  answer(p, '/review-items', { totalItems: 0, items: [], autoRedactThreshold: 0.8 }),
  answer(p, '/review-items?*', { totalItems: 0, items: [], autoRedactThreshold: 0.8 }),
  answer(p, '/review-cases', reviewCasesOf([], [REVIEW_CASE.packageId])),
  answer(p, '/case-field-checks/held', [REVIEW_CASE.packageId]),
  answer(p, `/packages/${REVIEW_CASE.packageId}/case-field-check`, body),
  answer(p, `/packages/${REVIEW_CASE.packageId}/case-field-check/marks?*`, [{ left: 0.3, top: 0.2, width: 0.25, height: 0.04 }]),
]);

test('0258 U4: the field check as drawn: case row as header, one row, fields and Reason in the right panel', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({})));
  const queue = page.getByRole('navigation', { name: 'Cases in Review' });
  await expect(queue.locator('.cf-queue-case-head')).toContainText(NUMBER);
  await expect(queue.locator('.cf-queue-case-head')).toContainText('1 field check');
  await expect(queue.locator('.cf-queue-item')).toHaveText("Loan number doesn't match");
  await expect(queue).not.toContainText('before export');
  await expect(page.getByText('11 findings and')).toHaveCount(0);
  await expect(page.getByText('1 field check needs a decision')).toBeVisible();

  const panel = page.getByRole('complementary', { name: 'Decision' });
  await expect(panel.getByRole('heading', { name: "Loan number doesn't match" })).toBeVisible();
  await expect(panel.locator('.cf-fc-card').first()).toContainText('Entered by the user');
  await expect(panel.locator('.cf-fc-card').first()).toContainText('01-note.pdf · page 1 · typed');
  await expect(panel.getByText('Use this value')).toHaveCount(0);
  // The entity is boxed like the others, its note on its own line.
  const entity = panel.locator('.cf-fc-card', { hasText: 'Service entity' });
  await expect(entity.locator('.cf-fc-box')).toHaveText('001');
  await expect(entity.locator('.cf-fc-note')).toHaveText('Not printed in documents · not checked');
  // The page in the centre, named without the case number; the full name on hover.
  const caption = page.locator('.cf-fc-caption');
  await expect(caption).toHaveText('01-note.pdf · page 1 of 1');
  await expect(caption).toHaveAttribute('title', `${NUMBER}-01-note.pdf`);

  // The buttons unlock once a reason is typed.
  const use = panel.getByRole('button', { name: /Use printed number/ });
  const keep = panel.getByRole('button', { name: /Keep case number/ });
  await expect(use).toBeDisabled();
  await expect(keep).toBeDisabled();
  await panel.getByLabel(/Reason/).fill('Checked the note');
  await expect(use).toBeEnabled();
  await expect(keep).toBeEnabled();
  await expect(panel.getByTestId('scan-blocked')).toHaveCount(0);

  // Reject is a small link under the buttons, and asks first.
  await panel.getByRole('button', { name: 'Reject case' }).click();
  await expect(page.getByRole('dialog', { name: `Reject case ${NUMBER}?` })).toBeVisible();
  await page.keyboard.press('Escape');
  await scan(page, '0258 field check as drawn');
});

test('0258 U4 12: the list, the page and the right panel start level', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({})));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await expect(panel.getByRole('heading', { name: "Loan number doesn't match" })).toBeVisible();
  const tops = await Promise.all([page.locator('.cf-queue'), page.locator('.cf-review-grid > .cf-viewer'), panel]
    .map(async (l) => (await l.boundingBox())!.y));
  expect(Math.max(...tops) - Math.min(...tops)).toBeLessThan(4);
});

test('0258 U8: read from a scan, "Use printed number" stays off and says why on the button', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({ typed: 0, scanned: 1, offered: false })));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await panel.getByLabel(/Reason/).fill('Checked the note');
  const use = panel.getByRole('button', { name: /Use printed number/ });
  const why = "Read from a scan, so it can't replace the case number. Check the page, or keep the case number.";
  await expect(use).toBeDisabled();
  await expect(use).toHaveAttribute('title', why);
  await expect(panel.getByTestId('scan-blocked')).toHaveText(why);
  await expect(use).toHaveAccessibleDescription(why);
  await expect(panel.locator('.cf-fc-card').first()).toContainText('01-note.pdf · page 1 · scan');
  await expect(panel.getByRole('button', { name: /Keep case number/ })).toBeEnabled();
});

test('0258 U4 10 / U5: the field check opens zoomed to the value; Expand folds the list away and Esc returns', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({})));
  const viewer = page.locator('.cf-fc-page');
  await expect(viewer.locator('.cf-zoom-value')).toHaveText('150%');
  await expect(viewer.locator('.cf-box[data-kind="detected"]')).toBeInViewport();
  const queue = page.getByRole('navigation', { name: 'Cases in Review' });
  const expand = viewer.getByRole('button', { name: 'Expand' });
  await expand.click();
  await expect(queue).toBeHidden();
  await expect(page.getByRole('complementary', { name: 'Decision' })).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(queue).toBeVisible();
});
