# 0351 report: Engine settings (Platform Operations)

Design note: `docs/work/0351-engine-settings-design.md`. Owner 13 Dec 11:42: yes to the schema change (`engine_profiles`,
`document_packages.engine_profile_id`) and to a new section in the frozen `src/studio/admin` (new section only). Design
chat 11:22: readers read-only, models only from the server's list, properties seed the first profile, number 0351.

Built in steps, each pushed with its tests. This report grows with each step.

## Step 1: where the settings live (changelog 126)

- `engine_profiles`: one row per saved set of choices, never changed (UPDATE, DELETE and TRUNCATE revoked; the
  narrower app role gets select and insert only, `SchemaStep`). The newest (`seq`) is current. `replaces_id` is unique
  with nulls not distinct, so the database refuses a second "first" profile and a change made on an old one (two
  people saving at once: the second is told to reload).
- `document_packages.engine_profile_id` (foreign key): set once when the case starts (`StagedProcessingService.start`,
  `stampCase` only where it is still empty), so a running case keeps the choices it started with.
- At start, if there is no profile yet, the first is written from the install's properties (`EngineProfileFirstStart`,
  `InstallEngineChoices`: the two AI models, Docling from the context-regions setting, the clerk switch, the manager
  re-read from the final-check vision switch). Logged `ENGINE_PROFILE_CURRENT`.
- The changelog is listed after 121 in the master list, so the earlier roll-back count tests keep their counts.

## Step 2: the API

- `GET /api/v1/platform-admin/engine-settings` (Technical Admin view) and `PUT` (Platform Operations only). Business
  Admin and customers cannot reach it.
- Rules (`EngineSettingsService`), everything else refused with nothing written (CFG_001): an unknown choice; a reader
  (read-only for now); a value not offered; Flagged items (not available yet); manager re-read Off without a licence for
  tests; a model the AI server does not list, or any model while that server does not answer (`GET /v1/models`,
  `AiServerModels`); a change that changes nothing. A change made on an older profile is refused with 409.
- Each choice a change moves is audited `ENGINE_SETTING_CHANGED` with `choice=`, `from=`, `to=` and the new profile's id;
  the audit sentence "Changed an engine setting" is in `AuditSentences` and the admin's `auditRules.ts`.

## Tests and commands (steps 1 and 2)

- `mvn -o -B -Pdev-build test -pl securedoc-infrastructure -am -Dtest=InstallEngineChoicesTest,EngineProfilesPostgresTest,StageJobsMigrationPostgresTest,DocumentStoreNamesMigrationPostgresTest -Dsurefire.failIfNoSpecifiedTests=false`
  (throwaway database on 55407): 16 tests, 0 failures.
- `mvn -o -B -q -Pdev-build test -pl securedoc-api -am -Dtest=EngineSettingsServiceTest,InstallEngineChoicesTest,EngineSettingsControllerTest,ComplianceReportServiceTest,PolicyHistoryTest -Dsurefire.failIfNoSpecifiedTests=false`:
  service 7, controller 4, install choices 3, audit sentences 31; 0 failures.
- `EngineProfilesPostgresTest` (5): first profile once, add, a stale change refused; the database's own refusals; a
  case keeps its start profile after a later change; an unknown stored choice is dropped on reading; the app role
  cannot update, delete or truncate (42501).
- Full verify (`mvn -o -B -fae -T2 -Pdev-build verify`): domain 238, scan bridge 149, application 1,354, infrastructure
  571 (6 skipped), all green; API 1,638 with 2 failures and 6 errors in 7 classes: every app-start test, because the new
  controller had two constructors and Spring could not choose one (the app did not start). Fixed (`@Autowired` on
  the public one); those 7 classes plus the controller test rerun: 47 tests, 0 failures, BUILD SUCCESS.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.
- Data dictionary regenerated (`engine_profiles`, `document_packages.engine_profile_id`).

## Step 3: the case's profile decides (Docling and the manager's re-read)

- `CaseEngineChoices`: the value a case runs with: its start profile; a case from before 0351 (no profile on it): the
  install's settings, as it ran then; a profile that cannot be read, or a document whose case is not found: the choice's
  default, the safe one (manager: full read; Docling: off). Logged `CASE_ENGINE_CHOICE_NOT_READ` with the type only.
- Manager's picture re-read: the final check and the second check ask per document (`withVisionOffForTests` takes
  tenant and document; the old no-argument form stays for existing callers). Off only where the case's profile says off
  **and** the licence is one for tests (asked first, so on a customer licence the profile is never read).
- Docling: with the context layer on, the regions service is made wherever it has an address
  (`AssistantConfig.pageRegionsForProfiles`), and each case's profile says whether it is asked. A case with Docling on
  and a reading service without Docling: the call fails (`CONTEXT_REGIONS_FAILED`) and the layer reads the page's lines,
  as before. With the context layer off (its trial switch, default off), Docling changes nothing.
- The clerk's part waits for 0336 in `next` (this branch is from `next` `831e6c64`, which has no clerk).
- `STARTUP_SETTINGS` is unchanged: it is written before the first profile exists, and the profile in force is logged
  at start as `ENGINE_PROFILE_CURRENT`. Its `finalCheckVision` and `contextRegions` now describe the cases with no profile.
- Tests: `CaseEngineChoicesTest` (3), `Task0351EngineChoicesWiringTest` (2); with `EngineSettingsServiceTest`,
  `Task0295RegionsSettingTest`, `Task0338FinalCheckVisionForTestsTest`, `SecondCheckRedactionTest`,
  `EngineSettingsControllerTest`: application 10, API 27, 0 failures. No test drives the detection service's regions
  call end to end (none did before; the new condition is one line in `tableCells`).
- Full verify (`mvn -o -B -fae -T2 -Pdev-build verify`): domain 238, scan bridge 149, application 1,357,
  infrastructure 571 (6 skipped), API 1,665 (11 skipped); 0 failures, BUILD SUCCESS.

## Step 5: the screen

- Admin › Platform operations › **Engine settings** (`studio/admin/EngineSettingsSection.tsx`, after Workers; owner
  11:42: a new section only, nothing else in the frozen screens). One row per part: name, one plain sentence, now,
  default; a read-only part says why. "Change engine settings" offers only the values the server lists (a model only
  from its AI server's list), sends only what changed with the profile it was based on, and says it reaches new cases
  only. The safety checks are named as always on. Words in `engineRules.ts` (tested without a browser).
- "Date last proven" comes with step 6 (`engine-choices.json`).
- `cd frontend/securedoc-ui; npm ci` (from the lock file, nothing added), `tsc --noEmit` clean, `LV_E2E_PORT_BASE=15375
  npm run test:standalone`: vocabulary 372 (with `engineRules.test.ts` 4), ui-framework 8, oidc-signin 279, tablet
  110, a11y 532; 0 failures.

## Step 6: the redaction record and "date last proven"

- The redaction record's body carries `engine: {profile, <each choice>: value}`, the profile the case started with.
  A case from before 0351 has no key. If the profile cannot be read, no record is written for that cycle
  (`REDACTION_RECORD_NOT_WRITTEN reason=ENGINE_READ_FAILED`), as with the routing read (0307): never a record without
  it. The format stays 1 (an added key, as 0317 and 0322 did).
- "Date last proven": `engine-choices.json` in the API jar (`EngineProofs`), per choice and value the date and round of
  the last merge proof that ran with it. **It ships empty**: no proof is recorded yet, so every row says "Not proven";
  B adds a line in each round's merge report (design note section 5). A line that does not read is left out; a file
  that does not read: all "Not proven", logged `ENGINE_PROOFS_NOT_READ`. The API gives `lastProven {date, round}` per
  row; the page shows "12 Dec 2026 (round r17)" or "Not proven".
- Tests: `RedactionRecordServiceTest.task0351_*`, `EngineProofsTest` (2), `EngineSettingsControllerTest` (last proven),
  `engineRules.test.ts` (5). Targeted: application 24, API 6, 0 failures.
- Full verify: domain 238, scan bridge 149, application 1,358, infrastructure 571 (6 skipped), API 1,667 (11 skipped);
  0 failures. `test:standalone`: auth 19, vocabulary 373, ui-framework 8, oidc-signin 279, tablet 110, a11y 532; 0
  failures.

## Step 4: one connector per AI model

- `CaseModelScope`: the AI models of the case whose job runs on this thread, as `ReadingScope` carries the reading.
  The staged worker sets it around every job (`StagedProcessingService.run`), from the case's engine profile
  (`CaseEngineChoices`; a case from before 0351: the install's; a profile that cannot be read: the install's).
- `CaseModelRouting.text` / `.picture`: each request goes to the connector of its case's model. The install's model,
  or none chosen, goes to the install's connector exactly as before. Another model's connector is made the first time a
  case asks for it (same server, limits, timeouts and reasoning effort; only the model differs) and kept.
  - The text side wraps the whole of today's connector (the pool, retries, failover), so a chosen model gets the same.
  - An entity with its own AI profile (`securedoc.ai.tenant-profiles`) keeps its own model, whatever the case chose.
  - Picture model: both the first check's vision and the manager's re-read (its own prompt) follow the case.
- Only the job's thread decides. Below that, the text connector's own pool runs the pages (checked: no other part of
  detection, vision, the checks or redaction hands an AI call to another thread). Outside a job (warm-up, a person's
  action in Review) it is the install's model.
- A model the install did not warm up loads on its first request (the AI server's own load time, within the
  connector's timeout).
- Tests: `CaseModelRoutingTest` (3: per-case routing and made once; the picture model on its own; the scope put back
  after a failure), with `CaseEngineChoicesTest`, `Task0218ReadingScopeTest`, `AiNotConfiguredWiringTest`,
  `AiPagesPerRequestResolutionTest`, `PageBatchesEqualWholeDocumentTest`, `Task0351EngineChoicesWiringTest`,
  `SecondCheckRedactionTest`: application 10, API 35, 0 failures.
- **Seen in a first targeted run:** with `FreshDatabaseStartPostgresTest` in the same run, the later
  `SecondCheckRedactionTest.everyKindFitsTheColumn` missed CVV (the app start leaves the kinds-list switch on for the
  JVM). This is an order dependence between those two test classes, not this change: without the app-start class, 0
  failures; the full verify runs them in its own order (green in steps 1-3 and 6). Noted for the cleanup round.

## Full verify with step 4, on round 18 (13 Dec, design chat 18:10)

- `merge/round18` `73dfb763` merged in. One map conflict (`01-detection/05-redaction.md` item 5b/6) was resolved by keeping both texts.
- `mvn -o -B -fae -T1 -Pdev-build verify` (throwaway PostgreSQL): **BUILD SUCCESS**.

  | Module | Tests |
  |---|---|
  | Domain | 238 |
  | Application | 1373 |
  | Scan bridge | 149 |
  | Infrastructure | 578 (6 skipped) |
  | API | 1693 (11 skipped) |

  - The first run had 1 red test: `JdbcExportFollowupsPostgresTest.a429…`, "expected 3 workers, was 2", with the machine loaded by the GPU runs. It is green 3 of 3 alone and green in the second full run. It is not this change; it was posted to B as a timing flake.
- Frontend `npm run test:standalone` (`LV_E2E_PORT_BASE=15375`): **all green**.

  | Suite | Tests |
  |---|---|
  | `test:auth` | 19 |
  | `test:vocabulary` | 373 |
  | `test:ui-framework` | 8 |
  | `test:oidc-signin` | 279 |
  | `test:tablet` | 110 |
  | `test:a11y` | 532 (rerun alone after the combined run hit my 25-min limit) |

## Still to do

3. The clerk reads the case's profile (after 0336 is in `next`).

No other product's name or behaviour in code.
