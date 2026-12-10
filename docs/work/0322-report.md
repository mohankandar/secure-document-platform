# 0322 report: kinds and presets settings, drawn from the kinds list

Design: `docs/work/0322-design.md` (approved by the design chat on 9 Dec at 16:36; install defaults from the owner at 16:14). Branch `feature/0322-kinds-settings`, with A's `feature/0317-kinds-list` merged in (`7f78b6c3`), because the screen reads 0317's `GET /api/v1/business-admin/kinds`.

## What changed

**The Sensitive data card's "What is redacted" part is drawn from the kinds list** (`KindsSection.tsx`, rules in `kindsRules.ts`). No kind or group is written in the screen.
- **Presets:** Card (PCI DSS) and Financial (GLBA) are switches. Health is greyed "Coming". FRCP 5.2 is hidden unless the entity already uses it (then it keeps its switch). Europe is listed as planned.
- **Kinds:** shown by the list's group. Each kind has its switch, "We suggest: on/off", whose value it is, and what stays visible ("Remove" or "Last four", only where the list allows it).
- **"Use our suggestions"** sets the draft to the list's suggestions. The draft is saved like any other change, and audited.
- **Nothing is locked** (owner 16:14). Turning off a kind we suggest on asks once: "Leave these values visible?" Only a kind the list itself marks `locked` is drawn locked.
- **A kind added to the list as data** appears with its switch, its suggestion and its style, and is saved by its key, with no screen change. This is tested with a made-up "Medical record number" kind in its own group.
- **The kinds list version** is shown under the list.
- **Fail closed:** while the list is loading, or if it cannot be read, the card shows Loading or the error, and no kind can be switched.

**Review at install.** The configuration answer gains `sensitiveDataPolicy.policyReviewed`, which is true once the entity has saved its policy (`BusinessAdminConfigurationService.policyReviewed`, read from the stored policy; no schema change). Until then:
- the card shows "These are our suggestions. Review them: you choose what is redacted.";
- Save is enabled without a change and reads "Save my choices".

**The redaction record's settings line.**
- **Backend:** the record body written at delivery gains `settings: {kindsOn, presetsOn}`. These are keys, sorted, for the settings in force at delivery, taken from the policy audit history (`ComplianceReportService.settingsAt`, the compliance report's own `sensitivePolicyAt`). Nothing new is stored.
- **When the settings can't be read,** the key is left out and the record is still written (never made up). An older record has no key and shows "not recorded".
- **Screen:** `RedactionRecord.tsx` shows a "Settings" line, for example "2 kinds on (ITIN, Social Security Number) · presets Financial (GLBA) · kinds list 2026.12.1". Kinds are shown by name, never as keys.

**Audit.** No change. Each save is already audited as SENSITIVE_DATA_POLICY_CHANGED, with every value before and after. The compliance report already lists the changes per kind ("X turned on").

## Tests changed (disclosed)

The old policy card's browser tests are rewritten for the new card. Their intent is kept and none were weakened:
- `e2e-oidc/adminSafePolicy.spec.ts`:
  - "task 0062: packs, locked items and styles; what is saved" is replaced by four 0322 tests: presets and kinds from the list; turning off a suggested kind with the confirm; the plug-in kind; the review notice with "Use our suggestions". The card kinds are no longer locked (owner 16:14), so the old test's "locked" checks can't hold.
  - The chip locators became switch locators in the remaining tests.
  - The mocked PUT answer echoes `policyReviewed: true`.
- `e2e-a11y/keyboard0089.spec.ts`: its 0062 keyboard test now walks the presets and the EIN switch instead of the chips.
- `e2e-a11y/states0089.ts`: the card's two 0062 states ("packs, locked items, styles" and "locked items from the next save") waited for text the old card showed: the FRCP 5.2 pack and the locked-items notice, which 0322 removes (nothing is locked). They are replaced by two 0322 states, "presets, kinds and what stays visible" and "our suggestions to review before the first save", which have the same scans (accessibility, no sideways scroll at 640 and 320 px, no cut-off text). The card opens once "Financial (GLBA)" is visible. "Save refused" is unchanged.
- `e2e-oidc/adminBusiness.spec.ts`: the `/kinds` route was added, and a test name was changed to "Kinds of values". Its check that the card never says "entity" now matches the whole word (`/\bentit(y|ies)\b/i`): the kinds list's group "Identity" contains those letters, and the old pattern failed on it. The intent is unchanged.
- `e2e-tablet/tablet.spec.ts`, `e2e-a11y/harness.ts`: the `/kinds` route was added, with a shared fixture in `e2eKinds.ts`.
- `package.json` `test:vocabulary` now runs `kindsRules.test.ts`.

New tests:
- `kindsRules.test.ts` (7);
- `redactionRecordRules.test.ts` (+1, the settings line);
- `complianceReport.spec.ts` (the settings line on the record);
- `BusinessAdminConfigurationServiceTest` (+1, `policyReviewed` false until saved, per entity). Its stub policy repository now keeps what is saved; the other 7 tests still pass.
- `RedactionRecordServiceTest` (+1: settings by key and sorted; asked at the delivery time; a failing read leaves the key out and the record is still written);
- `CaseFieldsAppPostgresTest`: the configuration GET's `policyReviewed` equals whether a policy row is stored, and a refused save does not change it. My first version expected `false`, but the demo install this test uses stores a policy, so the answer is `true` there. Corrected in the test; no code change.

Found by the guardrail run: my first `admin.css` used a 600px breakpoint, which is not in the documented set (`uiFrameworkContract.test.ts`). It is now 640px, as elsewhere in the admin styles. The test is unchanged.

## Proof

| Command | Result |
|---|---|
| `cd backend; mvn -o -B -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api` (throwaway PostgreSQL 16 for the Postgres tests) | domain 226, application 1,216, scan bridge 149, infrastructure 445 (3 skipped) passed. API 1,459 (10 skipped) with 3 problems: `CaseFieldsAppPostgresTest` (my wrong `false` expectation, above), `DataDictionaryPostgresTest` (`docs/data` not yet regenerated for 0313/0317's columns on this branch), `EraseReplayDrillPostgresTest` (the app's database check timed out at start while the laptop ran three builds and an app) |
| After the test correction and `bash scripts/Update-LexaVault-DataDictionary.sh` (128 tables, every column commented): the same verify limited to those three classes | 9, 3 and 1 passed; BUILD SUCCESS |
| `cd frontend/securedoc-ui; LV_E2E_PORT_BASE=15375 npm run test:standalone` | exit 0 up to the last suite: auth 19, vocabulary 340, ui-framework 8, OIDC sign-in e2e 271, tablet (WebKit, iPad) 110 passed; keyboard and screens 528 passed, 4 failed (the two old 0062 states in light and dark, see Tests changed) |
| After the two states were rewritten: `LV_E2E_PORT_BASE=15575 npx playwright test --config playwright.a11y.config.ts e2e-a11y/states0089.spec.ts e2e-a11y/keyboard0089.spec.ts` | 190 passed, 0 failed |
| `git add -N .; python docs/architecture/maps/check-refs.py .` | 7402 references, 0 broken, 144 matched more than one file by name |
| `bash scripts/ci/check-product-names.sh` | Product-name guard: clean (2469 files checked). |

The first two frontend runs stopped at my own mistakes (the 600px breakpoint and the "entity" pattern, both above); the result is from the third, on the final code.

## Not done here / next

- **Review: A's `because` sentence (0318)** is not on this branch (0318 is a separate branch). It will be shown as is once 0318 is in `next`; this is a small follow-up.
- **Review: names of data-only kinds** already read well: `sensitiveTypeName` turns an unknown key into words ("Medical record number"), and A's 0317 names CARD_EXPIRY in `words.ts`. Reviewers have no right to `GET /business-admin/kinds`. Names from the language pack in Review come with the list's languages (A, 0317 step 2).
- **Design question 2 (entities that never saved)**: answered yes by the design chat (22:16) and built; see the section below.
- The audit detail's "presets on / list version" words: today's from/to values already carry the packs, so nothing was added.

No schema change (changelog 121 below is data only). No new dependency. No other product's name or behaviour in code.

## Follow-up: design question 2, settings kept at upgrade (design chat 9 Dec 2026 22:16)

**What changed:** changelog `121-policy-kept-at-upgrade.xml` is data only. At upgrade, each entity without a stored sensitive-data policy gets today's effective settings stored once:
- the policy row with the table's defaults;
- one catalog row per kind with the kinds list's `default`, which is the behaviour with the switch off: SSN, date of birth, card number, credit score, national ID, CVV and PIN on, the rest off, style "remove fully", card expiry off;
- one audit record by the system, with the same detail a person's save writes plus `reason=kept-at-upgrade`.

So the kinds-list switch's new suggestions reach new entities only. `policyReviewed` stays false while the upgrade's record is the only policy change, so the screen still asks these entities to review until a person saves. It reads the policy's audit history (`BusinessAdminConfigurationService.withAuditQuery`). An entity that had saved before is left alone.

**Why a changeset and not a startup job:** creating an entity stores no policy. A job at every start could not tell an entity that existed before the upgrade from one created after it, and would freeze new entities to the old defaults. A Liquibase change set runs exactly once, at the upgrade, on every server. Changelog 070 did the same for its own change. 121 is included right after 119, not at the end, so the roll-back counts are unchanged. A precondition marks it run on a new database, where 070's table does not exist yet at that place and there are no entities.

**Tests:**
- `PolicyKeptAtUpgradePostgresTest` (2): a new database marks it run. On a database with entities, the one that never saved gets exactly the switch-off defaults: every policy column, every catalog kind, and the audit detail word for word as `keptAtUpgradeDetail` writes it. The one that had saved is unchanged and gets no record.
- `BusinessAdminConfigurationServiceTest` (+2): kept at upgrade isn't a review and a person's save is; the detail format.

**Proof:** `cd backend; mvn -o -B -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api` with `LEXAVAULT_TEST_PG_URL` set to C's throwaway PostgreSQL (`lexavault-0307-pg`): BUILD SUCCESS, domain 226, application 1,218, scan bridge 149, infrastructure 445 (3 skipped), API 1,461 (10 skipped), 0 failed (`PolicyKeptAtUpgradePostgresTest` 2). `python docs/architecture/maps/check-refs.py .`: 0 broken. No frontend change, so no frontend run. The data dictionary is unchanged (no table or column changed).
