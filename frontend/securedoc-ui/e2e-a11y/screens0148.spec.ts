import { test, expect, type Page } from '@playwright/test';
import { APPROVAL_CASE, REVIEW_CASE } from './harness';
import { answer, openAt } from './states0089';

/**
 * Task 0148 (defect D17, queue\DEFECTS-2026-11-30.md): Review opened for one case never names another case's waiting
 * case field check. The four findings of the harness belong to REVIEW_CASE; APPROVAL_CASE stands for another case.
 */
const held = (ids: string[]) => (p: Page) => answer(p, '/case-field-checks/held', ids);
const ownLine = 'This case also has a case field check, after its findings.';

test('0148 D17: opened for one case, another case\'s waiting field check is not shown', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, held([APPROVAL_CASE.packageId]));
  await expect(page.getByText(/need a decision in this case/)).toBeVisible();
  await expect(page.getByText(/Case field checks waiting/)).toHaveCount(0);
  await expect(page.getByText(ownLine)).toHaveCount(0);
  await expect(page.locator(`a[href="/review?case=${APPROVAL_CASE.packageId}"]`)).toHaveCount(0);
});

test('0148: opened for one case, its own field check is a short line, and no other case is named', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`,
    held([APPROVAL_CASE.packageId, REVIEW_CASE.packageId]));
  await expect(page.getByText(/need a decision in this case/)).toBeVisible();
  await expect(page.getByText(ownLine)).toBeVisible();
  await expect(page.getByText(/Case field checks waiting/)).toHaveCount(0);
  await expect(page.locator(`a[href="/review?case=${APPROVAL_CASE.packageId}"]`)).toHaveCount(0);
});

test('0148: the whole queue still lists every waiting field check', async ({ page }) => {
  await openAt(page, 'processor', '/review', held([APPROVAL_CASE.packageId]));
  await expect(page.getByText(/Case field checks waiting/)).toBeVisible();
  await expect(page.locator(`a[href="/review?case=${APPROVAL_CASE.packageId}"]`).first()).toBeVisible();
});
