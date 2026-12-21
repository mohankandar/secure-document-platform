# D-049 report: the demo step writes the suggested kinds settings

Branch `fix/B-D049-demo-kinds-switch`, from next `70f5dda3`.

## The fault

The app sets the kinds-list switch (`RedactionCatalog.useKindsList`) once at start, from
`securedoc.detection.kinds-list.enabled` (default on, `AssistantConfig.kindsList`). The demo step runs in its own JVM with a
small Spring context and no `AssistantConfig`, so the switch stayed off. `DemoAppRecords.ensure` then saved
`TenantRedactionPolicy.defaults` from the old defaults: CREDIT_SCORE on, BANK_ACCOUNT_NUMBER, DRIVERS_LICENSE_NUMBER,
ITIN and PASSPORT_NUMBER off (7 kinds on instead of the suggested 10).

CI passed only because an earlier test in the same JVM had started the full app and left the switch on.
`CaseFieldsAppPostgresTest` run alone failed (6 failures, 2 errors; its "Credit score" field expects the suggested settings).

## The change

- `DemoStep.java:212-215`: before it writes the demo records, the step reads the same setting from its own Spring
  environment (default `KindsList.ON_UNLESS_SET`) and sets the switch, as the app does at start.
- New test `DemoStepKindsListPostgresTest`: a fresh JVM's state (switch off) → schema step, setup, demo step on a throwaway
  database → the demo entity's switched-on kinds equal the suggested settings; with the setting off they equal today's
  defaults. Each test puts the static and the system property back.
- `CaseFieldsAppPostgresTest` puts the switch back after its run (the demo step and the app both set it).
- Map `09-platform-setup.md`: one new entry; DemoStep line references shifted once from next.

## Proof (throwaway PostgreSQL 16 container on port 55743, removed afterwards)

From `backend`, with `LEXAVAULT_TEST_PG_URL/_USER/_PASSWORD` set to the throwaway server:

| Run | Result |
|---|---|
| `mvn -B -q -Pdev-build -pl securedoc-api -am test -Dtest=DemoStepKindsListPostgresTest -Dsurefire.failIfNoSpecifiedTests=false`, **before the fix** | 2 run, **1 failed**: expected the 10 suggested kinds, was the 7 old defaults (CREDIT_SCORE on, BANK_ACCOUNT_NUMBER off) |
| same, after the fix | 2 run, 0 failed |
| `-Dtest=CaseFieldsAppPostgresTest,DemoStepTest,DemoStepKindsListPostgresTest,PolicyKeptAtUpgradePostgresTest,Task0334KindsListOnByDefaultTest` | 9 + 5 + 2 + 2 + 4 = 22 run, 0 failed |
| `-Dtest=CaseFieldsAppPostgresTest` alone | 9 run, 0 failed (before the fix: 6 failures, 2 errors) |

`python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.

## Not changed

No schema change, no dependency. Demo databases installed before this fix keep their stored settings; a new demo
install gets the suggested settings.

No other product's name or behaviour in code.
