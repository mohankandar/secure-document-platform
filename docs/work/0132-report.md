# Report 0132: owner-test screen defects D1, D2, D4, D5, D6

Date: 2026-11-30
Branch: `feature/0132-owner-test-screens`, from `next` at `82ef979` (0134 code maps in), latest `next` (`451791b`: 0130, 0131, 0135, 0136) merged in. Round 5.
Outcome: **DONE** (frontend only). Task: `docs/work/0132-task.md`. Background: `queue\DEFECTS-2026-11-29.md`.

Plan check (owner rule 2026-11-29 17:35): written in `QUEUE-B.md` before coding.

## What changed

**D1: a case that waits on its case field check says so.**
- The case panel reads the list of held field checks. When this case is held, the next-step box names the fields ("Loan number doesn't match the documents"; the count when there are 3 or more, never a value) and has the button **Open the case field check**, which opens Review on that case (`/review?case=<id>`, where Review already shows the check). When findings are open too, the box says the findings come first, then the field check.
- The Cases list shows **Field check** instead of "Review" for a case that waits only on its field check (one request for the whole list).
- Review's field check has the owner's line: "To stop checking a field, turn off 'Printed in documents' for it in Business Admin." For a person who may edit fields, "Business Admin" links to Case fields.
- Files: `CaseDrawer.tsx`, `Desk.tsx`, `Review.tsx`, `fieldCheckRules.ts`.

**D2: "AI fills in" removed** from the field editor and the fields table (`admin/FieldsArea.tsx`). The stored value (`extractable`) stays in the draft and is sent back unchanged on save, so nothing stored changes. The training guide line that named it is updated. **Backlog (V2): AI value suggestions.**

**D4: leaving unsaved changes asks first.**
- One dialog, "You have unsaved changes", with **Save and leave / Discard changes / Stay** (`LeaveGuard.tsx`). It is used for in-app links (sidebar, Cases, Review, the command palette), sign-out, and the test-role switch. The entity switch keeps its own question. Closing or reloading the tab gets the browser's own question.
- "Save and leave" is offered only when every card with changes can save. A save that fails keeps the person on the screen with the change and says so.
- The editor's button is now **Apply to list**. Under a card with changes there is the line "Unsaved changes: nothing is saved until you choose Save changes."
- Found while doing it: saving **another** Admin card reset the Case fields draft, so the change was lost without any question. The draft now resets only when its stored content really changes (`admin/shared.tsx`).
- Other Admin cards: every card built on `SettingsCard` gets the same guard. Only Case fields has an Apply-then-Save editor. Storage's "Apply" saves at once, and Audit's "Apply filters" is a filter, so those two are unchanged.
- Files: `api/pendingWork.ts`, `unsavedWork.ts`, `LeaveGuard.tsx`, `CaseFileApp.tsx`, `CommandPalette.tsx`, `admin/shared.tsx`, `admin/admin.css`, `admin/FieldsArea.tsx`.

**D5: View menu, one option per line.** Cause: the global `input { width: 100% }` rule in `index.css` also sized the menu's radios and checkboxes, so each control pushed its label right and the labels wrapped. Now the controls are 16 px and never grow, the labels don't wrap, and the panel is as wide as its longest line (at least 240 px). Fixed in `studio.css`.

**D6: the contract number is never cut; one column per ticked field.**
- Every row uses one grid template set on the list (`caseColumns.ts`), so the columns line up from row to row.
- The main ID column is as wide as the longest main ID on the list and never shrinks.
- Member Number, Service Entity, Received and Uploaded each get their own column, in the View menu's order. Each column is as wide as its widest value, measured in the real font (canvas text metrics, measured again once the web fonts have loaded). These columns give way first, down to 56 px, and show "â€¦" with the full value on hover only when the window really is too narrow.
- The Source slot stays 90 px as before and grows when a ticked Source value needs more. An unknown source type is shown in words, as the case panel shows it.
- Below 768 px the chosen columns go back under the ID as one line, as before.
- Compact only makes rows shorter.
- Files: `Desk.tsx`, `caseColumns.ts`, `studio.css`.

## Proof

Commands from `frontend/securedoc-ui`, with `LV_E2E_PORT_BASE=15275`:

| Command | Result |
|---|---|
| `npm run build` (tsc + vite) | passed |
| `npm run test:standalone` on the merged branch (before the D6 width fix below) | auth 10, vocabulary 276, ui-framework 8, oidc-signin 237, tablet 110, a11y 450: **all passed, 0 failed** |
| `npm run test:standalone` after the D6 width fix | build passed; auth 10, vocabulary 278, ui-framework 8, oidc-signin 237 passed; tablet **1 failed**, 109 passed (see below); a11y not reached (the chain stops at the first failure) |
| that tablet test alone, `--repeat-each=8` (all 5 iPad setups) | 40 passed |
| `npm run test:tablet` again | 110 passed |
| `npm run test:a11y` | 450 passed |
| `P0132_PROOF=1 npx playwright test --config playwright.a11y.config.ts -g "0132 D"` | 34 passed; writes the pictures below |

New tests:
- `src/studio/caseColumns.test.ts` (6, in `test:vocabulary`): View menu order; the ID track never shrinks; other columns give way to a minimum; the Source slot; widths from the measure (the estimate is generous enough for 13 px digits); a template for each width.
- `src/studio/fieldCheckRules.test.ts`: D1 heading names fields, never a value; the owner's "how to stop" line.
- `e2e-a11y/screens0132.spec.ts` (17 tests Ã— light and dark):
  - D1: case panel and Review line.
  - D2: no switch in the table or the editor.
  - D4: Stay, Save and leave, Discard, nothing asked when nothing changed, failed save, and another card's save keeps the draft.
  - D5: desktop and iPad portrait: one line per option, control then label, left-aligned.
  - D6: 1440, 1280, iPad landscape and iPad portrait, comfortable and compact. The ID is whole and 122 px for 12 digits, the columns line up and are in order, and from 1024 px no ticked column or Source value is cut. Below 768 px the columns go back under the ID.

Tests changed (say so, per the rules):
- `e2e-a11y/keyboard0089.spec.ts`: tabs to **"Apply to list"** (the renamed button) instead of "Apply".
- `e2e-oidc/adminBusiness.spec.ts`: the fields table's column list no longer has "AI fills in".

Found during proof and fixed:
- The first screenshots showed Member Number, Service Entity and Source cut ("397511537â€¦", "0â€¦", "WATCHEDâ€¦") at 1440 px with free space on the row. The widths had been estimated at 7.6 px per character, which is too narrow for 13 px digits, and Source sat in its fixed 90 px slot. Widths are now measured in the real font, and the test checks that nothing is cut from 1024 px.
- `screens0132.spec.ts` used `__dirname`, which does not exist in this ES-module project, so the screenshot mode failed to load. It now uses `import.meta.url`.

The one tablet failure: `e2e-tablet/tablet.spec.ts:645` "Waiting for you (Supervisor)" at iPad 820Ã—1180. After a tap on the sidebar link, the page was still "waiting for navigation to finish" when the 15 s wait ran out. It is not caused by this change: the leave guard returns at once when nothing is unsaved (`LeaveGuard.tsx:59`), and nothing is unsaved in that test. It passed 40 of 40 times alone and in the full tablet re-run. I'm noting it here as a test that fails at random under load; not changed. Registered as **LV-231** (low, OPEN) in `docs/architecture/maps/REGISTER.md` (owner, 2026-11-30).

Earlier full run (before merging `next`): 15 failures were Playwright workers that exited with Windows code 0xC0000142 (a process that could not start, machine under load); 1 was the renamed button (above); 1 was my own D4 test (fixed). The run above is clean.

## Screenshots (`docs/work/0132-proof/`, light and dark)

- D1: `d1-case-panel-*.png`, `d1-review-line-*.png`
- D4: `d4-unsaved-bar-*.png`, `d4-leave-question-*.png`
- D5: `d5-view-menu-desktop-*.png`, `d5-view-menu-iPad-portrait-*.png`
- D6: `d6-{desktop,1280,iPad-landscape,iPad-portrait}-{comfortable,compact}-*.png`

## Maps

Updated in the same commits (CLAUDE.md map rule): 13a (case row, field check, View menu, leave guard), 13b (Admin cards: F6a, F6, F7, S1/S2), 08 (field editor), REGISTER (LV-034, 035, 053, 085, 165 set to FIXED with what remains), CLEANUP CL-117. References moved with the code; check: 6,448 references, 0 broken. The map had named the wrong cause for D5 (it named the menu's own width); corrected.

## Still open (not in this task)

- The Review badge in the navigation still counts findings only, so a case that waits only on its field check is not counted there (part of LV-034).
- Sheets (side panels) close without a "discard?" question.
- The browser's Back button is not guarded. With `<BrowserRouter>` there is no `useBlocker`, and the plan's `popstate` re-push was left out because it fights the browser history. Moving to a data router would change `main.tsx` and the shell.
- The role-switch guard has no browser test: that menu exists only in local mode.

## Frozen area

This changes the look of the Case File screens (D4 line and dialog, D5, D6). These are the owner's own requested changes (task 0132), so I treated them as asked.

No other product's name or behaviour in code.
