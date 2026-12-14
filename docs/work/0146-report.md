# Report 0146: the four test tools use the shared protected-container guard

Date: 2026-11-30
Branch: `feature/0146-container-guard`, from `next` at `7f5f33df` (round 6, after 0145)
Outcome: **DONE** (test tooling only; no product change)

## Plan check (also in QUEUE-C.md)
The task matched the code. Each of the four tools made its own throwaway database container under a fixed name and checked it against its own copy of the protected list. That list was in `scripts/Test-LexaVault-ExportE2E.ps1:64`, `no-redacted-values/Invoke-NoRedactedValueCheck.ps1:51`, `policy-estimate/Invoke-PolicyEstimateCheck.ps1:51` and `two-servers/Invoke-TwoServerCheck.ps1:76`. two-servers also makes a key-service container that nothing checked. None of them talks to an app it did not start itself: each starts its own backend on its own port. So the explicit target here is the container name.

## What changed
1. All four dot-source `test-tools/lexavault-acceptance/helpers/TestTargetGuard.ps1` and call `Assert-LvThrowawayContainer` first, before the jar check, any build, container or process. The guard refuses `securedoc-postgres`, `sdv-postgres`, `sdv-vault`, `lexa-keycloak` and `lexa-keycloak-db`, in any letter case and with spaces trimmed, and refuses an empty name.
2. Each tool takes `-Container`, which defaults to its own throwaway name as before, so a normal run is unchanged. two-servers also takes `-VaultContainer`, checked the same way.
3. The export check still names its container after `LV_E2E_PORT_BASE` when no `-Container` is given (task 0068), and still checks it.
4. A new `-TargetCheckOnly` switch stops right after the check. The test uses it to prove a throwaway name is accepted without running the tool.
5. Not changed: the bash twin `scripts/test-lexavault-export-e2e.sh` keeps its own list. It is a CLEANUP UNKNOWN candidate (CL-077) and PowerShell can't dot-source into it.

## Proof
- `powershell -NoProfile -ExecutionPolicy Bypass -File test-tools\lexavault-acceptance\Test-ToolGuards.ps1`: **92 passed, 0 failed**. For each tool it checks:
  - every protected name is refused as written, in capitals and with spaces;
  - an empty name is refused;
  - the default and another throwaway name pass;
  - no docker call is made (docker is stubbed for the whole run);
  - the tool keeps no list of its own and uses the shared guard.
  
  For two-servers it also checks the key-service container, and for the export check the `LV_E2E_PORT_BASE` name.
- Run against the four tools as they are on `next` (checked out temporarily, then restored): exit 1, the tools have no `-Container` or `-TargetCheckOnly`.
- `Test-HelperGuards.ps1` (0136): 216 passed, 0 failed.
- `bash scripts/ci/check-product-names.sh`: clean. `check-refs.py`: 0 broken.
- No backend or frontend file changed, so no build was run.

## Maps
Map 14 (the guard's users and the "Protected container names" rule) and REGISTER LV-015 (a 0146 note).

No other product's name or behaviour in code. No TO-TEST entry (test tooling only).
