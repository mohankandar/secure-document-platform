#requires -Version 5.1
<#
.SYNOPSIS
    Task 0136: proves every acceptance helper refuses to run without an explicit throwaway target.

.DESCRIPTION
    For each helper that runs SQL (Invoke-TestDbQuery, Remove-TestPackage, Expire-PackageLease,
    Get-PackageProcessingLease, Wait-ForPackageState, Get-LvConfig) it checks that the helper
      - refuses when no container is given (no parameter, no SECUREDOC_DB_CONTAINER),
      - refuses each protected container, by parameter and by environment variable, in any letter case,
      - accepts a throwaway name, by parameter and by environment variable, and runs in that container.
    For Set-TestReviewPolicy and Restore-TestReviewPolicy it checks that they refuse without -BaseUrl
    (also when SECUREDOC_BACKEND_URL is set) and call only the address they are given.

    Nothing real is touched: `docker` and `Invoke-RestMethod` are replaced by stubs for the whole run
    (a function is found before a command of the same name), and the stubs record every call.

    Usage: powershell -NoProfile -ExecutionPolicy Bypass -File test-tools\lexavault-acceptance\Test-HelperGuards.ps1
    Exit 0 when every check passes, 1 otherwise.
#>
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$helpers = Join-Path $PSScriptRoot 'helpers'
$throwaway = 'lv-0136-throwaway-pg'
$protected = @('securedoc-postgres', 'sdv-postgres', 'sdv-vault', 'lexa-keycloak', 'lexa-keycloak-db')
$packageId = '11111111-2222-3333-4444-555555555555'
$script:failures = 0
$script:passes = 0

$global:Lv0136DockerCalls = New-Object System.Collections.ArrayList
$global:Lv0136HttpCalls = New-Object System.Collections.ArrayList
$global:Lv0136PackageId = $packageId

function global:docker {
    [void]$global:Lv0136DockerCalls.Add(@($args))
    $global:LASTEXITCODE = 0
    if ((@($args) -join ' ') -match 'SELECT p\.id') { return "$global:Lv0136PackageId|COMPLETED|||||" }
    return '0'
}

function global:Invoke-RestMethod {
    param($Method, $Uri, $Headers, $ContentType, $Body)
    [void]$global:Lv0136HttpCalls.Add([pscustomobject]@{ Method = $Method; Uri = $Uri })
    if ($Method -eq 'GET') {
        return [pscustomobject]@{ sensitiveDataPolicy = [pscustomobject]@{
            enabledEntityTypes = @('SSN'); autoRedactThreshold = 0.9; reviewMode = 'UNCERTAIN_ONLY'; maskSsnLastFour = $false } }
    }
    $sent = $Body | ConvertFrom-Json
    return [pscustomobject]@{ sensitiveDataPolicy = [pscustomobject]@{ reviewMode = $sent.reviewMode } }
}

$savedContainer = $env:SECUREDOC_DB_CONTAINER
$savedBackend = $env:SECUREDOC_BACKEND_URL

function Check([string] $name, [bool] $ok, [string] $detail = '') {
    if ($ok) { $script:passes++ } else { $script:failures++ }
    Write-Host ("[{0}] {1} {2}" -f $(if ($ok) { 'PASS' } else { 'FAIL' }), $name, $detail)
}

# Runs $action; returns the error text, or $null when it did not throw.
function Get-Refusal([scriptblock] $action) {
    try { & $action *> $null; return $null } catch { return $_.Exception.Message }
}

$dbHelpers = [ordered]@{
    'Invoke-TestDbQuery'         = { param($c) & (Join-Path $helpers 'Invoke-TestDbQuery.ps1') -Sql 'SELECT 1;' -Container $c }
    'Remove-TestPackage'         = { param($c) & (Join-Path $helpers 'Remove-TestPackage.ps1') -PackageId $packageId -Container $c }
    'Expire-PackageLease'        = { param($c) & (Join-Path $helpers 'Expire-PackageLease.ps1') -PackageId $packageId -Container $c }
    'Get-PackageProcessingLease' = { param($c) & (Join-Path $helpers 'Get-PackageProcessingLease.ps1') -PackageId $packageId -Container $c }
    'Wait-ForPackageState'       = { param($c) & (Join-Path $helpers 'Wait-ForPackageState.ps1') -PackageId $packageId -ExpectedStatuses 'COMPLETED' -TimeoutSeconds 5 -PollIntervalSeconds 1 -Container $c }
    'Get-LvConfig'               = { param($c) . (Join-Path $helpers 'Common-Config.ps1'); Get-LvConfig -DbContainer $c }
}

try {
    foreach ($name in $dbHelpers.Keys) {
        $run = $dbHelpers[$name]

        # 1. No container at all.
        $env:SECUREDOC_DB_CONTAINER = $null
        $global:Lv0136DockerCalls.Clear()
        $err = Get-Refusal { & $run $null }
        Check "$name refuses with no container" (($null -ne $err) -and ($err -match 'no database container given') -and $global:Lv0136DockerCalls.Count -eq 0) "$err"

        # 2. Each protected container, by parameter and by environment variable, also in capitals.
        foreach ($p in $protected) {
            foreach ($variant in @($p, $p.ToUpperInvariant(), " $p ")) {
                $env:SECUREDOC_DB_CONTAINER = $null
                $global:Lv0136DockerCalls.Clear()
                $err = Get-Refusal { & $run $variant }
                Check "$name refuses '$variant' (parameter)" (($null -ne $err) -and ($err -match 'refusing the protected container') -and $global:Lv0136DockerCalls.Count -eq 0)

                $env:SECUREDOC_DB_CONTAINER = $variant
                $global:Lv0136DockerCalls.Clear()
                $err = Get-Refusal { & $run $null }
                Check "$name refuses '$variant' (SECUREDOC_DB_CONTAINER)" (($null -ne $err) -and ($err -match 'refusing the protected container') -and $global:Lv0136DockerCalls.Count -eq 0)
            }
        }

        # A throwaway name in the environment does not let a protected parameter through.
        $env:SECUREDOC_DB_CONTAINER = $throwaway
        $err = Get-Refusal { & $run 'securedoc-postgres' }
        Check "$name refuses a protected parameter even with a throwaway env name" ($null -ne $err)

        # 3. A throwaway name, by parameter and by environment variable.
        foreach ($how in @('parameter', 'SECUREDOC_DB_CONTAINER')) {
            $global:Lv0136DockerCalls.Clear()
            if ($how -eq 'parameter') { $env:SECUREDOC_DB_CONTAINER = $null; $err = Get-Refusal { & $run $throwaway } }
            else { $env:SECUREDOC_DB_CONTAINER = $throwaway; $err = Get-Refusal { & $run $null } }
            if ($name -eq 'Get-LvConfig') {
                Check "$name accepts '$throwaway' ($how)" ($null -eq $err) "$err"
            } else {
                $containers = @($global:Lv0136DockerCalls | ForEach-Object { $_[2] } | Select-Object -Unique)
                Check "$name accepts '$throwaway' ($how) and runs only there" (($null -eq $err) -and $containers.Count -eq 1 -and $containers[0] -eq $throwaway) "$err containers=[$($containers -join ',')]"
            }
        }
    }

    # Get-LvConfig gives the name it accepted.
    $env:SECUREDOC_DB_CONTAINER = $null
    . (Join-Path $helpers 'Common-Config.ps1')
    Check 'Get-LvConfig gives the throwaway container' ((Get-LvConfig -DbContainer $throwaway).DbContainer -eq $throwaway)

    # 4. The review-policy helpers need -BaseUrl, and use only that address.
    $set = Join-Path $helpers 'Set-TestReviewPolicy.ps1'
    $restore = Join-Path $helpers 'Restore-TestReviewPolicy.ps1'
    $snapshot = [pscustomobject]@{ enabledEntityTypes = @('SSN'); autoRedactThreshold = 0.9; reviewMode = 'UNCERTAIN_ONLY'; maskSsnLastFour = $false }
    foreach ($envUrl in @($null, 'http://localhost:8080')) {
        $env:SECUREDOC_BACKEND_URL = $envUrl
        $label = if ($envUrl) { " (SECUREDOC_BACKEND_URL=$envUrl)" } else { '' }

        $global:Lv0136HttpCalls.Clear()
        $err = Get-Refusal { & $set -TargetReviewMode REVIEW_ALL }
        Check "Set-TestReviewPolicy refuses with no -BaseUrl$label" (($null -ne $err) -and ($err -match 'no app given') -and $global:Lv0136HttpCalls.Count -eq 0) "$err"

        $global:Lv0136HttpCalls.Clear()
        $err = Get-Refusal { & $restore -OriginalPolicy $snapshot }
        Check "Restore-TestReviewPolicy refuses with no -BaseUrl$label" (($null -ne $err) -and ($err -match 'no app given') -and $global:Lv0136HttpCalls.Count -eq 0) "$err"

        $err = Get-Refusal { & $restore -OriginalPolicy $null }
        Check "Restore-TestReviewPolicy refuses with no -BaseUrl, also for a no-op$label" ($null -ne $err)
    }
    $env:SECUREDOC_BACKEND_URL = 'http://localhost:8080'
    $err = Get-Refusal { & $set -TargetReviewMode REVIEW_ALL -BaseUrl 'not-an-address' }
    Check 'Set-TestReviewPolicy refuses a -BaseUrl that is not an http(s) address' ($null -ne $err)

    $target = 'http://localhost:18999'
    $global:Lv0136HttpCalls.Clear()
    $err = Get-Refusal { & $set -TargetReviewMode REVIEW_ALL -BaseUrl "$target/" }
    $uris = @($global:Lv0136HttpCalls | ForEach-Object { $_.Uri })
    $onlyTarget = ($uris.Count -eq 2) -and (@($uris | Where-Object { -not $_.StartsWith("$target/api/") }).Count -eq 0)
    Check "Set-TestReviewPolicy with -BaseUrl calls only $target (GET then PUT)" (($null -eq $err) -and $onlyTarget) "$err [$($uris -join ', ')]"

    $global:Lv0136HttpCalls.Clear()
    $err = Get-Refusal { & $restore -OriginalPolicy $snapshot -BaseUrl $target }
    $uris = @($global:Lv0136HttpCalls | ForEach-Object { $_.Uri })
    Check "Restore-TestReviewPolicy with -BaseUrl calls only $target" (($null -eq $err) -and $uris.Count -eq 1 -and $uris[0].StartsWith("$target/api/")) "$err [$($uris -join ', ')]"

    # 5. The compliance check uses the same guard (parsed, not run: it starts an app).
    $tokens = $null; $parseErrors = $null
    $compliance = Join-Path $PSScriptRoot '..\compliance-report\Invoke-ComplianceReportCheck.ps1'
    [void][System.Management.Automation.Language.Parser]::ParseFile((Resolve-Path $compliance).Path, [ref]$tokens, [ref]$parseErrors)
    $text = Get-Content -Raw -LiteralPath $compliance
    Check 'Invoke-ComplianceReportCheck parses and uses the shared guard' (($parseErrors.Count -eq 0) -and ($text -match 'Assert-LvThrowawayContainer') -and ($text -notmatch "\`$Protected = @\("))
    . (Join-Path $helpers 'TestTargetGuard.ps1')
    Check "the shared guard accepts the compliance check's container 'lexavault-0017-pg'" ((Assert-LvThrowawayContainer -Name 'lexavault-0017-pg') -eq 'lexavault-0017-pg')
}
finally {
    $env:SECUREDOC_DB_CONTAINER = $savedContainer
    $env:SECUREDOC_BACKEND_URL = $savedBackend
    Remove-Item function:global:docker, function:global:Invoke-RestMethod -ErrorAction SilentlyContinue
}

Write-Host ""
Write-Host ("Helper guards (task 0136): {0} passed, {1} failed" -f $script:passes, $script:failures)
if ($script:failures -gt 0) { exit 1 }
exit 0
