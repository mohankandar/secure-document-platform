import { test, expect, type Page } from '@playwright/test';
import { DELIVERED_CASE, PAGE_PNG, REVIEW_CASE } from './harness';
import { answer, openAt } from './states0089';
import { scan } from './scan';
import { reviewCasesOf } from '../e2eReview';

/**
 * Task 0258 (round 10 UI, part 1: U1, U3, U4, U8): Needs you folds and keeps its count; the case field check as drawn
 * (canvas 0ac6c1d0 Main): the document in the centre, the field cards, Reason and buttons in the right panel, the buttons
 * locked until a reason is picked (F-a), the scan line on "Use printed value" (F-c), Reject as a link with its confirmation.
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

  // 0269 (owner 22:59, 23:03): one button, named by the reason, which opens pre-picked here (one character off, typed).
  const use = panel.getByRole('button', { name: /Use printed value/ });
  const keep = panel.getByRole('button', { name: /Keep case value/ });
  await expect(panel.getByRole('combobox', { name: /^Reason/ })).toHaveValue('Case was entered with a typo');
  await expect(use).toBeEnabled();
  await expect(keep).toHaveCount(0);
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows the right value');
  await expect(use).toBeEnabled();
  await expect(keep).toHaveCount(0);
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

test('0258 U8 / F-c, 0269: read from a scan and the readers disagree (or have not said), "Use printed value" says why, never greyed', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({ typed: 0, scanned: 1, offered: false })));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows the right value');
  const use = panel.getByRole('button', { name: /Use printed value/ });
  const why = 'The readers disagree on this value. Check the page, or keep the case value.';
  await expect(use).toBeEnabled();
  expect(await use.evaluate((b) => getComputedStyle(b).cursor)).not.toBe('not-allowed');
  await expect(use).toHaveAttribute('title', why);
  await expect(panel.getByTestId('scan-blocked')).toHaveText(why);
  await expect(use).toHaveAccessibleDescription(why);
  await expect(panel.locator('.cf-fc-card').first()).toContainText('01-note.pdf · page 1 · scan');
  // Pressing it changes nothing and says why, in view.
  await use.click();
  await expect(panel.getByRole('alert')).toHaveText(why);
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

/* ---------- Owner's test 17:51: V1 (field check pans), V2 (reason and buttons pinned), V3 (Keep case number outlined) ---------- */

test('0258 V1: the field check page shows the hand; a drag pans and draws nothing', async ({ page }) => {
  // A full-size page, so that zoomed in there is somewhere to pan to.
  const fullPage = (p: Page) => p.route(`**/api/v1/packages/${REVIEW_CASE.packageId}/case-field-check/page?*`,
    (route) => route.fulfill({ status: 200, contentType: 'image/png', body: PAGE_PNG }));
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, (p) => Promise.all([heldCheck(check({}))(p), fullPage(p)]));
  const viewer = page.locator('.cf-fc-page');
  await expect(viewer.locator('.cf-zoom-value')).toHaveText('150%');
  const canvas = viewer.locator('.cf-viewer-canvas');
  await expect(canvas).toHaveAttribute('data-mode', 'pan');
  await expect(canvas).toHaveAttribute('data-pan', 'true');
  expect(await viewer.locator('.cf-page').evaluate((el) => getComputedStyle(el).cursor)).toBe('grab');
  // Zoomed past the viewer, so there is somewhere to pan to.
  await viewer.getByRole('button', { name: 'Zoom in' }).click();
  await viewer.getByRole('button', { name: 'Zoom in' }).click();
  await expect(viewer.locator('.cf-zoom-value')).not.toHaveText('150%');
  expect(await canvas.evaluate((el) => el.scrollWidth > el.clientWidth || el.scrollHeight > el.clientHeight)).toBe(true);
  const scroll = () => canvas.evaluate((el) => ({ left: el.scrollLeft, top: el.scrollTop }));
  const before = await scroll();
  const box = (await canvas.boundingBox())!;
  const from = { x: box.x + box.width * 0.6, y: box.y + box.height * 0.6 };
  await page.mouse.move(from.x, from.y);
  await page.mouse.down();
  await page.mouse.move(from.x - 40, from.y - 30);
  await page.mouse.move(from.x - 80, from.y - 60);
  await page.mouse.up();
  const after = await scroll();
  expect(Math.abs(after.left - before.left) + Math.abs(after.top - before.top)).toBeGreaterThan(40);
  await expect(viewer.locator('.cf-box')).toHaveCount(1); // only the found value; nothing drawn
  await expect(viewer.locator('.cf-box-edit, .cf-box-draft')).toHaveCount(0);
});

test('0258 V2: with many fields, Reason and both buttons stay in view; the field cards scroll above them', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  const many = check({});
  const extra = Array.from({ length: 8 }, (_, n) => ({
    key: `extra_${n}`, label: `Extra field ${n + 1}`, type: 'TEXT', required: false, primary: false, sensitive: false, hidden: false,
    notPrinted: false, correctable: true, outcome: 'MATCHES', entered: `Value ${n + 1}`, found: null, documentsWithValue: 1, documentsRead: 1, places: [],
  }));
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck({ ...many, fields: [...many.fields, ...extra] }));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await expect(panel.locator('.cf-fc-card')).toHaveCount(11);
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Page was misread');
  for (const control of [panel.getByRole('combobox', { name: /^Reason/ }), panel.getByRole('button', { name: /Keep case value/ })]) {
    await expect(control).toBeInViewport({ ratio: 1 });
  }
  const cards = panel.locator('.cf-fc-cards');
  expect(await cards.evaluate((el) => el.scrollHeight > el.clientHeight + 1)).toBe(true);
  // The button sits below the cards.
  const cardsBottom = (await cards.boundingBox())!;
  const keep = (await panel.getByRole('button', { name: /Keep case value/ }).boundingBox())!;
  expect(keep.y).toBeGreaterThan(cardsBottom.y + cardsBottom.height - 1);
});

test('0269 (owner 22:59, replaces V3): before a pick "Pick a reason" is plain text, never a greyed button; a keep reason makes the one button Keep case value', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({ value: 'LN-9999', cleaned: 'LN-9999' })));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  const placeholder = panel.getByTestId('pick-reason');
  await expect(placeholder).toBeVisible();
  expect(await placeholder.evaluate((el) => ({ tag: el.tagName, cursor: getComputedStyle(el).cursor, height: el.getBoundingClientRect().height })))
    .toEqual({ tag: 'P', cursor: 'default', height: expect.any(Number) });
  expect((await placeholder.boundingBox())!.height).toBeGreaterThanOrEqual(44);
  await expect(panel.getByRole('button', { name: /printed|case value/ })).toHaveCount(0);
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows an older or related value');
  const keep = panel.getByRole('button', { name: /Keep case value/ });
  await expect(keep).toBeEnabled();
  await expect(keep).toHaveAttribute('data-variant', 'redact');
  await expect(keep.locator('kbd')).toHaveText('Enter');
  await expect(placeholder).toHaveCount(0);
});

test('0269 (owner 22:59): Keep case value waits out the Undo time too; Undo sends nothing', async ({ page }) => {
  test.slow();
  const sent: Record<string, unknown>[] = [];
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({})));
  await page.route(`**/api/v1/packages/${REVIEW_CASE.packageId}/case-field-check/decision`, async (route) => {
    sent.push(JSON.parse(route.request().postData() || '{}'));
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ kind: 'DECIDED', otherCaseId: null, resumed: true }) });
  });
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Page was misread');
  await panel.getByRole('button', { name: /Keep case value/ }).click();
  const undo = panel.getByTestId('field-check-undo');
  await expect(undo).toContainText('Case value kept.');
  await undo.getByRole('button', { name: 'Undo' }).click();
  await expect(undo).toHaveCount(0);
  await page.waitForTimeout(1_000);
  expect(sent).toHaveLength(0);
  await panel.getByRole('button', { name: /Keep case value/ }).click();
  await expect.poll(() => sent.length, { timeout: 15_000 }).toBe(1);
  expect(sent[0]).toMatchObject({ choice: 'KEEP', reason: 'Page was misread', confirmMove: false });
});

/* ---------- Owner's test 17:59 (V6) and 18:06 (F-b): 'Use printed value' asks nothing; 'Changed to <value>. Undo', then sent ---------- */

/** Picks a reason and presses 'Use printed value'; the decision answers with `decision`. */
async function usePrinted(page: Page, decision: { status: number; body: unknown }) {
  const sent: Record<string, unknown>[] = [];
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({})));
  await page.route(`**/api/v1/packages/${REVIEW_CASE.packageId}/case-field-check/decision`, async (route) => {
    sent.push(JSON.parse(route.request().postData() || '{}'));
    await route.fulfill({ status: decision.status, contentType: 'application/json', body: JSON.stringify(decision.body) });
  });
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows the right value');
  await panel.getByRole('button', { name: /Use printed value/ }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  const undo = panel.getByTestId('field-check-undo');
  await expect(undo).toContainText('Changed to LN-3002.');
  return { panel, sent, undo };
}
/** The change is sent once the Undo time has passed, with the picked reason. */
async function sentAfterUndoTime(page: Page, decision: { status: number; body: unknown }) {
  const started = Date.now();
  const { panel, sent, undo } = await usePrinted(page, decision);
  expect(sent).toHaveLength(0);
  await expect.poll(() => sent.length, { timeout: 15_000 }).toBe(1);
  expect(Date.now() - started).toBeGreaterThanOrEqual(9_000);
  expect(sent[0]).toMatchObject({ choice: 'SAVE', values: { loan_number: 'LN-3002' }, reason: 'Document shows the right value', confirmMove: false });
  await expect(undo).toHaveCount(0);
  return panel;
}

test('0258 F-b: no confirm panel; "Changed to <value>. Undo" for 10 s, then the change is sent and the saved answer said', async ({ page }) => {
  test.slow();
  const { panel, undo } = await usePrinted(page, { status: 200, body: { kind: 'DECIDED', otherCaseId: null, resumed: true } });
  await expect(undo.getByRole('button', { name: 'Undo' })).toBeInViewport({ ratio: 1 });
  // 0269 (owner's test 22:56): while it waits, the Undo line stands where the buttons were; nothing greyed, no no-entry cursor.
  await expect(panel.getByRole('button', { name: /Use printed value/ })).toHaveCount(0);
  await expect(panel.getByRole('button', { name: /Keep case value/ })).toHaveCount(0);
  expect(await panel.locator('button').evaluateAll((bs) => bs.filter((b) => getComputedStyle(b).cursor === 'not-allowed').length)).toBe(0);
  await expect(page.getByText(/^Saved\./)).toBeVisible({ timeout: 15_000 });
});

test('0258 F-b: Undo within the 10 s sends nothing; the reason and buttons are back', async ({ page }) => {
  test.slow();
  const { panel, sent, undo } = await usePrinted(page, { status: 200, body: { kind: 'DECIDED', otherCaseId: null, resumed: true } });
  await undo.getByRole('button', { name: 'Undo' }).click();
  await expect(undo).toHaveCount(0);
  await expect(page.getByText('Undone. Nothing was changed.')).toBeVisible();
  await expect(panel.getByRole('button', { name: /Use printed value/ })).toBeEnabled();
  await page.waitForTimeout(11_000);
  expect(sent).toHaveLength(0);
});

test('0258 F-b: leaving Review while the change waits sends it at once, without asking', async ({ page }) => {
  const { sent } = await usePrinted(page, { status: 200, body: { kind: 'DECIDED', otherCaseId: null, resumed: true } });
  await page.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: /^Cases/ }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect.poll(() => sent.length, { timeout: 3_000 }).toBe(1);
  await expect(page.getByText(/^Saved\./)).toBeVisible();
});

test('0258 V6: a number that belongs to another open case is said in view, with the number; nothing changes', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  test.slow();
  const panel = await sentAfterUndoTime(page, { status: 200, body: { kind: 'MOVE_NEEDED', otherCaseId: 'c0ffee00-0000-4000-8000-000000000075', resumed: false } });
  const alert = panel.getByRole('alert');
  await expect(alert).toHaveText('LN-3002 already belongs to another open case. Documents never move from Review: keep the case value, or reject this case.');
  await expect(alert).toBeInViewport({ ratio: 1 });
  // Above the one button (0269), so it is never under the fold.
  const box = (await alert.boundingBox())!;
  const button = (await panel.getByRole('button', { name: /Use printed value/ }).boundingBox())!;
  expect(box.y).toBeLessThan(button.y);
  await expect(panel.getByRole('heading', { name: "Loan number doesn't match" })).toBeVisible();
});

test('0258 V6: a refused change shows the server\'s reason in view', async ({ page }) => {
  test.slow();
  const panel = await sentAfterUndoTime(page, { status: 409, body: { message: 'The case-field check was decided meanwhile', code: 'LV-REV-002', correlationId: 'c0ffee00-0000-4000-8000-0000000000aa' } });
  const alert = panel.getByRole('alert');
  await expect(alert).toBeVisible();
  await expect(alert).toBeInViewport({ ratio: 1 });
});

/* ---------- Owner 6 Dec 18:06: F-a (reason picked), F-c (a scan value only when both readers agree) ---------- */

test('0258 F-c: read from a scan and both readers agree, "Use printed value" can be used', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({ typed: 0, scanned: 1, offered: true, readersAgree: true })));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows the right value');
  await expect(panel.getByRole('button', { name: /Use printed value/ })).toBeEnabled();
  await expect(panel.getByTestId('scan-blocked')).toHaveCount(0);
});

test('0269 (owner 22:59): six reasons in two groups, one line each; Other asks for a note; the one button follows the group', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({ value: 'LN-9999', cleaned: 'LN-9999' })));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await expect(panel.getByRole('radio')).toHaveCount(0);
  const reason = panel.getByRole('combobox', { name: /^Reason/ });
  await expect(reason).toHaveValue('');
  expect(await reason.locator('optgroup').evaluateAll((gs) => gs.map((g) => g.getAttribute('label')))).toEqual(['Use the printed value', 'Keep the case value']);
  expect(await reason.locator('option:not([disabled])').allTextContents()).toEqual([
    'Case was entered with a typo', 'Document shows the right value', 'Other… (use the printed value)',
    'Document shows an older or related value', 'Page was misread', 'Other… (keep the case value)']);
  await expect(panel.getByTestId('reason-hint')).toHaveCount(0);
  const keep = panel.getByRole('button', { name: /Keep case value/ });
  const use = panel.getByRole('button', { name: /Use printed value/ });
  // The longest reason stays on one line in the box.
  await reason.selectOption('Document shows an older or related value');
  const box = (await reason.boundingBox())!;
  expect(box.height).toBeGreaterThanOrEqual(44);
  expect(box.height).toBeLessThan(56);
  await expect(keep).toBeVisible();
  await expect(use).toHaveCount(0);
  await reason.selectOption('Case was entered with a typo');
  await expect(use).toBeVisible();
  await expect(use.locator('kbd')).toHaveText('Enter');
  await expect(keep).toHaveCount(0);
  // Other (keep): a note is asked for; the button says why until there is one.
  await reason.selectOption('Other… (keep the case value)');
  const words = panel.getByRole('textbox', { name: 'Other reason' });
  await expect(words).toBeFocused();
  await keep.click();
  await expect(panel.getByRole('alert')).toHaveText('Pick a reason first: it goes to the audit trail with your choice.');
  await words.fill('Checked with the lender');
  await expect(keep).toBeEnabled();
});

test('0269 (owner 23:03): one character off on a typed page opens with "Case was entered with a typo" and a hint; Enter uses it, sent as suggested', async ({ page }) => {
  test.slow();
  const sent: Record<string, unknown>[] = [];
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({})));
  await page.route(`**/api/v1/packages/${REVIEW_CASE.packageId}/case-field-check/decision`, async (route) => {
    sent.push(JSON.parse(route.request().postData() || '{}'));
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ kind: 'DECIDED', otherCaseId: null, resumed: true }) });
  });
  const panel = page.getByRole('complementary', { name: 'Decision' });
  const reason = panel.getByRole('combobox', { name: /^Reason/ });
  await expect(reason).toHaveValue('Case was entered with a typo');
  await expect(panel.getByTestId('reason-hint')).toHaveText('Suggested: one character differs on a typed page.');
  await expect(reason).toHaveAccessibleDescription('Suggested: one character differs on a typed page.');
  await reason.focus();
  await page.keyboard.press('Enter');
  await expect(panel.getByTestId('field-check-undo')).toContainText('Changed to LN-3002.');
  await expect.poll(() => sent.length, { timeout: 15_000 }).toBe(1);
  expect(sent[0]).toMatchObject({ choice: 'SAVE', values: { loan_number: 'LN-3002' }, reason: 'Case was entered with a typo (suggested)' });
});

test('0269 (owner 23:03): a scan the readers were not sure of opens with "Page was misread" (Keep case value); a changed pick hides the hint', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({ typed: 0, scanned: 1, offered: false, readersAgree: false })));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  const reason = panel.getByRole('combobox', { name: /^Reason/ });
  await expect(reason).toHaveValue('Page was misread');
  await expect(panel.getByTestId('reason-hint')).toHaveText('Suggested: the value was read from a scan, and the readers were not sure of it.');
  await expect(panel.getByRole('button', { name: /Keep case value/ })).toBeVisible();
  await reason.selectOption('Document shows an older or related value');
  await expect(panel.getByTestId('reason-hint')).toHaveCount(0);
});

/* ---------- Task 0268 (owner 20:57): a field required at export with no value ---------- */

const missingCheck = (values: Record<string, unknown>[], over: Record<string, unknown> = {}) => {
  const base = check({});
  return {
    ...base,
    fields: [
      { ...base.fields[0], outcome: 'MATCHES', places: [], values: [value({ value: NUMBER, cleaned: NUMBER, entered: true })] },
      { key: 'branch', label: 'Branch', type: 'TEXT', required: false, primary: false, sensitive: false, hidden: false, notPrinted: false,
        correctable: true, outcome: 'MISSING', entered: null, found: null, documentsWithValue: 0, documentsRead: 1,
        places: values.length ? [{ documentId: 'doc-1', page: 1 }] : [], values, ...over },
    ],
  };
};
async function decisions(page: Page) {
  const sent: Record<string, unknown>[] = [];
  await page.route(`**/api/v1/packages/${REVIEW_CASE.packageId}/case-field-check/decision`, async (route) => {
    sent.push(JSON.parse(route.request().postData() || '{}'));
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ kind: 'DECIDED', otherCaseId: null, resumed: true }) });
  });
  return sent;
}

test('0268: a missing field not found in the documents: "Not entered", a box to enter it, Keep refused; the value is sent after Undo', async ({ page }) => {
  test.slow();
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(missingCheck([])));
  const sent = await decisions(page);
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await expect(panel.getByRole('heading', { name: 'Branch is missing' })).toBeVisible();
  const card = panel.locator('.cf-fc-card[data-outcome="MISSING"]');
  await expect(card).toContainText('Missing');
  await expect(card.getByTestId('not-entered')).toHaveText('Not entered. Needed before export.');
  await expect(card).toContainText('Not found in the documents.');
  const line = 'This field is needed before export: enter it from the documents, or reject the case.';
  await expect(panel.getByTestId('missing-line')).toHaveText(line);
  await scan(page, '0268 missing field, not found');

  // Keep case value: there is nothing to keep.
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows an older or related value');
  await panel.getByRole('button', { name: /Keep case value/ }).click();
  await expect(panel.getByRole('alert')).toHaveText(line);
  // Use printed value with the box empty: refused, nothing sent.
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows the right value');
  await panel.getByRole('button', { name: /Use printed value/ }).click();
  await expect(panel.getByRole('alert')).toHaveText(line);
  // Entered from the documents: Enter sends it after the Undo time, with the reason.
  const box = panel.getByRole('textbox', { name: 'Branch: enter it from the documents' });
  await box.fill('NE-0042');
  await box.press('Enter');
  await expect(panel.getByTestId('field-check-undo')).toContainText('Changed to NE-0042.');
  expect(sent).toHaveLength(0);
  await expect.poll(() => sent.length, { timeout: 15_000 }).toBe(1);
  expect(sent[0]).toMatchObject({ choice: 'SAVE', values: { branch: 'NE-0042' }, reason: 'Document shows the right value' });
});

test('0268: a missing field found on a typed page: Use printed value fills it, no box', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(missingCheck([value({ value: 'NE-0042', cleaned: 'NE-0042' })])));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  const card = panel.locator('.cf-fc-card[data-outcome="MISSING"]');
  await expect(card).toContainText('NE-0042');
  await expect(card).toContainText('01-note.pdf · page 1 · typed');
  await expect(card.getByRole('textbox')).toHaveCount(0);
  await expect(panel.getByTestId('missing-line')).toHaveText('This field is needed before export: use the printed value, or reject the case.');
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows the right value');
  await panel.getByRole('button', { name: /Use printed value/ }).click();
  await expect(panel.getByTestId('field-check-undo')).toContainText('Changed to NE-0042.');
});

test('0268: a hidden (sensitive) missing field has no box; it is left to a person who may see it', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(missingCheck([], { sensitive: true, hidden: true })));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await expect(panel.locator('.cf-fc-card[data-outcome="MISSING"]').getByRole('textbox')).toHaveCount(0);
  await expect(panel.getByTestId('missing-line')).toHaveText('This field is sensitive: a person who may see sensitive values enters it. Or reject the case.');
});

/* ---------- Task 0268 part 4 (owner 11:24): several fields to decide, one at a time ---------- */

const twoToDecide = () => {
  const base = check({});
  return { ...base, fields: [base.fields[0], missingCheck([]).fields[1], base.fields[1], base.fields[2]] };
};

test('0268 part 4: two fields to decide: "Field 1 of 2", Next and Previous; Reason and the button stay in view', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(twoToDecide()));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  const steps = panel.getByRole('navigation', { name: 'Fields to decide' });
  await expect(steps.getByTestId('field-step')).toHaveText('Field 1 of 2');
  // One field to decide at a time; the fields that need nobody stay listed under it.
  await expect(panel.locator('.cf-fc-card[data-outcome="DIFFERENT"]')).toBeVisible();
  await expect(panel.locator('.cf-fc-card[data-outcome="MISSING"]')).toHaveCount(0);
  await expect(panel.locator('.cf-fc-card[data-outcome="MATCHES"]')).toBeVisible();
  await expect(steps.getByRole('button', { name: /Previous field/ })).toBeDisabled();
  await scan(page, '0268 part 4, field 1 of 2');
  await steps.getByRole('button', { name: /Next field/ }).click();
  await expect(steps.getByTestId('field-step')).toHaveText('Field 2 of 2');
  await expect(panel.locator('.cf-fc-card[data-outcome="MISSING"]')).toBeVisible();
  await expect(panel.locator('.cf-fc-card[data-outcome="DIFFERENT"]')).toHaveCount(0);
  await expect(steps.getByRole('button', { name: /Next field/ })).toBeDisabled();
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows the right value');
  for (const control of [panel.getByRole('combobox', { name: /^Reason/ }), panel.getByRole('button', { name: /Use printed value/ })]) {
    await expect(control).toBeInViewport({ ratio: 1 });
  }
  await steps.getByRole('button', { name: /Previous field/ }).click();
  await expect(steps.getByTestId('field-step')).toHaveText('Field 1 of 2');
});

test('0268 part 4: one decision for all fields; a refused Save shows the field still to enter, and what was typed stays', async ({ page }) => {
  test.slow();
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(twoToDecide()));
  const sent = await decisions(page);
  const panel = page.getByRole('complementary', { name: 'Decision' });
  const steps = panel.getByRole('navigation', { name: 'Fields to decide' });
  await panel.getByRole('combobox', { name: /^Reason/ }).selectOption('Document shows the right value');
  await panel.getByRole('button', { name: /Use printed value/ }).click();
  // Refused: the missing field is shown, nothing sent.
  await expect(steps.getByTestId('field-step')).toHaveText('Field 2 of 2');
  await expect(panel.getByRole('alert')).toContainText('enter it from the documents');
  await panel.getByRole('textbox', { name: 'Branch: enter it from the documents' }).fill('NE-0042');
  await steps.getByRole('button', { name: /Previous field/ }).click();
  await steps.getByRole('button', { name: /Next field/ }).click();
  await expect(panel.getByRole('textbox', { name: 'Branch: enter it from the documents' })).toHaveValue('NE-0042');
  await panel.getByRole('button', { name: /Use printed value/ }).click();
  await expect(panel.getByTestId('field-check-undo')).toBeVisible();
  await expect.poll(() => sent.length, { timeout: 15_000 }).toBe(1);
  expect(sent[0]).toMatchObject({ choice: 'SAVE', values: { loan_number: 'LN-3002', branch: 'NE-0042' }, reason: 'Document shows the right value' });
});

test('0268 part 4: one field to decide: no step-through', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({})));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await expect(panel.locator('.cf-fc-card')).toHaveCount(3);
  await expect(panel.getByTestId('field-steps')).toHaveCount(0);
});

/* ---------- Task 0268 part 5 (owner 11:24): another open case, said before the decision ---------- */

test('0268 part 5: the printed number of another open case is said before the decision; nothing is sent', async ({ page }) => {
  const sent = await decisions(page);
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck({ ...check({}), otherCase: 'case-other' }));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await expect(panel.getByTestId('other-case')).toHaveText(
    'LN-3002 already belongs to another open case. Documents never move from Review: keep the case value, or reject this case.');
  // Before the reason and the button, in the pinned part.
  const warn = (await panel.getByTestId('other-case').boundingBox())!;
  const reason = (await panel.getByRole('combobox', { name: /^Reason/ }).boundingBox())!;
  expect(warn.y).toBeLessThan(reason.y);
  await scan(page, '0268 part 5, another open case');
  expect(sent).toHaveLength(0);
});

test('0268 part 5: with no other open case nothing is said', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck({ ...check({}), otherCase: null }));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await expect(panel.locator('.cf-fc-card')).toHaveCount(3);
  await expect(panel.getByTestId('other-case')).toHaveCount(0);
});

