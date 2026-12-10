# 0315: intake-paths failures on `next`: why, and the tool brought up to date

Branch `feature/0315-intake-paths-current` (from `next` `5839f3bf`). Design chat 9 Dec 2026 15:20 (after C 14:47). Tool and its README only; **no product behaviour changed**.

No other product's name or behaviour in code.

## Why each check failed

The tool had not run green since task 0107 (28 Nov). On `next` it failed in two layers:

0. **Every case waited (all ways in "PROCESSING").** Since task 0230 (5 Dec) the app reads pages through the reading service by default, and since 0297 a case waits while that service does not answer; the tool starts no reading service. Not a product fault: the tool now starts the app with `SECUREDOC_READING_ENGINE=STANDARD` (it tests the ways in, not reading). The same change is in 0308.
1. **(a) A drop of exact copies was ACCEPTED, not refused as already received (LV-INT-017)** and **(b) a later scan, a later folder drop and an API revision did not join their case.** Cause: **task 0223** (round 9, merged 5 Dec; design chat approval (i')), the entity setting "Accept duplicate documents", **on by default**: with it on, every arrival is its own new case, with no joining, no holding case and no "already received" (`docs/work/0223-report.md`, lines 9-17; `WatchedFolderIntakeService.caseFingerprint`; `ApplicationServiceConfig` `withDuplicateSetting`). The app log of the failing run shows `openCase=none` for every arrival. **The test was out of date; the code is as decided.** With the setting off, 0104's code is unchanged (`JdbcCaseBatchStore.openCaseFor`, `CaseBatchIntake` untouched since 28 Nov) and all its checks pass (below). So (a) is no new delivery risk: with the default on, a resend is a new case by decision.
2. **(c) Case-field check: held 0, kept 0.** The check ran for every case (log `CASE_FIELD_CHECK ... state=CLEAR contract_number=NOT_PRINTED`). Cause: **task 0156** (1 Dec, owner rule D19): the check holds only on a clear difference; a number that is not printed is CLEAR. **The test was out of date.**

## What changed (tool only)

- The scanner check: with the default on, a second scan for the contract is a new case (both exported).
- `batches()`: first with the default on, a later drop of the same files for the contract is a new case and is taken in; then the run turns "Accept duplicate documents" **off** (Business Admin intake settings, keeping "Accept a drop folder with a name used before" as it was), runs 0104's three checks ("One case per contract (duplicates off)"), and turns it back on.
- The case-field check: it ran for every exported case (rows in `case_field_checks`), at least one is CLEAR, and none of these documents (which print no number) is held. A held one would still be kept by the stand-in reviewer.
- The run prints the install step's last lines when that step fails (the same change as in 0308).
- README: the three points above.

## Proof

| Command | Result |
|---|---|
| `node test-tools/intake-paths/intake-paths.mjs` on `next` `5839f3bf`, before (only the reading fix) | 5 failed: the 4 one-case-per-contract lines and the case-field check |
| The same on this branch (jars packaged from `next` with `mvn -o -B -q -Pdev-build package -DskipTests`) | **ALL PASS**, including: a second scan is a new case; a later drop of the same files is a new case; with duplicates off a later drop joins as batch 2 (NEW_DOCUMENT, SKIPPED_IDENTICAL), a drop of copies only is refused DUPLICATE LV-INT-017 with no new case, an API revision joins (3 batches); case-field check: exported 12, checked 12, held 0 |
| `node --check test-tools/intake-paths/intake-paths.mjs` | ok |
| After merging `next` `e44dea55` (round 12) into this branch: the same command, jars packaged from the merged code (`mvn -o -B -q -Pdev-build package -DskipTests -pl securedoc-api,securedoc-scan-bridge,securedoc-setup -am`) | **ALL PASS** (the same lines; case-field check exported 12, checked 12, clear 14, held 0) |

No Java, frontend or schema change, so no backend or frontend suite was needed for this branch (maps unchanged).

## Next

- Merge note: `intake-paths.mjs` and its README are also changed by 0308 (the reading line and the install output are identical text; 0308's migration part is added elsewhere in the file).
