# Map: Frontend — the daily screens (Cases, case panel, New case, Review, Find, routing)
_Built from commit 336cdc2 by a line-by-line read. Update this file in the same commit as any change to this area._

All paths are relative to `/tmp/sdp`. `UI/` below means `frontend/securedoc-ui/src/`. Every backend path is under `/api/v1` (the client's base URL; client internals belong to map 13b).

## What this area does (plain English, 5-15 lines)
This is the part of the web app that business staff use every day.
- **Cases** (the start page `/`) lists the entity's open work in three groups: *Needs you*, *In progress* and *Exported today*, with six stage boxes (counts) above, a filter box, and a **View** menu (sort, order, columns, density) that is saved on the server per person.
- Clicking a row opens the **case panel** (a drawer beside the list, address `/case/<id>`): stage strip, the next step and its buttons (Approve, Retry, Continue manually, Process again, Reject, Resend), priority, AI instructions, documents, batch history, deliveries, keeping/deleting dates and case details.
- **New case** (`/intake`) asks for the entity's case fields, sensitivity and priority, then takes PDFs by upload or a scan through the local Scanner Bridge.
- **Review** (`/review`) is the one place where a person decides findings (Redact / Keep visible, or Finish this page), checks unreadable pages by drawing boxes, and decides the **case field check** (FieldCheck) before export. Task 0186 (owner design 1 Dec): cases 50 a page, the open case's items by page, a field check as its case's last item.
- **Waiting for you** (`/waiting`) lists cases a destination refused, with Resend.
- **Find** (Ctrl/Cmd K) is a pop-up that jumps to a case or an action.
- Keyboard: J/K move through cases or findings, R/V decide and F finishes the page in Review, "/" focuses the Cases filter, Esc closes.
The screen only hides buttons the server would refuse; the server checks every rule again.

## Main flows (numbered steps per flow: what calls what, in order, file:line)

### F1. Sign-in to workspace and routing
1. `UI/main.tsx:12` takes an approval-link token out of the address (`approvalLinkStore.ts:25-30`); `main.tsx:17-22` shows the static error-code guide alone when there is no session, else `<App/>`.
2. `UI/App.tsx:71-155` (OIDC) or `:157-169` (local mode) loads `GET /me` (and tenant choices). Sign-in, chooser and no-access screens are map 13b.
3. `App.tsx:282` mounts `CaseFileApp` keyed by the selected organization, so a switch unmounts everything (and its SWR cache, `CaseFileApp.tsx:40,48`).
4. `CaseFileApp.tsx:42` shows NoAccess when the person holds none of DASHBOARD_ACCESS, DOCUMENT_INTAKE, MANUAL_REVIEW, REPORT_EXECUTIVE_VIEW, TECHNICAL_EXCEPTION_VIEW or an admin capability.
5. `CaseFileApp.tsx:112` picks the home page by capability (`/` → `/review` → `/intake` → `/reports` → `/admin` → `/support/incidents`).
6. Routes `CaseFileApp.tsx:178-208` (table in "Screens" below). Every route is inside one `ErrorBoundary` keyed by path (`:177`, `failure.tsx:166`).
7. `CaseFileApp.tsx:69-72`: a held approval link opened before sign-in is shown once (`/approvals/link`).
8. Top-bar counts: Cases badge = cases that `needsYou` (`CaseFileApp.tsx:82`, `data.ts:100`); Review badge = `queue.totalItems` (`:79`), **field checks are not counted**; Waiting badge (`:83-85`); Support badge (`:86-89`, map 13b).

### F2. Cases list (Desk)
1. `Desk.tsx:122` `usePackages(true)` → `data.ts:200` → `apiClient.listPackages()` = `GET /packages?dashboard=true&offset=N&limit=100`, up to 50 pages / 5,000 cases (`api/client.ts:715-726`); refreshed every 4 s (`data.ts:203`).
2. `Desk.tsx:125-126` loads the review queue (`GET /review-items?limit=500`, `client.ts:874`, `data.ts:232-236`) to give the case panel its open findings.
3. `Desk.tsx:141` `useCaseView` → `GET /me/case-view` (`caseView.ts:41-50`, `client.ts:702`). Until it answers, the default view is used (`caseView.ts:31,49`).
4. Counts per stage box: `Desk.tsx:131-138` with `boxOf` (`Desk.tsx:40-48`): REJECTED/CANCELLED never counted (`:30,41`); an exporting case counts as *Exported* (`:43`); an exported case counts only if updated today (`:44`); unknown status counts as *Redacting* (`:46`).
5. Filtering: text filter matches non-sensitive identifier values in the browser, plus server matches of sensitive values (`Desk.tsx:163-165`, `useSensitiveMatches` `data.ts:249-261` → `GET /operations/dashboard?search=…&limit=100`, only after 400 ms, 2+ characters, and only when a sensitive+searchable field exists and the person holds DOCUMENT_INTAKE).
6. Sort: Needs-you first, then the View-menu comparator (`Desk.tsx:166-171`, `caseView.ts:75-91`).
7. Groups: `Desk.tsx:162-184`: from a report link `?code=LV-…` one group of all cases with that stop code (`:174`); a chosen stage box one group (`:175`); else *Needs you*, *In progress* (with "oldest started …"), *Exported today* (`:179-183`). `groupOf` (`:54-60`) drops stopped cases (IT works them in Support). **0258 (U1):** *Needs you* starts open and folds from its heading line, keeping its count (`isOpen` `Desk.tsx:186-188`, `group-you`); with nothing waiting it is one line, "Needs you: 0, all clear" (`CASE_GROUPS.needsYouClear`, `Desk.tsx:323`); *In progress* and *Exported today* still start folded.
8. Paging: 25 rows per group, "Show more" adds 25 (`Desk.tsx:35,195-199,386-391`). *In progress* and *Exported today* start collapsed (`:187-188`); a filter text opens all.
9. New cases never jump in: cases first seen after the page opened wait behind the "N new cases · Show" pill (`Desk.tsx:156-160,222-235,342-348`).
10. Rows: `CaseRow` `Desk.tsx:456-548` (see Features).
11. Opening a case: row link `/case/<id>` (`Desk.tsx:507`) → same `Desk` route renders `CaseDrawer` (`:401-403`). A click on empty page space closes it (`:266-277`).
12. Processing pause banner: `GET /operations/processing-pause` every 30 s (`Desk.tsx:285,299-301`, `data.ts:334-338`). Task 0142: the reason names the AI server, or the document storage with its code (LV-SYS-002, or LV-SYS-016 just after a restart) (`processingPauseBanner` `words.ts:750-757`).
13. Bulk approval only when the Approval box is chosen (`Desk.tsx:191-192,350`, F7).

### F3. Case panel (CaseDrawer)
1. `CaseDrawer.tsx:39` `GET /packages/<id>` every 3 s (`data.ts:206-210`).
2. `:45` `GET /packages/<id>/lifecycle` every 5 s (DASHBOARD_ACCESS).
3. `:56` `GET /packages/<id>/export-jobs` every 5 s; the panel waits for it before drawing the stage strip (`:62,87-89`, Task 0049).
4. FAILED only: `GET /packages/<id>/manual-fallback/eligibility` (MANUAL_REVIEW, `:41-44`) and `GET /technical-exceptions/<id>` (TECHNICAL_EXCEPTION_VIEW, `:46`).
5. Actions from `caseActions` (`data.ts:124-147`) filtered by manual eligibility (`CaseDrawer.tsx:76-78`, rule `manualActionShown` `UI/studio/caseRules.ts:184`, task 0151: shown for any stop the server calls eligible; under the stopped reason the Next-step card shows "IT has been told (reference R-…)" from the eligibility answer, `itToldLine` `caseRules.ts:174`, `CaseDrawer.tsx:114`, `:260`, no button; task 0132 adds "Open the case field check" for a held check, `:75-77`); run by `useCaseActionRunner` (`caseActionRunner.ts:24-54`): Approve → `POST /packages/<id>/approve-delivery`; Process again → `POST /packages/<id>/reprocess`; Retry → `POST /technical-exceptions/<id>/retry`; Continue manually → `POST /packages/<id>/manual-fallback/start` then navigates to `/packages/<id>/manual-processing` (map 13b, ManualCase). Review → link `/review?case=<id>` (`CaseDrawer.tsx:275`). Approve, Process again, Retry, Continue manually ask first in place (`CONFIRM_COPY`, `caseActionRunner.ts:9-14`, `CaseDrawer.tsx:124,261-271`).
6. While exporting the next step is `ExportStep` (`CaseDrawer.tsx:108-109,309-388`); "Resend this case" → `POST /export-jobs/resend` (`client.ts:733`).
7. Reject (review or approval step) → `RejectCase` → `POST /packages/<id>/<review|approval>/reject` (`RejectCase.tsx:26`, `client.ts:813`).
8. Priority (reviewer) → `PUT /packages/<id>/priority` (`CasePriority.tsx:19`). Instructions for the AI (reviewer, only if the entity switched it on) → `GET`/`PUT /packages/<id>/instructions` (`CaseInstructions.tsx:13,22`).
9. History (from the 2nd batch) → `GET /packages/<id>/batches` every 15 s; "Link as new version" → `POST /packages/<id>/documents/<docId>/link-as-version` (`CaseDrawer.tsx:569-627`).
10. Deliveries (approver, after an export) → `GET /packages/<id>/derived-deliveries` every 8 s; Send now/Send again → `POST /packages/<id>/derived-deliveries/<id>/send` (`CaseDrawer.tsx:502-566`).
11. Keeping and deleting (`CaseDrawer.tsx:629-669`), Case details with Technical details (`:174-193`).
12. Esc closes (`Desk.tsx:247`); X button `CaseDrawer.tsx:91`.
**D1 path (task 0132):** a case held only by its case-field check is PENDING_REVIEW/IN_REVIEW on the server (`backend/securedoc-application/.../casefields/check/CaseFieldCheckDecisions.java:121,285`). For a reviewer the panel reads the held list (`useHeldFieldChecks`, `CaseDrawer.tsx:70-72`) and, when this case is on it, the check itself (`useFieldCheck`, `:73`). The heading names the fields concerned ("Contract number doesn't match the documents"; `fieldCheckWaitingHeading`, `fieldCheckRules.ts:69-75`; `CaseDrawer.tsx:238-240`), and with no open findings the panel adds the primary button "Open the case field check" → `/review?case=<id>` (`CaseDrawer.tsx:75-77`), where Review shows the check (`Review.tsx:247`). With findings open too, the findings come first and the body adds "Then the case field check: …" (`CaseDrawer.tsx:243-245`). Was Suspect S1.

### F4. New case by upload
1. `Intake.tsx:37` `GET /intake/identifier-definitions` (`data.ts:239-243`); `:46` `GET /intake/case-instructions`.
2. Fields drawn by `CaseFieldInput` (`components/CaseFieldInput.tsx:58-90`), validated live by `identity.ts:98-118`; values normalised by `canonicalIdentity` (`identity.ts:120-127`).
3. Files added (`UploadCapture.tsx:55-70`), each inspected in the browser: PDF name/type/header, 50 MB, page count ≤ 500 (`UploadCapture.tsx:20-30`, `intakeRules.ts:16-91`); more than 50 files blocks (`intakeRules.ts:38-42`).
4. Create case: `POST /packages` with `{packageType: MANUAL_UPLOAD, businessIdentifiers, sensitivityLevel, priority, caseInstructions}` (`UploadCapture.tsx:97`), then `POST /packages/<id>/documents` per file (`:107`, `client.ts:836`), then `POST /packages/<id>/submit` (`:120`). A failed file can be retried; the draft case id is kept (`:94-100,115-119`).
5. Result screen "Case opened" with "Follow this case" (`Intake.tsx:247-271`).

### F5. New case by scan (Scanner Bridge, local)
1. `ScanCapture.tsx:17` polls `GET <bridge>/scanner-status` every 5 s (`data.ts:263-265`); bridge base URL `VITE_SCAN_BRIDGE_BASE_URL` or `http://127.0.0.1:10090/api/v1` (`api/scanBridgeClient.ts:100`).
2. `:18-22` polls `GET <bridge>/scan-sessions/current` every 1.5 s while a session exists.
3. Start → `POST <bridge>/scan-sessions` with identity, sensitivity, priority, sensitive field keys (`ScanCapture.tsx:50-54`, `scanBridgeClient.ts:189-192`). Identity is locked while a session exists (`ScanCapture.tsx:28-32`, `Intake.tsx:75-85`).
4. Simulator only: Feed a PDF → `POST <bridge>/scan-sessions/<id>/simulator-pdf` (`ScanCapture.tsx:56-60`).
   - TO BUILD: the product build ships no simulator; in the local build simulated cases show a visible "Simulated scan" tag (owner Q8)
5. Create case → `POST <bridge>/scan-sessions/<id>/submit` (`:62-68`); Cancel → `POST …/cancel` (`:70-74`).
6. Mutating calls carry `X-LexaVault-Bridge-Token`; on `BRIDGE_REQUEST_TOKEN_INVALID` the client reads `GET <bridge>/configuration` once and retries (`scanBridgeClient.ts:117-184`). The result screen names the entity only when `GET /packages/<id>` shows the case is in it (`Intake.tsx:251-252`, `intakeRules.ts:108-110`).

### F6. Review (findings, page checks, case field check)
Task 0186 (owner design 1 Dec, mock-up `ReviewByPage`; frozen `studio` area changed with the owner's approval).
1. Cases: `Review.tsx:43` `useReviewCases` → `GET /review-cases?after=` every 5 s (`data.ts:233`), 50 a page; Previous 50 / Next 50 walk a stack of places (`Review.tsx:346`). The header counts findings and field checks together, in the same words as the list ("11 findings · 7 field checks need a decision", `reviewHeadline` `reviewRules.ts:128`, 0258 U4 2); the top bar too (`CaseFileApp.tsx`).
2. The open case: `?case=<id>` (`Review.tsx:37`), else the chosen one, else the case at the finished one's place (`caseAfter`). Its items: `useCaseReviewItems` → `GET /review-items?packageId=` (`Review.tsx:57`, `data.ts:241`), **0258 (U3):** the open case's own row is the header (number in bold, Urgent, "3 findings · 1 field check"), with no grey line repeating its fields (`openCaseBlock` `Review.tsx:271`); its pages under it, indented, "{file without the case number} · page N" and the count at the row's end, the full name on hover (`shortFileName` `reviewRules.ts:148`, `pageGroups`, `pageHeading`, `PageHeading`); the finding rows stay under each page until part 2 (U2); its field check last, one row named by what doesn't match (`fieldCheckTitle`, `FIELD_CHECK`, `Review.tsx:27`). Other cases are one line with Urgent and "N findings · 1 field check" (`caseCounts` `reviewRules.ts:137`). The member number and other case fields head the page view (`CaseHeader` `Review.tsx:666`). `:45` held field checks `GET /case-field-checks/held`.
3. Page image: `GET /review-items/<findingId>/page-preview` (`PageStage`, `client.ts`); the page's other open values are dashed boxes, a click opens one (`Review.tsx:579`); the viewer bar starts with the case header and names the file without the case number, full name on hover (0258), then "K open on this page".
4. Decision panel: "Item i of N", a fixed-height block (kind; "Found" masked + typed/scan/photo/signature from `reader`; the reason from `reviewReason`, at most 3 lines; `Review.tsx:371`), then the buttons at the same spot for every item type. Redact → `POST /review-items/<id>/confirm` (optional drawn box); Keep visible → `.../dismiss`; a page check: "Nothing readable" / "Redact N marks" → `.../page-checked` with boxes, "Mark a value" shows how to draw (`decide`, `Review.tsx:160`). A finding with no place needs a drawn box first. **0258 (U4 15):** "Reject case…" is a small red link at the panel's foot beside the keys, with its confirmation (`RejectCase` `link`, `Review.tsx:103,439`); the old Reject row above the columns is gone, so the three columns start level (U4 12).
5. Finish this page (F): `finishPage` `Review.tsx:195` → `POST /review-items/finish-page` (map 05 Flow K): a confirmation lists the open values masked; with a page check it needs the tick "I looked over the whole page; nothing else is readable". A page whose last item is decided finishes by itself; a short line says so (`noteFinishedPages` `:132`).
6. 409 `REVIEW_ALREADY_DECIDED` → removed, fixed message, move to next (`Review.tsx:181,209`, `reviewRules.ts`).
7. `processingResumed` in an answer → toast "fully reviewed and back in processing" (`Review.tsx:147`).
8. Case field check: its case's last item; never a gate. **0258 (U4, canvas `0ac6c1d0` Main):** `FieldCheckArea` (`Review.tsx:622`) → `GET /packages/<id>/case-field-check`: the redacted page in the centre (`RedactedPage`), `FieldCheck` as the right panel; R / V drive it through its ref (`FieldCheck.tsx:103`). The "how to stop" line (0132) and the keys and Reject link sit at the panel's foot. Test: `fieldCheckRules.test.ts`, `e2e-a11y/screens0258.spec.ts`, `screens0148.spec.ts`, `screens0132.spec.ts`.
**F6b. FieldCheck** (`FieldCheck.tsx`, 0258 as drawn on canvas `0ac6c1d0` Main): Review's right panel.
  - "Field check · before export", then the title naming what doesn't match ("Contract number doesn't match", `fieldCheckTitle` `fieldCheckRules.ts:113`);
  - one card per case field (`FieldCard` `FieldCheck.tsx:143`): its name and result; for a difference "Entered by the user", "In document" (highlighted) and "Where", one line "note.pdf · page 1 · typed" (`foundWhere` `:122`); otherwise "Value"; every value boxed alike and wide enough for its length; a note (`foundLine`) on its own line;
  - Reason (required · goes to the audit trail), then Use printed number (R) / Keep case number (V), both locked until a reason is typed; nothing fills the reason in;
  - Use printed number takes the offered printed values (`offeredValues`: cleaned to the field's format, shown by a typed document; `canUsePrinted` `:143`) and asks first (`contractChangeQuestion` for the contract number, else `fieldChangeQuestion`); **U8:** when it is off because the only printed value was read from a scan, the reason is one line under it and its hover tip (`printedBlockedByScan` `:136`, `FIELD_CHECK_WORDS.scanBlocked`, `FieldCheck.tsx:123`); a scan-read value never replaces a case field;
  - the page (`RedactedPage` `FieldCheck.tsx:182`): the bar starts with the case header, the title "01-note.pdf · page 1 of 1" with the full name on hover (`pageCaption`); Review's zoom controls and box style (`pageViewer.tsx`); the value's boxes from `GET …/case-field-check/marks` (a non-list answer draws nothing, `FieldCheck.tsx:234`); Previous/Next with "Match 1 of N" only with 2+ matches (`matchCounter`).

  Save sends only changed, correctable, non-hidden values (`changedValues`); a reason is required for Save and Keep; `POST /packages/<id>/case-field-check/decision` (`client.ts:449`). **0186:** documents never move from Review: `confirmMove` is always false, and an answer `MOVE_NEEDED` shows `FIELD_CHECK_WORDS.belongsElsewhere`; the move API stays, unused by Review. The page: `GET /packages/<id>/case-field-check/page?documentId=&page=` (`RedactedPage`, `client.ts` `getFieldCheckPage`). Removed in 0258: the fields table, "Use this value", the filled-in reasons (`correctedReason`, `keptReason`), each document's result list (`resultLabel`, `agreementLine`, `notOfferedWhy`), `fieldHint`, `nextStepLine`, `fieldCheckItem`.

### F7. Bulk approval (Cases › Approval box)
1. `useBulkApprove` → `POST /bulk-approval/offer` with the waiting ids (`BulkApprove.tsx:15-28`, `client.ts:803`).
2. Own reviewed cases cannot be ticked; maximum from the server (`bulkApproveRules.ts:22-31`).
3. Approve selected → confirm dialog → `POST /bulk-approval` (`BulkApprove.tsx:40-55`, `client.ts:808`); one line per failed case with its LV code.

### F8. Waiting for you (refused exports)
`WaitingForYou.tsx:23` `GET /export-jobs/waiting-for-you` every 10 s; one group per destination; "Resend all N" → `POST /export-jobs/resend-all` (`:121`); each row opens the case (`:100`); task 0137: under a group whose list is shorter than its total, "Showing 500 of N, oldest first" (`:60,85`, `listedOfTotal` `exportRules.ts:238-244`); case names via `GET /packages/<id>` once per row (`useCaseBrief`, `data.ts:341-345`).

### F9. Find (command palette)
`CaseFileApp.tsx:95-104` Ctrl/Cmd K toggles `CommandPalette` (`CommandPalette.tsx:20-133`): actions by capability (New case upload/scan, Review queue, Go to Cases) and up to 5 (8 with a query) cases from the same `packages` list, matching non-sensitive identifier values only (`:51-53`). Enter runs, arrows move, Esc closes (`:74-83`).

### F10. Approval link
`ApprovalLink.tsx:16-95`: token from the address or session storage; `POST /approvals/link/open` then `POST /approvals/link/decide` (`client.ts:642-648`). Only PACKAGE_APPROVE_DELIVERY may use it (`:24,58`).

## Features and rules (one entry each)
- **Needs you** — a case needs the person when it waits at a step they can do: review (MANUAL_REVIEW), approval (PACKAGE_APPROVE_DELIVERY), or a refused export (EXPORT_RESEND). Stopped cases never count (owner 2026-11-27 22:00). `UI/studio/data.ts:100-109`, `exportRules.ts:161-163`. Task 0029, 0108. IN USE (Desk, top bar). Test: e2e `cases0108b.spec.ts` "Stopped counts for everyone and is never a list"; no unit test of `needsYou`.
- **Six stage boxes** — New, Redacting, Review, Approval, Exported (today, including exporting), Stopped; Stopped is a link to Support for IT, a static note for others. `Desk.tsx:24-26,40-48,413-449`. Task 0108. IN USE. Test: `cases0108b.spec.ts` (box lists its cases; Stopped), `exportRules.test.ts` "0036" (source-text check that exporting counts in Exported).
- **Final cases hidden** — REJECTED and CANCELLED never on Cases; older exported cases only in Find/Reports. `Desk.tsx:29-30,44`. Owner 2026-11-27 21:59. IN USE. Test: `cases0111.spec.ts` "a cancelled case …".
- **Report link `?code=`** — Reports opens Cases with one LV stop code; shows every case with it. `Desk.tsx:115-120,174,307-311`. Task 0081. IN USE (from Reports, map 13b).
- **`?stage=` address** — opens a stage box; `exporting` maps to Exported; `stopped` ignored. `Desk.tsx:103-107`. IN USE (search: callers in Reports/Support links, unsure which; `git grep "stage="` in `UI/studio`).
- **Groups, 25 per page, Show more** — `Desk.tsx:35,179-199`. Task 0111/0108. IN USE. Test: `cases0111.spec.ts`, `cases0108b.spec.ts` (400+ cases).
- **New-case pill** — new cases wait; Show adds and highlights them for 2 s. `Desk.tsx:155-235`. Task 0108. IN USE. Test: `cases0108b.spec.ts` "new cases wait behind the pill".
- **Filter box with fitted placeholder** — placeholder built from configured field labels, longest that fits. `Desk.tsx:78-101`, `words.ts:407-452`. U019. IN USE. Test: `words.test.ts` (placeholder tests), `cases0108b.spec.ts` "0108 defect 2: one focus ring".
- **Sensitive value search through the server** — `data.ts:249-261`. Task 0061. IN USE. Test: `e2e-oidc/caseFields.spec.ts` "Cases hides a sensitive value and finds it by the whole value".
- **View menu (sort, order, columns, density)** — saved at once with `PUT /me/case-view`, optimistic, rolled back on error with "Your view couldn't be saved". Sorts: Received, Waiting longest, Priority, `field:<primaryKey>`; columns: displayable field keys + received, uploaded, source (server `CaseViewService.java:95-106`). Default columns = all offered except Uploaded (`caseView.ts:97-99`). Choosing a sort resets order to asc (`CaseViewMenu.tsx:66`). `caseView.ts`, `CaseViewMenu.tsx`. Task 0108. IN USE. One option per line, control then label, left-aligned, no wrapping; the panel is as wide as its longest label (`studio.css:886,898-901`; task 0132, D5). Test: `cases0108.spec.ts` (sort kept on server; density and columns; view that cannot load); `screens0132.spec.ts` "0132 D5" (desktop and iPad portrait, light and dark).
- **Sort comparator** — empty field value last; ties by received then id. `caseView.ts:75-91`. IN USE. Test: `cases0108.spec.ts` "sort re-orders".
- **Case row** — main ID (mono, never cut: its column is as wide as the longest main ID on the list), tags Urgent / Send failed / New version (they wrap under the ID rather than cut it), then **one cell per column ticked in View > Columns** (Member Number, Service Entity, Received, Uploaded, in the View menu's order; "—" when empty; cut with "…" only when the window is too narrow, full value in the tooltip; each column is as wide as its widest value, measured in the real font with canvas text metrics `fontMeasure`, again when the web fonts have loaded, with a per-character estimate as fallback), source slot (90 px as before, wider when a ticked Source value needs it; an unknown source type in words, as the case panel shows it), document count, reason (LV title) and destination, stage or export chip ("Field check" when the case waits only on its case-field check, task 0132 D1), time (waited time for Needs-you rows, amber/red by the entity's thresholds, default 240/480 min). Every row uses one grid template set on `.cf-desk` (`--cf-case-cols`, `-mid`, `-narrow`; `Desk.tsx:203-217,288`; `caseColumns.ts:62-70`; `studio.css:285,645,1015`). At 768 px and below the chosen columns go back under the ID as one line (`studio.css:1068-1075`). Compact only makes rows shorter. No button and no next-step text on rows (owner 2026-11-26). `Desk.tsx:456-548`, `caseColumns.ts`, `caseRules.ts:58-69`, `data.ts:154-159`, `caseView.ts:29`. Tasks 0038, 0108, 0124, 0132 (D6). IN USE. Test: `cases0108b.spec.ts` "tags after the name, waiting time turns amber then red, rows carry no button"; `e2e-oidc/caseRows.spec.ts`; `caseRules.test.ts` (rowReason, rowDestination); `caseColumns.test.ts`; `screens0132.spec.ts` "0132 D6" (1440, 1280, iPad landscape and portrait, both densities: ID whole, columns in line, real template; from 1024 px no ticked column or Source value cut).
- **Waiting thresholds** — from `GET /me/case-view` `waiting` (Business Admin setting); default 240/480 min. `caseView.ts:26,29`, `Desk.tsx:143,491`. IN USE.
- **J/K, "/", Esc on Cases** — only while focus is in `.cf-cases`; never in text fields or dialogs. `Desk.tsx:237-263`, `shortcuts.ts:9,17`. U027/U028. A ticked row checkbox counts as a field here (Cases keeps `TYPING_OR_DIALOG`). IN USE. Test: `shortcuts.spec.ts` "J and K work …", "do nothing outside".
- **Review keys R, V, F, J/K, arrows, Esc** — only inside the case list, viewer, decision panel; never in a text field or dialog, but a checkbox is not a field: after ticking "I have reviewed this page" R completes the page check like the button (task 0173, `REVIEW_TYPING_OR_DIALOG`). On the field check R / V are Use printed number / Keep case number. Shift R does nothing (0186). `Review.tsx:217`, `shortcuts.ts:15-16`. U027. IN USE. Test: `shortcuts.spec.ts`, `keyboard.spec.ts`, `review.spec.ts` "task 0173".
- **Ctrl/Cmd K** — page-wide. `CaseFileApp.tsx:95-104`. IN USE. Test: `screens.spec.ts` "find a case or action".
- **Arrow keys in radio/tab groups** — `arrowKeys.ts:7-19`. Task 0089. IN USE (Intake method tabs `Intake.tsx:164`, admin). Test: `keyboard0089.spec.ts` "New case: the capture tabs take the arrow keys".
- **Case panel next step and actions** — `data.ts:124-147`, `CaseDrawer.tsx:225-303,417-437`. Reprocess only on COMPLETED with `canReprocess`. IN USE. Test: `keyboard.spec.ts` "approve …", `caseRows.spec.ts` "Approve from the case card", `cases0108b.spec.ts` "one case in each state".
- **Start a new case for a rejected case** — opens `/intake?id=<primary>` (DOCUMENT_INTAKE). `CaseDrawer.tsx:249,291-300`, `intakeRules.ts:94-97`. U003/U005. IN USE. Test: `newCase.spec.ts` "?id= fills the primary identifier", `intakeRules.test.ts`.
- **Processing step chip (Text/Find/Review/Redact/Exporting)** — `caseRules.ts:132-151`, `CaseDrawer.tsx:80-81,102-106`. Task 0048. IN USE. Test: `caseRules.test.ts` "processing step".
- **Export step in the panel** — Waiting for you / paused / needs IT / ready, with Resend this case (EXPORT_RESEND). `CaseDrawer.tsx:309-388`, `exportRules.ts:281-292,327-330,385-397`. Task 0029/0030/0036. IN USE. Test: `e2e-oidc/exports.spec.ts` (case panel states), `exportRules.test.ts`.
- **Reject case** — fixed reasons LV-REV-010..014; review step needs MANUAL_REVIEW, approval step PACKAGE_APPROVE_DELIVERY. `RejectCase.tsx`, `rejectRules.ts:4,27-31`. Task 0071. IN USE. Test: `rejectRules.test.ts` (reasons = server enum, read from backend source), `caseRows.spec.ts` "task 0071 …", `keyboard0089.spec.ts`.
- **Priority** — Urgent/Normal/Low; Bulk shown disabled. `CasePriority.tsx`, `words.ts:629-636`. Task 0073/0079. IN USE. Test: `sensitivity.spec.ts` "a reviewer changes the priority"; `words.test.ts` "task 0079".
- **Instructions for the AI** — only where the entity switched them on; max 2,000 characters. `CaseInstructions.tsx`, `Intake.tsx:46-47,145-151`, `words.ts:329-337`. Task 0065. IN USE. Test: `sensitivity.spec.ts` "task 0065".
- **Sensitivity line** — read-only; the case level as sent; document level shown only when different. `CaseDrawer.tsx:146-148,479`, `words.ts:586-626`. Task 0021/0022. IN USE. Test: `sensitivity.spec.ts`, `words.test.ts` "0021…".
- **Signature removed line** — `CaseDrawer.tsx:149`, `words.ts`. Task 0050. IN USE. Test: `exports.spec.ts` "a signature removed …".
- **History and Link as new version** — shown from the 2nd batch; "New version" badge when the latest batch brought a version. `CaseDrawer.tsx:569-627`, `batchRules.ts`. Task 0104/0124. IN USE. Test: `batchRules.test.ts`. No e2e test found (search `git grep -n "link-as-version" frontend/securedoc-ui/e2e*`: none).
  - TO BUILD: no batches or versions, so History and "Link as new version" go with the 0104/0124 removal task, done only with the owner's OK (owner Q3, Q10)
- **Deliveries (split documents)** — never the file name; Send now (PENDING/RETRY_PENDING), Send again asks first (DELIVERED). `CaseDrawer.tsx:502-566`, `caseRules.ts:94-113`. Task 0023 B4 / 0117(a). IN USE. Test: `caseRules.test.ts`, `sensitivity.spec.ts` "0117 (a)".
- **Keeping and deleting** — redacted copy, kept original, "Files deleted on <date> (<keep setting> after the case was closed)" when a deletion time is set (`CaseDrawer.tsx:652`, words `caseRules.closedDeletionNote` `caseRules.ts:166-169`, keep setting from the lifecycle's `originalKeepHours`), files-deleted line with reason (`caseRules.ts:171-178`). `CaseDrawer.tsx:629-669`. Task 0115, 0141, 0154 (owner Q2, 30 Nov 2026: a case not delivered has no deletion time and waits for IT; a case closed without delivery, rejected, closed by Support or cancelled, follows the keep settings from the close; the real status stays). IN USE. Test: `caseRules.test.ts` "task 0115", "task 0154".
  - Task 0141 (owner Q2): built; the panel shows a deletion date only for a case closed without delivery.
- **Upload checks before sending** — PDF only, 50 MB, 500 pages, 50 files; numbers repeated from the server ("change both together"). `intakeRules.ts:6-91`. Task 0038, U005. IN USE. Test: `intakeRules.test.ts`, `newCase.spec.ts`.
- **Field input types** — address (5 parts), dropdown (code order or admin order once named), date, date-time (with this computer's offset), email, number, money, multi-value (up to 50 rows), length stop. `components/CaseFieldInput.tsx`, `identity.ts`, `intakeRules.ts:113-127`. Task 0061/0111/0113. IN USE. Test: `caseFields.spec.ts`, `intakeRules.test.ts`, `keyboard0089.spec.ts` "New case: every kind of field".
- **Sensitivity and Priority on New case** — Standard / Normal by default; Normal is not sent. `Intake.tsx:43-44,63-67,212-245`. IN USE. Test: `sensitivity.spec.ts`, `proof0023.spec.ts`.
- **Found text masking** — last 4 only from 8 characters; fixed-width mask; in the list and (0186) in the decision panel too: no full value on the screen. Owner 2026-11-18. `reviewRules.ts:28`. IN USE. Test: `reviewRules.test.ts`, `review.spec.ts` "0186: no full value anywhere".
- **Finish this page** — Task 0186; replaces "Redact all like this" and the session meter (removed). `reviewRules.ts:92` `finishPlan`, `Review.tsx:195`. IN USE. Test: `reviewRules.test.ts`, `review.spec.ts` "0186: Finish this page", `tablet.spec.ts`.
- **Page to check (UNREAD_PAGE)** — several boxes, a tick "I have reviewed this page" needed; "Nothing readable" / "Redact N marks" and "Mark a value" (0186); Keep visible not offered. `Review.tsx:160`, `words.ts:224-232`. Task 0064/0074. IN USE. Test: `review.spec.ts` "task 0074", `keyboard0089.spec.ts`.
- **Second check and final check banners** — `words.ts:267-349`, `Review.tsx:371`. Task 0083 (second check, off by default per owner), 0099, 0119. IN USE. Test: `words.test.ts` "task 0099", "task 0119"; `review.spec.ts` "task 0083".
- **Why asked** — Task 0186: a sentence per reason code with the label words quoted (at most 40 characters), page checks by their reason; no percentage; an unknown code shows a plain sentence and logs `REVIEW_REASON_UNKNOWN code=` once. `words.ts:432` `reviewReason`, `foundSource`. IN USE. Test: `reviewRules.test.ts`, `review.spec.ts` "0186: the reason".
- **Zoom** — 50…300 %, Fit = viewer width up to 150 %. `reviewRules.ts:132-150`; the controls and the mark style are `pageViewer.tsx` (`ZoomControls`, `boxStyle`), shared by Review and the case-field check (0156, moved out of `Review.tsx` unchanged). U020. IN USE. Test: `reviewRules.test.ts`, `review.spec.ts` "zoom".
- **Page image handling** — object URL made/revoked in one effect; failed page says so with Try again. `pageImage.tsx`. Task 0101. IN USE. Test: `review.spec.ts` "0101 …".
- **Case field check (FieldCheck)** — before export; Use printed number (asks first) or Keep case number; reason required before either button unlocks (0258); a scan-read value never replaces a case field, and the button says so (0258 U8); never corrected by LexaVault; documents never move (0186). `FieldCheck.tsx`, `fieldCheckRules.ts`. Task 0107 (owner-approved screen), re-laid out in 0258 (canvas `0ac6c1d0` Main); one case per contract (0104; replaced: every scan or upload is its own case (owner, 29 Nov)). IN USE (Review). Test: `fieldCheckRules.test.ts` (words, changed values, places), `e2e-a11y/screens0258.spec.ts` (layout, locked buttons, scan line, Reject link).
  - TO BUILD: cases are never joined, so the "move to another open case" choice goes (owner Q3)
- **Bulk approval** — `BulkApprove.tsx`, `bulkApproveRules.ts`. Task 0076. IN USE. Test: `bulkApproveRules.test.ts`, `caseRows.spec.ts` "task 0076 …", `keyboard0089.spec.ts`.
- **Unsaved work guard** — Review marks, FieldCheck edits/reason, New case values and unsent files register so an entity switch asks first. `unsavedWork.ts`, `api/pendingWork.ts`; read by `EntitySwitch.tsx:89` (13b). IN USE. Test: `keyboard0089.spec.ts` "switcher with unsaved work".
- **Answer shape checks** — every hook checks the answer; a wrong shape is a "couldn't load" card. `failure.tsx:34-46`, `data.ts:197-377`. IN USE. Test: `errorStates.spec.ts` "Cases with an answer of the wrong shape".
- **Toasts** — at most 3, 4.2 s. `toast.tsx`. IN USE.
- **Page titles** — `words.ts:34-51`, `CaseFileApp.tsx:106-110`. U026. IN USE. Test: `words.test.ts` "U026".
- **Waiting for you nav only when something waits** — `exportRules.ts:214-216`, `CaseFileApp.tsx:89`. Task 0029. IN USE. Test: `exportRules.test.ts`, `exports.spec.ts`.

## Screens, API endpoints and jobs
Routes (`UI/studio/CaseFileApp.tsx:178-208`):
| Route | Component | Capability | Label |
|---|---|---|---|
| `/`, `/case/:caseId` | `Desk` (+`CaseDrawer`) | DASHBOARD_ACCESS | IN USE |
| `/intake` (`?via=upload|scan`, `?id=`/`?for=`) | `Intake` | DOCUMENT_INTAKE | IN USE |
| `/review` (`?case=`) | `Review` | MANUAL_REVIEW | IN USE |
| `/waiting` | `WaitingForYou` | EXPORT_RESEND (+desk) | IN USE |
| `/approvals/link/*` | `ApprovalLink` | any (checks PACKAGE_APPROVE_DELIVERY inside) | IN USE |
| `/packages/new` → `/intake?via=upload`; `/scanner-intake` → `/intake?via=scan`; `/packages/:caseId` → `/case/:caseId` | redirects | — | IN USE only for old bookmarks (search `git grep -n "'/packages/new'\|/scanner-intake" frontend/securedoc-ui/src`: only the routes) |
| `/administration`, `/business-admin`, `/integrations`, `/authentication-admin`, `/platform-admin`, `/audit` | redirects to `/admin/...` | — | old addresses (13b) |
| `/reports`, `/admin`, `/admin/:area`, `/support/*`, `/technical-exceptions/:id`, `/packages/:id/manual-processing`, `/help*` | 13b screens | — | border |
| `*` | → home | — | IN USE |

Backend endpoints called from these screens (via `UI/api/client.ts` unless noted):
| Endpoint | Client method (client.ts line) | Called from | Label |
|---|---|---|---|
| GET `/packages?dashboard=true&offset&limit=100` | `listPackages` 718 | `data.ts:200` (Desk, top bar, Review titles, Find) | IN USE |
| GET `/packages/{id}` | `getPackage` 785 | `data.ts:206,340`; `Intake.tsx:252` | IN USE |
| GET `/packages/{id}/lifecycle` | 797 | `data.ts:212` | IN USE |
| GET `/packages/{id}/derived-deliveries` | 426 | `data.ts:220` | IN USE |
| POST `/packages/{id}/derived-deliveries/{d}/send` | 466 | `CaseDrawer.tsx:514` | IN USE |
| GET `/packages/{id}/batches` | 431 | `data.ts:358` | IN USE |
| POST `/packages/{id}/documents/{doc}/link-as-version` | 436 | `CaseDrawer.tsx:585` | IN USE |
| GET `/packages/{id}/export-jobs` | 744 | `data.ts:304` | IN USE |
| POST `/export-jobs/resend` | 736 | `CaseDrawer.tsx:327` | IN USE |
| GET `/export-jobs/waiting-for-you` | 732 | `data.ts:297` | IN USE |
| POST `/export-jobs/resend-all` | 740 | `WaitingForYou.tsx:121` | IN USE |
| GET `/technical-exceptions/{id}` / POST `…/retry` | 657 / 661 | `data.ts:226`, `caseActionRunner.ts:38` | IN USE |
| GET `/packages/{id}/manual-fallback/eligibility`, POST `…/start` | 944 / 948 | `CaseDrawer.tsx:45`, `caseActionRunner.ts:39` | IN USE |
| POST `/packages/{id}/approve-delivery` | 820 | `caseActionRunner.ts:36` | IN USE |
| POST `/packages/{id}/reprocess` | 801 | `caseActionRunner.ts:37` | IN USE |
| POST `/packages/{id}/{review|approval}/reject` | 816 | `RejectCase.tsx:26` | IN USE |
| PUT `/packages/{id}/priority` | 505 | `CasePriority.tsx:19` | IN USE |
| GET/PUT `/packages/{id}/instructions`; GET `/intake/case-instructions` | 497/501/493 | `CaseInstructions.tsx`, `Intake.tsx:46` | IN USE |
| GET/PUT `/me/case-view` | 709 / 714 | `caseView.ts:43,45` | IN USE |
| GET `/operations/processing-pause` | 761 | `data.ts:334` | IN USE |
| GET `/operations/dashboard?search=&limit=100` | `getOperationsDashboard` 298 | `data.ts:258` (sensitive search) | IN USE |
| GET `/review-items?limit=500` | 881 | `data.ts:234` | IN USE |
| GET `/review-items/{f}/page-preview` | 887 | `Review.tsx:460` | IN USE |
| POST `/review-items/{f}/confirm` / `/dismiss` / `/page-checked` | 916 / 932 / 928 | `Review.tsx:136-140,177` | IN USE |
| GET `/case-field-checks/held` | 441 | `data.ts:365` | IN USE |
| GET `/packages/{id}/case-field-check`; POST `…/decision`; GET `…/page`; GET `…/marks` (0156) | `getFieldCheck` / `decideFieldCheck` / `getFieldCheckPage` / `getFieldCheckMarks` | `data.ts:372`, `FieldCheck.tsx` | IN USE |
| GET `/intake/identifier-definitions` | 229 | `data.ts:239` | IN USE |
| POST `/packages`; POST `/packages/{id}/documents`; POST `/packages/{id}/submit` | 832 / 839 / 867 | `UploadCapture.tsx:97,107,121` | IN USE |
| POST `/bulk-approval/offer`, POST `/bulk-approval` | 806 / 811 | `BulkApprove.tsx:17,45` | IN USE |
| POST `/approvals/link/open`, `/approvals/link/decide` | 645 / 649 | `ApprovalLink.tsx:34,43` | IN USE |
| Scanner Bridge (local) GET `/scanner-status`, GET `/scan-sessions/current`, POST `/scan-sessions`, POST `…/{s}/submit`, `…/{s}/cancel`, `…/{s}/simulator-pdf`, GET `/configuration` | `scanBridgeClient.ts:186-201` | `data.ts:264`, `ScanCapture.tsx` | IN USE |
| Scanner Bridge GET `/scan-sessions/{id}`, GET `/delivery-items`, POST `/delivery-items/{id}/retry` | `scanBridgeClient.ts` | nothing (search below) | NOT CALLED | **Removed in 0143.**
| POST `/packages/{id}/process`, `/finalize`, `/technical-hold` | `triggerProcessing` 871, `finalizePackage` 875, `extendTechnicalHold` 825 | nothing in `UI/` (also listed in `docs/work/0117-report.md:45`) | NOT CALLED |

No background jobs in this area; only SWR polling (intervals in the table rows above: packages 4 s, package 3 s, lifecycle 5 s, export 5 s, queue 5 s, held checks 10 s, waiting 10 s, batches 15 s, deliveries 8 s, pause 30 s, scanner 5 s, scan session 1.5 s).

## Settings and switches
- **Case view (sort, order, columns, density)** — stored server-side per person (`/me/case-view`, changelog `backend/securedoc-infrastructure/src/main/resources/db/changelog/093-user-case-view.xml`); read `Desk.tsx:141-153`, `CaseViewMenu.tsx`. IN USE.
- **Waiting thresholds (amber/red minutes)** — entity Business Admin setting, delivered in `/me/case-view` `waiting`; read `Desk.tsx:143,491`. IN USE.
- **Case instructions enabled** — entity switch (Admin, 13b); read `Intake.tsx:46-47`, `CaseInstructions.tsx:16`. IN USE.
- **Bulk approval enabled/maximum** — server (`/bulk-approval/offer`); read `BulkApprove.tsx:19`. IN USE.
- **Auto-redaction threshold** — from the queue answer `autoRedactThreshold`; read `Review.tsx:362`, `words.ts:366`. IN USE.
- **`VITE_SCAN_BRIDGE_BASE_URL`** — build env; `scanBridgeClient.ts:100`. IN USE.
- **Upload limits** — hard-coded copies of server limits `intakeRules.ts:16-19` ("change both together"). IN USE; risk of drift (no automatic check; search `git grep -n "MAX_UPLOAD_MB\|max-file-size" backend frontend` shows the YAML and this file only — unsure whether a test ties them).
- **`DEFAULT_WAITING` 240/480** — fallback when an older server sends no `waiting` (`caseView.ts:29`). IN USE.
- **Session storage `lexavault.approval-link`** — `approvalLinkStore.ts:4`. IN USE.

## Database tables used
None directly (browser code). Server tables behind the endpoints are in the backend maps. The only table named in this area's comments is the user case-view store (`093-user-case-view.xml`), read and written through `/me/case-view`.

## Borders
- **To map 13b (API client internals, sign-in, theme, build):** `api/client.ts` `request()`, `baseHeaders`, tenant revision, `beginWrite` (used by `uploadDocument` `client.ts:839`); `api/auth.ts`, `api/config.ts`, `api/tenantContext.ts`; `App.tsx` sign-in branches; `SignIn.tsx`, `EntityChooser.tsx`, `EntityMenu.tsx`, `EntitySwitch.tsx` (reads `hasPendingWork`), `AccountMenu.tsx`, `NoAccess.tsx`; `branding/*`, `theme.ts`, `tokens.css`, `index.css`, most of `studio.css`; Admin (`admin/*`, including `admin/shared.tsx` `ConfirmDialog`/`Sheet`/`when` used by `RejectCase`, `BulkApprove`, `CaseDrawer`, `FieldCheck`, `Review`, `WaitingForYou`, `ApprovalLink`), Reports (`reports/*`, links into Cases with `?code=`), Support (`support/*`; `canContinueManually` from `support/supportRules.ts` is used by `data.ts:138`, `caseRules.ts:83`; `technicalProblemText`/`technicalReasonCode` used by `CaseDrawer.tsx:448,459`; ManualCase is the target of Continue manually), Help (`help/*`, `lvCodes.ts`, `lvErrorCodes.generated.ts`: codes shown on rows and in the panel), `entityZone.ts`, `userName.ts`, `compliance/*`, `admin/notificationRules.ts` (`approvalToken`, `DECLINE_REASONS` used by ApprovalLink).
- **Shared word/rule files with 13b:** `words.ts` (policy, bulk-source, columns-admin words at `words.ts:485-542,638-678` are Admin's), `exportRules.ts` (Support and retention parts at `exportRules.ts:332-373,435-623` are Support/Admin's).
- **To backend:** every endpoint in the table above. Detection classes behind findings: see detection map. Case field check server: `backend/securedoc-application/.../casefields/check/*`. Case view server: `backend/securedoc-application/.../caseview/CaseViewService.java`, `backend/securedoc-api/.../controller/CaseViewController.java`.
- **To the Scanner Bridge (separate local service):** `backend/securedoc-scan-bridge/.../api/ScanBridgeController.java`.

## Delete / clean-up candidates
- `caseRules.ts:16-69` `rowAction`, `nextStepText`, `RowAction`, `CAPS` — NOT CALLED (rows carry no button and no next-step text since 0108). Search `git grep -nE "rowAction|nextStepText" frontend/securedoc-ui/src ':!*.test.ts'`: only their definitions. Only `caseRules.test.ts:13-61` uses them. Also OUT OF DATE header comment `caseRules.ts:1-7` ("the one action a row offers"). (Header comment fixed in 0143; the functions stay, test-only.)
- `words.ts:547-564` `NEXT_STEP`, `findingsToReview` — used only by the dead `nextStepText`; `ACTION_WORDS.review/approve/retry` (`words.ts:568-570`) used only by dead `rowAction`. NOT CALLED.
- `exportRules.ts:150-158` `exportNextStep` — NOT CALLED (search: definition only).
- `data.ts:47-48` `CASE_TILES` — NOT CALLED in main code; only a source-text assertion in `exportRules.test.ts:311`. Its comment (7 tiles with Exporting) is OUT OF DATE vs the six boxes (`Desk.tsx:24-26`). Same for comments `data.ts:50-54` and `exportRules.ts:114-117` ("counts under the Exporting tile") vs `Desk.tsx:43`. (Comments fixed in 0143; `CASE_TILES` stays, test-only.)
- `words.ts:88-89` `CASE_GROUPS.stopped`, `CASE_GROUPS.delivered` — DOES NOTHING (search `git grep -nE "CASE_GROUPS\.(stopped|delivered)\b"`: none).
- `exportRules.ts:198` `WAITING_WORDS.nav` — DOES NOTHING (nav uses `NAV.waiting`, `CaseFileApp.tsx:143`).
- `exportRules.ts:121` `EXPORTED` only used inside the same file; fine. `exportRules.ts:371` `destinationCodeLine` — NOT CALLED in main (search: definition only).
- `caseActionRunner.ts:9-14` `CONFIRM_COPY[*].confirm` — DOES NOTHING: the confirm button is always "Confirm" (`CaseDrawer.tsx:267`).
- `scanBridgeClient.ts` `getSession`, `listDeliveryItems`, `retryDelivery` — NOT CALLED (search `git grep -nE "getSession|listDeliveryItems|retryDelivery" frontend/securedoc-ui/src`: definitions only). `getConfiguration` NOT CALLED directly (the token refresh calls `refreshConfigurationToken` itself). **Removed in 0143.**
- `triggerProcessing`, `finalizePackage` `client.ts:868`, `extendTechnicalHold` `client.ts:822` — NOT CALLED (also `docs/work/0117-report.md:45`). `triggerProcessing` removed in 0143; the other two stay (CL-074 named only `triggerProcessing`).
- `.cf-group-head` rules in `studio.css` — NOT CALLED (search `git grep -n cf-group-head frontend/securedoc-ui/src -- '*.tsx'`: none); removed in 0143. `studio.css:301-302` `.cf-case-act` now only used by `support/SupportList.tsx:215`.
- DUPLICATE: `humanize` in `data.ts:163-169` and `admin/shared.tsx:312`. DUPLICATE name: `BULK_WORDS` in `words.ts:638` (migration source) and `bulkApproveRules.ts:7` (bulk approval) — different meanings, same name.
- DUPLICATE: "same rules" capability tests are spelled twice: `caseRules.ts:12-16 CAPS` vs `data.ts:75-94 CAP`; `rejectRules.ts:28-29` hard-codes capability strings instead of `CAP`.
- OUT OF DATE comments: `CaseFileApp.tsx:193` ("the legacy pages stay for the legacy app (App.tsx)") vs 0117 / `App.tsx:278`; `caseActionRunner.ts:8,21-22` and `CaseDrawer.tsx:49` ("the same … as the action button on the Cases row") — rows have no button; `data.ts:119-123` ("Mirrors the real PackageDetailPage", which no longer exists: `git grep PackageDetailPage frontend` finds only this comment); `studio.css:275,287` ("a separate action column … the action column is 170"); `client.ts:700` orphaned doc comment for `listPackages` sits above `getCaseView`. **Fixed in 0143.**

## Suspect bugs, gaps and risks
- **S1 (D1) Case panel hides a waiting field check.** FIXED for the panel and the Cases row in task 0132 (see the D1 path in F3): before, the panel never read the field-check state, offered no Review button and said "No open findings in the current queue". **Still open: the Review nav badge counts findings only** (`CaseFileApp.tsx:83`); `useHeldFieldChecks` (`data.ts:365`) could add the held checks to it.
- **S2 (D5) View menu misaligned.** FIXED in task 0132. **This map's first mechanism was wrong** (checked in a browser in 0132): the zigzag came from the page-wide `input { width: 100%; padding; border }` rule (`src/index.css:55-61`), which made each radio and checkbox as wide as its line and pushed its label right, not from the toolbar wrapping. The fix keeps the controls at 16 px and the labels on one line, and sizes the panel to its longest label (`studio.css:886,898-901`). The toolbar can still wrap at narrow widths (`studio.css:242`, `:920-924`); that was not the defect.
- **S3 (D6) Cases list cuts contract numbers and hides chosen columns.** FIXED in task 0132 (see Case row in Features): before, the main ID had a fixed 220 px column with "…", and every chosen column was squeezed into one cut second line in that cell, in a fixed order. The chosen order now follows the View menu.
- **S4 Review queue capped at 500.** FIXED in 0186 (LV-025): cases from `GET /review-cases`, the panel loads its own case (`useCaseReviewItems`). `listReviewItems(500)` (`data.ts:234`). The badge shows the true total (`CaseFileApp.tsx:83`) but a case whose findings fall beyond the first 500 gets no findings in its panel (`Desk.tsx:126,402`), so it shows "No open findings" and no Review button (same symptom as S1).
- **S5 Case list capped at 5,000.** `client.ts:715-726` stops at 50 pages; counts and groups are then wrong without a warning (Task 0111 comment `client.ts:700` says "so the counts are true").
- **S6 Sensitive search limited to 100 matches** (`data.ts:258`) and Find (palette) does no sensitive search at all (`CommandPalette.tsx:51-53`), so Find cannot find a case by a sensitive value that the Cases filter can.
- **S7 Waited time uses last update.** "Waiting since" and the amber/red colours use `updatedAt` (`Desk.tsx:490,543`, sort `caseView.ts:85`); any change (for example a priority change, `CasePriority.tsx`) restarts the clock. Unsure whether the server's `updatedAt` changes on priority edits.
- **S8 Conflicting words after files are deleted.** `caseRules.ts:156` (NOT_DELIVERED_IN_TIME) said "Send it again to process it." while the panel body says "Processing again and resending need its files, so they are not offered." (`CaseDrawer.tsx:396`). FIXED (0141): the text is now "It was not exported; it was closed without delivery and its files were deleted." (test `caseRules.test.ts:136`). [MOOT: owner Q2]
- **S9 "Link as new version" vs owner decision.** Owner said "every scan joins the open case as a new version, no operator pick"; replaced: every scan or upload is its own case, no versions (owner, 29 Nov). The panel offers a person a pick for POSSIBLE_VERSION files (`batchRules.ts:69-86`, `CaseDrawer.tsx:610-615`, Task 0124). It is for same-name, different-bytes files from any source, so maybe compatible; flag for owner (unsure). [MOOT: owner Q3, Q10 — no versions, so the pick goes with the removal task]
- **S10 Result says "Case opened" for every upload** (`Intake.tsx:256`). Under 0104 a later arrival for a contract joins the open case; whether manual `POST /packages` joins an open case is unsure (backend intake map: `CaseBatchIntake.java:36`). If it does, the words mislead. [MOOT: owner Q3 — every upload is its own case, so "Case opened" is right]
- **S11 Upload limits copied by hand** (`intakeRules.ts:6-19`): drift risk; no test reads the server value (unsure, see Settings).
- **S12 Scan Bridge first write always fails once.** `browserRequestToken` starts null (`scanBridgeClient.ts:103`) and nothing reads `/configuration` up front, so the first mutating call is refused and retried after a token refresh (`:164-167`). Works, but each first start costs an extra refused request; a bridge that answers with a different error code on a missing token would fail outright.
- **S13 Bulk selection vs paging:** `approvable` uses every case in the group (`Desk.tsx:191`) while only 25 rows are drawn (`:198`); hidden cases cannot be ticked but `keepSelectable` keeps them selected after refresh only if ticked before. Low risk.
- **S14 Local-only filter on hidden rows:** a text filter opens all groups (`Desk.tsx:188`) but paging still limits each to 25, so "No case matches" is not shown while matches exist below "Show more" — correct; noted only.

## Tests
Unit (node `--test`, in `npm run test:vocabulary`, `package.json:13`; part of `test:standalone` `:16`):
- `UI/studio/caseRules.test.ts` — rowAction/nextStepText (dead code), delivery names never file names, rowReason/rowDestination, processing step, deliverySendAction, files-deleted line.
- `UI/studio/reviewRules.test.ts` — bulk plan, masking, why-asked, zoom/Fit, already-decided (409 + code only), unplaced note; 0258: the same count words everywhere, file names without the case number.
- `UI/studio/intakeRules.test.ts` — limits line, refusals, PDF header, page count fail-closed, `?id=`/`?for=`, scanner name, result words, code order, length stop, dropdown names.
- `UI/studio/batchRules.test.ts` — possible versions, batch heading/summary, history threshold, New version badge.
- `UI/studio/bulkApproveRules.test.ts` — own case blocked, maximum, result lines.
- `UI/studio/fieldCheckRules.test.ts` — heading, pills, found line, changed values (never hidden/uncorrectable), first/next match, caption; 0156: the new outcomes, offered values only, the contract question, "Match 1 of N"; the case panel's waiting heading names the fields and never a value, the owner's "how to stop" words (0132); 0258: the panel title, the one-line place, the scan rule and its words.
- `UI/studio/caseColumns.test.ts` — the Cases list's columns: View menu order, ID track never shrinks, other columns give way, Source slot, measured widths, templates per width (0132).
- `UI/studio/rejectRules.test.ts` — reasons equal the backend enum (reads Java source), who may reject, row reason.
- `UI/studio/words.test.ts` — vocabulary, placeholders, page titles, sensitivity, final/second check, pause banner; some source-text assertions on `Desk.tsx`/`data.ts` (`:153-157`).
- `UI/studio/exportRules.test.ts` — export words/states (backend enum read from Java), product-name rule, timings, Cases tile source-text checks (`:300-321`).
Playwright a11y (`e2e-a11y`, `test:a11y`): `cases0108.spec.ts` (View menu), `cases0108b.spec.ts` (volume, boxes, tags, pill, card), `cases0111.spec.ts` (counts, cancelled, row opens), `keyboard.spec.ts`, `keyboard0089.spec.ts`, `shortcuts.spec.ts`, `screens.spec.ts` (axe scans of Cases, panel, Find, New case, Review, Approval link), `states0089.spec.ts`, `reflow.spec.ts`, `screens0132.spec.ts` (D1 panel and Review line, D2, D4 leave question, D5 View menu, D6 columns; axe scans; `P0132_PROOF=1` writes the report pictures); `screens0258.spec.ts` (Needs you folds and its empty line; the field check as drawn: list row, cards, locked buttons, scan line, Reject link, level columns; axe scan); proofs (`proof*.spec.ts`) run only with env flags (`playwright.a11y.config.ts:19`).
Playwright with mocked OIDC (`e2e-oidc`, `test:oidc-signin`): `caseRows.spec.ts`, `caseFields.spec.ts`, `newCase.spec.ts`, `review.spec.ts`, `sensitivity.spec.ts`, `exports.spec.ts`, `errorStates.spec.ts`, `notifications.spec.ts` (approval link).
Tablet (`e2e-tablet/tablet.spec.ts`, `test:tablet`): Cases, panel, Review, Waiting for you by touch.
Export end-to-end (`e2e-export/export.e2e.spec.ts`, separate config, real stack): export scenarios; not in `test:standalone`.
**Important behaviour with no test:** the FieldCheck screen's decision request itself (0258 checks the layout and the locked buttons, not the POST); the Review badge not counting field checks; Link as new version (unit only); the 500-item queue and 5,000-case caps; `needsYou` has no unit test; Scanner Bridge token refresh.

## Files read (every main file, with line count)
`UI/App.tsx` 289 (routing part; sign-in branches are 13b's) · `UI/main.tsx` 25 · `UI/studio/CaseFileApp.tsx` 216 · `UI/studio/Desk.tsx` 550 · `UI/studio/caseView.ts` 99 · `UI/studio/CaseViewMenu.tsx` 109 · `UI/studio/data.ts` 376 · `UI/studio/CaseDrawer.tsx` 683 · `UI/studio/caseActionRunner.ts` 54 · `UI/studio/CasePriority.tsx` 38 · `UI/studio/CaseInstructions.tsx` 41 · `UI/studio/RejectCase.tsx` 57 · `UI/studio/rejectRules.ts` 31 · `UI/studio/atoms.tsx` 46 · `UI/studio/toast.tsx` 34 · `UI/studio/pageImage.tsx` 40 · `UI/studio/Review.tsx` 610 · `UI/studio/reviewRules.ts` 150 · `UI/studio/FieldCheck.tsx` 175 · `UI/studio/fieldCheckRules.ts` 147 · `UI/components/CaseFieldInput.tsx` 90 · `UI/studio/Intake.tsx` 271 · `UI/studio/intakeRules.ts` 127 · `UI/studio/UploadCapture.tsx` 232 · `UI/studio/ScanCapture.tsx` 182 · `UI/api/scanBridgeClient.ts` 226 · `UI/studio/identity.ts` 145 · `UI/studio/CommandPalette.tsx` 130 · `UI/studio/BulkApprove.tsx` 76 · `UI/studio/bulkApproveRules.ts` 37 · `UI/studio/ApprovalLink.tsx` 95 · `UI/studio/approvalLinkStore.ts` 30 · `UI/studio/batchRules.ts` 88 · `UI/studio/caseRules.ts` 167 · `UI/studio/WaitingForYou.tsx` 150 · `UI/studio/failure.tsx` 170 · `UI/studio/words.ts` 720 · `UI/studio/exportRules.ts` 623 · `UI/studio/shortcuts.ts` 17 · `UI/studio/arrowKeys.ts` 19 · `UI/studio/unsavedWork.ts` 18 · `UI/api/pendingWork.ts` 53 · `UI/studio/caseColumns.ts` 103 (task 0132) · `UI/studio/EntityZoneContext.ts` 15 · `UI/studio/help/LvCodeLink.tsx` 19.
Partly read: `UI/studio/studio.css` 1053 (lines 150-345, 630-700, 860-960: buttons, Desk, rows, drawer, responsive, View menu, Cases at volume; the rest is 13b's theme) · `UI/api/client.ts` 1131 (the methods listed above, lines 225-320, 420-510, 640-665, 700-960; internals are 13b's) · `UI/types/index.ts` 1299 (PackageSummary/PackageDetail 215-256 only).
Main files read in full: 44.
