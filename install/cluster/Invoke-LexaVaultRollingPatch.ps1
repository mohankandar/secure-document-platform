<#
.SYNOPSIS
    Task 0284: patch LexaVault's API servers one at a time behind nginx, or roll them back (docs/install/CLUSTER.md, section 5).
.DESCRIPTION
    A dry run unless -Apply is given: it checks everything and prints every step, changing nothing.

    For each server in the servers file, in turn:
      1. nginx: `down` on its upstream line, `nginx -t`, reload (new requests go to the other servers);
      2. Stop-Service: a graceful stop (requests in hand finish; task 0275);
      3. the jar: the running one kept as <jar>.previous, the new one copied in (-RollBack: <jar>.previous put back);
      4. Start-Service, then wait until its readiness answers UP;
      5. nginx: `down` taken away, `nginx -t`, reload.
    It stops at the first step that fails; that server stays out of nginx, the ones before it run the new jar.

    Before any server is touched: every server is a Windows service (a hard kill is not a graceful stop), every address
    stands once in nginx's file, every server answers ready, and the schema step's check-app says the jar to run would
    start on this database (LEXAVAULT_SCHEMA_DB_URL, _USER, _PASSWORD in the environment). Run the expand step first
    (schema step apply --expand-only); the contract step (apply) only once every server runs the new release. A roll back
    after the contract step is refused by check-app: the release before cannot run on that database.
.EXAMPLE
    .\Invoke-LexaVaultRollingPatch.ps1 -ServersFile .\servers.json -NewJar D:\release\lexavault.jar
    .\Invoke-LexaVaultRollingPatch.ps1 -ServersFile .\servers.json -NewJar D:\release\lexavault.jar -Apply
    .\Invoke-LexaVaultRollingPatch.ps1 -ServersFile .\servers.json -RollBack -Apply
#>
param(
    [Parameter(Mandatory = $true)][string]$ServersFile,
    [string]$NewJar,
    [switch]$RollBack,
    [switch]$Apply,
    # java.exe for check-app (default: JAVA_HOME's, else java on the PATH).
    [string]$Java,
    [int]$StopTimeoutSeconds = 90,
    [int]$ReadyTimeoutSeconds = 180
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'RollingPatch.Common.ps1')
$dryRun = -not $Apply
$refusals = New-Object System.Collections.Generic.List[string]
function Refuse([string]$why) { $refusals.Add($why) }
function Note([string]$what) { Write-Output "ROLLING_CHECK $what" }

# ---- Checks: all of them, before any change ----
if ($RollBack -and $NewJar) { Refuse 'give -NewJar or -RollBack, not both' }
if (-not $RollBack -and -not $NewJar) { Refuse 'give -NewJar (a patch) or -RollBack' }
if ($NewJar -and -not (Test-Path -LiteralPath $NewJar -PathType Leaf)) { Refuse 'no new jar at -NewJar' }

$read = Read-RollingServers $ServersFile
foreach ($why in $read.Refusals) { Refuse $why }
$servers = $read.Servers
$nginx = $read.Nginx

$confText = $null
if ($nginx -and $nginx.conf) {
    if (Test-Path -LiteralPath $nginx.conf -PathType Leaf) { $confText = [System.IO.File]::ReadAllText($nginx.conf) }
    else { Refuse "no nginx file at nginx.conf" }
}
if ($nginx -and $nginx.exe -and -not (Test-Path -LiteralPath $nginx.exe -PathType Leaf)) {
    if ($dryRun) { Note 'nginx=MISSING (a real run refuses)' } else { Refuse 'no nginx program at nginx.exe' }
}

foreach ($s in $servers) {
    if (-not $s.name -or -not $s.address) { continue }
    if ($confText -ne $null) {
        $count = (Set-UpstreamServerDown $confText $s.address $true).Count
        if ($count -ne 1) { Refuse "server $($s.name): its address stands on $count server lines in nginx's file (one needed)" }
    }
    if ($s.jar -and -not (Test-Path -LiteralPath $s.jar -PathType Leaf)) { Refuse "server $($s.name): no jar at its jar path" }
    if ($RollBack -and $s.jar -and -not (Test-Path -LiteralPath ($s.jar + '.previous') -PathType Leaf)) {
        Refuse "server $($s.name): no <jar>.previous to roll back to"
    }
    if ($s.service) {
        if (-not (Get-Service -Name $s.service -ErrorAction SilentlyContinue)) {
            if ($dryRun) { Note "server=$($s.name) service=NOT_INSTALLED (a real run refuses: a graceful stop needs a Windows service)" }
            else { Refuse "server $($s.name): no Windows service $($s.service) (a graceful stop needs one; INSTALL.md)" }
        } elseif (-not (Test-ServerReady $s.address)) {
            if ($dryRun) { Note "server=$($s.name) ready=NO (a real run refuses)" } else { Refuse "server $($s.name) is not ready now" }
        }
    }
}

# A roll back runs one release on every server and check-app checks that one: each server's <jar>.previous must be the
# same file (a server patched in an earlier run and another not would hold different ones).
if ($RollBack) {
    $kept = @($servers | Where-Object { $_.jar -and (Test-Path -LiteralPath ($_.jar + '.previous') -PathType Leaf) } |
        ForEach-Object { Get-FileSha256 ($_.jar + '.previous') } | Select-Object -Unique)
    if ($kept.Count -gt 1) {
        Refuse "the servers' <jar>.previous are not the same release ($($kept.Count) different files): a roll back would run different releases"
    }
}

# The schema: would the jar to run start on this database? (check-app; reads the database, changes nothing)
$runJar = if ($RollBack) { if ($servers.Count -gt 0 -and $servers[0].jar) { $servers[0].jar + '.previous' } } else { $NewJar }
if (-not $Java) { $Java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { 'java' } }
$haveDb = [bool]($env:LEXAVAULT_SCHEMA_DB_URL -and $env:LEXAVAULT_SCHEMA_DB_USER -and $env:LEXAVAULT_SCHEMA_DB_PASSWORD)
if ($refusals.Count -eq 0 -and $runJar) {
    if (-not $haveDb) {
        if ($dryRun) { Note 'checkApp=NOT_CHECKED (a real run refuses without LEXAVAULT_SCHEMA_DB_URL, _USER, _PASSWORD)' }
        else { Refuse 'check-app needs LEXAVAULT_SCHEMA_DB_URL, _USER and _PASSWORD (the schema step settings)' }
    } else {
        $lines = & $Java -cp $runJar '-Dloader.main=com.securedoc.install.SchemaStep' `
            org.springframework.boot.loader.launch.PropertiesLauncher check-app 2>&1 | ForEach-Object { "$_" }
        $code = $LASTEXITCODE
        $verdict = @($lines | Where-Object { $_ -match '^APP_SCHEMA_CHECK ' }) | Select-Object -First 1
        Note "checkApp=$(if ($code -eq 0) { 'STARTS' } elseif ($code -eq 3) { 'WOULD_NOT_START' } else { "FAILED exit=$code" }) $verdict"
        if ($code -eq 3) {
            if ($RollBack) { Refuse 'the release before would not start on this database (after a contract step it cannot; roll forward instead)' }
            else { Refuse 'the new jar would not start on this database: run its expand step first (schema step apply --expand-only)' }
        } elseif ($code -ne 0) { Refuse "check-app ended with $code" }
    }
}

if ($refusals.Count -gt 0) {
    foreach ($why in $refusals) { Write-Output "ROLLING_PATCH_REFUSED $why" }
    Write-Output "ROLLING_PATCH_REFUSED count=$($refusals.Count) nothing was changed"
    exit 2
}

# ---- The steps ----
$what = if ($RollBack) { 'roll back' } else { 'patch' }
$steps = New-Object System.Collections.Generic.List[object]
# A step's own values (a loop's server) are given in its third argument and set as variables when it runs. Not
# GetNewClosure: a closure runs in a module of its own and cannot see this script's functions (Set-Down, Invoke-Nginx,
# Wait-For, Test-ServerReady).
function Step([string]$text, [scriptblock]$action, [hashtable]$with = @{}) { $steps.Add([pscustomobject]@{ Text = $text; Action = $action; With = $with }) }
function Invoke-Step($step) { & { foreach ($k in $step.With.Keys) { Set-Variable -Name $k -Value $step.With[$k] }; & $step.Action } }
$nginxArgs = @(); if ($nginx.prefix) { $nginxArgs = @('-p', $nginx.prefix) }

function Set-Down([string]$address, [bool]$down) {
    $now = [System.IO.File]::ReadAllText($nginx.conf)
    $result = Set-UpstreamServerDown $now $address $down
    if ($result.Count -ne 1) { throw "nginx's file no longer has one line for this server" }
    if ($result.Changed) { [System.IO.File]::WriteAllText($nginx.conf, $result.Text) }
}
function Invoke-Nginx([string[]]$arguments, [string]$why) {
    & $nginx.exe @($nginxArgs + $arguments) 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "nginx $why ended with $LASTEXITCODE" }
}
function Wait-For([scriptblock]$condition, [int]$seconds, [string]$why) {
    $until = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $until) { if (& $condition) { return }; Start-Sleep -Seconds 2 }
    if (-not (& $condition)) { throw "$why within $seconds s" }
}

Step "keep a copy of nginx's file (<file>.before-rolling-patch)" { Copy-Item -LiteralPath $nginx.conf -Destination ($nginx.conf + '.before-rolling-patch') -Force }
foreach ($s in $servers) {
    $n = $s.name; $with = @{ name = $s.name; address = $s.address; service = $s.service; jar = $s.jar }
    $service = $s.service
    Step "$n`: take it out of nginx (down), nginx -t, reload" { Set-Down $address $true; Invoke-Nginx @('-t') 'test'; Invoke-Nginx @('-s', 'reload') 'reload' } $with
    Step "$n`: stop the service $service gracefully (up to $StopTimeoutSeconds s)" {
        Stop-Service -Name $service
        Wait-For { (Get-Service -Name $service).Status -eq 'Stopped' } $StopTimeoutSeconds 'the service did not stop'
    } $with
    # Safe to run again (a server already done is left as it is) and every copy checked whole.
    if ($RollBack) {
        Step "$n`: put <jar>.previous back (the jar it replaces kept as <jar>.rolled-back; a server already back is left as it is)" {
            Write-Output "ROLLING_JAR server=$name $(Invoke-JarSwap $jar $null $true)"
        } $with
    } else {
        Step "$n`: keep the running jar as <jar>.previous, copy the new jar in (a server already on the new jar is left as it is)" {
            Write-Output "ROLLING_JAR server=$name $(Invoke-JarSwap $jar $NewJar $false)"
        } $with
    }
    Step "$n`: start the service $service, wait until ready (up to $ReadyTimeoutSeconds s)" {
        Start-Service -Name $service
        Wait-For { Test-ServerReady $address } $ReadyTimeoutSeconds 'the server did not answer ready'
    } $with
    Step "$n`: back into nginx (down taken away), nginx -t, reload" { Set-Down $address $false; Invoke-Nginx @('-t') 'test'; Invoke-Nginx @('-s', 'reload') 'reload' } $with
}

$count = $steps.Count
for ($i = 0; $i -lt $count; $i++) { Write-Output "ROLLING_PLAN $($i + 1)/$count $($steps[$i].Text)" }
if ($dryRun) {
    Write-Output "ROLLING_PATCH_DRY_RUN $what servers=$($servers.Count) steps=$count nothing was changed"
    exit 0
}
for ($i = 0; $i -lt $count; $i++) {
    try { Invoke-Step $steps[$i] }
    catch {
        Write-Output "ROLLING_PATCH_FAILED step=$($i + 1)/$count ($($steps[$i].Text)): $($_.Exception.Message); the steps before it were done"
        exit 1
    }
    Write-Output "ROLLING_DONE $($i + 1)/$count $($steps[$i].Text)"
}
Write-Output "ROLLING_PATCH_DONE $what servers=$($servers.Count)"
if (-not $RollBack) {
    Write-Output 'ROLLING_NEXT every server runs the new release: run the contract step (schema step apply) when you are ready; after it, a roll back is refused'
}
