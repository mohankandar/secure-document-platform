# 0339 (C3): the detection wiring by role, and one default per switch (report)

Asked by the design chat (QUEUE-C, 11 Dec 19:48 and 12 Dec 10:14, principle 0 (6)). Branch `feature/0339-role-configs`, from `merge/round16` `30007a0e`, which already carries 0327b. Rebased onto `next` `83e33d78` (round 16 merged; only its merge report on top of the base, so no rebuild). Task number 0339 (design chat 12 Dec 11:42).

## What changed

### 1. One default per switch (the one small code change)

New `backend/securedoc-application/src/main/java/com/securedoc/platform/application/settings/DetectionSettings.java` holds, for each of 12 switches:
- the key;
- the default (`X_DEFAULT`);
- the Spring form `${key:default}` (`X_VALUE`).

The switches:

| Switch | Default |
|---|---|
| `securedoc.detection.same-value.enabled` | false |
| `securedoc.detection.other-label-beats-shape.enabled` | false |
| `securedoc.detection.date-role.enabled` | false |
| `securedoc.detection.date-of-birth-place.enabled` | false |
| `securedoc.detection.evidence-record.enabled` | false |
| `securedoc.detection.context-layer.enabled` | false |
| `securedoc.detection.context-layer.regions` | reader-lines |
| `securedoc.detection.own-label.spaced-licence` | true |
| `securedoc.redaction.before-review-reading.enabled` | false |
| `securedoc.redaction.turned-line-copies.enabled` | false |
| `securedoc.reading.turned-text.enabled` | true |
| `securedoc.reading.engine` | STANDARD |

Every reader now uses these constants instead of its own literal:
- the wiring;
- `MonitoringConfig`;
- the STARTUP_SETTINGS line (`OperationsLogLines`);
- `LocalRuleBasedDetectionAdapter`, `PdfBoxTextExtractionAdapter` and `PdfBoxRedactionVerificationAdapter`.

So the start line can no longer show a default that differs from the wiring's: the class of fault in 0332 Q1 and the zone check of round 14.

**No default changed.** The replacement script checked that every literal it replaced equalled the constant. The one exception: the start line's and monitoring's `reading.engine` default was `""`, which reads as STANDARD, the same engine.

The MRZ switches already had one place (`MrzCheckSetting`, 0327b), and so did the kinds list (`KindsList`, 0334). They are unchanged. The reading service's address (`context-layer.regions-url`) is an address, not a switch, so it was left alone.

### 2. The wiring moved by role

`ApplicationServiceConfig` went from 2,284 to 1,633 lines. The detection beans moved, unchanged (same beans, same `@Value`s, same order of calls), into `backend/securedoc-api/src/main/java/com/securedoc/platform/api/config/roles/`:

| Role | Class | What |
|---|---|---|
| readers | `ReadersConfig` | `extractDocumentTextUseCase`; helpers `readingEngine`, `readingBusyWait`, `readingOutage` |
| clerk | `ClerkConfig` | `visionModelPort`; helper `visionLink` |
| assistant | `AssistantConfig` | `kindsList`, `aiRuntimeProperties`, `selectiveRetryExecutor`, `sensitiveContentAnalysisPort` with its private builders, `detectSensitiveDataUseCase`; helper `pageRegions` |
| manager | `ManagerConfig` | `redactDocumentUseCase` |
| case memory | `CaseMemoryConfig` | helper `valueFingerprints` |

Further points:
- **Case memory is a `@Configuration` with no bean of its own.** The own case values are read inside the detection bean. Splitting that lambda out would be more than a move, so it stayed.
- **Staying in `ApplicationServiceConfig`:** `stagedProcessingService`, which uses the helpers above, and `aiOutage`.
- **Visibility changes, needed because the classes are now in another package:**
  - the moved helpers are `public static` (they were package-private);
  - `CaseFieldConfig.Parts` is `public`.
- **Log lines:** `READING_ENGINE`, `READING_SERVICE`, `READING_BUSY_WAIT_SETTING`, `READING_OUTAGE_SETTING` and `KINDS_LIST` now log under the new class names. The text of each line is the same.

The moves were made by one script. It cut the line ranges, carried only the imports each new class uses, and re-pointed every map line reference into a moved line. The few references the script could not place were fixed by hand.

## Tests changed (said here, as the rules ask)

These tests only follow the move. No assertion was weakened.
- **Readers:** `Task0218ReadingSettingTest`, `Task0230ReadingDefaultTest`, `Task0270ReadingOutageSettingTest` and `Task0297ReadingBusyWaitSettingTest` call `ReadersConfig.*` and listen to its logger.
- **Clerk:** `AiNotConfiguredWiringTest` calls `ClerkConfig.visionLink`.
- **Assistant:** `AiNotConfiguredWiringTest` and `AiPagesPerRequestResolutionTest` call `AssistantConfig.sensitiveContentAnalysisPort`.
- **Assistant:** `Task0295RegionsSettingTest` calls `AssistantConfig.pageRegions`.
- **Case memory:** `Task0313ValueFingerprintsSettingTest` calls `CaseMemoryConfig.valueFingerprints`.
- **Kinds list:** `Task0334KindsListOnByDefaultTest` counts the switch's readers across `ApplicationServiceConfig` and `AssistantConfig`. It still requires exactly 3, all defaulting on.
- **Zone:** `Task0327bOneZoneDefaultTest` reads the redaction bean's zone settings from `ManagerConfig`.

New: `TaskC3DetectionSettingsTest` (API, 2 tests).
- No main source writes its own default for the 12 keys.
- The start line shows each default, and shows the opposite value when each setting is flipped.
- The reflection starts from the `_DEFAULT` fields, because `SAME_VALUE`'s own name ends in `_VALUE`.

## Maps

- Every map line reference into `ApplicationServiceConfig` follows the move.
- The named mentions now use the new class names: `ReadersConfig.readingEngine` in 04, `ClerkConfig.visionLink` in 04, `AssistantConfig.pageRegions` in 03, `ManagerConfig.redactDocumentUseCase` in 01-rules and 05.
- DETECTION-MAP section 4 says where the role configs and `DetectionSettings` are.
- Three references were wrong before this change, and now point at the right code:
  - CLEANUP CL-094 now points at the `processingWorker` bean;
  - map 04's reading-engine references were fixed;
  - 15-leftovers' fingerprint-provider bean was fixed.

## Proof

Commands, from `backend/` in `lv-c-c3`. Database tests ran against C's throwaway Postgres `lexavault-0307-pg` (`LEXAVAULT_TEST_PG_*`).

- **Step 1** (`2440e6e2`): `TaskC3DetectionSettingsTest` 2/2, plus the related setting tests 93/93 (`-am`).
- **After each role** (`mvn -o -B -Pdev-build test -pl securedoc-api`), API 1,647 tests, 11 skipped, 0 failures, after:
  - readers (`479c4ee2`)
  - clerk (`25d135c6`)
  - assistant (`17bb0c2d`)
- **Case memory** (`1bfe904e`): `Task0313*`, `TaskC3*` and `Task0334*` green.
- **Full verify after the manager step** (`mvn -o -B -fae -T2 -Pdev-build verify`, 12 Dec 11:13-11:37): domain 238, application 1,343, scan bridge 149, infrastructure 566 (6 skipped), API 1,647 (11 skipped), **BUILD SUCCESS, 0 failures**.
- `bash scripts/ci/check-product-names.sh`: clean.
- `python docs/architecture/maps/check-refs.py .`: 0 broken after every step.

## Round 17: brought up to date (B, 12 Dec 19:11)

Merged, not rebased (no history rewritten):
- **C1/C2** (`b0bef9e8`, merge `d82ce7c0`): C1's reading engine check moved to its new place. `ReadersConfig.readingOutage` asks the service which engine it runs and checks against that (`ReadersConfig.readingServiceEngine`, public static). `TaskC1ReadingEngineCheckTest` now calls it there (4 call sites; the test's assertions are unchanged). Map 04 keeps C1's lines and points them at `ReadersConfig` (`f47f906f`).
- **0338** (`5f52f5e9`, merge `1908d474`): the setting's one default is `DetectionSettings.FINAL_CHECK_VISION` (the 13th switch, default true). The wiring is in `ManagerConfig` (`finalCheckVisionOff`, `withVisionOffForTests` on both checks), and STARTUP_SETTINGS reads it from there. Tests changed: `Task0338FinalCheckVisionForTestsTest` uses `DetectionSettings` and `ManagerConfig` (assertions unchanged); `TaskC3DetectionSettingsTest` counts 13 switches and checks `finalCheckVision=on` / `off-for-tests`. Map 05 names `ManagerConfig.finalCheckVisionOff`.
- **0331 tools** (`a608f5a9`, merge `093424bd`): clean, no Java.
- **Owner's business names** in the role configs' descriptions (`8349ed96`): the first check is the clerk and the assistants; the second check is the manager ("Full read" today, "Flagged items" to come).
- **Full verify on `8349ed96`** (`mvn -o -B -fae -T2 -Pdev-build verify`, own throwaway database, below-normal priority, 12 Dec 19:22-19:42): domain 238, application 1,344, scan bridge 149, infrastructure 566 (6 skipped), API 1,659 (11 skipped), **BUILD SUCCESS, 0 failures**. Maps 0 broken; names clean.

## Later

- **C1/C2** is merged in (above).
- **C4** comes with stage 5: the kit names the plug-in for each role.

No other product's name or behaviour in code.
