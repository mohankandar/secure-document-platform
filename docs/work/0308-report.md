# 0308: migration work lists (R11)

Branch `feature/0308-migration-work-list` (design `330bed6f`, `docs/work/0308-design.md`; `next` with 0307 and 0304 merged in at `fabe2d70`). Design chat 9 Dec 2026 12:32: Q1 to Q6 yes (two new tables, expand only; our own contract now, a profile later; the entity's IT uploads, other-entity rows refused and counted; defaults 2 at a time, 20:00-06:00, slow over 10 s, all settings; 'already migrated' as proposed; mTLS with 0309).

No other product's name or behaviour in code. The source is "the migration source" / "source" throughout; the contract call is LexaVault's own (`/lexavault/v1/contracts/{n}/documents`).

## What changed

1. **Upload a work list.** On a polling source marked Migration (0307), Admin › Integrations shows "Work lists". The entity's IT chooses the list file; LexaVault reads its format and fields (`POST .../work-lists/discover`, the same reader as trigger files: CSV/delimited, fixed width, XLSX, JSON, XML). IT picks the contract number and entity ID fields, the pace and the window, presses Check (counts and the first rows), then Upload. Rows for another entity (tenant UUID or slug, any case) or without a contract number are refused and counted; a repeated contract is kept once. Audit MIGRATION_LIST_UPLOADED.
2. **Fetch slowly, inside the window.** A scheduler (every 5 s) runs `MigrationListService.runOnce`: expired leases released; for each running list, only inside its window in the entity's time zone, with the licence, the source enabled, polling and Migration, and the existing intake safety stop; rows claimed with `for update skip locked` and a 30-minute lease, up to the list's at-a-time.
3. **Throttle.** A busy answer (429/503) or a slow one (over the list's seconds) halves at-a-time, down to 1; 20 quick answers add one, never above the setting. A busy answer waits for Retry-After (default 60 s, at most 1 h) and is not counted as an attempt (LV-INT-040).
4. **Each row ends with a reason.** Fetched (a Migration case, through the polling pickup path `PollingIntakeService.takeIn`; a duplicate package is fetched with LV-INT-017), not found (404, LV-INT-046), skipped (already migrated, LV-INT-048), refused (another entity LV-INT-047, no contract number LV-INT-049), failed (after 5 m, 15 m, 1 h retries, with the failure's LV code). "Already migrated" = an earlier fetched row for that contract whose case is Migration and not rejected or cancelled; "Fetch again even if migrated" overrides it and is audited.
5. **Progress, control and reconciliation.** Each list shows state, a progress bar, counts and pace; Pause / Resume / Cancel (Cancel asks first; all audited); "Download the reconciliation" gives a CSV of every row with its state and LV code (cells made formula-safe, `no-store`). A list that has no rows left becomes Done (audit MIGRATION_LIST_FINISHED). A restart resumes from the database.
6. **New LV codes** LV-INT-046 to LV-INT-050 (not found, another entity, already migrated, no contract number, the list can't be read), in the guide, what-to-do, `docs/api/error-codes.md` and the frontend list.
7. **Test source.** The intake-paths test source answers the contract call (found, unknown 404, busy once, cut once, slow); a new `migration` part checks a list end to end.

Schema (design chat Q1, 12:32): changelog `115-migration-work-lists.xml` (113 and 114 are taken by 0313 and 0311), two new tables `migration_lists` and `migration_list_items`, expand only, remarks on every table and column; data dictionary regenerated (130 tables). Included right after 110 in the master list, not at the end, so no roll-back count changes.

## Limits and deviations (please confirm or object)

1. **OAuth2 client credentials for a polling source** (Q6) is not in 0308: a receiving connection has no token address, client ID or scope fields yet. It goes with 0309's mTLS design. A migration source signs in as a polling source does today.
2. **List size:** at most 1 MiB and 50,000 rows a list (the trigger reader's byte limit). A bigger list is split into several.
3. **Morning report counts** ("Migration lists": fetched, not found, failed per night) come after 0310 is in `next`: both change the daily report. The query (`finishedBetween`) is ready.
4. **Entity ID** matches the entity's UUID or its slug, case-insensitive.
5. **A 0307 fault fixed here.** A polling source is stored as direction OUTBOUND (LexaVault calls it); 0307 listed and stored intake types for INBOUND connections only, so a polling source could not be set to Migration (the screen showed the choice; saving answered HTTP 400 LV-CFG-006). Receiving sources are now chosen by purpose INGESTION_SOURCE, as the screen already did (`SourceIntakeTypeService.list`, `JdbcIntakeTypes.set`). `MigrationIntakeTypeTest` and `MigrationIntakeTypePostgresTest` now include a polling source (and their wording 'outbound' became 'a destination'). Found by the intake-paths migration part.
6. **intake-paths tool:** it has failed on `next` since task 0297 (a case waits for the reading service, which the tool does not start). The tool now starts the app with standard reading (`SECUREDOC_READING_ENGINE=STANDARD`); it tests the ways in, not reading. It also prints the install step's last lines when that step fails.
7. **Disclosed test changes:** `AppendixDetailAllowListTest` 98 → 103 (the 5 new audit actions), `LvErrorCodeRegistryTest` INT 45 → 50 (twice) and total 169 → 174, frontend `lvCodes.test.ts` 169 → 174, `lvErrorCodes.generated.ts` regenerated; `ProtectionRulesTest.everyScheduledTaskIsGatedButTheSignsOfLife` 15 → 16 scheduled tasks (`MigrationListScheduler.round` takes work in, so it stays gated like polling). Counts only; no assertion weakened.

## Files

- Domain: `intake/migration/MigrationList.java`, `MigrationListItem.java`, `MigrationListSettings.java`, `MigrationThrottle.java` (new); `audit/AuditAction.java` (+5), `error/LvErrorCode.java` (+5), `lv-error-guide.properties`, `lv-what-to-do.properties`.
- Application: `intake/type/SourceIntakeTypeService.java` (0307 fix); `intake/migration/MigrationListService.java`, `WorkListReaderPort.java`, `port/out/MigrationListRepository.java`, `intake/polling/PollingSourceBusyException.java` (new); `intake/polling/PollingIntakeService.java` (`takeIn`), `port/out/PollingSourcePort.java` (`findContract`), `error/LvErrorCodes.java`, `compliance/AuditSentences.java`, `compliance/AppendixDetailAllowList.java`.
- Infrastructure: `intake/migration/JdbcMigrationListRepository.java` (new); `intake/JdbcIntakeTypes.java` (0307 fix); `intake/polling/HttpPollingSourceAdapter.java` (`findContract`), `intake/trigger/TriggerFileReader.java`, `TriggerTables.java`, `XlsxSheet.java` (row limit per caller; trigger files keep 1,000); changelog 115 and the master list.
- API: `integration/MigrationListController.java`, `integration/MigrationListScheduler.java` (new); `config/ApplicationServiceConfig.java`, `controller/AuditController.java`.
- Frontend: `studio/admin/WorkLists.tsx`, `workListRules.ts` (new); `IntegrationsArea.tsx`, `auditRules.ts`, `api/client.ts`, `types/index.ts`, `lvErrorCodes.generated.ts`, `package.json` (the new rules test in `test:vocabulary`).
- Tests: `MigrationListServiceTest` (11), `MigrationListsPostgresTest` (2), `WorkListReaderTest` (6), `workListRules.test.ts` (4), `adminIntegrations.spec.ts` (+2, 0308); counts above.
- Tools and docs: `test-tools/intake-paths/intake-paths.mjs` and its README; `docs/api/error-codes.md`, `docs/work/lv-error-codes.md`, `docs/data/DATA-DICTIONARY.md`; maps 02, 12, 13b.

## Proof

| Command | Result |
|---|---|
| `cd backend; mvn -o -B -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-scan-bridge,securedoc-infrastructure,securedoc-api` (on `next` `5839f3bf` with 0307 and 0304 merged in; `LEXAVAULT_TEST_PG_URL` set to a throwaway PostgreSQL 16 container) | domain 215, application 1,185, scan bridge 149, infrastructure 481 (3 skipped) passed; API 1,461 (10 skipped) with 1 failure: `ProtectionRulesTest` counts scheduled tasks (see deviation 7) |
| After the count: `mvn ... test -Dtest=ProtectionRulesTest` | 7/7 passed |
| `cd frontend/securedoc-ui; LV_E2E_PORT_BASE=15375 npm run test:standalone` | exit 0: auth 19, vocabulary 345, ui-framework 8, OIDC sign-in e2e 272, tablet (WebKit, iPad) 110, keyboard and screens 532 passed; 0 failed |
| `node test-tools/intake-paths/intake-paths.mjs` (after packaging the jars) | the 3 migration checks pass (check counts; fetched 2, not found 1, refused 1, a cut connection waiting; an already migrated contract skipped and asked for once); every way in is accepted, processed and refuses what it should. 5 failures that are the same on `next` `5839f3bf` (run there with only the reading fix): one case per contract ×4 and the case-field check 0107; their cause is decided behaviour (0223, 0156), task 0315 |
| `bash scripts/Update-LexaVault-DataDictionary.sh` | 130 tables; every table and column has a comment |
| `git add -N .; python docs/architecture/maps/check-refs.py .` | 7,383 references, 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |

## Reproof after round 12 (9 Dec)

`next` `e44dea55` merged in (`afd78044`). One map conflict (13b): 0308's line kept. `docs/data` regenerated: unchanged (130 tables).

| Command | Result |
|---|---|
| `cd backend; mvn -o -B -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api,securedoc-scan-bridge` (throwaway PostgreSQL 16 for the Postgres tests) | domain 215, application 1,191, scan bridge 149, infrastructure 501, API 1,462; 0 failed |
| `cd frontend/securedoc-ui; LV_E2E_PORT_BASE=15475 npm run test:standalone` | exit 0: auth 19, vocabulary 345, ui-framework 8, OIDC sign-in e2e 272, tablet 110, keyboard and screens 532; 0 failed |
| `git add -N .; python docs/architecture/maps/check-refs.py .` | 7392 references, 0 broken, 144 matched more than one file by name |
| `bash scripts/ci/check-product-names.sh` | Product-name guard: clean (2471 files checked). |

## Next

- After 0310 is in `next`: merge `next` and add the morning report's "Migration lists" counts.
- 0315: bring intake-paths up to the decided behaviour (0223, 0156).
- 0309: mTLS and OAuth2 client credentials for a polling source (deviation 1).
