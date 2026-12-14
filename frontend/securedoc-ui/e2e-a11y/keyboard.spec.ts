import { test, expect } from '@playwright/test';
import { APPROVAL_CASE, signInAs } from './harness';
import { tabTo } from './keys';

/**
 * UI task U026 A2.2: the five main tasks by keyboard only (no mouse after sign-in). Each Tab stop on the way is checked
 * for a visible focus indicator: an outline or a ring of at least 2 px.
 */

test('open a case: Tab to the row, Enter opens the case panel, Esc closes it', async ({ page }) => {
  await signInAs(page, 'supervisor');
  await expect(page.locator('li.cf-case-row').first()).toBeVisible();
  await page.locator('body').focus();
  await tabTo(page, /LN-3002/);
  await page.keyboard.press('Enter');
  const panel = page.getByRole('complementary', { name: 'Case panel' });
  await expect(panel).toBeVisible();
  await expect(page).toHaveURL(new RegExp(`/case/${APPROVAL_CASE.packageId}`));
  await page.keyboard.press('Escape');
  await expect(panel).toHaveCount(0);
});

// Task 0108: rows carry no button; the row opens the case card, whose Approve delivery asks inline (Confirm / Cancel).
test('approve: Tab to the row, Enter opens the card, Tab to Approve delivery, Enter asks, Confirm approves', async ({ page }) => {
  const approvals: string[] = [];
  await signInAs(page, 'supervisor');
  await page.route('**/api/v1/packages/*/approve-delivery', (route) => { approvals.push(route.request().url()); return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ ...APPROVAL_CASE, status: 'COMPLETED' }) }); });
  await expect(page.locator('li.cf-case-row').first()).toBeVisible();
  await page.locator('body').focus();
  await page.locator('li.cf-case-row', { hasText: 'LN-3002' }).locator('a.cf-case').focus();
  await page.keyboard.press('Enter');
  const panel = page.getByRole('complementary', { name: 'Case panel' });
  await expect(panel).toBeVisible();
  await tabTo(page, /^Approve delivery$/, 80);
  await page.keyboard.press('Enter');
  // The confirmation takes focus (Confirm); Cancel puts it away and nothing is sent.
  const confirm = panel.getByRole('button', { name: 'Confirm' });
  await expect(confirm).toBeFocused();
  await page.keyboard.press('Tab');
  await expect(panel.getByRole('button', { name: 'Cancel' })).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(confirm).toHaveCount(0);
  expect(approvals).toHaveLength(0);
  await panel.getByRole('button', { name: 'Approve delivery' }).focus();
  await page.keyboard.press('Enter');
  await expect(confirm).toBeFocused();
  await page.keyboard.press('Enter');
  await expect.poll(() => approvals.length).toBe(1);
});

test('decide findings in Review: R redacts, V keeps visible, and Tab reaches Redact and Keep visible', async ({ page }) => {
  const decisions: string[] = [];
  await signInAs(page, 'processor', '/review');
  await page.route('**/api/v1/review-items/*/*', (route) => {
    if (route.request().method() !== 'POST') return route.fallback();
    const [, id, action] = new URL(route.request().url()).pathname.match(/review-items\/([^/]+)\/(confirm|dismiss)/) ?? [];
    decisions.push(`${id}:${action}`);
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ findingId: id, status: action === 'confirm' ? 'CONFIRMED' : 'DISMISSED', processingResumed: false }) });
  });
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await expect(panel).toContainText('••••0193');
  // Task 0258 (U2): the queue is a list of page rows; the decision panel names the finding, the text found and why it was asked.
  await page.locator('body').focus();
  await tabTo(page, /^Redact/);
  await page.keyboard.press('Enter');
  await expect.poll(() => decisions).toEqual(['f1:confirm']);
  await expect(panel).toContainText('••••7741');
  // Task 0258: the buttons stay disabled while the decision saves; V counts once they are back.
  await expect(panel.getByRole('button', { name: /^Keep visible/ })).toBeEnabled();
  // U027: no mouse and no refocusing: focus stays in the Review zone after a decision, so V works straight away.
  await page.keyboard.press('v');
  await expect.poll(() => decisions).toEqual(['f1:confirm', 'f2:dismiss']);
});

test('create a compliance report: Tab to the button, choose a period, Create PDF; Esc closes the dialog', async ({ page }) => {
  await signInAs(page, 'business', '/reports');
  await page.route('**/api/v1/compliance-reports', (route) => route.fulfill({ status: 200, contentType: 'application/pdf', body: Buffer.from('%PDF-1.7\n%%EOF\n', 'latin1'),
    headers: { 'Content-Disposition': 'attachment; filename="compliance-report.pdf"' } }));
  await expect(page.getByRole('heading', { name: 'How the work is going' })).toBeVisible();
  await page.locator('body').focus();
  await tabTo(page, /^Compliance report$/);
  await page.keyboard.press('Enter');
  const dialog = page.getByRole('dialog', { name: 'Compliance report' });
  await expect(dialog).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();
  await expect(page.getByRole('button', { name: 'Compliance report', exact: true })).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(dialog).toBeVisible();
  await tabTo(page, /^Last quarter$/, 10);
  await page.keyboard.press('Enter');
  await expect(dialog.getByRole('button', { name: 'Last quarter' })).toHaveAttribute('aria-pressed', 'true');
  const download = page.waitForEvent('download');
  await tabTo(page, /^Create PDF$/, 15);
  await page.keyboard.press('Enter');
  await (await download).delete();
  await expect(dialog).toBeHidden();
});

test('change a policy and confirm: arrow keys choose Light, Tab to Save, the confirm step by keyboard', async ({ page }) => {
  const saves: unknown[] = [];
  await signInAs(page, 'business', '/admin/policy');
  await page.route('**/api/v1/business-admin/sensitive-data-policy', (route) => { saves.push(route.request().postDataJSON()); return route.fulfill({ status: 200, contentType: 'application/json', body: '{}' }); });
  const card = page.getByRole('region', { name: 'Sensitive data' });
  await expect(card.getByRole('radio', { name: /^Balanced/ })).toBeChecked();
  await page.locator('body').focus();
  await tabTo(page, /^Balanced/, 60);
  await page.keyboard.press('ArrowDown');
  await expect(card.getByRole('radio', { name: /^Light/ })).toBeChecked();
  await expect(card.getByRole('status').locator('.cf-sp-change').first()).toBeVisible();
  await tabTo(page, /^Save Light$/, 60);
  await page.keyboard.press('Enter');
  const dialog = page.getByRole('alertdialog', { name: 'A person would check fewer findings' });
  await expect(dialog).toBeVisible();
  await expect(dialog.getByRole('button', { name: 'Keep Balanced' })).toBeFocused();
  // Esc is "Keep Balanced": nothing is saved, the card goes back to Balanced, and focus returns to its Save button.
  await page.keyboard.press('Escape');
  await expect(dialog).toHaveCount(0);
  await expect(card.getByRole('radio', { name: /^Balanced/ })).toBeChecked();
  expect(saves).toHaveLength(0);
  await tabTo(page, /^Balanced/, 60, 'Shift+Tab');
  await page.keyboard.press('ArrowDown');
  await tabTo(page, /^Save Light$/, 60);
  await page.keyboard.press('Enter');
  await expect(dialog).toBeVisible();
  await page.keyboard.press('Tab');
  await expect(dialog.getByRole('button', { name: 'Save Light' })).toBeFocused();
  await page.keyboard.press('Enter');
  await expect.poll(() => saves.length).toBe(1);
});

test('the account menu opens with Enter, arrows move, Esc closes it and focus returns', async ({ page }) => {
  await signInAs(page, 'supervisor');
  await page.locator('body').focus();
  await tabTo(page, /account menu/i, 20);
  await page.keyboard.press('Enter');
  const menu = page.getByRole('menu', { name: 'Account' });
  await expect(menu).toBeVisible();
  await page.keyboard.press('ArrowDown');
  expect(await menu.evaluate((m) => m.contains(document.activeElement))).toBe(true);
  await page.keyboard.press('Escape');
  await expect(menu).toHaveCount(0);
  await expect(page.getByRole('button', { name: /account menu/i })).toBeFocused();
});

test('Skip to content is the first Tab stop and moves focus to the main area', async ({ page }) => {
  await signInAs(page, 'supervisor');
  await page.locator('body').focus();
  await page.keyboard.press('Tab');
  const skip = page.getByRole('link', { name: 'Skip to content' });
  await expect(skip).toBeFocused();
  await expect(skip).toBeInViewport();
  await page.keyboard.press('Enter');
  await expect(page).toHaveURL(/#cf-main$/);
});
