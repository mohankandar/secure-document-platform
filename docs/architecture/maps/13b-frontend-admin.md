# Map: Frontend — admin, platform, reports, support and the app shell (13b)
_Built from commit 336cdc2 by a line-by-line read. Update this file in the same commit as any change to this area._

All paths below are relative to `/tmp/sdp`. `UI/` stands for `frontend/securedoc-ui/`.

## What this area does (plain English, 5-15 lines)
This is the part of the web screens that is not case work. It signs people in through the organisation's login system (OIDC with PKCE), lets them pick or switch an entity, and draws the shell around every screen: the top bar with the brand, the navigation, the entity name/switch, the "Find a case or action" box, and the account menu (theme Light/Dark/System, Help: error codes, Sign out, and in local test mode a role picker).
Inside the shell it holds:
- **Admin**: Redaction & retention (sensitive data presets, keeping and deleting, report targets, export retention, Cases page timings), Case fields, Integrations (receiving, document store, sending by barcode, routing rules, watched folder level, source priority, Bulk migration), Sign-in (test and change the login system), Entities, Notifications (mail account, which messages), Licensing (read-only), Platform operations (health, queue, workers, processing storage, branding, usage data) and Audit trail (records, export, grant history, compliance report full edition).
- **Reports**: three tabs (Overview, Daily intake and delivery, Operations), CSV export, "What LexaVault did for you", Automation, compliance report summary edition.
- **Support**: problems list and problem page (retry / close), Export (IT groups, destinations), Status (dependency checks, diagnostic bundle), and Continue manually.
- **Help**: the error-code guide, which works even in a tab with no session.
- **The API client** (`UI/src/api/client.ts`): every call to the backend, with the session/tenant headers.
Nothing here decides security: every screen only hides what the server would refuse; the server checks again (`UI/src/api/tenantContext.ts:14-17`; "Each area re-checks its own capability", `UI/src/studio/data.ts:96`; `supportRules.ts:2-3`).

## Main flows

### F1. Page load, sign-in and entering an entity (OIDC mode)
1. `UI/src/main.tsx:12` `takeApprovalLinkFromAddress()` moves an approval-link token out of the address into sessionStorage (`UI/src/studio/approvalLinkStore.ts:25-30`), so it is never a referrer to the login system.
2. `UI/src/main.tsx:17` if the address is `/help/error-codes…` and there is no token and not local mode, render `HelpAlone` (static guide, no API call) instead of `App`.
3. `UI/src/App.tsx:72-156` (effect): `handleOidcCallback()` (`UI/src/api/auth.ts:72`) exchanges `?code` once (single-flight, StrictMode safe, `auth.ts:81-89`), checks `state` and PKCE verifier (`auth.ts:105-108`), stores tokens in **sessionStorage** (`auth.ts:224-236`), strips the query (`auth.ts:146`).
4. `App.tsx:89` `apiClient.getAvailableOidcTenants()` → `GET /api/v1/me/tenants`. 0 choices → NoOrganizationError → NoAccess. 1 choice → selected. Several → the one with `lastUsed` (task 0058, `App.tsx:102-111`) else the chooser (`EntityChooser`).
5. `App.tsx:122` `getCurrentUser()` → `GET /api/v1/me`; a 403 on the "last used" entity falls back to the chooser (`App.tsx:123-129`). On success roles and capabilities are stored in module memory (`UI/src/api/config.ts:8-41`).
6. Errors: 403 → `NoAccess` with the server's LV code, else LV-AUT-002 (`App.tsx:141-147`, `UI/src/studio/lvCodes.ts:75-80`); 401 → session cleared, "expired" message; other → "Sign-in could not be completed".
7. Choosing in the chooser / switching later: `enterTenant` (`App.tsx:191-219`): `GET /me` with `X-Selected-Tenant-Id` (asks without changing), then `POST /me/entity` (records the switch, task 0058) — only then `setSelectedOidcTenant` (bumps a revision and fires `lexavault:tenant-context-changed`, `tenantContext.ts:20-32`), re-reads `/me`, navigates to `/`. A refused/unrecordable switch changes nothing.
8. `App.tsx:279-291` renders `BrandingProvider` → `CaseFileApp`, both **keyed by tenant**, so a switch unmounts the whole workspace and its private SWR cache (`CaseFileApp.tsx:40,48`).

### F2. Local security mode (developer / test)
- `UI/src/api/auth.ts:1`: mode = `VITE_SECURITY_MODE`, else **LOCAL in `vite dev`**, OIDC in a build.
- `UI/src/api/config.ts:52-59`: LOCAL sends `X-Tenant-Id` (the demo entity `30216241-…`, or the one picked in "Test entity · local only", task 0272, `localEntity` `:20-22`), `X-Actor-Id` (fixed), `X-Actor-Roles` = the role chosen in the account menu's "Test role · local only" (`AccountMenu.tsx:145-156`). `App.tsx:158-176` re-reads `/me` when the role changes (`handleRoleChange`, `App.tsx:174`). The server decides whether header identity is accepted.

### F3. Every API request (`UI/src/api/client.ts:96-146`)
1. Non-GET requests are counted as "writes in flight" (`client.ts:97-101`, `pendingWork.ts:13-22`).
2. Headers: JSON, identity (Bearer token after a refresh when within 60 s of expiry, `auth.ts:157-178`; `X-Selected-Tenant-Id`), new `X-Correlation-Id` (`config.ts:24-40`).
3. If the tenant selection or its revision changed while the token was refreshed, the request is aborted before send, and its answer is dropped if it changed during the request or the body read (`client.ts:106-118,141-143`).
4. 401 in OIDC → `expireOidcSession()` → App shows "Your organization session has expired" (`client.ts:122-124`, `App.tsx:60-70`).
5. Errors are thrown as `{...body, httpStatus, httpStatusText}`; JSON is returned parsed; anything else returns the raw `Response` (used for blobs).
6. Six methods call `fetch` directly and skip steps 1(partly), 3 and 4: `getFieldCheckPage` 455, `uploadDocument` 839 (counts the write itself), `getReviewPagePreview` 887, `getManualFallbackPagePreview` 956, `downloadRedactedArtifact` 1063, `exportAuditRecords` 1119.

### F4. The shell (`UI/src/studio/CaseFileApp.tsx`)
1. No capability of desk/intake/review/reports/support/any admin → `NoAccess` (`CaseFileApp.tsx:42`).
2. Providers: private SWR cache, `ToastProvider`, `EntityZoneContext` (entity time zone from `/me`, task 0058).
3. Approval link held before sign-in → navigate to `/approvals/link` once (`:64-67`).
4. Nav counts: Cases "need you" (packages poll every 4 s, `data.ts:200-203`), Review open findings (5 s), "Waiting for you" (EXPORT_RESEND, only while a destination refused something, task 0029), Support red badge = export groups needing IT + raised reach alert (task 0037).
5. Ctrl/⌘ K toggles the command palette (`:90-99`). Page title = `screenTitle(path, brand)` (U026, `words.ts:34-51`).
6. Home route by first capability (`:107`). Routes `:173-203`; legacy addresses redirect (`/administration`, `/business-admin`, `/integrations`, `/authentication-admin`, `/platform-admin`, `/audit`, `/packages/new`, `/scanner-intake`, `/packages/:id`).
7. One `ErrorBoundary` per route (`failure.tsx:166-170`): a broken screen shows a "couldn't be loaded" card with reference; top bar keeps working.

### F5. Entity switch in the top bar (`EntityMenu.tsx`, `EntitySwitch.tsx`)
1. On mount `actions.list()` (App's `listSwitchableTenants`, `App.tsx:179-183`): fewer than 2 entities → plain name.
2. Opening the menu re-reads the list. Choosing: if `hasPendingWork()` (a write in flight, or a screen registered unsaved work through `useUnsavedWork`) → "Stay / Switch anyway" alertdialog (`EntityMenu.tsx:97-106`); else `enter()` (F1 step 7). Refused → "Could not switch to X. You are still in Y."

### F6. Admin settings card save (`UI/src/studio/admin/shared.tsx:33-114` `SettingsCard`)
1. The card keeps a `draft` and a `baseline` (the saved value as JSON). The draft is replaced only when the saved value's **content** changes (`shared.tsx:56-66`; task 0132, D4). Before 0132 any new `value` object replaced it, so saving another card or a re-render threw unsaved changes away (was S1).
2. Dirty = JSON of draft ≠ saved value (`shared.tsx:67`); dirty or saving registers unsaved work **with the card's own save** (`shared.tsx:70`), read by the entity switch and by the leave question (F6a).
3. Save → card's `onSave` (client checks, then API) → toast, resolves true; on an error the message is shown in the card and it resolves false (`shared.tsx:74-87`). While dirty the footer says "Unsaved changes: nothing is saved until you choose Save changes." next to Save changes (`shared.tsx:102`, `admin.css:61`).
4. PolicyArea and FieldsArea feed every card from the one `GET /business-admin/configuration` answer (`useBusinessAdmin`, `shared.tsx:14-16`) and write back with `mutate(next, {revalidate:false})` (`PolicyArea.tsx:585`, `FieldsArea.tsx:313,327`).

### F6a. Leaving a screen with unsaved changes (task 0132, D4) (`UI/src/studio/LeaveGuard.tsx`)
1. `LeaveGuard` wraps the workspace (`CaseFileApp.tsx:51-54`). It asks only when a screen registered unsaved work (`hasUnsavedWork`, `pendingWork.ts:38-40`); a write in flight alone does not ask (it goes on anyway).
2. What asks: a click on any link inside the app to another screen (capture-phase listener before React Router, `LeaveGuard.tsx:58-68`, `internalTarget` `:31-38`); the test-role switch and Sign out (`CaseFileApp.tsx:171-172`); Find (Ctrl/Cmd K) going to a screen (`CommandPalette.tsx:39`); closing or reloading the tab (the browser's own question, `beforeunload`, `LeaveGuard.tsx:71-79`). The entity switch keeps its own question (F5).
3. The dialog "You have unsaved changes": Stay / Discard changes, plus **Save and leave** when every registration can save itself (`canSaveUnsavedWork`, `pendingWork.ts:43-45`). Save and leave runs each card's save (`saveUnsavedWork`, `:48-53`) and leaves only if all saved; otherwise "The changes could not be saved. They are still on the screen." (`LeaveGuard.tsx:90-100`).
4. Not covered: the browser Back button (the app uses `<BrowserRouter>`, which has no route blocker).

### F7. Case field edit: Apply to list, then Save (D2/D4) (`UI/src/studio/admin/FieldsArea.tsx`)
1. Edit or "Add case field" opens `IdentifierEditor` in a Sheet (`FieldsArea.tsx:89-184`); its text says "Changes wait in the Case fields card. Nothing is saved until you choose Save changes there." (`:103`).
2. "Apply to list"/"Add to list" (`FieldsArea.tsx:110`; "Apply" before task 0132) runs `identifierIssue` (`:51-72`) on the whole list and, if fine, puts the field into the card draft and closes the sheet (`:192-203`).
3. Only the card's "Save changes" calls `PUT /business-admin/identifiers` (`FieldsArea.tsx:310-314`), with "000 = Club" lines turned into codes + names (`:74-82`, task 0113).
4. Leaving the Admin tab, closing the sheet (Esc/Close/Cancel) or a re-render that hands the card a new `value` loses the staged change with no warning (see Suspects S1, S2).

### F8. Reports (`UI/src/studio/reports/Reports.tsx`)
1. Tab from `?tab=` (`dailyRules.ts:23`); default period Today for Daily, 30 days otherwise; periods are days of the entity's zone (`dailyRules.ts:30-45`, task 0058).
2. Overview/Operations: `GET /operations/reports?from&to&sourceSystem&level`; Daily: `GET /operations/reports/daily`. Shape checked (`Reports.tsx:218-224`, `dailyRules.ts:117-121`).
3. Cards: What LexaVault did for you + Automation (only with REPORT_EXECUTIVE_VIEW), headline, trend (keyboard chart, U027), service levels; Operations (REPORT_OPERATIONAL_VIEW): own-entity queue, pipeline (links to `/?stage=`), backlog, retention, timing, breakdowns.
4. Export CSV (REPORT_EXPORT): `GET /operations/reports/{tab}/export` (`Reports.tsx:74-91`).
5. Compliance report button (COMPLIANCE_REPORT_SUMMARY) → `POST /compliance-reports`.

### F9. Support problem → action (`UI/src/studio/support/ProblemDetail.tsx`)
1. From Support row: `GET /support/incidents/{id}[?tenantId]`; from a stopped case: `GET /technical-exceptions/{packageId}` then its incident.
2. `problemActions` (`supportRules.ts:475-484`): Retry needs TECHNICAL_RETRY and (with an incident) package status FAILED; "Close the problem" actions need TECHNICAL_HOLD_MANAGE; nothing for another organisation.
3. Confirm → `POST /support/incidents/{id}/actions` `{action, holdDays}` or, without an incident, `POST /technical-exceptions/{id}/retry`.

### F10. Approval link (task 0059) (`UI/src/studio/ApprovalLink.tsx`)
Token taken from path into sessionStorage (`approvalLinkStore.ts`), address replaced by `/approvals/link`; only a person with PACKAGE_APPROVE_DELIVERY is asked (`ApprovalLink.tsx:24`); `POST /approvals/link/open` (decides nothing), then `POST /approvals/link/decide` with token in the body, a decline needs a reason code (`notificationRules.ts:85-90`).

## Features and rules
(Labels: IN USE / NOT CALLED / DOES NOTHING / DUPLICATE / OUT OF DATE / SUSPECT.)

**Sign-in and session**
- **Branded loader on Reports and Admin** — `Reports.tsx:171` and every Admin area's `Loading` (`admin/shared.tsx:30`) use `PageLoader` (map 13a, "Branded loader"); nothing before 300 ms. Sign-in, chooser and switching screens keep their text. Task 0262 (U9). IN USE. Test: `e2e-oidc/brandLoader.spec.ts`.
- **OIDC Authorization Code + PKCE (S256)** — `UI/src/api/auth.ts:280-299`; `prompt=login&max_age=0` when "Sign in with a different account" after a refusal (`App.tsx:265`). IN USE. Test: `e2e-oidc/signinRace.spec.ts` (StrictMode, one/two/no entity, refused /me), `e2e-oidc/idpErrorConsole.spec.ts`.
- **IdP error body never logged** — only an OAuth `error` word matching `^[a-z_]{1,64}$`, else "unknown". `auth.ts:23-30`. Task 0023 B6. IN USE. Test: `idpErrorConsole.spec.ts` (3 tests: exchange refused JSON/non-JSON, refresh refused).
- **Token refresh 60 s before expiry, single-flight; network failure keeps the session; 400/401 ends it** — `auth.ts:157-222`. IN USE. No unit test; covered in e2e only indirectly (`idpErrorConsole.spec.ts` refresh case).
- **Tokens kept in sessionStorage** (`securedoc.oidc.*` keys) — `auth.ts:2-8,224-236`. IN USE. See S9.
- **Signed-in name on NoAccess, display only** — `auth.ts:346-358`, `NoAccess.tsx:26`. Task 0026. IN USE. Test: `e2e-oidc/errorStates.spec.ts` ("shown to the person only: never in the console or sent").
- **Land on the entity used last** — `App.tsx:102-111`. Task 0058. IN USE. Test: `e2e-oidc/entitySwitch.spec.ts` (lands on last, refused last → chooser, not-in-choices never entered).
- **Switch is recorded first; unrecordable switch not made** — `App.tsx:189-197`. Task 0058. IN USE. Test: `entitySwitch.spec.ts` ("every choice and switch is recorded first").
- **Stale tenant answers dropped** — `client.ts:106-118,141-143`; revision `tenantContext.ts:6-7,26-31`. IN USE. Test: `entitySwitch.spec.ts` ("a request still in flight during the switch is discarded").
- **Unsaved work asks before a switch or leaving a screen** — `pendingWork.ts`, `unsavedWork.ts`, `EntitySwitch.tsx:89`, `LeaveGuard.tsx` (F6a, task 0132). IN USE. Test: `entitySwitch.spec.ts`; `e2e-a11y/screens0132.spec.ts` "0132 D4" (Stay, Save and leave, Discard, a failed save, another card's save keeps the draft). The role-switch path has no browser test (that menu exists only in local mode).
- **Local test-role picker only in LOCAL mode** — `AccountMenu.tsx:145`. IN USE. Test: `entitySwitch.spec.ts` ("no test-role picker outside local security mode"); `src/security/uiAuthorization.test.ts` (role list = backend roles).
- **Role names list `ROLE_OPTIONS`** — `UI/src/security/uiAuthorization.ts:3-10`; used by AccountMenu (`:95,141`) and `auditRules.ts:391`. IN USE. DUPLICATE of `ROLE_WORDS` (`notificationRules.ts:62-64`, different words: "IT Administrator" vs "IT Admin").
- **`canAccessSurface` / `hasCapability`** — `uiAuthorization.ts:12-28`. NOT CALLED in main code (search `git grep -w canAccessSurface`: only `uiAuthorization.test.ts`, `docs/work/ui/U018-report.md`). The real gates are `CAP`/`ADMIN_CAPS` in `UI/src/studio/data.ts:75-97` (border 13a). Test `uiAuthorization.test.ts` proves the role→surface table against the Java policy copy, but on a function screens don't use.

**Shell**
- **Brand in top bar** — compact or primary logo, short name (`CaseFileApp.tsx:118-123`); accessible name "X home" (`words.ts:9-12`). IN USE. Test: `words.test.ts` (brand link name).
- **Page titles per screen** — `words.ts:31-51`; `ADMIN_TITLES` lacks `entities` and `licensing` (those tabs read "Admin · LexaVault"). U026. IN USE. Test: `words.test.ts` ("every screen has its own page title").
- **Theme Light/Dark/System** — `UI/src/studio/theme.ts` (localStorage `lexavault.theme`, `data-theme` and `color-scheme` on `<html>`, meta theme-color; "System" removes the key and follows the OS). Loaded before sign-in by SignIn/EntityChooser/NoAccess/HelpAlone (tasks 0022 A3, 0023 A2). IN USE. Test: `e2e-a11y/proof0022.spec.ts`, `proof0023.spec.ts`, `proof.spec.ts`, `shortcuts.spec.ts` (theme seen). No unit test.
- **Account menu keyboard (real menu)** — `AccountMenu.tsx:70-100`. IN USE. Test: `e2e-a11y/keyboard*.spec.ts`, `screens.spec.ts` ("account menu").
- **Initials and second name line** — `UI/src/studio/userName.ts`. U020. IN USE. Test: `userName.test.ts` (5 tests).
- **Display name "J. Park"** — `AccountMenu.tsx:217-222` `displayName`. IN USE. No test found.
- **Command palette** — `UI/src/studio/CommandPalette.tsx`: actions by capability + up to 5/8 cases matched on non-sensitive identifier values. IN USE. Test: `e2e-a11y/screens.spec.ts` ("find a case or action").
- **Single-key shortcut zones** — `UI/src/studio/shortcuts.ts:9-17` (read by 13a's Desk/Review; Review's own list without checkboxes, task 0173). U027. IN USE. Test: `e2e-a11y/shortcuts.spec.ts`.
- **Arrow keys in radio/tab groups** — `UI/src/studio/arrowKeys.ts`. Task 0089. IN USE (Policy, Audit, Reports, Support). Test: `e2e-a11y/keyboard0089.spec.ts`.
- **Toasts (max 3, 4.2 s, polite live region)** — `UI/src/studio/toast.tsx:15-18`. IN USE. No unit test.
- **Answer-shape checks and the "couldn't load" card** — `UI/src/studio/failure.tsx:38-46,113-145`; reference `ui-xxxxxxxx` for browser-found failures. IN USE. Test: `e2e-oidc/errorStates.spec.ts` (wrong shape on Reports, Admin policy, Cases; card failing while drawing).
- **Branding provider** — `UI/src/branding/BrandingContext.tsx`: `GET /branding/current`; sets page title, favicon, `--brand-secondary`; accent fixed `#315CF4` (task 0038, `:18-19`). IN USE. See D-list (secondary colour, organisation name, refresh).
- **LV error codes on screen** — `UI/src/studio/lvCodes.ts` over the generated registry `UI/src/studio/lvErrorCodes.generated.ts` (165 codes, written by backend `LvErrorCodeFrontendFileTest`, header lines 1-3). Task 0025, 0026. IN USE. Test: `lvCodes.test.ts` (lookup, fallback LV-SYS-001, label format, errorText, no-access title, counts 165).
- **Error code guide (Help › Error codes)** — `UI/src/studio/help/ErrorCodes.tsx`, `guideRules.ts`, `LvCodeLink.tsx` (opens in a new tab, `rel=noopener`), `HelpAlone.tsx` (no session). Task 0082, 0117. IN USE. Test: `guideRules.test.ts` (6 incl. "no screen shows a code without the link"), `e2e-oidc/errorCodes.spec.ts` (7), `e2e-a11y/guides0095.spec.ts`.
- **Vocabulary module `words.ts`** — one name per stage/place/sensitive type/level/priority; LV-based problem words (`problemReason`, `:682-686`). IN USE. Test: `words.test.ts` (catalog kinds read from the backend's kinds list `securedoc-domain/src/main/resources/detection/kinds/kinds.properties`, task 0317: every kind but the AI-only person name, and the kinds off by default; names, placeholders, page titles, levels, LV codes, Bulk, final check 0099/0119, pause banner 0116).
- **Time zone of the entity** — `UI/src/studio/entityZone.ts`, `EntityZoneContext.ts`. Task 0058. IN USE. Test: `entityZone.test.ts` (DST midnights, calendar days, fallback); `e2e-oidc/adminEntities.spec.ts` (Reports and compliance report use the entity zone).
- **Product-name guard** — `scripts/ci/check-product-names.sh` (task 0042/0045) reads `scripts/ci/product-names.txt`; run in CI job `product-names` (`.github/workflows/ci.yml:182-188`). The screens' "no other product" checks read the same file: `UI/src/studio/exportRules.test.ts:157-160`, `UI/src/studio/reports/dailyRules.test.ts:75`. IN USE. See S11 (names it does not catch).
- **Vocabulary/words test suite** — `package.json` script `test:vocabulary` runs 31 `*.test.ts` files with `node --experimental-strip-types --test` (`UI/package.json:13`); CI leg "auth, vocabulary, ui-framework, oidc-signin" (`.github/workflows/ci.yml:99-102`).
- **UI framework guardrails** — `UI/src/security/uiFrameworkContract.test.ts`: raw hex colours only in `tokens.css`; tokens.css imported before index.css; breakpoint set 640/768/900/1024/1200/1280/1400; root/`scripts/testing` script copies identical; build script runs `test:ui-framework`. Task 0117. IN USE.
- **E2E port allocation** — `UI/e2ePorts.ts`, test `src/security/e2ePorts.test.ts` (4 suites take ports from it, no reuse). Task 0068.

**Admin — Redaction & retention (`PolicyArea.tsx`)**
- **Presets Strict/Balanced/Light/Custom** — `policyRules.ts:49-86` ported from server `PolicyPreset.of` (task 0016); owner wording 2026-11-20 (`:66`). IN USE. Test: `policyRules.test.ts` (18), `e2e-oidc/adminSafePolicy.spec.ts` (19).
- **Preview estimate (300 ms debounce, one job, latest wins) and confirm step when fewer findings would go to a person** — `policyRules.ts:100-280`, `PolicyArea.tsx:64-78,195-308`; `GET /business-admin/sensitive-data-policy/estimate`. Task 0019 B2 / 0020 A1 / U023. IN USE. Test: same two.
- **What is redacted: presets and kinds, drawn from the kinds list (task 0322)** — `PolicyArea.tsx:157-165` renders `KindsSection.tsx:1-84` from `GET /business-admin/kinds` (`client.ts` `getKindsList`, guard `PolicyArea.tsx:32`; Loading, or an error with nothing to switch: fail closed). Presets Card (PCI DSS) and Financial (GLBA) as switches, Health greyed "Coming", FRCP 5.2 hidden unless in use, Europe planned (`kindsRules.ts:43-49`); every kind by the list's group with its switch, "We suggest", whose and what stays visible; "Use our suggestions" (`toSuggestions`); turning off a kind suggested on asks once ("Leave these values visible?"). Nothing is locked unless the list says `locked`. A kind the list adds appears with no screen change (plug-in test). Until the first save a review notice shows and Save reads "Save my choices" (`policyReviewed`, `PolicyArea.tsx:94-111`). IN USE. Test: `kindsRules.test.ts`, `adminSafePolicy.spec.ts` ("0322"), `keyboard0089.spec.ts`.
- **Switches: searchable redacted pages (0044, default on), vision + threshold (0064, default on 85%), final-check re-read (0119, default on), second check (0083, default off — `secondCheckEnabled === true`, `PolicyArea.tsx:174`), document context / people on every page (0065, default off; warns if Person name off)** — `PolicyArea.tsx:166-176`. IN USE. Matches owner decision "second check off by default". Test: `adminSafePolicy.spec.ts` (vision), others no direct test found.
- **Keeping and deleting** — originals max = server `maximumOriginalRetentionHours` else 168 h; redacted copies max = server `maximumRedactedCacheHours` (168 h since task 0141); supervisor approval switch (`PolicyArea.tsx:310-344`, `adminRules.ts:131-136`). No "Keep stopped cases for" field since 0141 (owner Q2: a case not delivered is kept until IT acts); `updateLifecyclePolicy` no longer sends `neverExportedHoldHours` (`client.ts:271`). Task 0115, 0141. IN USE. Test: `adminRules.test.ts` ("task 0115/0141: no keep period goes above 7 days; there is no keep time for stopped cases"), `e2e-oidc/adminBusiness.spec.ts`, `e2e-a11y/helpTip.spec.ts` (no `keepStopped` help).
  - Task 0141 (owner Q2, Q17): built; both copies up to 7 days after export, the maximum read from the API.
- **Keeping records about the work (R27-C3)** — `PolicyArea.tsx:393-450`, rules `recordRetentionRules.ts:1-77`: years 1-30 (default 7) with the hint and the range error; fewer years show what the next daily clean-up would erase (`DuePreview`, `GET /business-admin/record-retention/due`, counts only) and Save asks again and goes ahead only after the "I understand" switch when anything is due; more years save at once (`PUT /business-admin/record-retention`). IT sees the years read only on the health overview (`HealthArea.tsx:191-209`, nothing when the answer is refused). IN USE. Test: `recordRetentionRules.test.ts`, `e2e-oidc/adminBusiness.spec.ts` ("Keeping records").
- **Keeping exported copies per destination** — `PolicyArea.tsx:353-471`; `GET/PUT /business-admin/export-retention`. Task 0029. IN USE. Test: `e2e-oidc/exports.spec.ts` (13a/ export area; it holds `export-retention` checks).
- **Report targets + minutes per page + breakdown dimensions (only fields with 1–100 values, not sensitive, single value)** — `PolicyArea.tsx:474-580`, `timeSavedRules.ts:14-92`. Task 0020, U024. IN USE. Test: `timeSavedRules.test.ts`, `adminBusiness.spec.ts` (U024).
- **"New" pill on Time saved estimate** — `timeSavedRules.ts:12` `TIME_SAVED_SETTING_IS_NEW = true`, "one-release marker". OUT OF DATE candidate (comment asks to remove next release).
- **Taking in documents: Accept duplicate documents (default on)** — `PolicyArea.tsx:597,607-628` (`IntakeCard`, `data-testid="intake-settings"`); `PUT /business-admin/intake-settings` (`client.ts:275`). Saved on its own card, so the Sensitive data card's draft can't undo it. Task 0223. IN USE. Test: backend Task0223IntakeSettingsTest; no browser test.
- **Taking in documents: Accept a drop folder with a name used before (default on)** — second toggle in `IntakeCard` (`PolicyArea.tsx:626`), switched off (disabled) while duplicates are refused; sent as `acceptRepeatedDropNames` (`types/index.ts` `IntakeSettings`). Task 0227 (owner OK for this toggle in the frozen studio area). IN USE. Test: backend Task0223IntakeSettingsTest; no browser test.
- **Cases page settings (amber/red wait, empty-case expiry)** — `PolicyArea.tsx:605-640`; `GET/PUT /business-admin/case-page-settings`. Task 0108/0111. IN USE. Test: `e2e-a11y/cases0108*.spec.ts` (13a border).

**Admin — Case fields (`FieldsArea.tsx`)**
- **Field kinds incl. "Numbers only"/"Letters and numbers" as type + pattern** — `FieldsArea.tsx:11-38`, `adminRules.ts:77-83`. Task 0061. IN USE. Test: `adminRules.test.ts`, `e2e-oidc/caseFields.spec.ts`.
- **Sensitive (needs key service), several values (≤50), locked when values exist, switched-off fields can be switched on** — `FieldsArea.tsx:117-133,257-266`. Task 0061. IN USE. Test: `caseFields.spec.ts` ("Admin sets up every type…").
- **Display names "000 = Club"** — `adminRules.ts:115-129`, `FieldsArea.tsx:74-82,296-298`. Task 0113. IN USE. Test: `adminRules.test.ts`.
- **Required at intake / Required at export / Checked in documents (task 0268, artboard AdminCaseFieldsR10)** — table columns Field · Main ID · Required at intake · Required at export · Checked in documents · Searchable (`FieldsArea.tsx:229`; Shown moved to the edit sheet only), notes "always" / "from intake" / "list code" beside locked boxes (`:243-245`, `exportNote` `adminRules.ts:158-162`), "What each choice means" beside the table (`FieldsArea.tsx:268-276`), the edit sheet's two switches (`:118-125`). Export only + not checked refused on the screen as on the server (`requiredAtExportIssue` `adminRules.ts:165-168`, `FieldsArea.tsx:68-69`), then export only for an address, a list or several values (`notEnterableIssue` `adminRules.ts:176-179`; Q3, design chat 01:12); `requiredAtExport` always sent (`:78`). IN USE. Test: `adminRules.test.ts` "0268"; `adminBusiness.spec.ts` "0268".
- **"Checked in documents" switch (was "Printed in documents"; contract-number check before export)** — `FieldsArea.tsx:137-139`, sends `notPrintedInDocuments`. Task 0107. IN USE (matches owner decision). No e2e found for the switch itself.
- **"AI fills in" switch (column + toggle)** — removed from the screens in task 0132 (owner D2; AI value suggestions are V2). The field `extractable` stays in the draft (`FieldsArea.tsx:44`, types `:45,171`) and is sent back unchanged; in backend main it is stored and echoed only (`CaseFieldSettings.java:139,215,260`, `BusinessAdminController.java:74`, `IntakeConfigurationController.java:29`, `CaseFieldCarryOver.java:108`; no reader acting on it). **DOES NOTHING** (stored value). Test: `adminBusiness.spec.ts:224` (the columns, without it); `screens0132.spec.ts` "0132 D2".
- **Client-side list checks `identifierIssue`** — `FieldsArea.tsx:51-72` (mirrors server). IN USE. No unit test (only e2e).
- **Columns on Cases (allowed/default)** — `FieldsArea.tsx:320-344`; `PUT /business-admin/dashboard-columns`. IN USE. Test: `adminBusiness.spec.ts`.

**Admin — Integrations (`IntegrationsArea.tsx`, `RoutingRules.tsx`, `SourceBulk.tsx`, `DestinationFields.tsx`, `SourceTokenFields.tsx`)**
- **Views Receiving / Document store / By barcode / All** and one status line per connection — `integrationRules.ts:23-28,103-121`. U008. IN USE. Test: `integrationRules.test.ts` (15), `e2e-oidc/adminIntegrations.spec.ts` (11).
- **3-step editor with method → purpose/provider/ack** — `IntegrationsArea.tsx:56-78,548-776`. "Switch on when saved" is ticked for a new connection (task 0326, F4: `baseDraft` `enabled: true`, :52; editing never shows it). IN USE. Test: `adminIntegrations.spec.ts` ("Add a connection: three steps …" expects it ticked and `enabled: true` saved).
- **Test before save (`POST /integrations/test-draft`) vs test saved (`…/test-connection`)** — `IntegrationsArea.tsx:593-616`; cloud-metadata addresses always refused text (`integrationRules.ts:90-92`). IN USE. Test: `adminIntegrations.spec.ts` ("Edit a saved connection…").
- **Allowed internal hosts (task 0110)** — `IntegrationsArea.tsx:688-691`, `integrationRules.ts:288-290`. IN USE. No e2e found.
- **Source limits capped at case limits (50 files, 500 pages)** — `integrationRules.ts:268-277`. Task 0039. IN USE. Test: `adminIntegrations.spec.ts` ("0039").
- **Destination profiles (task 0087)** — `DestinationFields.tsx`, `destinationRules.ts`; `GET /integrations/destination-profiles`. IN USE. Test: `destinationRules.test.ts` (6), `adminIntegrations.spec.ts` ("0087").
- **Client certificates (task 0309)** — outbound web connections whose sign-in is "Client certificate (mutual TLS)" or that have "Also present a client certificate" switched on (`IntegrationsArea.tsx:751`; offered by `mayAlsoPresent`) get a "Client certificates" panel on their row (`IntegrationsArea.tsx:315`, `ClientCertificatesPanel.tsx`): the certificate in use and the next one (subject, issuer, SHA-256 fingerprint, valid from/until with 30/7-day warnings), Add (keystore `file:` reference, password reference, alias, optional switch time), Test next, Switch now, Switch at (offered: when it becomes valid), Discard next, History. For an outbound MTLS connection the editor hides "Where the key is stored". Rules: `clientCertificateRules.ts`. Same look and structure. BUILT. Test: `clientCertificateRules.test.ts` (9).
- **Sender certificates (task 0309b part 2)** — receiving connections senders sign in on (push API, scanner: `receivesFromSenders`) get a "Sender certificates" disclosure (`SenderCertificatesPanel.tsx`, `IntegrationsArea.tsx:329`): "Require the sender's certificate" (off; enabled once a certificate is added; turning it off asks first), the accepted and next slots (fingerprint and dates only), paste the sender's PEM or choose a file (`pastedCertificateProblem` checks it before sending: a key, no certificate or two are refused), Switch now, Switch at, Discard next, History. API `/api/v1/integrations/{id}/sender-certificates` (`SenderCertificateController`). BUILT. Test: `clientCertificateRules.test.ts` (+1), `adminIntegrations.spec.ts` (0309b part 2).
- **OAuth 2.0 for a collecting source (task 0309)** — `SourceTokenFields.tsx` (token address, client ID, scope, audience, basic sign-in), shown for a polling source with OAuth client credentials; saved by `toSourceToken` (`destinationRules.ts`) as `destination` with no profile and no case fields. IN USE. Test: `destinationRules.test.ts` ("0309"), `adminIntegrations.spec.ts` ("0309").
- **Watched folder: level for every file (default Standard), Check now** — `IntegrationsArea.tsx:317-358,392-437`; `GET/PUT /platform-admin/watched-folder/settings`, `POST /platform-admin/watched-folder/scan`. Tasks 0021, 0023 A4, U019. IN USE. Test: `adminIntegrations.spec.ts`.
- **An entity's own watched folder (task 0274)** — the Folder method's form has "This entity's own folder" (`IntegrationsArea.tsx:670`), sent as `fileShareRoot` for WATCHED_FOLDER. A folder connection with its own folder is not the installed one. Its row shows its own status (`entityFolderStatus` `integrationRules.ts:293`: "Not read" with the reason when the switch is off or the path is refused), Check now and its own level (`IntegrationsArea.tsx:236`, `FolderSensitivity({ connectionId })` `:317`). Priority and Bulk use the connection id. Same look and structure (owner's yes, design chat 01:12). BUILT. Test: `integrationRules.test.ts` (task 0274).
- **Live or migration per source (task 0307)** — `SourceIntake` (`IntegrationsArea.tsx:397`) under each receiving source and the installed folder: 'What this source brings' Live / Migration, with the hint 'documents from the old system, already delivered years ago'; `GET/PUT /integrations/intake-types`. Not the same as 'Migration (Bulk)' (`SourceBulk.tsx`, task 0079: a time window for large loads). BUILT. Test: `adminIntegrations.spec.ts` (0307).
- **Work lists (task 0308)** — `WorkLists.tsx` under a polling source marked Migration (`IntegrationsArea.tsx:290`; nothing on a Live source): each list with its state, a progress bar, its counts and pace, Pause / Resume / Cancel (Cancel asks first) and 'Download the reconciliation'; 'Upload a work list' opens a sheet: choose the file (read by `/discover`), pick the contract number and entity ID fields, the pace and window, Check (counts and the first rows), then Upload. Rules in `workListRules.ts`. BUILT. Test: `workListRules.test.ts`, `adminIntegrations.spec.ts` (0308).
- **Trigger file of an entity's own folder (tasks 0293, 0304)** — `TriggerFileSettings.tsx`, rules `triggerMappingRules.ts`. 0293: format, pattern, typed paths per case field, files, priority/level words, entity check, Test (paste), versions and Go back. 0304: "Start from an example" (hidden file input, sent as base64 to `POST …/trigger-mapping/discover`, nothing kept) → format, layout and the clear name suggestions (`suggestFields`, `nameKey`) applied; task 0326 (F3): while the pattern is blank or the built-in `manifest.json` (`DEFAULT_PATTERN`), the example's own extension is suggested (`suggestedPattern`: `*.xml` for an XML example; none for a PDF or a name without one), a pattern the admin chose stays; pickers per case field, file list and file name (`fieldOptions`, `fileListOptions`, `fileNameOptions`; a sensitive case field's choices show only the shape, `foundLabel`); typed paths fold under "Advanced" once an example is read (shown as before otherwise); layout (delimiter, header, rows, list separator) and "When a drop is ready" (readiness, marker/lock pattern, settle time; `layoutFor`, `readinessFor`); "Test with a file" sends `sampleBase64`; "Names in a drop (optional)" (`dropNames`) makes Test's first line say whether such a drop would be taken now or would wait, and why (`dropLine`). IN USE. Test: `triggerMappingRules.test.ts` (16), `e2e-oidc/adminIntegrations.spec.ts` (0293 and 0304).
- **Source default priority** — `IntegrationsArea.tsx:361-389`; `GET /source-priorities`, `PUT /source-priorities/{source}`. Task 0073. IN USE. No dedicated e2e found.
- **Bulk migration window** — `SourceBulk.tsx` (polls 60 s); `GET/PUT/DELETE /bulk-sources`. Task 0079. IN USE. Test: `words.test.ts` (Bulk words). No e2e found.
- **Routing rules (sending by barcode)** — `RoutingRules.tsx`; `/business-admin/routing-rules[...]`. IN USE. 'Applies to' (task 0307): Live cases only (default) / Migration cases only / Live and migration cases (`RoutingRules.tsx:150`, `RULE_SCOPES` in `integrationRules.ts`); a Live-only rule reads as before, the others add '(migration cases only)' or '(live and migration cases)' to the sentence (`SCOPE_NOTES` `integrationRules.ts:182`). Test: `adminIntegrations.spec.ts`, `integrationRules.test.ts` (task 0307). 'Also send to the document store' (task 0312): a Toggle, off by default (`ALSO_TO_STORE_HINT` in `integrationRules.ts`); when on, the rule's sentence ends ', and to the document store'. Test: `integrationRules.test.ts` (task 0307 test).
  - TO BUILD: routing rules need a Business Admin permission instead of IT; the picker lists only active connections IT made; rules using a switched-off destination are flagged to the Business Admin (owner Q14)
- **Failed barcode files and Retry** — `IntegrationsArea.tsx:492-537`; `GET /derived-deliveries/attention`, `POST /derived-deliveries/{id}/technical-retry`. IN USE. Test: `adminIntegrations.spec.ts`.

**Admin — Sign-in (`IdentityArea.tsx`)**
- **Read-only test** (`POST /admin/enterprise-identity/test-sign-in`, task 0054) and **draft → save → test (optional pasted token, cleared immediately) → switch → roll back**, each step sends only the version seen (task 0058) — `IdentityArea.tsx:28-33,90-198`, `client.ts:182-199`. Switch disabled unless `matchesSettings`. IN USE. Test: `signInRules.test.ts` (2), `e2e-oidc/adminSignIn.spec.ts` (6).

**Admin — Entities (`EntitiesArea.tsx`)**
- **Activate (name), rename, suspend/resume, time zone; never suspend the entity you are in** — `entityRules.ts:25-35`, `EntitiesArea.tsx`; `/admin/entities/...`. Task 0058. IN USE. Test: `entityRules.test.ts` (3), `e2e-oidc/adminEntities.spec.ts` (8).

**Admin — Notifications (`NotificationsArea.tsx`)**
- **IT part (mail account, technical messages, last 10) for TENANT_INTEGRATION_MANAGE; business part for TENANT_POLICY_MANAGE** — `NotificationsArea.tsx:19-26`. Secret is named (`env:`/`file:` + entity prefix), never typed or sent back (`notificationRules.ts:25-58`). Test message only with saved settings. Task 0059. IN USE. Test: `notificationRules.test.ts` (6), `e2e-oidc/notifications.spec.ts` (9).
- **Stuck cases summary: the hour it is sent (task 0154)** — the event's threshold "Sent daily at (hour, 0-23)", default 8, shown and saved like any event threshold (`NotificationSettingsService.java` `ThresholdView`). The per-problem event is no longer listed (retired). IN USE. Test: NotificationsAppPostgresTest (saved hour 0 sends the summary).

**Admin — Licensing (`LicensingArea.tsx`)** — read-only `GET /licensing`; title says whether new cases are taken in (`licensingRules.ts:43-50`). Task 0057. IN USE. Test: `licensingRules.test.ts` (4). No e2e found.

**Admin — Platform operations (`HealthArea.tsx` + sections)**
- **Overview: services, watched folder, technical incidents; sub-sections only with PLATFORM_OPERATIONS** — `HealthArea.tsx:25-50`. IN USE. Test: `platformRules.test.ts` (13), `e2e-oidc/adminPlatform.spec.ts` (4).
- **Queue and ETA** — `QueueSection.tsx` (polls 10 s; `own` variant for Reports). Task 0078/0081. IN USE. Test: `platformRules.test.ts`, `reportTabs.spec.ts`.
- **Workers / maximums 1–64** — `CapacitySection.tsx`; `GET/PUT /platform-admin/capacity`. Task 0067. IN USE. Test: `platformRules.test.ts`.
- **Processing storage: add → test from every server → make default / give to a customer / stop using** — `StorageSection.tsx`, `platformRules.ts:165-242`. U010. IN USE. Test: `platformRules.test.ts`, `adminPlatform.spec.ts`.
- **Branding for everyone or one customer** — `BrandingSection.tsx`; PNG/WebP, 512 KB / 128 KB. IN USE. Test: `adminPlatform.spec.ts`.
- **Usage data (read-only)** — `TelemetrySection.tsx`. U010. IN USE. Test: `platformRules.test.ts`, `adminPlatform.spec.ts`.

**Admin — Audit trail (`AuditArea.tsx`, `auditRules.ts`)**
- **Rows as sentences; type chips → server categories; periods; person filter by recorded name (0019 A2); case search only by case id (records hold no loan number)** — `auditRules.ts:28-67,77-108,143-333`. U011, task 0016. IN USE. Test: `auditRules.test.ts` (19), `e2e-oidc/adminAudit.spec.ts` (5).
- **Export CSV/JSON (up to 5,000)** — `AuditArea.tsx:135-153`; `GET /audit-records/export`. IN USE. Test: `adminAudit.spec.ts`.
- **Sign-in access changes (grant history, read-only)** — `AuditArea.tsx:300-335`; `GET /audit-records/grant-history`. Task 0041. IN USE. Test: `adminAudit.spec.ts`.
- **Compliance report** — `UI/src/studio/compliance/ComplianceReport.tsx`, `complianceRules.ts`: summary edition on Reports (COMPLIANCE_REPORT_SUMMARY), full on Audit (COMPLIANCE_REPORT_FULL); periods copy server `CompliancePeriod.java`; record count for full edition (`GET /audit-records/count`, 0019 A1); safe file name from Content-Disposition. U022. IN USE. Test: `complianceRules.test.ts` (14), `e2e-oidc/complianceReport.spec.ts` (9).
- **Redaction record** — `UI/src/studio/compliance/RedactionRecord.tsx`, `redactionRecordRules.ts`: button beside Compliance report on Reports and Admin › Audit trail for REDACTION_RECORD_VIEW; find by document ID or case ID (only an ID is sent), shows items with who decided, pages finished, checks, 'Not recorded' honestly; Download PDF. Task 0294. Since task 0322 a "Settings" line (`RedactionRecord.tsx:204`, `settingsLine` `redactionRecordRules.ts:145`): kinds on by name, presets, kinds list version; "not recorded" for an older record. IN USE. Test: `redactionRecordRules.test.ts` (6), `e2e-oidc/complianceReport.spec.ts` (2).

**Reports**
- **Three tabs, shared filters, keyboard tabs** — `Reports.tsx:93-104`, `dailyRules.ts:17-25`. Task 0081. Test: `dailyRules.test.ts` (8), `e2e-oidc/reportTabs.spec.ts` (9).
- **Routed documents that may have arrived (task 0310)** — Admin › Integrations › Sending by barcode lists UNCONFIRMED ones with the failed files, without Retry: "The destination has it" / "Sent by hand" (`IntegrationsArea.tsx` FailedFiles, `client.reconcileDerivedDelivery`); "Routed document id" under Technical details. A routed web destination's form has "Never sent twice": "Ask before sending each document" (Expect: 100-continue, off by default) and the optional presence check (`integrationRules.checksDraft`/`checksPayload`, refused on save with the reason). Test: `adminIntegrations.spec.ts` "0310", `integrationRules.test.ts`.
- **Daily intake and delivery** — `DailyTab.tsx`; routed documents by state (task 0310, `dailyRules.routedText`); counts link only where the reader may open them (desk / resend / technical view). Task 0081/0124/0115. Test: same + `dailyRules.test.ts` wording test ("never … another product", reads product-names.txt). Task 0312: 'Also sent to the document store: N in the store · N on their way · N not sent (with IT)', said only when some were (`routedText`; `DailyReport.Routed.storeSent/storeWaiting/storeFailed`, `JdbcDailyReport` ROUTED; CSV rows 'Also in the document store' and the two others).
- **Service levels: neutral "nothing to measure" instead of red 0%** — `Reports.tsx:416-433`. Owner answer to U006 2026-11-18. Test: `reportRules.test.ts` (6), `e2e-oidc/reports.spec.ts` (18).
- **"Waiting for IT" under the Pipeline card** — cases waiting for IT and scans (or "scans not known"), each with the oldest wait (`Reports.tsx:501`, `reportRules.ts:67-80` `waitingForItLine`). Task 0154 (owner 30 Nov 2026). Task 0203 (owner 1 Dec 10:00): no scan part when the entity has no scanner source at all (`scanBridge` false). IN USE. Test: `reportRules.test.ts` "task 0154".
- **What LexaVault did for you / Review time saved** — `Reports.tsx:268-333`, `timeSavedRules.ts`. Task 0020, U024. Test: `timeSavedRules.test.ts`, `reports.spec.ts`.
- **Automation card (own Today/Week/Month, ignores the page filters)** — `AutomationCard.tsx`, `automationRules.ts`. Task 0105. Test: `automationRules.test.ts` (4), `reports.spec.ts` ("task 0105").

**Support**
- **Support list: Open/Resolved/All chips on the latest 100, one search box (UUID = incident, else main ID), More filters, LV-code reason filter that fans out one request per reason code** — `SupportList.tsx`, `supportRules.ts:64-172`. U012, task 0025. Polls 15 s. IN USE. Test: `supportRules.test.ts` (9), `e2e-oidc/support.spec.ts` (6).
- **Support › Retry cases stopped because the text reader was too busy (task 0297 (4), design chat 9 Dec 02:30)** — `support/BusyRetry.tsx`, mounted in `SupportList.tsx:158` for TECHNICAL_RETRY only (never for another organization). A time (default 12 hours ago) → Count (`GET /technical-exceptions/reading-busy?since=`) → "N cases are stopped with LV-PRC-012 …" → Retry N cases (`POST /technical-exceptions/reading-busy/retry {since, expectedCount}`); the server refuses when the number changed or above 1,000. Changing the time drops the count. Words in `supportRules.ts` (`busyRetry*`). Backend `API/controller/ReadingBusyRetryController.java`, `APP/technical/service/ReadingBusyRetryService.java` (each case through the per-case retry; audit READING_BUSY_RETRY_REQUESTED with counts and the time). IN USE. Test: supportRules.test.ts (task 0297), support.spec.ts (2), ReadingBusyRetryServiceTest (5), OperationalContinuityPostgresTest.task0297_….
- **Problem page** — `ProblemDetail.tsx`, `supportRules.ts:174-484`. Task 0115: no keep-longer actions; only three close actions (`supportRules.ts:487-491`). Task 0141 (owner Q2): their consequences say the files are deleted 7 days after closing (`supportRules.ts:488-490`); hint "The files are kept until the problem is fixed or closed. Once it is closed, they are deleted 7 days later." (`ProblemDetail.tsx:123`). IN USE. Test: same.
- **Support › Export (IT groups, destinations, reach alert)** — `SupportExport.tsx` (rules in 13a's `exportRules.ts`). Task 0029/0036/0037; task 0137: an IT card whose list is shorter than its count says "Showing 500 of N, oldest first" (`SupportExport.tsx:131,141`). IN USE. Test: `e2e-oidc/exports.spec.ts`, `e2e-export/export.e2e.spec.ts` (border).
- **Support › Status + diagnostic bundle (bundle button only with PLATFORM_OPERATIONS, task 0271; the failures are the current entity's)** — `SupportStatus.tsx:64-66`, `statusRules.ts`. Task 0057; task 0345 names the check `stage-work` "Processing stages" (`statusRules.ts:31`). Polls 30 s. IN USE. Test: `statusRules.test.ts` (2), `errorCodes.spec.ts` ("Support › Status: every code links").
- **Continue manually** — `UI/src/studio/support/ManualCase.tsx`: add/remove marks one by one, tick "I checked every page", submit → approval. U012 finding 9; U021 touch note. Route only with MANUAL_REVIEW (`CaseFileApp.tsx:200`). IN USE. Test: `support.spec.ts` (Processor/Supervisor), `e2e-a11y/screens.spec.ts`.

## Screens, API endpoints and jobs

### Screens (route → component → who sees it)
| Route | Component | Gate | Label |
|---|---|---|---|
| (before session) sign-in / verifying / switching | `UI/src/studio/SignIn.tsx` via `App.tsx:221-268` | none | IN USE |
| entity chooser | `UI/src/studio/EntityChooser.tsx` | OIDC, ≥2 entities, none last used | IN USE |
| no access | `UI/src/studio/NoAccess.tsx` (App 403 / CaseFileApp no capability) | — | IN USE |
| `/help/error-codes[/:code]` | `help/ErrorCodes.tsx` (in shell) or `help/HelpAlone.tsx` (no session) | every signed-in role | IN USE |
| `/admin`, `/admin/:area` | `admin/Admin.tsx` areas `policy` (POLICY), `fields` (IDENTIFIERS or POLICY), `integrations` (INTEGRATIONS), `identity` (AUTH), `entities` (POLICY), `notifications` (INTEGRATIONS or POLICY), `licensing` (POLICY), `health` (TECHNICAL_ADMIN_VIEW), `audit` (AUDIT_VIEW) (`Admin.tsx:19-29`) | ADMIN_CAPS (`data.ts:97`) | IN USE |
| `/reports[?tab=]` | `reports/Reports.tsx` | REPORT_EXECUTIVE_VIEW | IN USE |
| `/support/incidents`, `/support/incidents/:id`, `/technical-exceptions/:packageId`, `/support/export`, `/support/status` | `support/*` | TECHNICAL_EXCEPTION_VIEW | IN USE |
| `/packages/:packageId/manual-processing` | `support/ManualCase.tsx` | MANUAL_REVIEW | IN USE |
| `/approvals/link/*` | `ApprovalLink.tsx` | any signed-in (page itself needs PACKAGE_APPROVE_DELIVERY) | IN USE |
Border (13a): `/`, `/case/:caseId`, `/intake`, `/review`, `/waiting`.

### API client functions (`UI/src/api/client.ts`) → endpoint → backend → screen
Search used for "screen": `git grep -lw <name> -- UI/src ':!UI/src/api/client.ts'`. Every path was matched against the backend `@…Mapping` annotations; all exist (controller file given).

| Line | Function | Endpoint | Backend | Used by |
|---|---|---|---|---|
|147|getAvailableOidcTenants|GET /me/tenants|OidcTenantDiscoveryController:79|App.tsx|
|151|getCurrentUser|GET /me|CurrentUserController:32|App.tsx|
|159|getCurrentUserForTenant|GET /me (+X-Selected-Tenant-Id)|same|App.tsx|
|167|enteredEntity|POST /me/entity|EnteredEntityController:38|App.tsx|
|172|getEnterpriseIdentityOverview|GET /admin/enterprise-identity|EnterpriseIdentityAdminController:54|IdentityArea|
|177|testSignInConnection|POST …/test-sign-in|…:67|IdentityArea|
|182|signInStep (private)|—|—|helpers below|
|186-198|start/save/test/activate/discardSignInDraft, rollBackSignIn|POST/PUT …/draft, …/draft/test-sign-in, …/draft/activate, …/draft/discard, …/rollback|…:91,98,112,119,105,127|IdentityArea|
|202|getCurrentBranding|GET /branding/current|BrandingController:31|BrandingContext|
|206-222|getBrandingOverview, getTenantBranding, updateDeploymentBranding, updateTenantBranding, clearTenantBranding|/platform/branding[...]|BrandingController:37-74|BrandingSection|
|229|listIdentifierDefinitions|GET /intake/identifier-definitions|IntakeConfigurationController:24|data.ts (13a)|
|236|getBusinessAdminConfiguration|GET /business-admin/configuration|BusinessAdminController:56|admin/shared.tsx|
|240|updateBusinessIdentifiers|PUT /business-admin/identifiers|:63|FieldsArea|
|247|updateDashboardColumns|PUT /business-admin/dashboard-columns|:90|FieldsArea|
|256|updateSensitiveDataPolicy|PUT /business-admin/sensitive-data-policy|:107|PolicyArea|
|265|sensitiveDataPolicyEstimate|GET …/sensitive-data-policy/estimate|PolicyEstimateController:35|PolicyArea|
|270|updateLifecyclePolicy|PUT /business-admin/lifecycle-policy|:140|PolicyArea|
|277|updateReportingConfiguration|PUT /business-admin/reporting-configuration|:152|PolicyArea|
|298|getOperationsDashboard|GET /operations/dashboard|OperationsController:59|data.ts (13a)|
|316|getOperationalReports|GET /operations/reports|OperationsController:101|Reports|
|323|getReportSources|GET /operations/reports/sources|ReportTabsController:57|Reports|
|328|getAutomationReport|GET /operations/reports/automation|AutomationReportController:27|AutomationCard|
|332|getDailyReport|GET /operations/reports/daily|ReportTabsController:64|Reports|
|338|getReportQueue|GET /operations/reports/queue|ReportTabsController:74|QueueSection (own)|
|342|exportReportTab|GET /operations/reports/{overview,daily,operations}/export|ReportTabsController:80,93,106|Reports|
|350-393|list/create/update/setEnabled IntegrationConnection, getPollingConnectionStatus, testPollingConnection, runPollingNow, listDestinationProfiles, testDraftConnection, testDocumentStoreConnection, testDerivedConnection|/integrations[...]|IntegrationConnectionController, PollingIntegrationController, DocumentStoreIntegrationController, DerivedIntegrationController|IntegrationsArea|
|397-413|list/create/update/delete RoutingRule, listRoutingDestinations|/business-admin/routing-rules[...]|RoutingRuleController:25-33|RoutingRules|
|418,422|get/saveCasePageSettings|GET/PUT /business-admin/case-page-settings|CasePageSettingsController:45,53|PolicyArea|
|426|listDerivedDeliveries|GET /packages/{id}/derived-deliveries|DerivedDeliveryController:23|data.ts (13a)|
|431|getCaseBatches|GET /packages/{id}/batches|CaseBatchHistoryController:79|data.ts (13a)|
|436|linkAsVersion|POST /packages/{id}/documents/{doc}/link-as-version|CaseBatchHistoryController:61|CaseDrawer (13a)|
|441-455|listHeldFieldChecks, getFieldCheck, decideFieldCheck, getFieldCheckPage|/case-field-checks/held, /packages/{id}/case-field-check[...]|CaseFieldCheckController:81-141|data.ts, FieldCheck (13a)|
|466|sendDerivedDelivery|POST /packages/{id}/derived-deliveries/{d}/send|DerivedDeliveryController:25|CaseDrawer (13a)|
|470,474|listDerivedDeliveryAttention, retryDerivedDelivery|/derived-deliveries/attention, …/technical-retry|DerivedDeliveryController:27,29|IntegrationsArea|
|480,484|getPlatformAdminOverview, runPlatformHealthCheck|/platform-admin/overview, /health-check|PlatformAdminController:39,46|HealthArea, IntegrationsArea|
|488|getPipelineQueue|GET /platform-admin/queue|PipelineQueueController:50|QueueSection|
|904-917|getRecordRetention, getRecordRetentionDue, updateRecordRetention|/business-admin/record-retention, …/due|RecordRetentionController:52,59,71|PolicyArea, HealthArea|
|493-501|caseInstructionsSetting, caseInstructions, changeCaseInstructions|/intake/case-instructions, /packages/{id}/instructions|CaseInstructionsController:47-62|Intake, CaseInstructions (13a)|
|505|changeCasePriority|PUT /packages/{id}/priority|CasePriorityController:57|CasePriority (13a)|
|509-517|getBulkSources, markBulkSource, unmarkBulkSource|/bulk-sources[...]|CasePriorityController:97-126|SourceBulk|
|554,558|listIntakeTypes, setIntakeType|/integrations/intake-types|IntakeTypeController|IntegrationsArea (task 0307)|
|1210-1232|listWorkLists, discoverWorkList, checkWorkList, uploadWorkList, changeWorkList, downloadWorkListReconciliation|/integrations/{id}/work-lists[...]|MigrationListController|WorkLists (task 0308)|
|521,525|getSourcePriorities, changeSourcePriority|/source-priorities[...]|CasePriorityController:66,76|IntegrationsArea|
|529,533|getProcessingCapacity, changeProcessingMaximums|/platform-admin/capacity|ProcessingCapacityController:57,70|CapacitySection|
|537|getProductTelemetryStatus|GET /platform/product-telemetry/status|ProductTelemetryController:23|TelemetrySection|
|542-551|get/updateWatchedFolderSettings, scanPlatformWatchedFolder|/platform-admin/watched-folder/...|PlatformAdminController:57-76|IntegrationsArea|
|557-581|processing storage (7 functions)|/platform/processing-storage[...]|ProcessingStorageController:40-112|StorageSection|
|587,592|getSupportStatus, downloadDiagnosticBundle|/support/status, /support/diagnostic-bundle|SupportStatusController:53,62|SupportStatus|
|600-620|getEntities, activate/rename/suspend/resume/setEntityTimeZone|/admin/entities[...]|EntitySlotController:42-77|EntitiesArea|
|625-641|getNotificationsIt, saveNotificationMail, sendNotificationTest, getNotificationsBusiness, saveNotificationEvent|/admin/notifications/...|NotificationSettingsController:36-69|NotificationsArea|
|645,649|openApprovalLink, decideApprovalLink|POST /approvals/link/open, /decide|ApprovalLinkController:47,53|ApprovalLink|
|653|getLicensing|GET /licensing|LicensingController:51|LicensingArea|
|657,661|getTechnicalException, retryTechnicalException|/technical-exceptions/{id}[/retry]|TechnicalExceptionController:48,65|ProblemDetail, data.ts, caseActionRunner (13a)|
|694,699|readingBusyCount, readingBusyRetry|/technical-exceptions/reading-busy[/retry]|ReadingBusyRetryController:38,53|BusyRetry (task 0297)|
|665-696|searchSupportIncidents, getSupportIncident, actOnSupportIncident|/support/incidents[...]|SupportIncidentController:52,80,91|SupportList, ProblemDetail|
|709,714|getCaseView, saveCaseView|/me/case-view|CaseViewController:33,41|caseView.ts (13a)|
|718|listPackages|GET /packages?dashboard=true (100/page, ≤50 pages)|PackageController:275|data.ts (13a)|
|732-783|export jobs, needs-it, destinations, alert, processing-pause, retry-group, working, check, export-retention|/export-jobs/..., /support/export-*, /operations/processing-pause, /business-admin/export-retention|ExportJobController:43-147, ProcessingPauseController:39, ExportRetentionController:37,44|data.ts, CaseDrawer, WaitingForYou (13a); SupportExport, PolicyArea|
|785-821|getPackage, getPackageLifecycle, reprocessPackage, bulkApprovalOffer, bulkApprove, rejectCase, approvePackageDelivery|/packages/... , /bulk-approval[...]|PackageController, PackageLifecycleController, BulkApprovalController, RejectCaseController|13a screens|
|825|**extendTechnicalHold**|POST /packages/{id}/technical-hold|PackageLifecycleController:91|**NOT CALLED**|
|832-867|createPackage, uploadDocument, submitPackage|/packages, /documents, /submit|PackageController:99-159|UploadCapture (13a)|
|871|**triggerProcessing**|POST /packages/{id}/process|PackageWorkflowController:55|**NOT CALLED**|
|875|**finalizePackage**|POST /packages/{id}/finalize|PackageWorkflowController:81|**NOT CALLED**|
|881-932|listReviewItems, getReviewPagePreview, confirmReviewItem, checkReviewPage, dismissReviewItem|/review-items/...|FocusedReviewController, ReviewPageCheckController:43|Review, data.ts (13a)|
|888-895|listReviewCases, finishReviewPage (0186)|GET /review-cases, POST /review-items/finish-page|ReviewCasesController:34, ReviewPageCheckController:71|Review, data.ts, CaseFileApp (13a)|
|944|getManualFallbackEligibility|GET …/manual-fallback/eligibility|ManualFallbackController:67|CaseDrawer (13a)|
|948|startManualFallback|POST …/manual-fallback/start|:82|caseActionRunner (13a)|
|952-1002|getManualFallback, page preview, add/remove region, submit|/packages/{id}/manual-fallback/...|ManualFallbackController:93-147|ManualCase|
|1011-1029|**createReviewTask, assignReviewTask, startReviewTask, completeReviewTask**|/review-tasks[...]|ReviewController:54-108|**NOT CALLED** ("Legacy review endpoints (not used by the V1 workbench)", `client.ts`)| **Removed in 0143.**
|1036-1050|**confirmFinding, dismissFinding, updateFindingBoundingBox**|/findings/{id}/...|FindingReviewController:47-89|**NOT CALLED**|
|1063|**downloadRedactedArtifact**|GET /documents/{id}/artifacts/redacted/content|ArtifactDownloadController:18|**NOT CALLED**|
|1082|listAuditRecords|GET /audit-records|AuditController:93|AuditArea|
|1097|createComplianceReport|POST /compliance-reports|ComplianceReportController:63|ComplianceReport|
|1106|listGrantHistory|GET /audit-records/grant-history|GrantHistoryController:57|AuditArea|
|1114|auditRecordCount|GET /audit-records/count|AuditRecordCountController:38|ComplianceReport|
|1119|exportAuditRecords|GET /audit-records/export|AuditController:115|AuditArea|
NOT CALLED evidence: `git grep -lw <name>` finds only `client.ts`, `integration-reference/case-file/src/api/client.ts` (an old copy), backend controllers/tests and `docs/work/0117-report.md:45` (which records these 11 as "nothing has called since before 0117").

### Polling "jobs" in this area (SWR refreshInterval)
SourceBulk 60 s (`SourceBulk.tsx:13`), CapacitySection 10 s (`:15`), QueueSection 10 s (`:12`), SupportList 15 s (`SupportList.tsx:91`), SupportStatus 30 s (`:25`); badges in the shell use 13a hooks (`data.ts` 4 s/5 s/15 s).

## Settings and switches
| Name | Stored | Read | Effect | Label |
|---|---|---|---|---|
| `VITE_SECURITY_MODE` | build env | `auth.ts:1` | LOCAL (default in dev) vs OIDC | IN USE |
| `VITE_OIDC_ISSUER/CLIENT_ID/SCOPE/REDIRECT_URI` | build env (`UI/.env.oidc-demo.example`) | `auth.ts:319-337` | OIDC endpoints, when there is no `ui/config.json` | IN USE |
| `ui/config.json`: `oidcIssuer`, `oidcClientId`, `oidcScope`, `oidcRedirectUri` | written at install (`install/ui/config.example.json`, `docs/install/INSTALL.md` section 4) | `api/runtimeSignIn.ts:42-79`, `auth.ts:303-322`, `main.tsx:32` | task 0277: install-time sign-in settings, before the build's; wrong ones refuse sign-in (`App.tsx:266`) | IN USE |
| sessionStorage `securedoc.oidc.*`, `lexavault.oidc.selected-tenant` | browser tab | `auth.ts`, `tenantContext.ts` | session and entity hint | IN USE (DUPLICATE key constant: `auth.ts:7` and `tenantContext.ts:3`) |
| sessionStorage `lexavault.approval-link` | tab | `approvalLinkStore.ts:4` | held approval token | IN USE |
| localStorage `lexavault.theme` | browser | `theme.ts:7` | theme | IN USE |
| Branding `secondaryColor` | DB via BrandingController | `BrandingContext.tsx:45` → `--brand-secondary` → `--purple` (`index.css:78`) | **DOES NOTHING** on Case File screens: `var(--purple)`/`var(--brand-secondary)` used nowhere else (`grep -rn "var(--purple)\|var(--brand-secondary)" UI/src --include=*.css` → only the definition). Hint "Used sparingly on older screens" (`BrandingSection.tsx:112`) is OUT OF DATE (older screens removed, 0117). |
| Branding `organizationName` | DB | only the BrandingSection preview (`BrandingSection.tsx:127,140`) | **DOES NOTHING** in the shell: `git grep organizationName -- UI/src` finds no reader outside types/BrandingContext fallback/BrandingSection; its hint "Shown in the account menu, above the entity switch" (`BrandingSection.tsx:99`) is OUT OF DATE. |
| Branding `applicationName/shortName/pageTitle/logos/favicon` | DB | BrandingContext, CaseFileApp:102-118 | IN USE (SignIn/EntityChooser/NoAccess/HelpAlone always say "LexaVault", they load before branding) |
| Case field `extractable` ("AI fills in") | DB | none acting | DOES NOTHING (see Features) |
| Case field `notPrintedInDocuments` | DB | backend check before export | IN USE |
| Policy `secondCheckEnabled` | DB | `PolicyArea.tsx:174` | default off when absent | IN USE |
| `TIME_SAVED_SETTING_IS_NEW` | code const | `PolicyArea.tsx:504` | "New" pill | OUT OF DATE candidate |
| Support action `holdDays` | sent in body (`ProblemDetail.tsx:74`) | — | always undefined: `MORE_ACTIONS` has no `holdDays` since task 0115 (`supportRules.ts:487-491`); the backend actions that read it were removed in 0141 | DOES NOTHING |

## Database tables used
None directly: the frontend only calls the REST API. Tables behind the endpoints are mapped by the backend areas.

## Borders
- **13a (Cases, case panel, New case, Review)**: `UI/src/studio/Desk.tsx`, `CaseDrawer.tsx`, `CaseViewMenu.tsx`, `caseView.ts`, `CaseInstructions.tsx`, `CasePriority.tsx`, `BulkApprove.tsx`, `bulkApproveRules.ts`, `RejectCase.tsx`, `rejectRules.ts`, `caseActionRunner.ts`, `caseRules.ts`, `batchRules.ts`, `FieldCheck.tsx`, `fieldCheckRules.ts`, `Intake.tsx`, `intakeRules.ts`, `UploadCapture.tsx`, `ScanCapture.tsx`, `Review.tsx`, `reviewRules.ts`, `pageImage.tsx`, `WaitingForYou.tsx`, `exportRules.ts`, `data.ts`, `UI/src/api/scanBridgeClient.ts`. Shared pieces I read but 13a uses: `UI/src/components/CaseFieldInput.tsx` (only user: `Intake.tsx:207`), `UI/src/studio/identity.ts` (case-field value rules; users Intake/CaseFieldInput/FieldsArea patterns).
- I receive from 13a: `CAP`, `ADMIN_CAPS`, `usePackages`, `useExport*` hooks, `errorMessage`, `humanize`, `caseTitle` (`data.ts`), export words (`exportRules.ts`, used by SupportExport, PolicyArea retention, IdentityArea `dayAndTime`), `CONFIRM_COPY` (`caseActionRunner.ts`, used by `ProblemDetail.tsx:67`), `PREVIEW_PIXELS_PER_CSS_PIXEL`, `nextZoom` (`reviewRules.ts`), `PageFailed`, `useObjectUrl` (`pageImage.tsx`) for ManualCase.
- I hand to 13a: the shell (`CaseFileApp.tsx`), `apiClient`, `failure.tsx`, `atoms.tsx`, `toast`, `words.ts`, `lvCodes`, `help/LvCodeLink`, `admin/shared.tsx` (`when`, `ConfirmDialog`, `Sheet`, `TextField`... used by ApprovalLink, Support, and 13a screens), `useUnsavedWork`, `shortcuts.ts`.
- Backend: every endpoint above (controllers named). `lvErrorCodes.generated.ts` is written by backend test `LvErrorCodeFrontendFileTest` (header `:1-3`). `policyCapabilities.test.ts` reads `backend/securedoc-api/.../ProductAuthorizationPolicy.java`; `words.test.ts:18` reads `backend/securedoc-domain/.../RedactionCatalog.java`.
- Detection: sensitive type names and second/final-check words only (`words.ts:122-350`) — see detection map.
- Old copy: `integration-reference/case-file/` (46 files) is a pre-0117 copy of these screens (`diff` of `client.ts` shows it lacks tenant-revision checks). Not mapped here. Removed in 0143.
- CI / scripts: `scripts/ci/check-product-names.sh`, `.github/workflows/ci.yml:88-128,182-188`, `Build-LexaVault-All.ps1` (runs `test:ui-framework`).

## Delete / clean-up candidates
1. NOT CALLED client methods (11): `extendTechnicalHold` 825, `triggerProcessing` 871, `finalizePackage` 875, `createReviewTask` 1011, `assignReviewTask` 1018, `startReviewTask` 1025, `completeReviewTask` 1029, `confirmFinding` 1036, `dismissFinding` 1043, `updateFindingBoundingBox` 1050, `downloadRedactedArtifact` 1063 (search above; also listed in `docs/work/0117-report.md:45`). Their types `ReviewTaskResult` stay used only by these.
2. NOT CALLED types: `AccessRequestResult` `types/index.ts:291`, `VaultEntryResult` `:303` (`git grep -lw` → only `types/index.ts`).
3. NOT CALLED helpers: `canAccessSurface`/`hasCapability` (`uiAuthorization.ts:12-28`, tests only); `getCurrentCapabilities`, `hasCurrentCapability` (`config.ts:15-16`, `git grep -w` → only config.ts and the integration-reference copy); `clearSelectedOidcTenant` (`tenantContext.ts:34`, only its definition); `browserTimeZone` (`complianceRules.ts:82`, only its definition); `DEFAULT_ACTOR_ROLES` only used inside config.ts.
4. DOES NOTHING: "AI fills in": removed from the screens in task 0132; the stored `extractable` value stays (CL-117). Branding `secondaryColor` and `organizationName` fields. `holdDays` in `actOnSupportIncident` body. `--brand-accent` set at runtime to a constant (`BrandingContext.tsx:43-44`) though `tokens.css:4` already has an accent token.
5. Dead CSS (0117 leftovers): `UI/src/index.css` `.review-queue`, `.review-preview` rules (no `className` uses them; `git grep "review-queue"` hits only SWR keys), `button.small`, `--ui-sidebar-width` overrides, several empty `@media` blocks (`index.css:~205-245`). Unused classes in `admin/admin.css`: `cf-ad-expiry`, `cf-ad-readiness`, `cf-ad-readiness-meta`, `cf-ad-rowbtn`, `cf-ad-stats`, `cf-ad-tally`, `cf-ad-token`; in `studio.css`: `cf-acct-entity`, `cf-acct-plain`, `cf-group-head` (no `.ts/.tsx` contains the name; unsure only if built dynamically — no template building of `cf-ad-` names was seen). **Removed in 0143** (the `tokens.css` definition of `--ui-sidebar-width` stays).
6. OUT OF DATE comments/text:
   - `CaseFileApp.tsx:193` "the legacy pages stay for the legacy app (App.tsx)" — App.tsx has no legacy pages since 0117. **Fixed in 0143.**
   - `EntitySwitch.tsx:7` "now shown inside the account menu (UI task U002)" — it is in the top bar (`EntityMenu.tsx:9-13`, task 0058). **Fixed in 0143.**
   - `client.ts` (listPackages doc sits above `getCaseView`), `client.ts` (auditRecordCount doc above `listGrantHistory`), `client.ts` "Licensing (task 0057): read only" header above Entities. **Fixed in 0143.**
   - `words.ts:613-617` doc comment of `caseSensitivityLine` sits above `SIGNATURE_REMOVED_LINE`. **Fixed in 0143.**
   - `types/index.ts:829` "Reports › Daily…" comment above `AutomationPeriod`; `:882` "Task 0067: the workers…" above `BulkSource`. **Fixed in 0143.**
   - `FieldsArea.tsx:199` regex `/^Choose exactly one Primary/` never matches (message is "Choose exactly one main ID.", `:54`). **Fixed in 0143.**
   - `FieldsArea.tsx:50` "Mirrors BusinessAdminPage's client-side rules" — BusinessAdminPage was removed (0117). **Fixed in 0143.**
   - `UI/index.html:6` `<title>SecureDoc Platform</title>` (old product name; runtime overrides it). `UI/README.md` says "Placeholder — not scaffolded yet". **Fixed in 0143.**
   - `ProblemDetail.tsx:145` "Retry and keeping the original are for IT Administrators" — keeping longer was removed (task 0115). **Fixed in 0143.**
   - `Reports.tsx:459` note "Targets are set in Admin › Redaction & retention › Reporting" — the card is "Report targets". **Fixed in 0143.**
   - `HealthArea.tsx:168` "for this tenant", `App.tsx:240` "Unable to enter that tenant" — vocabulary says "entity". **Fixed in 0143.**
   - `AuditArea.tsx:190` placeholder "Loan number or case ID" while loan numbers are refused (`auditRules.ts:62-67`), and hard-codes a field name (words.ts rule "never a hard-coded name"). **Fixed in 0143.**
   - `timeSavedRules.ts:12` `TIME_SAVED_SETTING_IS_NEW` one-release marker. (Not changed in 0143: a screen change / test data.)
   - `e2e-oidc/adminBusiness.spec.ts:153,166-173` fixture `maximumRedactedCacheHours: 720` and titles "up to 30 days" — backend max is 168 h since task 0141 (`TenantLifecyclePolicy.java:35`).
   - `types/index.ts:97,103-104` `neverExportedHoldHours`, `minimumNeverExportedHoldHours`, `maximumNeverExportedHoldHours` on the lifecycle policy type — no screen reads them since task 0141 (only test fixtures set them: `e2e-a11y/harness.ts:163`, `e2e-tablet/tablet.spec.ts:499`). Clean-up candidate (with the API fields, CLEANUP.md).
   - `index.css:108` comment names another company ("…-inspired visual restraint") — PUBLIC REPOSITORY RULE. **Fixed in 0143.**
7. DUPLICATE helpers: `humanize` (`admin/shared.tsx:312`) vs `data.ts` `humanize` vs `words.ts` `sentenceCase`; relative time `integrationRules.ts:33 ago` vs `supportRules.ts:161 lastSeen` vs `data.ts relativeTime`; `everyText` in `integrationRules.ts:44` and `dailyRules.ts:78` (different outputs); `durationText` in `adminRules.ts:42` (units) and `platformRules.ts:49` (seconds), same name; `isRecord` in `automationRules.ts:9` and `failure.tsx:41`; month-name arrays in `licensingRules.ts`, `complianceRules.ts`, `reportRules.ts`; `STAGE_NAMES` means worker steps in `platformRules.ts:30` and case stages in `words.ts:57`; role names `ROLE_OPTIONS` vs `ROLE_WORDS`; `getOperationalReports` accepts an old `{source,outcome}` shape (`client.ts:317`) no caller sends.

## Suspect bugs, gaps and risks
- **S1 (D4) Unsaved Admin edits are thrown away without warning, also by re-renders.** FIXED in task 0132: the card keeps its draft unless the saved content changes (F6 step 1), and leaving asks (F6a). Before 0132 a new `value` object (another card's save, or `LifecycleCard`/`ReportingCard` building their value on every render, `PolicyArea.tsx:320,522`) reset the draft, and nothing asked on leaving. **Still open:** sheets close on Esc/Close/Cancel with no "discard changes?" (`shared.tsx:197-231`, `FieldsArea.tsx:102`, `IntegrationsArea.tsx:619-624`), and browser Back does not ask.
- **S2 (D2) "Apply" looks like saving.** FIXED in task 0132: the button says "Apply to list" (`FieldsArea.tsx:110`) and the card's footer says the changes are not saved yet (`shared.tsx:102`); leaving asks (F6a).
- **S3 Rules-of-Hooks break in the trend chart.** `Trend` returns early `if (!points.length) return null;` (`Reports.tsx:340`) before calling `useEntityZoneSet()` (`Reports.tsx:346`). When a refresh changes the trend from empty to non-empty (or back) React throws ("Rendered more hooks…"); the card's ErrorBoundary then shows the error card. No test covers an empty→filled trend.
- **S4 Sign-in admin hides load errors.** `IdentityArea.tsx:22` ignores `error` from `useSWR`; a failed `GET /admin/enterprise-identity` shows an empty card with no message or retry.
- **S5 Branding changes do not show until reload.** `BrandingSection` never calls `useBranding().refreshBranding` (`git grep refreshBranding` → only BrandingContext). Admin saves, but the top bar keeps the old name/logo.
- **S6 Direct `fetch` calls bypass the client's safety steps** (`client.ts:456,841,889,973,1080,1135`): no 401 → session-expired handling and no tenant-revision check. Mitigated because the workspace unmounts on a switch, but an expired session during an audit export or page preview shows a plain error instead of the sign-in prompt. `uploadDocument` errors lack `httpStatus` (`client.ts:851-858`).
- **S7 Redacted-copy keep time is capped only by the server's number.** UI max for "Keep redacted copies" is `lc.maximumRedactedCacheHours` (`PolicyArea.tsx:335`) with no 168 h client cap (originals have `?? KEEP_AT_MOST_HOURS`, `:361`). Since task 0141 the backend sends 168 (`TenantLifecyclePolicy.java:35`, owner Q17), and the server refuses more, so it holds; the e2e fixture with 720 still shows the UI would accept 30 days if a server said so. Low.
- **S8 Audit trail shows only 50 rows**, says "export to get up to 5,000" (`AuditArea.tsx:156-158`); no paging. Gap, not a bug.
- **S9 Tokens in sessionStorage** (`auth.ts:224-236`): readable by any script in the page (XSS impact). Standard SPA trade-off; worth stating. The refresh token is kept the same way.
- **S10 `signInStep`/draft check allows `http://`** (`signInRules.ts:18` regex `^https?:`) while its message says "starting with https://". Server decides; unsure whether http issuers are refused there.
- **S11 Other companies' names in screen code not caught by the guard**: mail account option "Microsoft 365 … Exchange" (`NotificationsArea.tsx:85`, `helpTexts.ts:120`, test `notificationRules.test.ts:7`), product names in `platformRules.ts:102-110` (PostgreSQL, Tesseract, OpenAI-compatible; **0139:** the Ollama and vLLM names are gone, the AI provider is "OpenAI-compatible service" or "Built-in rules, no AI model", `platformRules.ts:106-107`), `index.css:108` comment. Product-name guard pattern finds 0 hits in `UI/src` (`grep -E "$(head -1 scripts/ci/product-names.txt)"`). Unsure whether integration-target names are allowed under the PUBLIC REPOSITORY RULE; owner to decide. Decided: other companies' names are removed; outside tools are named only where a customer chooses them in settings, elsewhere generic words (owner, 29 Nov). [TO BUILD: owner Q4]
- **S12 Licensing "Test environment" notice** says copies are marked "TEST – NOT FOR PRODUCTION USE" (`LicensingArea.tsx:40`). Owner decision says "no test mode in the product" (stated for the contract-number check). This is a licence kind, so probably fine; flagged as unsure.
- **S13 ManualCase reloads the big page image after every mark** because the cache key includes `detail.regions.length` (`ManualCase.tsx:184`, `:230`). Performance only. ManualCase also does not register its drawn box as unsaved work.
- ~~**S14 Diagnostic bundle button needs TENANT_AUTH_MANAGE**~~ — moot after 0271 (owner 2026-12-07 01:11): the button and the endpoint both need PLATFORM_OPERATIONS (`SupportStatus.tsx:64-66`), and the comment says so.
- **S15 `CommandPalette` loads the whole package list on open** (`CommandPalette.tsx:27`, `usePackages` → up to 5,000 cases) — fine for size limits stated in `client.ts`.

## Tests
Unit (node --test, `npm run test:vocabulary`/`test:auth`/`test:ui-framework`):
- `UI/src/security/uiAuthorization.test.ts` — role list equals backend roles; each role's surfaces (on a function screens don't use).
- `UI/src/security/policyCapabilities.test.ts` — e2e capability copy equals `ProductAuthorizationPolicy.java`.
- `UI/src/security/uiFrameworkContract.test.ts` — CSS colour/breakpoint/token-order rules, script copies, build wiring.
- `UI/src/security/e2ePorts.test.ts` — port shift and per-suite ports.
- `words.test.ts` (vocabulary, titles, levels, LV words), `lvCodes.test.ts`, `help/guideRules.test.ts`, `userName.test.ts`, `entityZone.test.ts`.
- Admin: `adminRules.test.ts` (6), `auditRules.test.ts` (19), `destinationRules.test.ts` (6), `entityRules.test.ts` (3), `integrationRules.test.ts` (15), `licensingRules.test.ts` (4), `notificationRules.test.ts` (6), `platformRules.test.ts` (13), `policyRules.test.ts` (18), `signInRules.test.ts` (2).
- Reports: `reportRules.test.ts` (6), `timeSavedRules.test.ts` (8), `dailyRules.test.ts` (8, incl. product-names wording), `automationRules.test.ts` (4).
- Support: `statusRules.test.ts` (2), `supportRules.test.ts` (9). Compliance: `complianceRules.test.ts` (14).
Playwright (mocked API) `e2e-oidc/`: `adminAudit` (5), `adminBusiness` (9), `adminEntities` (8), `adminIntegrations` (11), `adminPlatform` (4), `adminSafePolicy` (19), `adminSignIn` (6), `caseFields` (5, Admin part), `complianceReport` (9), `entitySwitch` (12), `errorCodes` (7), `errorStates` (6), `idpErrorConsole` (3), `notifications` (9), `reportTabs` (9), `reports` (18), `signinRace` (4), `support` (6). Accessibility `e2e-a11y/`: `screens.spec.ts` (sign-in, chooser, no access, account menu, palette, Reports, Continue manually…), `keyboard*.spec.ts`, `shortcuts.spec.ts`, `helpTip.spec.ts`, `guides0095.spec.ts`, `reflow.spec.ts`, `states0089*.ts`, `proof*.spec.ts`. Tablet: `e2e-tablet/tablet.spec.ts`.
Important behaviour with **no test found**: SettingsCard draft kept on a re-render of the Policy cards (0132 tests the cross-card save on Case fields only); trend chart empty→filled (S3); IdentityArea load error (S4); branding refresh after save (S5); token refresh timing (`auth.ts:157-222`) as a unit; `identifierIssue` as a unit; theme preference as a unit; Licensing and Source priority/Bulk on screen (e2e).

## Files read (main files, with line counts)
Line-by-line: `UI/src/main.tsx` (25), `App.tsx` (289), `api/auth.ts` (358), `api/client.ts` (1131), `api/config.ts` (48), `api/pendingWork.ts` (53), `api/tenantContext.ts` (38), `branding/BrandingContext.tsx` (60), `components/CaseFieldInput.tsx` (90), `fonts.ts` (11), `security/uiAuthorization.ts` (28), `types/index.ts` (1299), `studio/CaseFileApp.tsx` (216), `AccountMenu.tsx` (205), `CommandPalette.tsx` (130), `EntityChooser.tsx` (40), `EntityMenu.tsx` (130), `EntitySwitch.tsx` (96), `EntityZoneContext.ts` (15), `entityZone.ts` (63), `NoAccess.tsx` (45), `SignIn.tsx` (41), `theme.ts` (90), `toast.tsx` (34), `userName.ts` (20), `shortcuts.ts` (17), `arrowKeys.ts` (19), `atoms.tsx` (46), `failure.tsx` (170), `unsavedWork.ts` (18), `LeaveGuard.tsx` (127, task 0132), `identity.ts` (145), `lvCodes.ts` (80), `words.ts` (720), `ApprovalLink.tsx` (95), `approvalLinkStore.ts` (30), `help/ErrorCodes.tsx` (94), `help/HelpAlone.tsx` (35), `help/LvCodeLink.tsx` (19), `help/guideRules.ts` (64), `help/help.css` (27), `admin/Admin.tsx` (78), `AuditArea.tsx` (362), `BrandingSection.tsx` (231), `CapacitySection.tsx` (105), `DestinationFields.tsx` (58), `studio/admin/SourceTokenFields.tsx` (19), `EntitiesArea.tsx` (140), `FieldsArea.tsx` (323), `HealthArea.tsx` (188), `HelpTip.tsx` (55), `IdentityArea.tsx` (198), `IntegrationsArea.tsx` (787), `LicensingArea.tsx` (87), `NotificationsArea.tsx` (230), `PolicyArea.tsx` (628), `QueueSection.tsx` (51), `RoutingRules.tsx` (162), `SourceBulk.tsx` (59), `StorageSection.tsx` (285), `TelemetrySection.tsx` (58), `adminRules.ts` (140), `auditRules.ts` (406), `destinationRules.ts` (85), `entityRules.ts` (48), `helpTexts.ts` (136), `integrationRules.ts` (289), `licensingRules.ts` (90), `notificationRules.ts` (99), `platformRules.ts` (287), `policyRules.ts` (280), `shared.tsx` (310), `signInRules.ts` (30), `compliance/ComplianceReport.tsx` (220), `complianceRules.ts` (204), `reports/AutomationCard.tsx` (40), `DailyTab.tsx` (171), `Reports.tsx` (595), `automationRules.ts` (33), `dailyRules.ts` (121), `reportRules.ts` (60), `timeSavedRules.ts` (123), `support/ManualCase.tsx` (339), `ProblemDetail.tsx` (178), `SupportExport.tsx` (202), `SupportList.tsx` (228), `SupportStatus.tsx` (110), `statusRules.ts` (46), `supportRules.ts` (508), `UI/vite.config.ts` (18), `UI/vite.export-e2e.config.ts` (20), `UI/package.json` (36), `UI/index.html` (12), `UI/tsconfig.json` (30), `UI/README.md` (19), `UI/.env.oidc-demo.example` (5), `scripts/ci/check-product-names.sh` (50), `UI/src/index.css` (251).
Read in part: `UI/src/studio/lvErrorCodes.generated.ts` (402; generated registry — structure, header and exports read, 165 entries counted, not every entry), `UI/src/studio/data.ts` (376; lines 1-120 and 195-240 for CAP/ADMIN_CAPS and hooks — owned by 13a).
Scanned for unused selectors only (not read line by line): `UI/src/studio/studio.css` (1053), `admin/admin.css` (574), `reports/reports.css` (188), `support/support.css` (181), `compliance/compliance.css` (69), `UI/src/tokens.css` (207).
Test files: titles read for every test file listed under Tests; `uiAuthorization.test.ts`, `policyCapabilities.test.ts`, `uiFrameworkContract.test.ts`, `e2ePorts.test.ts` read in full.
