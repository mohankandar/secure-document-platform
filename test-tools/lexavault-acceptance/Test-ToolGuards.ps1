#requires -Version 5.1
<#
.SYNOPSIS
    Task 0146: proves the four test tools that start their own throwaway database use the shared guard
    (helpers\TestTargetGuard.ps1, task 0136) and refuse the containers that hold real development data.

.DESCRIPTION
    For scripts\Test-LexaVault-ExportE2E.ps1, no-redacted-values, policy-estimate and two-servers it checks that the tool
      - refuses each protected container passed as -Container, as written, in capitals and with spaces,
      - refuses an empty -Container,
      - accepts its own default throwaway container and another throwaway name (-TargetCheckOnly stops right there),
      - makes no docker call in any of these cases,
      - keeps no protected-container list of its own and dot-sources the shared guard.
    two-servers also checks its key-service container (-VaultContainer) the same way.

    Nothing real is touched: `docker` is replaced by a stub for the whole run, and every run either is refused by the
    guard or stops at -TargetCheckOnly, before any build, container or process.

    Usage: powershell -NoProfile -ExecutionPolicy Bypass -File test-tools\lexavault-acceptance\Test-ToolGuards.ps1
    Exit 0 when every check passes, 1 otherwise.
#>
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$protected = @('securedoc-postgres', 'sdv-postgres', 'sdv-vault', 'lexa-keycloak', 'lexa-keycloak-db')
$script:failures = 0
$script:passes = 0

$global:Lv0146DockerCalls = New-Object System.Collections.ArrayList
function global:docker {
    [void]$global:Lv0146DockerCalls.Add(@($args))
    $global:LASTEXITCODE = 0
    return ''
}

function Check([string] $name, [bool] $ok, [string] $detail = '') {
    if ($ok) { $script:passes++ } else { $script:failures++ }
    Write-Host ("[{0}] {1} {2}" -f $(if ($ok) { 'PASS' } else { 'FAIL' }), $name, $detail)
}

# Runs $action; returns the error text, or $null when it did not throw.
function Get-Refusal([scriptblock] $action) {
    try { & $action *> $null; return $null } catch { return $_.Exception.Message }
}

$tools = [ordered]@{
    'Test-LexaVault-ExportE2E'    = @{ Path = 'scripts\Test-LexaVault-ExportE2E.ps1'; Default = 'lexavault-0035-pg' }
    'Invoke-NoRedactedValueCheck' = @{ Path = 'test-tools\no-redacted-values\Invoke-NoRedactedValueCheck.ps1'; Default = 'lexavault-0015-pg' }
    'Invoke-PolicyEstimateCheck'  = @{ Path = 'test-tools\policy-estimate\Invoke-PolicyEstimateCheck.ps1'; Default = 'lexavault-0019-pg' }
    'Invoke-TwoServerCheck'       = @{ Path = 'test-tools\two-servers\Invoke-TwoServerCheck.ps1'; Default = 'lexavault-0048-2s-pg' }
}

$savedPortBase = $env:LV_E2E_PORT_BASE
$env:LV_E2E_PORT_BASE = $null
try {
    foreach ($name in $tools.Keys) {
        $script = Join-Path $repoRoot $tools[$name].Path
        $global:Lv0146DockerCalls.Clear()

        # 1. Every protected container is refused, however it is written.
        foreach ($p in $protected) {
            foreach ($written in @($p, $p.ToUpperInvariant(), "  $p  ")) {
                $refusal = Get-Refusal { & $script -Container $written -TargetCheckOnly }
                Check "$name refuses '$written'" ($null -ne $refusal -and $refusal -match 'refusing the protected container') "$refusal"
            }
        }
        # 2. An empty name is refused (no silent default to something else).
        $refusal = Get-Refusal { & $script -Container '' -TargetCheckOnly }
        Check "$name refuses an empty container" ($null -ne $refusal -and $refusal -match 'no database container') "$refusal"

        # 3. Its own default and another throwaway name pass the guard.
        $out = (& $script -TargetCheckOnly) -join ' '
        Check "$name accepts its default" ($out -eq "target-ok container=$($tools[$name].Default)") $out
        $out = (& $script -Container 'lv-0146-throwaway-pg' -TargetCheckOnly) -join ' '
        Check "$name accepts a throwaway name" ($out -eq 'target-ok container=lv-0146-throwaway-pg') $out

        # 4. Nothing reached docker.
        Check "$name made no docker call" ($global:Lv0146DockerCalls.Count -eq 0) "calls=$($global:Lv0146DockerCalls.Count)"

        # 5. No list of its own; the shared guard is used.
        $source = Get-Content -LiteralPath $script -Raw
        Check "$name keeps no own list" (-not ($source -match "'sdv-vault'|'lexa-keycloak-db'")) ''
        Check "$name dot-sources the shared guard" ($source -match 'TestTargetGuard\.ps1' -and $source -match 'Assert-LvThrowawayContainer') ''
    }

    # two-servers: its key-service container is checked too.
    $two = Join-Path $repoRoot $tools['Invoke-TwoServerCheck'].Path
    foreach ($p in $protected) {
        $refusal = Get-Refusal { & $two -VaultContainer $p -TargetCheckOnly }
        Check "Invoke-TwoServerCheck refuses vault container '$p'" ($null -ne $refusal -and $refusal -match 'refusing the protected container') "$refusal"
    }

    # The export check names its container after LV_E2E_PORT_BASE when no -Container is given (task 0068), still checked.
    $env:LV_E2E_PORT_BASE = '15375'
    $out = (& (Join-Path $repoRoot $tools['Test-LexaVault-ExportE2E'].Path) -TargetCheckOnly) -join ' '
    Check 'Test-LexaVault-ExportE2E names its container after LV_E2E_PORT_BASE' ($out -eq 'target-ok container=lexavault-0035-pg-15375') $out
    $refusal = Get-Refusal { & (Join-Path $repoRoot $tools['Test-LexaVault-ExportE2E'].Path) -Container 'securedoc-postgres' -TargetCheckOnly }
    Check 'Test-LexaVault-ExportE2E refuses a protected -Container also with LV_E2E_PORT_BASE' ($null -ne $refusal) "$refusal"
    Check 'still no docker call' ($global:Lv0146DockerCalls.Count -eq 0) "calls=$($global:Lv0146DockerCalls.Count)"
} finally {
    $env:LV_E2E_PORT_BASE = $savedPortBase
    Remove-Item function:global:docker -ErrorAction SilentlyContinue
}

Write-Host ("{0} passed, {1} failed" -f $script:passes, $script:failures)
if ($script:failures -gt 0) { exit 1 }
exit 0
