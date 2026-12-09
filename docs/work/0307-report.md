# 0307: migration documents are never routed again (R12)

Branch `feature/0307-migration-no-reroute` (from `next` `89c941ce`). Design: `docs/work/0307-design.md`. Owner 9 Dec 2026 09:48 (requirement R12); design answers "yes to all" (owner 09:52, design chat 09:56): Q1 schema yes, Q2 the 2,000 night runs as booked and a short 0307 run follows, Q3 a drop of the other type makes its own case, Q4 the redaction record line after round 11, Q5 the names Live / Migration.

No other product's name or behaviour in code. The document store is called "the document store" / "destination" throughout.

## What changed

1. **Each intake source is Live or Migration** (R12 item 1). Push API, polling, scanner and an entity's own watched folder by their connection (`integration_connections.intake_type`); the installed folder by `watched_folder_settings.intake_type`. Admin › Integrations shows "What this source brings: Live / Migration" under each receiving source and the installed folder, with the hint "documents from the old system, already delivered years ago". `GET/PUT /api/v1/integrations/intake-types`, capability TENANT_INTEGRATION_MANAGE (admin only); every change audited `SOURCE_INTAKE_TYPE_CHANGED` with the old and new type and the source kind, no values. An outbound connection has no type (refused). A change applies to new cases only.
2. **Each split-routing rule says which cases it applies to** (item 2): `routing_rules.applies_to` LIVE_ONLY (default) / MIGRATION_ONLY / BOTH. The rule sheet has "Applies to: Live cases only / Migration cases only / Live and migration cases". A Live-only rule reads exactly as before; the others add "(migration cases only)" or "(live and migration cases)" to the rule's sentence. An edit from a client that sends no scope keeps the rule's scope.
3. **A case remembers its intake type** (item 3): `document_packages.intake_type`, written once in the same insert as the case (`updatable = false`), from the source key the case is made with (`CreatePackageService`, one place for every source). An upload is always LIVE. Reprocessing reads the stored type, so a migration case is never routed under a Live-only rule. An arrival never joins an open case of the other type; it makes its own case (Q3).
4. **Split routing filters the rules by the case's type** before detection (`DerivedRoutingService.processPackage`): a live case uses LIVE_ONLY and BOTH rules, a migration case MIGRATION_ONLY and BOTH. The main export to the document store is unchanged for both (item 4).
5. **Audit and morning report** (item 5): a migration case whose live-only rules were left out is audited `ROUTING_SKIPPED_MIGRATION` "Routing skipped: migration, cycle=N, rules=K" (count only, no marker value); the routing log line says `status=SKIPPED reason=migration`. The night kit's morning report (on `feature/0299-night-kit`, `80547f2a`) counts live and migration cases apart and says for how many cases routing was skipped; with an app that does not record the type (tonight's jar) the report is exactly as before. The redaction record (0294, now in `next`; Q4) has a "Split routing: skipped: migration (N live-only rule(s) left out)" line for such a case, and `"routing": "skipped: migration"` with the count in its JSON; a live case's record is unchanged. If reading the rules fails, the record is still written, without the line (logged `REDACTION_RECORD_NOT_WRITTEN reason=ROUTING_READ_FAILED`).
6. **Defaults are today's behaviour exactly** (item 6): every existing source and case is LIVE, every existing rule LIVE_ONLY.

Schema (owner approved 09:52): changelog `110-migration-intake-type.xml`, four columns with defaults and check constraints, expand-only, each with its remark; data dictionary regenerated. Included after 089 in the master list (after the last of the four tables), not at the end, so the roll-back tests that count change sets from the end are unchanged. 108 and 109 are taken by 0293 and 0294.

## Limits and notes (please confirm or object)

1. **One rule per marker and region still** (existing unique key): a live rule and a migration rule for the same barcode to different places cannot both exist; one rule with "Live and migration cases" covers both kinds to one place.
2. **Two open cases of one contract**: when a live and a migration case of the same contract are both open, the case-field lookup finds the newest only; an arrival of the other type then makes yet another case. Rare (a contract migrating while live work arrives for it); no data is lost and nothing is routed wrongly.
3. **Names on the screen**: Admin › Integrations already has "Migration (Bulk)" (task 0079, a time window for large loads). The new choice is "What this source brings: Live / Migration". They are different settings; the Integrations redesign on the canvas can bring them together.
4. **Changed test fixture, disclosed**: `DerivedRoutingFailureRecordingTest` mocks `RoutingRule`; a Mockito mock answers `false` to the new `appliesTo(…)`, so its setup now stubs `appliesTo` → true (as every real rule made before 0307 does). No assertion changed.
5. **Source type outside the connection aggregate**: `intake_type` is not in the JPA connection entity; only `JdbcIntakeTypes` reads and writes it, so saving a connection never changes it.
6. **Older map line references**: several `DocumentPackage.java` line references in maps 02, 04 and 08 were already off on `next` before this change (for example `isOpenForBatches` cited at 211-213, at 239). The ones in the steps this change touches are corrected; the rest are left for the map clean-up.

## Files

- Domain: `intake/IntakeType.java`, `routing/RuleScope.java` (new); `routing/RoutingRule.java` (scope, old overloads kept), `document/DocumentPackage.java` (intake type), `audit/AuditAction.java` (+2).
- Application: `port/out/CaseIntakeTypes.java`, `port/out/SourceIntakeTypes.java`, `intake/type/SourceIntakeTypeService.java` (new); `routing/service/DerivedRoutingService.java`, `routing/service/RoutingRuleService.java`, `routing/model/RoutingRuleInput.java`, `service/CreatePackageService.java`, `intake/batch/CaseBatchIntake.java`, `intake/external/ExternalIntakeService.java`, `intake/watched/WatchedFolderIntakeService.java`, `compliance/AuditSentences.java`.
- Infrastructure: `intake/JdbcIntakeTypes.java` (new); `persistence/entity/RoutingRuleEntity.java`, `persistence/adapter/JpaRoutingRuleRepositoryAdapter.java`, `persistence/entity/DocumentPackageEntity.java`, `persistence/mapper/DocumentPackageMapper.java`; changelog 110 and the master list.
- API: `integration/IntakeTypeController.java` (new); `routing/RoutingRuleController.java`, `controller/AuditController.java`, `config/ApplicationServiceConfig.java`.
- Frontend: `types/index.ts`, `api/client.ts`, `studio/admin/integrationRules.ts`, `studio/admin/RoutingRules.tsx`, `studio/admin/IntegrationsArea.tsx`.
- Tests: `RuleScopeTest` (3), `DerivedRoutingIntakeTypeTest` (6), `MigrationIntakeTypeTest` (3), `MigrationIntakeTypePostgresTest` (1), `integrationRules.test.ts` (+1), `adminIntegrations.spec.ts` (+1, 0307); fixture in `DerivedRoutingFailureRecordingTest`.
- Docs: `docs/data/DATA-DICTIONARY.md`; maps 02, 04, 06, 12, 13b (and moved line references in 08, 09, 10, 15).

## Proof

| Command | Result |
|---|---|
| `cd backend; mvn -o -B -Pdev-build verify` (after merging `next`, `b0fc6ac8`; with `LEXAVAULT_TEST_PG_URL` set to a throwaway PostgreSQL 16 container, removed afterwards) | BUILD SUCCESS: domain 215, application 1,174, scan bridge 149, infrastructure 442 (3 skipped), API 1,432 (10 skipped); 0 failed. New: RuleScopeTest, DerivedRoutingIntakeTypeTest, MigrationIntakeTypeTest, MigrationIntakeTypePostgresTest, RedactionRecordRoutingPdfTest, RedactionRecordServiceTest (+1) |
| The three cases asked for (in the run above) | `DerivedRoutingIntakeTypeTest`: a migration case with a matching barcode is not routed under a Live-only rule (no detection, no split, audit "Routing skipped: migration, cycle=1, rules=1"); a Migration-only rule routes it and the live rule is left out; a live case routes as today and a Migration-only rule is not used for it; plus: a Both rule routes either; a rule stored before 0307 routes every case as before; an unknown case type is refused, not routed |
| `cd frontend/securedoc-ui; $env:LV_E2E_PORT_BASE=15375; npm run test:standalone` | exit 0: auth 19, vocabulary 333, ui-framework 8, OIDC sign-in e2e 269, tablet (WebKit, iPad) 110, keyboard and screens 532 passed; 0 failed |
| `node --test test-tools/night-kit/*.test.mjs` (on `feature/0299-night-kit` `80547f2a`) | 26 pass, 0 fail (24 before + live/migration split + the report without the type unchanged) |
| `bash scripts/Update-LexaVault-DataDictionary.sh` (its own throwaway PostgreSQL, removed by the script; again after merging `next`) | 128 tables, 1,222 columns; every table and column has a comment |
| `git add -N .; python docs/architecture/maps/check-refs.py .` (after merging `next`) | 7,380 references, 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |

## Next

- After this is in `next`: a short mig1 run with the installed folder set to Migration and one barcode rule, to see "Routing skipped: migration" in the audit and the morning report's split (Q2: after tonight's booked night).
