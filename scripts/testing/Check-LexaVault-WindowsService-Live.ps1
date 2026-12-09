<#
.SYNOPSIS
    Task 0278 (design chat 2026-12-07 09:33): the live check of the Windows service, for a Windows TEST machine only.

.DESCRIPTION
    This REGISTERS A REAL SERVICE. Run it only on a test machine with a LexaVault package already unpacked and its
    settings in place (INSTALL.md, "Run as a Windows service"), from an administrator PowerShell, never on a developer's
    own machine. It refuses unless -OnATestMachine is given.

    Steps, each PASS or FAIL:
      1. install with Install-LexaVaultService.ps1 -Start
      2. the service runs and /actuator/health answers 200
      3. a graceful stop: Stop-Service ends within the 60 s stop time and the service log shows SERVICE_STOPPED
      4. restart on failure: the process is ended by force; Windows starts it again (first restart after 60 s)
      5. removal with Remove-LexaVaultService.ps1: the service is gone
    Removal (step 5) runs even when an earlier step fails. No setting value, password or token is printed: only the
    service's state, its process number and the health answer's status code.

.EXAMPLE
    .\Check-LexaVault-WindowsService-Live.ps1 -OnATestMachine -InstallFolder C:\LexaVault -ProcrunZip C:\Downloads\commons-daemon-1.6.1-bin-windows.zip
#>
param(
    [Parameter(Mandatory = $true)][string]$InstallFolder,
    # One of the two, as for Install-LexaVaultService.ps1.
    [string]$ProcrunZip,
    [string]$Prunsrv,
    [string]$ServiceName = 'LexaVault',
    [string]$HealthUrl = 'http://localhost:8080/actuator/health',
    # How long the app may take to answer its health check after a start.
    [int]$StartSeconds = 240,
    # Required: says this is a test machine on which a real service may be registered and removed.
    [switch]$OnATestMachine
)

$ErrorActionPreference = 'Stop'
$scripts = Join-Path (Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path))) 'install\windows-service'
. (Join-Path $scripts 'LexaVaultService.Common.ps1')
$failures = 0

function Check([bool]$ok, [string]$what) {
    if ($ok) { Write-Host "PASS $what" -ForegroundColor Green }
    else { Write-Host "FAIL $what" -ForegroundColor Red; $script:failures++ }
}

function Wait-Until([scriptblock]$condition, [int]$seconds) {
    $until = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $until) {
        if (& $condition) { return $true }
        Start-Sleep -Seconds 2
    }
    return [bool](& $condition)
}

function Get-ServiceProcessId {
    $svc = Get-CimInstance -ClassName Win32_Service -Filter "Name='$ServiceName'" -ErrorAction SilentlyContinue
    if ($svc) { return [int]$svc.ProcessId } else { return 0 }
}

function Test-Health {
    try { return (Invoke-WebRequest -Uri $HealthUrl -UseBasicParsing -TimeoutSec 5).StatusCode -eq 200 }
    catch { return $false }
}

function Test-State([string]$state) {
    $svc = Get-Service -Name $ServiceName -ErrorAction SilentlyContinue
    return $svc -and [string]$svc.Status -eq $state
}

# ---- Refusals: before anything is changed ----
if (-not $OnATestMachine) { Write-Output 'LIVE_CHECK_REFUSED give -OnATestMachine: this registers a real service'; exit 2 }
if (-not (Test-Administrator)) { Write-Output 'LIVE_CHECK_REFUSED run this as an administrator'; exit 2 }
if ([bool]$ProcrunZip -eq [bool]$Prunsrv) { Write-Output 'LIVE_CHECK_REFUSED give -ProcrunZip or -Prunsrv'; exit 2 }
if (Get-Service -Name $ServiceName -ErrorAction SilentlyContinue) {
    Write-Output "LIVE_CHECK_REFUSED a service $ServiceName is already there; remove it first or name another"
    exit 2
}

$procrun = if ($ProcrunZip) { @('-ProcrunZip', $ProcrunZip) } else { @('-Prunsrv', $Prunsrv) }
$logs = Join-Path (Get-FullPath $InstallFolder) 'logs'

try {
    # 1. Install and start.
    & (Join-Path $scripts 'Install-LexaVaultService.ps1') -InstallFolder $InstallFolder -ServiceName $ServiceName @procrun -Start |
        Where-Object { $_ -match '^SERVICE_(DONE|INSTALL_|CHECK)' } | ForEach-Object { Write-Output $_ }
    Check ($LASTEXITCODE -eq 0 -or $null -eq $LASTEXITCODE) 'install ends without an error'
    Check (Test-State 'Running') 'the service is running'

    # 2. The app answers.
    Check (Wait-Until { Test-Health } $StartSeconds) "the app's health check answers 200 within $StartSeconds s"

    # 3. Graceful stop.
    $stopAsked = Get-Date
    Stop-Service -Name $ServiceName
    Check (Wait-Until { Test-State 'Stopped' } 70) 'Stop-Service ends within the 60 s stop time'
    $stdout = @(Get-ChildItem -LiteralPath $logs -Filter '*stdout*.log' -ErrorAction SilentlyContinue |
        Where-Object { $_.LastWriteTime -ge $stopAsked.AddSeconds(-5) })
    $graceful = $stdout.Count -gt 0 -and [bool](Select-String -LiteralPath $stdout.FullName -SimpleMatch 'SERVICE_STOPPED' -Quiet)
    Check $graceful "the service log shows SERVICE_STOPPED (a graceful stop, not a forced end)"

    # 4. Restart on failure.
    Start-Service -Name $ServiceName
    Check (Wait-Until { Test-Health } $StartSeconds) 'started again: the health check answers 200'
    $before = Get-ServiceProcessId
    Check ($before -gt 0) 'the service has a process'
    if ($before -gt 0) {
        Stop-Process -Id $before -Force
        Check (Wait-Until { (Get-ServiceProcessId) -gt 0 -and (Get-ServiceProcessId) -ne $before -and (Test-State 'Running') } 150) 'Windows starts the service again after its process is ended by force'
        Check (Wait-Until { Test-Health } $StartSeconds) 'after the restart the health check answers 200'
    }
}
finally {
    # 5. Removal, always.
    & (Join-Path $scripts 'Remove-LexaVaultService.ps1') -InstallFolder $InstallFolder -ServiceName $ServiceName @procrun |
        Where-Object { $_ -match '^SERVICE_(DONE|REMOVE_|CHECK)' } | ForEach-Object { Write-Output $_ }
    Check (Wait-Until { -not (Get-Service -Name $ServiceName -ErrorAction SilentlyContinue) } 30) 'the service is removed'
}

if ($failures -gt 0) { Write-Host "LIVE_CHECK_FAILED $failures check(s)" -ForegroundColor Red; exit 1 }
Write-Host 'LIVE_CHECK_PASSED Windows service: install, start, graceful stop, restart on failure, removal' -ForegroundColor Green
