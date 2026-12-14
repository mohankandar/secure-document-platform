<#
.SYNOPSIS
    Stops and removes the LexaVault Windows services that Install-LexaVaultService.ps1 made.

.DESCRIPTION
    Task 0278. Each service is stopped first: LexaVault stops gracefully (work in hand finishes, task 0275). Then procrun
    removes it. Nothing else is removed: the package, its settings, config\ and logs\ stay.

    -WhatIf prints every step without changing anything.

.EXAMPLE
    .\Remove-LexaVaultService.ps1 -Prunsrv C:\LexaVault\service\prunsrv.exe -WhatIf
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [string]$InstallFolder = (Join-Path $PSScriptRoot '..\..'),
    [string]$Prunsrv,
    # For an install made with -ProcrunZip: the same zip; prunsrv.exe must be its copy.
    [string]$ProcrunZip,
    [string]$ServiceName = 'LexaVault',
    [string]$ReaderServiceName = 'LexaVaultReader'
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'LexaVaultService.Common.ps1')

$dryRun = [bool]$WhatIfPreference
$refusals = New-Object System.Collections.Generic.List[string]
$install = Get-FullPath $InstallFolder
if (-not $Prunsrv) { $Prunsrv = Join-Path $install 'service\prunsrv.exe' }

foreach ($name in @($ServiceName, $ReaderServiceName)) {
    if ($name -notmatch '^[A-Za-z][A-Za-z0-9_-]{0,79}$') { $refusals.Add("service name '$name': letters, digits, - and _ only") }
}
if ($ProcrunZip) {
    # An install from the zip: prunsrv.exe must be the zip's own copy, and the zip must match Apache's published SHA-512.
    $zipState = Test-ProcrunZip $ProcrunZip (Get-ProcrunSha512 (Join-Path $PSScriptRoot 'downloads.json'))
    $copyState = if ($zipState -eq 'CHECKSUM_MATCHES') { Test-PrunsrvMatchesZip $Prunsrv $ProcrunZip } else { 'NOT_CHECKED' }
    Write-Output "SERVICE_CHECK procrunZip=$zipState prunsrv=$copyState"
    if ($zipState -ne 'CHECKSUM_MATCHES') { $refusals.Add("the procrun zip $zipState") }
    elseif ($copyState -ne 'SAME_AS_ZIP') {
        if ($dryRun) { Write-Output "SERVICE_CHECK a real removal refuses prunsrv=$copyState" }
        else { $refusals.Add("prunsrv.exe $copyState") }
    }
} else {
    $prunsrvState = Test-Prunsrv $Prunsrv
    if ($prunsrvState -ne 'SIGNED_BY_APACHE') {
        if ($dryRun) { Write-Output "SERVICE_CHECK prunsrv=$prunsrvState (a real removal refuses it)" }
        else { $refusals.Add("prunsrv.exe $prunsrvState") }
    }
}
if (-not $dryRun -and -not (Test-Administrator)) { $refusals.Add('run this as an administrator') }
if ($refusals.Count -gt 0) {
    foreach ($why in $refusals) { Write-Output "SERVICE_REMOVE_REFUSED $why" }
    Write-Output "SERVICE_REMOVE_REFUSED count=$($refusals.Count) nothing was changed"
    exit 2
}

$steps = New-Object System.Collections.Generic.List[object]
# LexaVault first: it stops taking pages to the reading service before that one goes.
foreach ($name in @($ServiceName, $ReaderServiceName)) {
    $service = Get-Service -Name $name -ErrorAction SilentlyContinue
    if (-not $service) {
        Write-Output "SERVICE_CHECK service=$name NOT_INSTALLED (nothing to remove)"
        continue
    }
    if ($service.Status -ne 'Stopped') { $steps.Add((New-Step "stop $name (gracefully)" 'Stop-Service' @($name))) }
    $steps.Add((New-Step "remove the service $name" $Prunsrv @("//DS//$name")))
}
Invoke-Steps $steps 'SERVICE_REMOVE' $dryRun
