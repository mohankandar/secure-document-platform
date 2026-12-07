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

  // The buttons unlock once a reason is picked (F-a).
  const use = panel.getByRole('button', { name: /Use printed value/ });
  const keep = panel.getByRole('button', { name: /Keep case value/ });
  await expect(use).toBeDisabled();
  await expect(keep).toBeDisabled();
  await panel.getByRole('radio', { name: 'Document shows the right value' }).check();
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

test('0258 U8 / F-c: read from a scan and the readers disagree (or have not said), "Use printed value" stays off and says why', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({ typed: 0, scanned: 1, offered: false })));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  await panel.getByRole('radio', { name: 'Document shows the right value' }).check();
  const use = panel.getByRole('button', { name: /Use printed value/ });
  const why = 'The readers disagree on this value. Check the page, or keep the case value.';
  await expect(use).toBeDisabled();
  await expect(use).toHaveAttribute('title', why);
  await expect(panel.getByTestId('scan-blocked')).toHaveText(why);
  await expect(use).toHaveAccessibleDescription(why);
  await expect(panel.locator('.cf-fc-card').first()).toContainText('01-note.pdf · page 1 · scan');
  await expect(panel.getByRole('button', { name: /Keep case value/ })).toBeEnabled();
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
  for (const control of [panel.getByRole('group', { name: /Reason/ }), panel.getByRole('button', { name: /Use printed value/ }), panel.getByRole('button', { name: /Keep case value/ })]) {
    await expect(control).toBeInViewport({ ratio: 1 });
  }
  const cards = panel.locator('.cf-fc-cards');
  expect(await cards.evaluate((el) => el.scrollHeight > el.clientHeight + 1)).toBe(true);
  // The buttons sit below the cards.
  const cardsBottom = (await cards.boundingBox())!;
  const keep = (await panel.getByRole('button', { name: /Keep case value/ }).boundingBox())!;
  expect(keep.y).toBeGreaterThan(cardsBottom.y + cardsBottom.height - 1);
});

test('0258 V3: Keep case number is an outlined button, like Keep visible', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({})));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  const keep = panel.getByRole('button', { name: /Keep case value/ });
  await panel.getByRole('radio', { name: 'Document shows the right value' }).check();
  await expect(keep).toBeEnabled();
  const look = await keep.evaluate((el) => {
    const s = getComputedStyle(el);
    const probe = document.createElement('span');
    el.closest('.cf')!.appendChild(probe);
    probe.style.color = 'var(--cf-control-line)';
    const line = getComputedStyle(probe).color;
    probe.style.color = 'var(--cf-surface)';
    const surface = getComputedStyle(probe).color;
    probe.remove();
    return { border: s.borderTopColor, width: s.borderTopWidth, style: s.borderTopStyle, background: s.backgroundColor, line, surface, height: el.getBoundingClientRect().height };
  });
  expect(look.style).toBe('solid');
  expect(look.width).toBe('1px');
  expect(look.border).toBe(look.line);
  expect(look.background).toBe(look.surface);
  expect(look.height).toBeGreaterThanOrEqual(44);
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
  await panel.getByRole('radio', { name: 'Document shows the right value' }).check();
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
  // While it waits, nothing else can be decided.
  await expect(panel.getByRole('button', { name: /Use printed value/ })).toBeDisabled();
  await expect(panel.getByRole('button', { name: /Keep case value/ })).toBeDisabled();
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
  // Above the buttons, so it is never under the fold.
  const box = (await alert.boundingBox())!;
  const keep = (await panel.getByRole('button', { name: /Keep case value/ }).boundingBox())!;
  expect(box.y).toBeLessThan(keep.y);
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
  await panel.getByRole('radio', { name: 'Document shows the right value' }).check();
  await expect(panel.getByRole('button', { name: /Use printed value/ })).toBeEnabled();
  await expect(panel.getByTestId('scan-blocked')).toHaveCount(0);
});

test('0258 F-a: the reason is one of four; Other asks for a few words before the buttons unlock', async ({ page }) => {
  await openAt(page, 'processor', `/review?case=${REVIEW_CASE.packageId}`, heldCheck(check({})));
  const panel = page.getByRole('complementary', { name: 'Decision' });
  const reasons = panel.getByRole('group', { name: /Reason/ }).getByRole('radio');
  await expect(reasons).toHaveCount(4);
  const keep = panel.getByRole('button', { name: /Keep case value/ });
  await expect(keep).toBeDisabled();
  await panel.getByRole('radio', { name: 'Other…' }).check();
  await expect(keep).toBeDisabled();
  const words = panel.getByRole('textbox', { name: 'Other reason' });
  await expect(words).toBeFocused();
  await words.fill('Checked with the lender');
  await expect(keep).toBeEnabled();
  for (const r of await reasons.all()) expect((await r.locator('xpath=..').boundingBox())!.height).toBeGreaterThanOrEqual(44);
});
