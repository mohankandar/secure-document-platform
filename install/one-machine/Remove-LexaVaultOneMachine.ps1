<#
.SYNOPSIS
    Task 0285: removes what Install-LexaVaultOneMachine.ps1 made on this machine. A dry run unless -Apply is given.
.DESCRIPTION
    In order: nginx first (no new request comes in), then each API server and the reading service, stopped gracefully
    and removed through install\windows-service\Remove-LexaVaultService.ps1 (task 0278); then nginx's service.

    Folders: only what the kit made under root (the API server folders, ui, nginx, logs, storage's work folder,
    servers.json, setup's file, the kit's marker). It refuses a root without the kit's marker. It never touches the
    database, the key service or the login system: the documents and the customer's keys stay there. The storage and the
    erase log (customer documents and the record of what was erased) stay unless -RemoveDocuments is given too.
#>
param(
    [Parameter(Mandatory = $true)][string]$SettingsFile,
    [switch]$Apply,
    # Also remove the storage folder and the erase log. Only for a test install: these hold documents and erase records.
    [switch]$RemoveDocuments
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'OneMachine.Common.ps1')
$dryRun = -not $Apply
$refusals = New-Object System.Collections.Generic.List[string]
$read = Read-OneMachineSettings $SettingsFile
$s = $read.Settings
if (-not $s -or -not $s.root -or -not $s.api) { foreach ($why in $read.Refusals) { $refusals.Add($why) } }
else {
    $layout = Get-OneMachineLayout $s
    if (-not (Test-Path -LiteralPath $layout.Marker -PathType Leaf)) { $refusals.Add('root has no mark of this kit: nothing of it is removed (lexavault-one-machine.txt)') }
    if (-not $dryRun) {
        $admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
        if (-not $admin) { $refusals.Add('run this as an administrator') }
    }
}
if ($refusals.Count -gt 0) {
    foreach ($why in $refusals) { Write-Output "ONE_MACHINE_REMOVE_REFUSED $why" }
    Write-Output "ONE_MACHINE_REMOVE_REFUSED count=$($refusals.Count) nothing was changed"
    exit 2
}

$steps = New-Object System.Collections.Generic.List[object]
# A step's own values are given in its third argument (not GetNewClosure: a closure cannot see this script's functions).
function Step([string]$text, [scriptblock]$action, [hashtable]$with = @{}) { $steps.Add([pscustomobject]@{ Text = $text; Action = $action; With = $with }) }
function Invoke-Step($step) { & { foreach ($k in $step.With.Keys) { Set-Variable -Name $k -Value $step.With[$k] }; & $step.Action } }
$api1Folder = Get-ApiServerFolder $s @($s.api)[0]
$prunsrv = Join-Path $api1Folder 'service\prunsrv.exe'

if (Get-Service -Name 'LexaVaultNginx' -ErrorAction SilentlyContinue) {
    Step 'stop LexaVaultNginx (no new request comes in)' { Stop-Service -Name 'LexaVaultNginx' }
} else { Write-Output 'ONE_MACHINE_CHECK service=LexaVaultNginx NOT_INSTALLED' }
foreach ($a in @($s.api)) {
    $folder = Get-ApiServerFolder $s $a
    $remove = Join-Path $folder 'install\windows-service\Remove-LexaVaultService.ps1'
    $svcArgs = @{ InstallFolder = $folder; ProcrunZip = [string]$s.procrunZip; ServiceName = [string]$a.service; ReaderServiceName = 'LexaVaultReader' }
    if (Get-Service -Name ([string]$a.service) -ErrorAction SilentlyContinue) {
        Step "$($a.name): stop $($a.service) gracefully and remove it$(if ($a -eq @($s.api)[0]) { ', and LexaVaultReader' }) (task 0278's script)" {
            if (-not (Test-Path -LiteralPath $remove -PathType Leaf)) { throw "no $remove" }
            $global:LASTEXITCODE = 0
            $out = & $remove @svcArgs 2>&1 | ForEach-Object { "$_" }
            $code = $LASTEXITCODE
            $out | Where-Object { $_ -match '^SERVICE_(REMOVE|CHECK)' } | ForEach-Object { Write-Output "    | $_" }
            if ($code -ne 0) { throw "the service script ended with $code" }
        } @{ remove = $remove; svcArgs = $svcArgs }
    } else { Write-Output "ONE_MACHINE_CHECK service=$($a.service) NOT_INSTALLED" }
}
if (Get-Service -Name 'LexaVaultNginx' -ErrorAction SilentlyContinue) {
    Step 'remove the service LexaVaultNginx' {
        & $prunsrv '//DS//LexaVaultNginx' | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "procrun ended with $LASTEXITCODE" }
    }
}
$folders = @(@($s.api) | ForEach-Object { Get-ApiServerFolder $s $_ }) + @($layout.Ui, $layout.Nginx, $layout.Logs, $layout.Work)
$files = @($layout.TenantConfig, (Join-Path $layout.Root 'servers.json'))
if ($RemoveDocuments) { $folders += @($layout.Storage, $layout.EraseLog) }
Step "remove the kit's folders ($((($folders | ForEach-Object { Split-Path -Leaf $_ }) -join ', '))) and files (setup's file, servers.json)$(if (-not $RemoveDocuments) { '; storage and erase log stay' })" {
    foreach ($f in $folders) { if (Test-Path -LiteralPath $f) { Remove-Item -LiteralPath $f -Recurse -Force } }
    foreach ($f in $files) { if (Test-Path -LiteralPath $f) { Remove-Item -LiteralPath $f -Force } }
}
Step 'remove the kit''s mark (root itself stays, with anything the kit did not make)' { Remove-Item -LiteralPath $layout.Marker -Force }

$count = $steps.Count
for ($i = 0; $i -lt $count; $i++) { Write-Output "ONE_MACHINE_REMOVE_PLAN $($i + 1)/$count $($steps[$i].Text)" }
Write-Output 'ONE_MACHINE_REMOVE_KEEPS the database, the key service, the login system, the package, root''s own folders (tls, secrets, customer, config)'
if ($dryRun) {
    Write-Output "ONE_MACHINE_REMOVE_DRY_RUN steps=$count nothing was changed"
    exit 0
}
for ($i = 0; $i -lt $count; $i++) {
    try { Invoke-Step $steps[$i] }
    catch {
        Write-Output "ONE_MACHINE_REMOVE_FAILED step=$($i + 1)/$count ($($steps[$i].Text)): $($_.Exception.Message); the steps before it were done"
        exit 1
    }
    Write-Output "ONE_MACHINE_REMOVE_DONE $($i + 1)/$count $($steps[$i].Text)"
}
Write-Output 'ONE_MACHINE_REMOVED'
