# Report 0136: acceptance test helpers are safe (owner C5, REGISTER LV-015)

Date: 2026-11-29
Branch: `feature/0136-acceptance-helpers-safe`, from `next` at `82ef979` (round 5, after 0134)
Outcome: **DONE** (test tooling only; no product change, no TO-TEST entry)

## Plan check (also in QUEUE.md)
What the task described was right. All the database helpers reach PostgreSQL only through `Invoke-TestDbQuery.ps1`. The policy helpers go through `Invoke-TestApi.ps1`, which defaults to `http://localhost:8080`. Only `Invoke-TestApi` and `Send-TestDocument` have a caller (the compliance check); the rest have none.

## What changed
1. **New `test-tools/lexavault-acceptance/helpers/TestTargetGuard.ps1`**: the one list of protected containers (`securedoc-postgres`, `sdv-postgres`, `sdv-vault`, `lexa-keycloak`, `lexa-keycloak-db`) and three checks: a throwaway container is required, a protected one is refused (any letter case, spaces trimmed), and a base URL is required.
2. **No default container.** `Invoke-TestDbQuery`, `Remove-TestPackage`, `Expire-PackageLease`, `Get-PackageProcessingLease` and `Wait-ForPackageState` take `-Container` (or `SECUREDOC_DB_CONTAINER`). Each checks the name first, before any SQL is built, and passes it on. `Get-LvConfig` takes `-DbContainer` (or the variable) and stops the same way; `Test-LvPrerequisites` passes the checked name to its ping.
3. **`Set-TestReviewPolicy.ps1` and `Restore-TestReviewPolicy.ps1` require `-BaseUrl`.** There is no default, and `SECUREDOC_BACKEND_URL` is not used for them. Restore checks it before anything else, also when there is nothing to restore. `Invoke-TestApi.ps1` takes an optional `-BaseUrl` that wins over the variable. Its own default is unchanged, because the compliance check sets the variable itself.
4. **Shared:** `Invoke-ComplianceReportCheck.ps1` uses the same guard instead of its own list. Four other test tools (`Test-LexaVault-ExportE2E.ps1`, `no-redacted-values`, `policy-estimate`, `two-servers`) each still keep their own copy of the list. Moving them is not in this task.
5. **Docs in the same commit:** the helpers' README has a new "Safe targets only" section, and its prerequisites and settings table are corrected. Map 14 has the new rows, the file sizes and suspect 1 marked FIXED. Map 15 has suspect 8 and leftover 11 marked FIXED, with the `Set-TestReviewPolicy` line numbers shifted. CLEANUP CL-124 and CL-166 have new evidence. REGISTER LV-015 is **FIXED (0136)**: a new FIXED status is added to the legend and the counts (high: TO BUILD 4 → 3, FIXED 1; total still 230), and the maps README lists it too.

## Proof
- `powershell -NoProfile -ExecutionPolicy Bypass -File test-tools\lexavault-acceptance\Test-HelperGuards.ps1` (Windows PowerShell 5.1): **216 passed, 0 failed**. For each of the 6 database entry points it checks: no container is refused; each protected name is refused by parameter and by variable (as written, in capitals and with spaces); a protected parameter is refused even when the variable holds a throwaway name; and a throwaway name is accepted by parameter and by variable, with every `docker exec` going to that container only. The policy helpers refuse without `-BaseUrl` (also when `SECUREDOC_BACKEND_URL` is set) and with an address that is not http(s). With `-BaseUrl` they call only that address. The compliance check parses and uses the shared guard. `docker` and `Invoke-RestMethod` are stubbed for the whole run, so nothing real was touched. No helper was run against a real container.
- The same test against the helpers from `origin/next` (copied to a scratch folder) fails, including the cases where the variable names a protected container. So the test catches the old behaviour.
- `bash scripts/ci/check-product-names.sh`: clean (2026 files).
- Map references (Node port of `check-refs.py`; Python is not installed here): 6405 references, 0 broken.
- PowerShell 7 is not installed here, so the test ran on 5.1 only.

No other product's name or behaviour in code.
