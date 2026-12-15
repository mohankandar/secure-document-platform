# Report 0258: round 10 Review UI (U1–U8) and the Review safety rule

Date: 2026-12-06
Task: design chat 11:37 (QUEUE-C), frozen `studio` area approved for exactly U1–U8 and the safety rule. Plan posted 11:39, approved 11:53 (help lines left out; tests named; "Redact the remaining N" with no confirmation).
Designs: canvas `2cc7c6ea` artboards `ReviewR10Findings`, `ReviewR10FieldCheck`; canvas `0ac6c1d0` artboard `Main` (owner 11:24: build the field check as drawn).
Three parts, one PR each. Part 1: branch `feature/0258-review-r10` from `next` `7d788ffa`. Part 2: `feature/0258b-review-r10-page`, from part 1.

## Part 1: lists and words (U1, U3, U4, U8)

**U1, Needs you** (`Desk.tsx`, `words.ts`): open by default; folds from its heading line and keeps its count; empty, one line "Needs you: 0, all clear" (no empty card). In progress and Exported today start folded, as before.

**U3, Review list** (`Review.tsx`, `reviewRules.ts`): the open case's own row is the header (number in bold, Urgent, counts), with no grey line repeating its fields; page rows indented, named without the case number ("04-card-auth.pdf · page 1", the count at the row's end, the full name on hover) (`shortFileName`). The member number and the other case fields now head the page view (`CaseHeader`). The finding rows under each page stay until part 2 (U2 moves them to the right panel).

**U4, field check, as drawn on `0ac6c1d0` Main** (`FieldCheck.tsx`, `fieldCheckRules.ts`, `Review.tsx`, `RejectCase.tsx`, `studio.css`):
- 1: list row is the case header, one row "Contract number doesn't match"; no grey repeat, no "Case field check / before export" card.
- 2: the same words everywhere: "1 finding", "1 field check", "11 findings · 7 field checks need a decision" (`caseCounts`, `reviewHeadline`).
- 3, 13: no table and no repeated explanation; the place is said once.
- 4, 8: actions only in the right panel: field cards, Reason, then Use printed number (R) / Keep case number (V), locked until a reason is typed. "Use this value" is gone.
- 5: one line per place, "note.pdf · page 1 · typed", normal colour (`foundWhere`).
- 6: "Entered by the user"; each label beside its value.
- 7, 9: every value boxed alike, wide enough for its whole length; a note on its own line.
- 11: page title "01-note.pdf · page 1 of 1", full name on hover (`pageCaption`).
- 12: the Reject row above the columns is gone, so list, page and panel start level (checked in the browser test).
- 14: titles in sentence case ("Contract number doesn't match").
- 15: "Reject case…" is a small red link at the panel's foot with its confirmation, on both Review pages.
- 10 (opens zoomed to the value) is part 3 (U5), with the rest of the viewer.

**U8** (`printedBlockedByScan`): when Use printed number is off because the only printed value was read from a scan, the button carries one line under it and the same hover tip: "Read from a scan, so it can't replace the case number. Check the page, or keep the case number." The rule is unchanged: a scan-read value is never offered (`offeredValues`).

**Changed on purpose:**
- Typing a different value into a case field from Review is gone (as drawn: no inputs). Use printed number takes the offered printed values and asks first, as before.
- The reason is no longer filled in for the person: both buttons stay locked until they type one.
- Removed as unused: `resultLabel`, `agreementLine`, `notOfferedWhy`, `correctedReason`, `keptReason`, `fieldHint`, `nextStepLine`, `fieldCheckItem`, `pageCount` and their tests.
- Hardening: a marks answer that is not a list draws nothing (it crashed the page before); a review item with no file name no longer crashes the list (found by `caseRows.spec.ts` during this task); the Reject link has a 44 px tap area.

**Tests changed (named):**
- `reviewRules.test.ts`: header and count words; `pageCount` lines removed.
- `fieldCheckRules.test.ts`: tests of the removed functions removed; the caption no longer says "Redacted copy".
- `e2e-oidc/review.spec.ts` (0186 list test): the case header replaces the grey title line; the count stands at the row's end, on the same line (it was on its own line); "2 findings" for "2 items".
- `e2e-a11y/screens0148.spec.ts`: "4 findings · 1 field check need a decision".
- `e2e-a11y/screens0132.spec.ts`: the panel heading "Loan number doesn't match".

**Tests added:**
- `reviewRules.test.ts`: the same words everywhere; short file names, including no file name.
- `fieldCheckRules.test.ts`: the panel title, the one-line place, U8's rule and words.
- `e2e-a11y/screens0258.spec.ts` (light and dark):
  - Needs you folds and keeps its count, and its empty line;
  - the field check as drawn, with an axe scan;
  - the columns start level;
  - U8 on the button.

## Proof (part 1)
All commands run from `frontend/securedoc-ui`. Worktree `lv-c-base`, after `npm ci` (lock file unchanged).
- `npm run test:standalone` (`LV_E2E_PORT_BASE=15375`):
  - test:auth 10 pass, test:ui-framework 8 pass;
  - test:oidc-signin: 241 passed, 1 failed (`caseRows.spec.ts` "Review has Reject case": the crash on an item without a file name). Fixed, then `caseRows.spec.ts` + `review.spec.ts`: 34 passed.
- `npm run test:tablet`: 105 passed, 5 failed: the new Reject link was under the 44 px tap size (`smallControls`). Given a 44 px tap area, then 110 passed.
- `npm run test:a11y`: 464 passed, 2 failed: keyboard0089 "Reject from Review" (the Tab helper reads the text, and the link's "…" made it "Reject case…"). The dots are now drawn in CSS and never read out. Then `keyboard0089`, `screens0258`, `states0089`: 200 passed.
- Reruns after the last change: tablet "Review": 15 passed; `caseRows.spec.ts` + `review.spec.ts`: 34 passed; test:auth 10, test:vocabulary 290, test:ui-framework 8 (with `tsc --noEmit`): 0 failed.

**Map:** `13a-frontend-cases.md` (F2 groups, F6 1–4 and 8, F6b, Features, Tests). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No schema change, no migration, no dependency. No other product's name or behaviour in code.

## Part 2: the page step-through, box tools and the safety rule (U2, U6, U7, owner 09:06)

**U2** (`Review.tsx`, `reviewRules.ts`):
- The left list has one row per page (no finding rows); the current page's row holds the focus.
- The page's findings are numbered top to bottom, then left to right, a finding with no place last (`numberMarks`; a tie keeps its order by id). On the page: the current one bright with its number, the other open ones dashed with theirs (a click opens one), the decided ones dark with ✓ or grey "kept".
- The right panel steps through the page: "Page 1 · finding 2 of 4"; Redact (R) / Keep visible (V); each decision moves to the next open finding by number, then to the next page.
- Under the buttons, "On this page": every finding of the page with its number, kind, masked value and state (now, open, ✓ redacted, kept); a click opens an open one.
- "Redact the remaining N on this page" (2 or more placed values open): one call, no question (approved 11:53); each value audited on its own, as before. Only a page with a page check still asks for its tick first.
- No Finish button and no F key: nothing defaults to Keep. A page whose last finding is decided closes by itself, as before.

**U6:** the yellow box has 8 handles (edges and corners resize it; the middle moves it). Redact sends exactly the adjusted box; no extra click or popup. The audit row for a moved box gives its position only, never the value ("Box adjusted during focused review: page=1, left=…, top=…, width=…, height=…").

**U7:** the page shows a dark crosshair with a thin white outline; no hint text.

**Safety rule (owner 6 Dec 09:06):** a finding the AI couldn't place has no one-click Keep visible. The button and V wait for the tick "I checked, there is no <kind> here" (or the reviewer draws a box and redacts). The backend refuses the dismiss without the tick (LV-REV-004, fail closed), on both review routes; with it, the `FINDING_DISMISSED` audit row says "checked, no value of this type on the page" with the kind, under the reviewer's name. No schema change (the audit action already exists).

**Hardening found by the tests:** a page row read "page 14" (name and count ran together; a space added); two findings at the same place could swap numbers after a decision (ties now by id); another value's tap area and the edited box's handles are layered above the box.

**Changed on purpose:** `finishNote` removed (no Finish button; its two unit lines removed).

**Tests changed (named):**
- `e2e-oidc/review.spec.ts`: the open items are read from "On this page" instead of the left finding rows; "Item 1 of 4" → "Page 1 · finding 1 of 4"; the 0186 Finish test is now "0258: Redact the remaining 3 … F does nothing"; the page-check finish test has two findings and uses the link; the D5 "Finish this page" test uses the link; the page-check tests click the page row.
- `e2e-a11y/shortcuts.spec.ts`: focus is on the current page's row; the F test is now "F and Shift R do nothing".
- `e2e-a11y/keyboard.spec.ts`: Tab goes straight to Redact (the finding rows are gone); V waits until Keep visible is enabled again after the Redact saves.
- `e2e-a11y/keyboard0089.spec.ts` (0074 Page to check): Tab goes to the page row instead of the old "Page check" finding row.
- `e2e-a11y/guides0095.spec.ts`: the Review picture shows "On this page" instead of Finish this page.
- `e2e-a11y/screens0148.spec.ts`: the open case has page rows and one field-check row, last.
- `e2e-tablet/tablet.spec.ts`: "Redact the remaining 3" by tap (no dialog); the page row and a finding in "On this page" are tappable.
- Backend `UnplacedFindingHoldsTheCaseTest.keepVisibleIsAPersonsDecisionToo`: Keep visible on an unplaced finding is refused first, then accepted with the tick.

**Tests added:**
- `reviewRules.test.ts`: numbering (and ties), the step line, the tick's words, resizing and moving a box.
- `e2e-oidc/review.spec.ts`: "0258 U2" (each decision moves on; boxes and list show the state), "0258 U6" (resize and move send the adjusted box), "0258 safety" (Keep waits for the tick; the tick is sent), "0258 U7" (the cursor; no hint line).
- Backend `Task0258ReviewSafetyTest` (6): refused without the tick on both routes, accepted and audited with it, a placed finding needs no tick, the moved box audited by position only.

## Proof (part 2)
All frontend commands from `frontend/securedoc-ui`, `LV_E2E_PORT_BASE=15475` (queue C's own base 15375 was held by a test server left from a run I stopped; I was not allowed to end that process, so I used a base no queue uses).
- test:auth 10 pass; test:vocabulary 293 pass (with `tsc --noEmit` clean).
- test:ui-framework: 7 pass, 1 failed: the new styles used raw colours. Now `--cf-redact` / `--cf-paper`; then 8 pass.
- test:oidc-signin: first `review.spec.ts` runs found 7, then 2 failures (named above as hardening, and the step order: after a decision the next finding is the next by number on the page). Then `review.spec.ts` + `caseRows.spec.ts` 38 pass; full suite 246 pass.
- test:tablet: 100 pass, 10 failed (2 tests on 5 iPad sizes): the page row and "Redact the remaining" were 18 px high. Given 44 px, then the tablet "Review" tests 15 pass.
- test:a11y: 464 pass, 2 failed (keyboard0089 "0074 Page to check", light and dark: it tabbed to the old "Page check" finding row; now to the page row). Then the touched a11y specs (keyboard0089, shortcuts, keyboard, screens0148, screens0258, guides0095, screens): 234 pass, 2 failed (keyboard "decide findings": V was pressed while the Redact still saved, when both buttons are disabled; the test now waits for Keep visible to be enabled, the product is unchanged). Then `keyboard.spec.ts` + `keyboard0089.spec.ts`: 76 pass.
- Last reruns after the final change: test:auth 10, test:vocabulary 293, test:ui-framework 8, `tsc --noEmit` clean: 0 failed.
- Backend, from `backend`: `mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest=Task0258ReviewSafetyTest,UnplacedFindingHoldsTheCaseTest,ReviewAlreadyDecidedTest,ReviewPageCheckTest,LabelSpellingCountOnRedactTest,Task0186FinishPageTest,FocusedReview*,FindingReview* -Dsurefire.failIfNoSpecifiedTests=false` (below-normal priority): 31 run, 0 failures (Task0258ReviewSafetyTest 7, Task0186FinishPageTest 8, ReviewPageCheckTest 5, UnplacedFindingHoldsTheCaseTest 3, ReviewAlreadyDecidedTest 3, LabelSpellingCountOnRedactTest 3), BUILD SUCCESS.

**Maps:** `13a-frontend-cases.md` (Review 1, 3, 4, 5; Features; Tests), `05-review.md` (Flow C: the tick, the position-only audit). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No schema change, no migration, no dependency. CPU only. No other product's name or behaviour in code.

**Part 2 follow-up (after `5e76af5b`):** two things the 44 px page row and the number badge changed, found by the full oidc suite run again:
- The panel's name with its number beside it can wrap to two lines ("Social Security Number"), which pushed Redact / Keep visible 17 px down for that finding only. The information block is now sized for a two-line name, so the buttons stay at the same spot for every finding (`studio.css` `.cf-decision-info`).
- Test changed (named): `e2e-oidc/review.spec.ts` "0186: the open case lists its items under a heading per page": the count is compared with the page's name on the same row (the row is now 44 px high), not with the row's top.
- Proof (from `frontend/securedoc-ui`, `LV_E2E_PORT_BASE=15575`, a separate worktree of the part 2 branch): test:oidc-signin 245 pass + this 1 (then `review.spec.ts` + `caseRows.spec.ts` 38 pass); test:tablet 110 pass; a11y Review specs (keyboard0089, keyboard, shortcuts, screens, screens0148, screens0258, states0089, guides0095): 364 pass.

## Part 3: the page viewer (U5, and U4 item 10)
Branch `feature/0258c-review-r10-viewer`, from part 2.

**U5, on both Review pages** (`pageViewer.tsx` `usePageViewer`, used by `PageStage` and the field check's `RedactedPage`):
- A finding with a place opens zoomed to it (150 %, centred on it); a finding with no place and a page to check open at Fit. The field check opens zoomed to the field's value (U4 item 10).
- When the page is larger than the viewer, a drag pans it with a hand cursor; the scrollbars stay. **Shift+drag draws** a new box; the yellow box's handles and middle still resize and move it; at Fit a drag draws, as before (design chat 14:36).
- The wheel scrolls; Shift+wheel scrolls sideways; Ctrl+wheel zooms around the cursor (the point under it stays put).
- A double-click zooms on that point (200 %); another returns to Fit.
- **Expand** widens the viewer: the left list folds away, the right panel stays; Esc returns (after first clearing a drawn mark, as Esc did before).

**Found by the tests on the way:** the viewer re-centred on the finding at every size report, which undid a pan or a zoom around the cursor; it now re-centres only when the finding or the zoom changes. A double-click while zoomed (when a press pans) now works too.

**Tests changed (named):**
- `e2e-oidc/review.spec.ts` "zoom: minus, percentage, plus and Fit": presses Fit first (a finding now opens at 150 %).
- `e2e-oidc/review.spec.ts` "0258 U7": presses Fit first, where the page draws (crosshair); zoomed, it pans (hand).

**Tests added:**
- `reviewRules.test.ts`: the opening zoom, the double-click zoom, the scroll that keeps a point under the cursor.
- `e2e-oidc/review.spec.ts` "0258 U5" (5): opens zoomed (or at Fit without a place); a drag pans and draws nothing, Shift+drag draws; Ctrl+wheel keeps the point, Shift+wheel goes sideways; double-click in and back; Expand and Esc.
- `e2e-a11y/screens0258.spec.ts` "U4 10 / U5": the field check opens zoomed to the value; Expand and Esc (light and dark, with the file's axe scans).

## Proof (part 3)
All from `frontend/securedoc-ui`, `LV_E2E_PORT_BASE=15375`.
- test:auth 10 pass; test:vocabulary 294 pass; `tsc --noEmit` clean.
- test:ui-framework: 7 pass, 1 failed: the Expand rule used a 1201 px breakpoint, which is not in the documented set. Rewritten with the existing 1200 / 1024 portrait / 768 px breakpoints; then 8 pass.
- test:oidc-signin 251 pass; test:tablet 110 pass; test:a11y 468 pass: 0 failed.
- On the way (before the full run), `review.spec.ts` "0258 U5": 3 failed: the re-centring that undid a pan, the tests' click points outside the visible page, and the double-click while a press pans; fixed as above, then 5 pass; `screens0258.spec.ts` 12 pass.

**Map:** `13a-frontend-cases.md` (Review 3: U5; field check page; Zoom feature; moved line references corrected). `python docs/architecture/maps/check-refs.py .`: 0 broken.

Frontend only; no schema change, no migration, no dependency. CPU only. No other product's name or behaviour in code.

## Part 4: the owner's test 17:51 and 17:59 (V1–V6)
Design chat 17:58 and 18:03 (QUEUE-C). On branch `feature/0262-brand-loader` (it carries U9, task 0262, which V5 uses), from part 3 `65a88a4b`.

- **V1 (replaces the 14:36 rule):** the findings page keeps the crosshair and a drag draws a box at any zoom; Space held over the page pans (hand), as do the wheel, Shift+wheel and the scrollbars; a focused button or field keeps its Space. The field check page shows the hand, a drag pans, and nothing is ever drawn there (`usePageViewer` `mode`).
- **V2:** in the field check panel, Reason, a refusal and both buttons are pinned at the bottom; the field cards scroll above them. Stacked layouts (phone, tablet upright) keep one long panel.
- **V3:** Keep case number and Keep visible are outlined buttons (surface, control-line border); a disabled one stays readable as a button.
- **V4:** switching cases no longer removes the list: while the next case's items load, nothing was selected and the whole grid was taken away. The grid now stays; only the page area shows the loader.
- **V5:** that page area, and a page still rendering, show U9's loader instead of a blank grey page.
- **V6 ('Change it' did nothing):** the request was sent. The server answered MOVE_NEEDED (the printed number belongs to another open case) and logged nothing for it; the screen put the message under the buttons, below the fold. Now the message sits above the buttons, in the pinned part, and names the number; any other answer or failure is said there too. The server logs `CASE_FIELD_CHECK_MOVE_NEEDED package= batch= otherCase=` (ids only; the change is line-neutral).

**Tests changed (named):**
- `e2e-oidc/review.spec.ts` "0258 U5: zoomed, a drag pans (hand) and draws nothing; Shift+drag draws a box" → "0258 V1: zoomed, a drag still draws (crosshair); Space+drag pans (hand) and draws nothing".
- `e2e-oidc/review.spec.ts` "0258 U5: a placed finding opens zoomed…": zoomed, the viewer no longer pans by itself (`data-pan` absent).
- `e2e-oidc/review.spec.ts` "0258 U7": checks the draw mode instead of pressing Fit first.

**Tests added:**
- `e2e-oidc/review.spec.ts` "0258 V1: Space on a focused button still presses it; it never pans"; "0258 V4/V5: opening another case keeps the list; the page area shows the loader until its items come".
- `e2e-a11y/screens0258.spec.ts` "0258 V1" (field check pans, draws nothing), "0258 V2" (11 fields: Reason and buttons in view, cards scroll), "0258 V3" (outlined, 44 px), "0258 V6" (3: 'Change it' sends the change and the success is said; MOVE_NEEDED said in view above the buttons with the number; a refusal said in view).
- `fieldCheckRules.test.ts` "0258 V6": the refusal names the number.

## Proof (part 4)
All from `frontend/securedoc-ui`, `LV_E2E_PORT_BASE=15375`, below-normal priority (`cmd /c "start /belownormal /wait /b npm run test:<suite>"`), on the branch with U9 and 0258 V1–V6 together:
- test:auth 10 pass; test:vocabulary 300 pass; test:ui-framework 8 pass (`tsc --noEmit` clean); test:oidc-signin 257 pass; test:tablet 110 pass; test:a11y 480 pass: 0 failed.
- Backend (V6 log line): `mvn -o -B -Pdev-build test -pl securedoc-application -am -Dtest=CaseFieldCheck* -Dsurefire.failIfNoSpecifiedTests=false`: 20 tests, 0 failed, BUILD SUCCESS.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- On the way (targeted runs): axe found the field cards' list scrollable but not reachable by keyboard (V2): the list now takes focus (`tabIndex={0}`); the V1 field check pan test needed a full-size page (the harness answered the field check page with a 1-pixel image), so `harness.ts` exports its blank Letter page and the test serves it.

**Maps:** 13a (U5/V1 viewer, field check V2, V3, V6; moved line references, remapped from the diff and checked by hand where a line itself changed); 05, 08 and REGISTER line references moved.

No schema change, no dependency. No other product's name or behaviour in code.

## Part 5: the owner's field-check decisions F-a, F-b, F-c (design chat 18:06; replace U8's wording and V6's confirm)

- **F-a, reason picked:** four choices ('Case was entered with a typo', 'Document shows the right value', 'Case value is right; the document shows an older or related value', 'Other…'), a radio group with 44 px rows; only Other shows a text box (focused), sent as "Other: <words>". The buttons unlock once a reason is complete. The note under the reason is cut to one line.
- **F-b, no confirm panel:** the buttons are 'Use printed value' and 'Keep case value'. After 'Use printed value', "Changed to <value>. Undo" shows in the pinned part for 10 s; the change is **sent when the 10 s pass** (or at once when the panel closes: another case, leaving Review; a refusal is then said in a toast). Undo in that time cancels it, so nothing reaches the server or the audit trail. C asked the design chat at 18:06 which way (send after 10 s, or send at once and revert); no answer came, so this is C's recommendation, and it is a small change to switch. A waiting change is decided, so leaving does not ask about unsaved work. Closing the browser tab within the 10 s leaves the case unchanged and still waiting in the field check (fail closed).
- **F-c, a scan value only when both readers agree:** on task 0264's shape (A, 18:55): the screen uses the server's `offered` alone; the button is off with "The readers disagree on this value. Check the page, or keep the case value." when a value only scans show has `readersAgree` not true (false, null or missing: fail closed). Until 0264 is in, every scan-only value stays off, as before.
- V6's refusal line now says "keep the case value".

**Tests changed:** `fieldCheckRules.test.ts` "task 0156 D20: a contract number changes only after a question" became "F-b: no question; 'Changed to <value>.' with Undo for 10 s" (the question is gone, owner's decision); the U8 test's scan cases now follow 0264's shape (`offered` decides; agreed but not offered is no disagreement). `screens0258.spec.ts`: the V6 helper no longer answers a confirm panel ("Change it"), it waits out the Undo time; "V6: 'Change it' sends the change" became "F-b: no confirm panel; … then the change is sent"; button names and the picked reason follow F-a/F-b everywhere. **Added:** F-b Undo sends nothing; F-b leaving Review sends at once without asking; F-c agreed readers; F-a four reasons and Other.

## Proof (part 5)

All from `frontend/securedoc-ui`, `LV_E2E_PORT_BASE=15375`, below-normal priority, on `fe28fbbb` + part 5:
- `node --test` `fieldCheckRules.test.ts`: 18 pass; `tsc --noEmit` clean.
- `npx playwright test --config playwright.a11y.config.ts screens0258`: 32 passed (light and dark).
- test:auth 10 pass; test:vocabulary 301 pass; test:ui-framework 8 pass; test:oidc-signin 257 pass; test:tablet 110 pass; test:a11y 488 pass: 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- No backend change in part 5 (F-c's server side is A's 0264).

**Maps:** 13a (field check: F-a reason, F-b Undo, F-c readers agree; line references), 08 (decision step and table line references).

Owner's standing rule 19:17 (switches): part 5 is the owner's screen decisions, not a new technique; no switch. No schema change, no dependency. No other product's name or behaviour in code.

## Follow-up 2026-12-14 (session C): U6 test race on CI

`e2e-oidc/review.spec.ts` "0258 U6" failed on GitHub's runner on next `1d773f7c` twice in a row (ci 49229680650, first try and rerun): `box.boundingBox()` was null after the first Redact, because the next finding's box is drawn a moment later. It passed on the laptop (3 of 3). Test change only: before measuring the box, the test now waits for the box to carry the second finding's number and its 8 handles. No product change.

Run: the U6 test 5 of 5 (`--repeat-each 5`), and the whole `review.spec.ts` 37 of 37 (`test:oidc-signin` config, port base 15375). The rest goes to CI. No schema change, no dependency. No other product's name or behaviour in code.
