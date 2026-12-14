import { mkdirSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { test, expect, type Page } from '@playwright/test';
import { REVIEW_CASE } from './harness';
import { adminFields, answer, openAt } from './states0089';
import { scan } from './scan';
import { reviewCasesOf } from '../e2eReview';

/**
 * Task 0132: the owner's test defects D1, D2, D4, D5, D6 (queue\DEFECTS-2026-11-29.md), in light and dark (the two
 * projects of this suite) and at the iPad widths. P0132_PROOF=1 also writes the report's pictures to docs/work/0132-proof.
 */
const PROOF = process.env.P0132_PROOF ? fileURLToPath(new URL('../../../docs/work/0132-proof', import.meta.url)) : null;
async function proof(page: Page, name: string) {
  if (!PROOF) return;
  mkdirSync(PROOF, { recursive: true });
  await page.screenshot({ path: join(PROOF, `${name}-${test.info().project.name}.png`) });
}
const IPAD_PORTRAIT = { width: 820, height: 1180 };
const IPAD_LANDSCAPE = { width: 1180, height: 820 };

/* ---------- D1: a case that waits on its case field check ---------- */

const CHECK = {
  state: 'HELD', batchNumber: 1, nextStep: 'EXPORT',
  fields: [
    { key: 'loan_number', label: 'Loan number', type: 'TEXT', required: true, primary: true, sensitive: false, hidden: false, notPrinted: false,
      correctable: true, outcome: 'NOT_FOUND', entered: 'LN-3001', found: null, documentsWithValue: 0, documentsRead: 1, places: [] },
    { key: 'borrower_name', label: 'Borrower name', type: 'TEXT', required: false, primary: false, sensitive: false, hidden: false, notPrinted: false,
      correctable: true, outcome: 'MATCHES', entered: 'Maria Alvarez', found: null, documentsWithValue: 1, documentsRead: 1, places: [] },
  ],
  documents: [{ documentId: 'doc-1', fileName: 'Closing_Disclosure.pdf', pageCount: 1 }],
};
const heldCheck = (p: Page) => Promise.all([
  answer(p, '/review-items', { totalItems: 0, items: [], autoRedactThreshold: 0.8 }),
  answer(p, '/review-items?*', { totalItems: 0, items: [], autoRedactThreshold: 0.8 }),
  answer(p, '/review-cases', reviewCasesOf([], [REVIEW_CASE.packageId])),
  answer(p, '/case-field-checks/held', [REVIEW_CASE.packageId]),
  answer(p, `/packages/${REVIEW_CASE.packageId}/case-field-check`, CHECK),
]);

test('0132 D1: the case panel says which case field waits, and opens Review on that check', async ({ page }) => {
  await openAt(page, 'processor', `/case/${REVIEW_CASE.packageId}`, heldCheck);
  const panel = page.getByRole('complementary', { name: 'Case panel' });
  const next = panel.getByRole('region', { name: 'Next step' });
  await expect(next).toContainText("Loan number doesn't match the documents");
  await expect(next).not.toContainText('No open findings');
  await expect(page.locator('a.cf-case', { hasText: 'LN-3001' }).locator('.cf-case-stage')).toHaveText('Field check');
  await scan(page, '0132 case panel: field check waits');
  await proof(page, 'd1-case-panel');

  const button = next.getByRole('link', { name: 'Open the case field check' });
  await expect(button).toHaveAttribute('href', `/review?case=${REVIEW_CASE.packageId}`);
  await button.click();
  await expect(page).toHaveURL(new RegExp(`/review\\?case=${REVIEW_CASE.packageId}`));
  // Task 0258 (U4): the right panel names the field that doesn't match.
  await expect(page.getByRole('heading', { name: "Loan number doesn't match" })).toBeVisible();
  // A processor can't change case fields: the line names the place, without a link.
  await expect(page.getByTestId('field-check-how-to-stop')).toHaveText("To stop checking a field, turn off 'Checked in documents' for it in Business Admin.");
  await expect(page.getByTestId('field-check-how-to-stop').getByRole('link')).toHaveCount(0);
  await proof(page, 'd1-review-line');
});

/* ---------- D2: no "AI fills in" switch ---------- */

test('0132 D2: Case fields has no "AI fills in" switch, in the table or the editor', async ({ page }) => {
  await adminFields(page);
  const card = page.getByRole('region', { name: 'Case fields' });
  await expect(card.getByRole('columnheader', { name: 'AI fills in' })).toHaveCount(0);
  await expect(page.getByText('AI fills in')).toHaveCount(0);
  await card.getByRole('button', { name: /^Edit / }).first().click();
  const editor = page.getByRole('dialog');
  await expect(editor.getByRole('button', { name: 'Apply to list' })).toBeVisible();
  await expect(editor.getByText('AI fills in')).toHaveCount(0);
});

/* ---------- D4: leaving with unsaved changes asks first ---------- */

async function changeAField(page: Page) {
  const card = page.getByRole('region', { name: 'Case fields' });
  await card.getByRole('checkbox', { name: /searchable$/ }).last().click();
  await expect(card.getByText(/^Unsaved changes: nothing is saved/)).toBeVisible();
  return card;
}
const leaveTo = (page: Page) => page.getByRole('navigation', { name: 'Administration areas' }).getByRole('link', { name: /Redaction/ }).click();

test('0132 D4: leaving Case fields with unsaved changes asks Save / Discard / Stay', async ({ page }) => {
  const saves: unknown[] = [];
  await adminFields(page);
  await page.route((url) => url.pathname === '/api/v1/business-admin/identifiers', async (route) => {
    saves.push(route.request().postDataJSON());
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({}) });
  });
  await changeAField(page);
  await proof(page, 'd4-unsaved-bar');

  // Stay: nothing changes, the change is still there.
  await leaveTo(page);
  const ask = page.getByRole('alertdialog', { name: 'You have unsaved changes' });
  await expect(ask).toBeVisible();
  await expect(ask.getByRole('button')).toHaveText(['Stay', 'Discard changes', 'Save and leave']);
  await scan(page, '0132 leave with unsaved changes');
  await proof(page, 'd4-leave-question');
  await ask.getByRole('button', { name: 'Stay' }).click();
  await expect(ask).toBeHidden();
  await expect(page).toHaveURL(/\/admin\/fields$/);
  await expect(page.getByRole('region', { name: 'Case fields' }).getByText(/^Unsaved changes: nothing is saved/)).toBeVisible();

  // Save and leave: the card's own save runs, then the other area opens.
  await leaveTo(page);
  await ask.getByRole('button', { name: 'Save and leave' }).click();
  await expect(page).toHaveURL(/\/admin\/policy$/);
  expect(saves).toHaveLength(1);
});

test('0132 D4: Discard leaves without saving; with nothing changed nothing is asked', async ({ page }) => {
  const saves: unknown[] = [];
  await adminFields(page);
  await page.route((url) => url.pathname === '/api/v1/business-admin/identifiers', async (route) => {
    saves.push(route.request().postDataJSON());
    await route.fulfill({ status: 200, contentType: 'application/json', body: '{}' });
  });
  await changeAField(page);
  await leaveTo(page);
  await page.getByRole('alertdialog', { name: 'You have unsaved changes' }).getByRole('button', { name: 'Discard changes' }).click();
  await expect(page).toHaveURL(/\/admin\/policy$/);
  expect(saves).toHaveLength(0);

  // Back on Case fields: the stored fields again, and leaving asks nothing.
  await page.getByRole('navigation', { name: 'Administration areas' }).getByRole('link', { name: /Case fields/ }).click();
  await expect(page).toHaveURL(/\/admin\/fields$/);
  await leaveTo(page);
  await expect(page).toHaveURL(/\/admin\/policy$/);
  await expect(page.getByRole('alertdialog')).toHaveCount(0);
});

test('0132 D4: a save that fails keeps the person on the screen with the change', async ({ page }) => {
  await adminFields(page);
  await answer(page, '/business-admin/identifiers', { message: 'Setting not valid', code: 'LV-CFG-001' }, 400);
  await changeAField(page);
  await leaveTo(page);
  const ask = page.getByRole('alertdialog', { name: 'You have unsaved changes' });
  await ask.getByRole('button', { name: 'Save and leave' }).click();
  await expect(ask.getByRole('alert')).toHaveText('The changes could not be saved. They are still on the screen.');
  await expect(page).toHaveURL(/\/admin\/fields$/);
});

test('0132 D4: saving another card keeps the unsaved changes of Case fields', async ({ page }) => {
  // The server answers a save with the whole configuration (a new object, same case fields): the stand-in answers with
  // the configuration the page loaded.
  let configuration: unknown = null;
  page.on('response', async (res) => {
    if (new URL(res.url()).pathname === '/api/v1/business-admin/configuration' && res.request().method() === 'GET') configuration = await res.json();
  });
  await adminFields(page);
  await expect.poll(() => configuration !== null).toBe(true);
  await page.route((url) => url.pathname === '/api/v1/business-admin/dashboard-columns', (route) => {
    // The saved columns as sent, in a new configuration object; the case fields are the same as loaded.
    const sent = (route.request().postDataJSON() as { columns: { key: string; allowed: boolean; defaultVisible: boolean }[] }).columns;
    const config = configuration as { dashboardColumns: { key: string }[] };
    const next = { ...config, dashboardColumns: config.dashboardColumns.map((c) => ({ ...c, ...sent.find((s) => s.key === c.key) })) };
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(next) });
  });
  await changeAField(page);
  const fields = page.locator('section.cf-ad-card[aria-label="Case fields"]');
  const columns = page.locator('section.cf-ad-card[aria-label="Columns on Cases"]');
  await columns.getByRole('switch', { name: 'Default' }).last().click();
  await columns.getByRole('button', { name: 'Save changes' }).click();
  await expect(page.getByText('Columns on Cases saved.')).toBeVisible();
  await expect(columns.getByText(/^Unsaved changes/)).toHaveCount(0);
  await expect(fields.getByText(/^Unsaved changes: nothing is saved/)).toBeVisible();
  await expect(fields.getByRole('button', { name: 'Save changes' })).toBeEnabled();
});

/* ---------- D5 and D6: the Cases list ---------- */

const minsAgo = (m: number) => new Date(Date.now() - m * 60_000).toISOString();
const caseRow = (n: number, contract: string, member: string) => ({
  ...REVIEW_CASE, packageId: `c9c9c9c9-0000-4000-8000-${String(9100 + n).padStart(12, '0')}`, packageType: 'WATCHED_FOLDER',
  createdAt: minsAgo(120 + n), updatedAt: minsAgo(10 + n), uploadedAt: minsAgo(115 + n),
  businessIdentifiers: [
    { key: 'contract_number', label: 'Contract Number', value: contract, primary: true, searchable: true, displayable: true, displayOrder: 1 },
    { key: 'member_number', label: 'Member Number', value: member, primary: false, searchable: true, displayable: true, displayOrder: 2 },
    { key: 'service_entity', label: 'Service Entity', value: '000', primary: false, searchable: false, displayable: true, displayOrder: 3 },
  ],
});
const CASES = [caseRow(1, '003712600805', '00010325966'), caseRow(2, '000400000001', '00010325967'), caseRow(3, '610008893969', '39751153737')];
const OPTIONS = { sorts: ['received', 'waitingLongest', 'priority'], columns: ['member_number', 'service_entity', 'received', 'uploaded', 'source'] };
const ALL_COLUMNS = ['member_number', 'service_entity', 'received', 'uploaded', 'source'];

async function cases(page: Page, density: 'compact' | 'comfortable') {
  await openAt(page, 'processor', '/', (p) => Promise.all([
    answer(p, '/packages', CASES),
    answer(p, '/me/case-view', { settings: { sort: 'received', order: 'asc', columns: ALL_COLUMNS, density }, options: OPTIONS }),
  ]));
  await expect(page.locator('a.cf-case')).toHaveCount(CASES.length);
}

/** No contract number is cut: its text fits its box, and its box fits its cell. */
async function expectIdsWhole(page: Page) {
  const cut = await page.locator('a.cf-case').evaluateAll((rows) => rows.flatMap((row) => {
    const id = row.querySelector('.cf-case-primary') as HTMLElement;
    const cell = row.querySelector('.cf-case-id') as HTMLElement;
    const a = id.getBoundingClientRect(); const b = cell.getBoundingClientRect();
    return id.scrollWidth > id.clientWidth + 1 || a.right > b.right + 1 ? [id.textContent] : [];
  }));
  expect(cut).toEqual([]);
}

for (const [label, size] of [['desktop', { width: 1440, height: 900 }], ['1280', { width: 1280, height: 800 }], ['iPad landscape', IPAD_LANDSCAPE], ['iPad portrait', IPAD_PORTRAIT]] as const) {
  for (const density of ['comfortable', 'compact'] as const) {
    test(`0132 D6: ${label}, ${density}: the contract number is whole and each ticked column is its own column`, async ({ page }) => {
      await page.setViewportSize(size);
      await cases(page, density);
      await expectIdsWhole(page);
      const row = page.locator('a.cf-case', { hasText: '003712600805' });
      // Member Number, Service Entity, Received and Uploaded each in a cell of their own, in that order.
      await expect(row.locator('.cf-case-col')).toHaveCount(4);
      // The row really uses the list's template: the ID column is as wide as a 12-digit ID (caseColumns.ts), not the
      // old fixed 220 px, and Member Number starts where it ends.
      const idBox = (await row.locator('.cf-case-id').boundingBox())!;
      expect(Math.round(idBox.width)).toBe(122);
      const memberBox = (await row.locator('.cf-case-col[data-col="member_number"]').boundingBox())!;
      expect(Math.abs(memberBox.x - (idBox.x + idBox.width))).toBeLessThanOrEqual(1);
      const order = await row.locator('.cf-case-col').evaluateAll((cells) => cells.map((c) => (c as HTMLElement).dataset.col));
      expect(order).toEqual(['member_number', 'service_entity', 'received', 'uploaded']);
      await expect(row.locator('.cf-case-col[data-col="member_number"]')).toContainText('00010325966');
      await expect(row.locator('.cf-case-col[data-col="service_entity"]')).toContainText('000');
      await expect(row.locator('.cf-case-col[data-col="received"]')).toBeVisible();
      await expect(row.locator('.cf-case-col[data-col="uploaded"]')).toBeVisible();
      await expect(row.locator('.cf-case-col[data-col="member_number"]')).toHaveAttribute('title', 'Member Number: 00010325966');
      // The columns line up from row to row.
      const lefts = await page.locator('.cf-case-col[data-col="member_number"]').evaluateAll((cells) => cells.map((c) => Math.round(c.getBoundingClientRect().left)));
      expect(new Set(lefts).size).toBe(1);
      // Where the window has room (everything but iPad portrait), no ticked column is cut: each value fits its cell.
      if (size.width >= 1024) {
        const cutCols = await page.locator('a.cf-case').evaluateAll((rows) => rows.flatMap((r) =>
          [...r.querySelectorAll<HTMLElement>('.cf-case-col, .cf-case-source')]
            .filter((c) => c.offsetParent !== null && c.scrollWidth > c.clientWidth + 1)
            .map((c) => `${c.dataset.col ?? 'source'}: ${c.textContent}`)));
        expect(cutCols).toEqual([]);
        await expect(row.locator('.cf-case-source')).toHaveText('Watched Folder');
      }
      // Compact only makes rows shorter: the same cells are shown.
      if (density === 'compact') expect((await row.boundingBox())!.height).toBeLessThan(56);
      await proof(page, `d6-${label.replace(' ', '-')}-${density}`);
    });
  }
}

test('0132 D6: below 768 px the chosen columns go back under the contract number', async ({ page }) => {
  await page.setViewportSize({ width: 700, height: 900 });
  await cases(page, 'comfortable');
  await expectIdsWhole(page);
  const row = page.locator('a.cf-case', { hasText: '003712600805' });
  await expect(row.locator('.cf-case-col').first()).toBeHidden();
  await expect(row.locator('.cf-case-secondary')).toContainText('00010325966');
});

for (const [label, size] of [['desktop', { width: 1440, height: 900 }], ['iPad portrait', IPAD_PORTRAIT]] as const) {
  test(`0132 D5: ${label}: the View menu has one option per line, control then label, all left-aligned`, async ({ page }) => {
    await page.setViewportSize(size);
    await cases(page, 'comfortable');
    await page.getByTestId('case-view-button').click();
    const menu = page.getByTestId('case-view-menu');
    await expect(menu).toBeVisible();
    const lines = await menu.locator('.cf-view-choice').evaluateAll((labels) => labels.map((l) => {
      const input = l.querySelector('input')!.getBoundingClientRect();
      // The label's own words: each line of text is one rectangle per text node, so two tops mean it wrapped.
      const text = [...l.childNodes].filter((n) => n.nodeType === Node.TEXT_NODE && n.textContent!.trim()).flatMap((n) => {
        const range = document.createRange();
        range.selectNodeContents(n);
        return [...range.getClientRects()].filter((r) => r.width > 0);
      });
      return { inputLeft: Math.round(input.left), inputWidth: Math.round(input.width),
        textLeft: Math.round(Math.min(...text.map((r) => r.left))), inputRight: Math.round(input.right),
        lines: new Set(text.map((r) => Math.round(r.top))).size };
    }));
    expect(lines.length).toBeGreaterThan(8);
    expect(new Set(lines.map((l) => l.inputLeft)).size, 'every control starts at the same place').toBe(1);
    for (const l of lines) {
      expect(l.inputWidth).toBeLessThanOrEqual(20);
      expect(l.lines, 'the label stays on one line').toBe(1);
      // The label starts right after its control (the gap is 8 px), not pushed to the right.
      expect(l.textLeft - l.inputRight).toBeLessThanOrEqual(12);
    }
    const box = (await menu.boundingBox())!;
    expect(box.x).toBeGreaterThanOrEqual(0);
    expect(box.x + box.width).toBeLessThanOrEqual(size.width);
    await scan(page, `0132 view menu ${label}`);
    await proof(page, `d5-view-menu-${label.replace(' ', '-')}`);
  });
}
