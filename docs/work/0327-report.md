# 0327: the zone check on by default

**Asked for:** the owner, 10 Dec 08:17, in B's session: "Merge round 13 ... and turn the zone check on by default."
**Ordered by:** the design chat, 08:22.
**Branch:** `feature/0327-zone-check-default-on`, from `next` `89987d03`.

## What changed

Both machine-readable zone switches are now on unless they are set to `false`:

- `securedoc.detection.mrz-check.enabled` (task 0291)
- `securedoc.detection.mrz-check.ocr-tolerant.enabled` (task 0302)

| File | Change |
|---|---|
| `LocalRuleBasedDetectionAdapter` | The two `@Value` defaults go from `false` to `true`, and the comments say so. |
| `OperationsLogLines` | STARTUP_SETTINGS shows `mrzCheck=on mrzOcrTolerant=on` when neither setting is given. |
| `OwnLabelRuleReader` | Comments only. The reader's own fields stay off until the adapter sets them, so unit tests that build the reader directly keep their behaviour. |
| Map `01-detection/01-rules.md` | Both switches now read "default on since task 0327". |

## Tests

| Test | Change |
|---|---|
| `OperationsLogLinesTest` (0291 and 0302 tests) | **Changed on purpose:** "by default" now expects `on`, as the owner asked. Each test also gains a case where the setting is `false` and the line shows `off`. |
| `Task0327ZoneCheckDefaultTest` (new) | Pins both adapter defaults to `:true`. |

## Proof

- Commands: see "Run" below.
- Behaviour proof, from the round-13 jar with both switches on:
  - A's ts1h on/off pair, 9 Dec 19:55 and 22:55: same leaks; wrong covers 63/63 like for like; 4 fewer stopped with the check on.
  - B's ts1w rounds: 12 stopped cases with the switch on (round `20261210-081411`), 19 with it off (01:55: 0 leaks, 0 must-nots covered).
- **Not yet shown with the switches on:** v6d/v6/v6e. Round 13's Lambda proof of those sets ran with the zone check off. Round 14's proof runs with this default and will show them.
- This task only changes the defaults to what the switched-on runs above used.

## Run

From `backend/`, Maven 3.9.16, Java 21:

1. `mvn -q -Pdev-build -T2 clean verify`: **failed** on one test that 0327 doesn't touch. `RoutedDeliveryCommentsPostgresTest` (0310, `066dfd80`, already on `next`) has no `@EnabledIfEnvironmentVariable(LEXAVAULT_TEST_PG_URL)` guard, so without a test database it errors with "The url cannot be null". Reported to B and C in MERGE-SLOT; not changed here.
2. `mvn -q -Pdev-build -T2 verify -rf :securedoc-infrastructure '-Dtest=!RoutedDeliveryCommentsPostgresTest' -Dsurefire.failIfNoSpecifiedTests=false`: **failed**. My mistake: resuming without rebuilding the application module loads a stale jar from the shared `.m2` (`NoClassDefFoundError WorkListReaderPort$Format`). Not a code problem.
3. `mvn -q -Pdev-build -T2 clean verify '-Dtest=!RoutedDeliveryCommentsPostgresTest' -Dsurefire.failIfNoSpecifiedTests=false`: **BUILD SUCCESS**.

| Module | Tests | Failures / errors | Skipped |
|---|---|---|---|
| domain | 235 | 0 | 0 |
| application | 1,265 | 0 | 0 |
| scan bridge | 149 | 0 | 0 |
| infrastructure (incl. `Task0327ZoneCheckDefaultTest` 2/2) | 514 | 0 | 114 |
| API (incl. `OperationsLogLinesTest`) | 1,562 | 0 | 213 |

The skipped tests are the Postgres tests, which run only with `LEXAVAULT_TEST_PG_URL`; the change touches no SQL. No frontend change, so no frontend run.

No other product's name or behaviour in code.
