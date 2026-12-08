import { test, expect, type Page } from '@playwright/test';
import { APPROVAL_CASE, FINDINGS, REVIEW_CASE } from './harness';
import { answer, openAt } from './states0089';
import { reviewCasesOf } from '../e2eReview';

/**
 * Task 0148 (defect D17), as task 0186 shows it: a case field check is the last item of its own case, never a banner
 * and never an item of another case. The four findings of the harness belong to REVIEW_CASE; APPROVAL_CASE stands for
 * another case.
 */
const held = (ids: string[]) => async (p: Page) => {
  await answer(p, '/case-field-checks/held', ids);
  await answer(p, '/review-cases', reviewCasesOf(FINDINGS, ids));
};
const ownItem = (page: Page) => page.locator('#cf-q-field-check');

test('0148 D17: opened for one case, another case\'s waiting field check is not one of its items', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, held([APPROVAL_CASE.packageId]));
  // Task 0280 (owner 13:13, 1): opened from a case, the header counts only that case (was '4 findings · 1 field check',
  // which counted the other case's check), and the other case is not listed.
  await expect(page.getByText('4 findings need a decision', { exact: true })).toBeVisible();
  await expect(page.locator('.cf-queue-case-line')).toHaveCount(0);
  await expect(ownItem(page)).toHaveCount(0);
  await expect(page.getByText(/Case field checks waiting/)).toHaveCount(0);
});

test('0148: opened for one case, its own field check is its last item, after its findings', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`,
    held([APPROVAL_CASE.packageId, REVIEW_CASE.packageId]));
  await expect(ownItem(page)).toBeVisible();
  // Task 0258 (U2): the open case lists one row per page, then its field check.
  const items = page.locator('.cf-queue-case[data-open="true"] .cf-queue-item');
  await expect(page.locator('.cf-queue-case[data-open="true"] .cf-queue-item:not(.cf-queue-page-title)')).toHaveCount(1);
  await expect(items.last()).toHaveId('cf-q-field-check');
  await expect(page.getByText(/This case also has a case field check/)).toHaveCount(0);
});

test('0148: the whole list shows another case with only a field check as one line with its count', async ({ page }) => {
  await openAt(page, 'processor', '/review', held([APPROVAL_CASE.packageId]));
  await expect(page.locator('.cf-queue-case-line').filter({ hasText: 'field check' })).toBeVisible();
  await expect(page.getByText(/Case field checks waiting/)).toHaveCount(0);
});

test('0286 (owner 8 Dec): the Review tab badge counts cases, as the tile and Needs you; the header keeps the breakdown', async ({ page }) => {
  // Two cases: REVIEW_CASE with its four findings and a field check, APPROVAL_CASE with a field check only.
  await openAt(page, 'processor', '/review', held([REVIEW_CASE.packageId, APPROVAL_CASE.packageId]));
  const badge = page.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: /Review/ }).locator('.cf-nav-count');
  await expect(badge).toHaveText('2'); // was 6: 4 findings + 2 field checks
  await expect(badge).toHaveAttribute('aria-label', '2 cases waiting in Review');
  await expect(page.locator('#cf-main')).toContainText('4 findings · 2 field checks need a decision');
});
