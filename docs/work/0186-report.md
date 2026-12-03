# Report 0186: Review grouped by page, with 0158 and field checks as Review items

Date: 2026-12-03
Branch: `feature/0186-review-by-page`, from `next` `059b70e3`.
Outcome: **done and merged into `next`** (see Proof).

## Plan check and answers
- Plan check in QUEUE-C 13:56 with four points; the design chat's ANSWER (14:12): moving documents is gone from Review (the API stays, unused by Review); "Redact all like this" (Shift R) and the session meter are removed, F replaces them; Finish this page is one server transaction; the mock-up `queue\docs\ReviewByPage.dc.html` is matched where it is more precise than the task text, and the task text wins where they differ.
- Frozen area: `frontend/securedoc-ui/src/studio` changes with the owner's approval of this design (1 Dec 14:24). No dependency change. **No schema change:** the indexes the case list needs already exist (`idx_document_packages_tenant_status_created` from changelog 011, `idx_documents_package_id`, `idx_findings_tenant_document`), so the planned migration was dropped and the data dictionary is unchanged.

## Change

### Backend
- **`GET /api/v1/review-cases?after=`** (`ReviewCasesController`, MANUAL_REVIEW, no-store): the cases in Review, **50 a page**, Urgent, Normal, Low, then the oldest case, each with its open findings and whether its field check waits, plus the true totals (cases, findings, field checks) and the place of the next page. Keyset paging in SQL (`JdbcReviewCaseQueue`); the cursor is written and read only by `ReviewCasesService`, anything else is refused ("The review list's place is not valid."). Ids and counts only.
- **One case's findings, uncapped, in one query:** `GET /review-items?packageId=` loads that case's open findings with `FindingRepository.findDetectedByDocumentIds` and reads the policy once (before: one read per finding).
- **`POST /api/v1/review-items/finish-page`** `{documentId, pageNumber, findingIds, nothingElseReadable}` (`ReviewPageCheckController`, FINDING_DECISION), one transaction (`FocusedReviewService.finishPage`): every id must be an open finding of that page; a value without a box is refused; a page check is refused unless the person ticked "nothing else is readable", and is then closed as "nothing readable" with its own `REVIEW_PAGE_CHECKED` row. Each covered value gets its own `FINDING_CONFIRMED` row (so 0119 and four-eyes see it as a single Redact), and the page one `REVIEW_PAGE_FINISHED` row (page number and counts, never a value). A value someone else decided meanwhile is left and counted. All checks run before anything is saved.
- **Reasons:** the review item now also carries `reader` (how the value was read: PDF text, OCR, vision, form field, signature), next to `reasonCode` and `labelWords`.
- The Cases list's count per case (`openFindings` on `/packages?dashboard=true`) comes from SQL, not from the Review list (0158).
- New audit action `REVIEW_PAGE_FINISHED` (audit allow-list, sentences, the screen's audit words).

### Screen (`studio`)
- **The list** ("Cases in Review"): every case in Review, 50 a page with Previous 50 / Next 50; only the open case is open, under a heading per page ("{file} · page N", "3 findings · 1 page check"); the others are one line with Urgent and "N items · 1 field check". The next case opens at the finished one's place. The header: "N findings and M case field checks need a decision"; no yellow banner. The case panel loads its own case's findings.
- **Decision panel:** "Item i of N"; a block of fixed height: the kind, "Found" with the value masked to its last 4 and typed / scan / photo / signature, and the reason in at most 3 lines; then the two buttons, at the same spot for every item type; "Finish this page" below. No percentage, and no full value anywhere on the screen.
- **Reasons** (`words.ts` `reviewReason`): one sentence per reason code with the page's label words quoted (at most 40 characters), page checks by their own reason. An unknown code shows a plain sentence and logs `REVIEW_REASON_UNKNOWN code=<code>` once, never a value.
- **Finish this page (F):** a confirmation lists the open values masked, says each is recorded in the audit as its own decision, names a value that stays (no place yet), and asks for the tick when the page has a page check. A page whose last item is decided finishes by itself; a short line says so (motion off with reduced motion).
- **Page checks:** "Nothing readable" / "Redact N marks" with the tick "I have reviewed this page"; "Mark a value" shows how to draw. 0173's fix kept (R after ticking).
- **Viewer:** "{file} · page N · K open on this page"; the page's other open values are dashed and a click opens one.
- **Case field check:** its case's last item, never a gate. The decision panel shows "Case field check: {field}", what a document prints and why ("… Decide once for the case."), and **Use printed number** (R) / **Keep case number** (V); every number change asks first. Documents never move: `confirmMove` is always false and a "belongs to another case" answer is shown as a message.
- **Keys:** R, V, F, J/K, Esc; Shift R does nothing.
- **Found by the tablet and a11y runs and fixed:** each dashed value on the page has its own tap area of at least 44 px (`cf-box-hit`); the decision block grows with 1.4.12 text spacing instead of cutting text off.
- **owner-run:** `--port <n>` keeps a `--review` round on another port (default 8080, used with `--after` and `--stop` as well), so a round can run while another app holds 8080. README updated.
- Removed: "Redact all like this", the session meter, the "Text found" row, the percentage sentence, the field check's move dialog.

## Proof
All on the branch merged with `next` `02670c9b`, in the merge slot (QUEUE C, MERGE-SLOT 15:50).

**Backend:** `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0186m-pg`, `LEXAVAULT_TEST_PG_*`): **BUILD SUCCESS**. Domain 176, application 693, scan bridge 149, infrastructure 354 (2 skipped), API 1230 (8 skipped), 0 failed. The first run had one failure, `ReviewFoundTextReaderTest.queueAddsTheTextOnlyToTheItemsItReturns`, expected 1 item but got 2. It was caused by this task's own change: a named case is now uncapped. The test was changed (see below) and the full verify rerun.

**Frontend:** `cd frontend/securedoc-ui; npm ci; npm run build`, then `npm run test:<suite>` for each suite with `LV_E2E_PORT_BASE=15375`: build passed; auth 10, vocabulary 291, ui-framework 8, oidc-signin 242, tablet 110 passed. a11y: 454 passed, 2 failed in one theme each: `keyboard0089` "approval page: read in order" (a focus ring measured as 0px) and "New case: every kind of field is reached". Neither screen is changed by 0186. Rerun alone with `--repeat-each=3` (both themes): 12 of 12 passed, so I count them as timing flakes under load and changed nothing for them. a11y ran with `LV_E2E_PORT_BASE=15475`: an a11y dev server from a run I stopped part-way still holds port 15377 (C's base). I was not allowed to inspect that process, so it is still running; the owner may want to end it. The screen-check fix was made after tablet's run; tablet ran again on it, as did oidc-signin and a11y..

**Screen check on a real round:**
- **Command:** `node test-tools\owner-run\owner-run.mjs --review --port 18306 --set v6d --debug-trace --typo --only v6d-01,v6d-06,v6d-09,v6d-16,v6d-21`. This is a round of five drops with its own throwaway database, run on this branch's jar. Leaks 0; 3 of 5 cases went to Review with 7 findings.
- **Walk:** this branch's screen (vite, LOCAL sign-in, port 15390) was pointed at that app and driven with Playwright, clicking every item of every case. It ran with no console errors.
  - The two buttons sit at the same place for every item (one position measured over all items).
  - Every item shows a reason sentence and no percentage.
  - Values are masked to the last 4, or shown as "—" when no characters were read.
  - Finish this page shows its list masked, and was cancelled, so nothing was decided.
- **Ended with:** `--stop --port 18306` (app stopped, database removed).
- **Screenshots:** `0186-proof/`:
  - 01: the open case;
  - 02: the second item;
  - 03: v6d-09's page check, with "Nothing readable" disabled until the tick;
  - 04: an item on another page of the same case;
  - 05: the Finish confirmation;
  - 06: a third case.
- **Found by the screen check and fixed:** with a real (long) file name the page heading wrapped as "… · page" / "1 2 findings". Now "page N" never splits and the count has its own line. The text is unchanged, and review.spec checks the count's line.
- **Not shown on the real round:** a case field check. The typo case came out CLEAR (the v6d documents give the check nothing to compare with the changed number). The field check in the decision panel is covered by the mocked suites (review.spec, screens0148, tablet).
- **For 0188/0189 (not a screen matter):** in v6d-09, vision reads the handwritten owner number as a credit card number and sends it to a person. v6d-09's CVV is readable on its unread page, which goes to a person: that is 0190.

## Tests removed or changed
- `src/studio/reviewRules.test.ts`: the "Redact all like this", why-asked percentage and 0148 notice tests were removed with the code they tested; new 0186 tests for page groups, headings and counts, Finish plans (with and without a page check, a value without a place), titles, labels, notes and result lines, the header, case lines, reasons per code, the unknown-code fallback and how a value was read.
- `src/studio/fieldCheckRules.test.ts`: a new test for the field check's panel text (hidden value never shown, nothing printed: only Keep case number).
- `e2e-oidc/review.spec.ts`: rewritten for the design. Removed: "Text found" in full, the percentage sentence, Redact all like this (and its 0023 variant), "Found by". New: no full value anywhere, the case list and page headings, reasons and how a value was read, buttons at the same spot, single decisions and the page finishing by itself, Finish this page (with and without a page check, and with a value decided meanwhile), Shift R does nothing, the dashed other values. The 0023, 0074, 0083, 0101 and 0173 tests kept, adjusted to the new names and to the open case.
- `ReviewFoundTextReaderTest.queueAddsTheTextOnlyToTheItemsItReturns` (backend, changed): it asked for one case with limit 1 and expected one item. A named case now returns all its open items (0158, on purpose), so the test now checks that the named case returns both items, and checks the limit on the all-cases list, where the cap still applies. Found by the pre-merge verify.
- `e2e-tablet/tablet.spec.ts`: "Redact all like this by tap" became "Finish this page by tap"; values checked masked.
- `e2e-a11y/shortcuts.spec.ts`: "Shift R asks first" became "F asks first, only inside the zone; Shift R does nothing"; values checked masked. `guides0095.spec.ts`, `keyboard.spec.ts`, `proof.spec.ts`, `screens.spec.ts`, `states0089.ts`: values checked masked; "Redact all" became "Finish this page". `screens0148.spec.ts` rewritten for the field check as its case's last item. The other mocked suites answer `/review-cases`.

## Maps
05-review (what the area does, Flows A, C, D, J, K, features, tests), 08-casefields-admin (move not offered by Review), 13a-frontend-cases (F6, keys, features, S4), 13b-frontend-admin (client functions), REGISTER **LV-025 FIXED**. check-refs: 0 broken.

## Independence
No other product's name or behaviour in code.
