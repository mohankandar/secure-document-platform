# 0327b: the zone check's defaults in one place

**Asked for:** the design chat, 11 Dec 17:12 ("A: new 0327b ... one place for the two MRZ defaults (detection and the redaction bean read the same default, no second copy), on by default in both, with a test that pins both readers to the same value"); ordered again at 21:55 for round 16.
**Branch:** `feature/0327b-mrz-defaults-one-place`, from `next` `227f46b2`.

## The gap

Task 0327 turned the zone check (`securedoc.detection.mrz-check.enabled`) and its OCR-tolerant reading (`.ocr-tolerant.enabled`) on by default. It did so in detection (`LocalRuleBasedDetectionAdapter`) and on STARTUP_SETTINGS. The redaction bean (`ApplicationServiceConfig.redactDocumentUseCase`, added for 0323) had its own copy of both defaults, and that copy said **off**.

With the settings left out, detection therefore read zones with the check on, while the final check and the second check read them with it off. 0323's fix ("a confirmed zone explains its own other positions") was then not active after redaction. The design chat judged this safe-side only: more Review, no leak. Round 14 was merged with it as a known gap.

## What changed

| File | Change |
|---|---|
| `MrzCheckSetting` (new, application module, beside `MrzZone`) | The two keys, the one default (`true`), and the two `@Value` expressions built from them. |
| `LocalRuleBasedDetectionAdapter` | `mrzCheck` and `mrzOcrTolerant` read `MrzCheckSetting.VALUE` and `.OCR_TOLERANT_VALUE`. The value is unchanged (`:true`). |
| `ApplicationServiceConfig.redactDocumentUseCase` | The same two constants. **The default goes from off to on**, as detection's. |
| `OperationsLogLines` (STARTUP_SETTINGS) | `mrzCheck=` and `mrzOcrTolerant=` read the same keys and default. |
| Maps `01-detection/01-rules.md`, `05-redaction.md` | Where the setting and default live, and that the redaction bean reads them since 0327b. |

Behaviour changes only where the setting is left out. The final check and the second check then read zones with the check on, as detection already does. An install that sets either key keeps what it set.

## Tests

- `Task0327bOneZoneDefaultTest` (new, API module, 2 tests):
  - the one default is on;
  - every zone-check `@Value` in the detection adapter and in `ApplicationServiceConfig` is exactly one of the two constants.

  Before this task the second test fails on the redaction bean's `:false`.
- Unchanged and green: `Task0327ZoneCheckDefaultTest` (2) and `OperationsLogLinesTest` (21).

## Run

- `cd backend; mvn -o -Pdev-build -pl securedoc-api,securedoc-infrastructure test -Dtest=Task0327bOneZoneDefaultTest,Task0327ZoneCheckDefaultTest,OperationsLogLinesTest`: 0327b 2, 0327 2, OperationsLogLines 21, BUILD SUCCESS.
- `cd backend; mvn -o -Pdev-build clean install` with a throwaway Postgres (container `lexavault-0327b-pg`, `LEXAVAULT_TEST_PG_URL`/`_USER`/`_PASSWORD` set, removed afterwards; needed by `RoutedDeliveryCommentsPostgresTest`, 0310): BUILD SUCCESS, 0 failures, 0 errors: domain 238, application 1,297, scan bridge 149, infrastructure 554 (5 skipped), API 1,610 (10 skipped). 24 min.
- Frontend not touched; not run.

## Proof

Round 15 or 16 reproves it as B sets the round. With the settings left out, the final check and the second check now read zones as detection already did.

No other product's name or behaviour in code.

## Re-proof on `next` `30a6178a` (round 16, 12 Dec)

Merged `origin/next` (`0c121e54`). Two conflicts, both sides kept: `ApplicationServiceConfig.redactDocumentUseCase` (0328's `turnedLineCopies` and `tesseract` parameters beside 0327b's two zone settings) and map `01-detection/01-rules.md` (0325's date-of-birth bullet beside 0327b's zone bullet). No other `mrz-check` default came in with round 15 (searched: only comments). `cd backend; mvn -o -Pdev-build clean install` with a throwaway Postgres (removed afterwards): BUILD SUCCESS, 0 failures, 0 errors: domain 238, application 1,343, scan bridge 149, infrastructure 566 (6 skipped), API 1,641 (11 skipped). 20 min.
