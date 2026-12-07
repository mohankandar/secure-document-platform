#requires -Version 5.1
<#
.SYNOPSIS
    Task 0273 (c), design chat 7 Dec 03:20: three LexaVault servers on one machine and one database, with the cluster
    defaults of tasks 0273 and 0275 as shipped. A server is killed in the middle of a watched-folder batch.

.DESCRIPTION
    Uses a THROWAWAY PostgreSQL container (default lexavault-0273-cluster-pg) and a throwaway nginx container (default
    lexavault-0273-cluster-nginx); it never touches a container named in CLAUDE.md, and removes only these two. The AI is
    the fake-value stand-in (task 0015), so no GPU and no real value is used. Every value in the run folder is made up.

    1. Install steps, stand-in AI, test PDFs (as test-tools\two-servers).
    2. Three servers from one jar on 18181-18183, started WITHOUT SECUREDOC_NODE_ID, SECUREDOC_CLUSTER_RUN_ONCE or the
       watched-folder coordination switch: the defaults are what is checked. The processing storage is made shared
       (two servers may not use local storage), and the watched folder, its scan (2 s) and the jobs' rounds (3 s) are on.
    Checks:
      names      every server names itself (host-port), three different names; STARTUP_SETTINGS says
                 watchedFolderCoordination=on runOnce=on stop=graceful/30s
      readiness  /actuator/health/readiness UP on each server
      one-scanner exactly one server holds the watched-folder lease
      run-once   while this script holds a job's lock (lexavault.run-once:<job>), every server skips that job
                 (RUN_ONCE_SKIPPED reasonCode=RUNNING_ELSEWHERE, at debug for RunOnce in this run)
      takeover   drops go into the watched folder in two halves; the lease holder is killed (Stop-Process -Force, no
                 clean-up) after the second half lands; another server takes the lease with a higher fencing token
      once-each  every drop became exactly one case; no contract number has two cases
      finished   every case is COMPLETED, also those the killed server had started
      run-once after the kill: the two left skip a held job too
      nginx      the sample install\cluster\nginx-lexavault.conf passes nginx -t (a throwaway self-signed certificate);
                 a copy pointed at 18181-18183 answers GET requests after the kill and hides /actuator/
    Not checked here: a graceful stop (Windows has no polite stop signal for a java process started this way; the
    graceful stop is proven in Task0275GracefulStopTest on an embedded Tomcat).

    The database password is generated per run and never printed.
#>
[CmdletBinding()]
param(
    [string] $Container = 'lexavault-0273-cluster-pg',
    [string] $NginxContainer = 'lexavault-0273-cluster-nginx',
    [switch] $TargetCheckOnly,
    [string] $JarPath,
    [string] $RunRoot = (Join-Path $env:TEMP 'lexavault-0273-cluster'),
    [int] $DbPort = 55474,
    [int[]] $Ports = @(18181, 18182, 18183),
    [int] $NginxPort = 18443,
    [int] $AiPort = 11573,
    [string] $Model = 'text-model',
    [int] $Drops = 24,
    [int] $AiDelayMs = 400,
    [int] $LeaseMs = 10000,
    [int] $ClaimLeaseMs = 15000,
    [int] $FinishTimeoutSeconds = 1500
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

. (Join-Path $PSScriptRoot '..\lexavault-acceptance\helpers\TestTargetGuard.ps1')
$Container = Assert-LvThrowawayContainer -Name $Container -Caller 'Invoke-ClusterCheck'
$NginxContainer = Assert-LvThrowawayContainer -Name $NginxContainer -Caller 'Invoke-ClusterCheck'
if ($TargetCheckOnly) { Write-Output "target-ok container=$Container nginx=$NginxContainer"; return }

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
if (-not $JarPath) { $JarPath = Join-Path $repoRoot 'backend\securedoc-api\target\securedoc-api-0.1.0-SNAPSHOT.jar' }
if (-not (Test-Path -LiteralPath $JarPath)) { throw "Backend jar not found: $JarPath (build it first)." }

$tenantId = '30216241-b724-5a3a-aef3-3034fd546d17'
$actorId = '00000000-0000-0000-0000-000000000099'
$roles = 'DOCUMENT_PROCESSOR,TENANT_IT_ADMIN'
$visionModel = 'vision-model'
$runDir = Join-Path $RunRoot (Get-Date -Format 'yyyyMMdd-HHmmss')
$shared = Join-Path $runDir 'shared-storage'
$exportDir = Join-Path $runDir 'export-folder'
$watched = Join-Path $runDir 'watched'
$prepared = Join-Path $runDir 'prepared'
New-Item -ItemType Directory -Force -Path $runDir, $shared, $exportDir, $watched, $prepared | Out-Null
Write-Host "Run folder: $runDir"

function Invoke-Sql([string] $sql) {
    $out = docker exec $Container psql -U securedoc -d securedoc -tA -c $sql
    if ($LASTEXITCODE -ne 0) { throw "psql failed: $sql" }
    return (($out | Out-String).Trim())
}

$checks = New-Object System.Collections.ArrayList
function Add-Check([string] $name, [bool] $ok, [string] $detail) {
    [void]$checks.Add([pscustomobject]@{ check = $name; ok = $ok; detail = $detail })
    Write-Host ("  {0} {1}: {2}" -f $(if ($ok) { 'PASS' } else { 'FAIL' }), $name, $detail)
}

$serverEnv = @('SPRING_DATASOURCE_URL', 'SPRING_DATASOURCE_USERNAME', 'SPRING_DATASOURCE_PASSWORD', 'SERVER_PORT',
    'SECUREDOC_AI_PROVIDER', 'SECUREDOC_AI_BASE_URL', 'SECUREDOC_AI_MODEL', 'SECUREDOC_AI_VISION_BASE_URL',
    'SECUREDOC_AI_VISION_MODEL', 'SECUREDOC_AI_WARMUP_ENABLED', 'SECUREDOC_WATCHED_FOLDER_ENABLED',
    'SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED', 'SECUREDOC_WATCHED_FOLDER_SCAN_INTERVAL_MS',
    'SECUREDOC_WATCHED_FOLDER_ROOT_PATH', 'SECUREDOC_WATCHED_FOLDER_LEASE_DURATION_MS', 'SECUREDOC_LOGGING_CONFIG',
    'SECUREDOC_LOG_DIR', 'SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH', 'SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH',
    'SECUREDOC_PROCESSING_PIPELINE_MODE', 'SECUREDOC_PROCESSING_EXPORT_MODE', 'SECUREDOC_STAGE_JOBS_CLAIM_LEASE_MS',
    'SECUREDOC_EXPORT_JOBS_CLAIM_LEASE_MS', 'SECUREDOC_STAGE_JOBS_POLL_INTERVAL_MS', 'SECUREDOC_LIFECYCLE_PURGE_INTERVAL_MS')
# What is checked comes from the shipped defaults: none of these may come from this shell.
$mustBeUnset = @('SECUREDOC_NODE_ID', 'SECUREDOC_WATCHED_FOLDER_NODE_ID', 'SECUREDOC_CLUSTER_RUN_ONCE',
    'SECUREDOC_WATCHED_FOLDER_COORDINATION_ENABLED', 'SECUREDOC_SERVER_SHUTDOWN', 'SECUREDOC_SERVER_SHUTDOWN_TIMEOUT')

function Start-Server([int] $Port, [string] $DbPassword) {
    $logDir = Join-Path $runDir "logs-$Port"
    New-Item -ItemType Directory -Force -Path $logDir | Out-Null
    foreach ($name in $mustBeUnset) { Remove-Item "Env:$name" -ErrorAction SilentlyContinue }
    $env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:$DbPort/securedoc"
    $env:SPRING_DATASOURCE_USERNAME = 'securedoc'
    $env:SPRING_DATASOURCE_PASSWORD = $DbPassword
    $env:SERVER_PORT = "$Port"
    $env:SECUREDOC_AI_PROVIDER = 'openai-compatible'
    $env:SECUREDOC_AI_BASE_URL = "http://localhost:$AiPort"
    $env:SECUREDOC_AI_MODEL = $Model
    $env:SECUREDOC_AI_VISION_BASE_URL = "http://localhost:$AiPort"
    $env:SECUREDOC_AI_VISION_MODEL = $visionModel
    $env:SECUREDOC_AI_WARMUP_ENABLED = 'false'
    $env:SECUREDOC_WATCHED_FOLDER_ENABLED = 'true'
    $env:SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED = 'true'
    $env:SECUREDOC_WATCHED_FOLDER_SCAN_INTERVAL_MS = '2000'
    $env:SECUREDOC_WATCHED_FOLDER_ROOT_PATH = $watched
    $env:SECUREDOC_WATCHED_FOLDER_LEASE_DURATION_MS = "$LeaseMs"
    $env:SECUREDOC_LOGGING_CONFIG = 'classpath:logback-json-rolling.xml'
    $env:SECUREDOC_LOG_DIR = $logDir
    $env:SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH = (Join-Path $logDir 'product-telemetry.jsonl')
    $env:SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH = $exportDir
    $env:SECUREDOC_PROCESSING_PIPELINE_MODE = 'staged'
    $env:SECUREDOC_PROCESSING_EXPORT_MODE = 'job'
    $env:SECUREDOC_STAGE_JOBS_CLAIM_LEASE_MS = "$ClaimLeaseMs"
    $env:SECUREDOC_EXPORT_JOBS_CLAIM_LEASE_MS = "$ClaimLeaseMs"
    $env:SECUREDOC_STAGE_JOBS_POLL_INTERVAL_MS = '500'
    $env:SECUREDOC_LIFECYCLE_PURGE_INTERVAL_MS = '3000'
    try {
        return Start-Process -FilePath 'java' -PassThru -WindowStyle Hidden -WorkingDirectory $runDir `
            -ArgumentList @('-jar', $JarPath, '--spring.profiles.active=local',
                "--securedoc.storage.local.root-path=$shared", "--platform.erase-log.location=${shared}-erase-log",
                "--securedoc.platform-admin.watched-folder-tenant-id=$tenantId",
                '--securedoc.cases.empty-case-expiry-initial-delay-ms=2000', '--securedoc.cases.empty-case-expiry-interval-ms=3000',
                '--securedoc.intake.external.expiry-scan-interval-ms=3000',
                # The local profile names every server LOCAL-APP-01 (application-local.yml); blank here is "not set", so
                # each server makes its own name as a customer's would (NodeIdentityDefaults).
                '--securedoc.logging.node-id=', '--securedoc.platform-admin.watched-folder-node-id=',
                '--logging.level.com.securedoc.platform.api.platform.RunOnce=DEBUG') `
            -RedirectStandardOutput (Join-Path $logDir 'backend.out.log') -RedirectStandardError (Join-Path $logDir 'backend.err.log')
    } finally {
        foreach ($name in $serverEnv) { Remove-Item "Env:$name" -ErrorAction SilentlyContinue }
    }
}

function Wait-Healthy($Process, [int] $Port) {
    $deadline = (Get-Date).AddSeconds(240)
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 2
        if ($Process.HasExited) { throw "server $Port exited during startup (logs-$Port)" }
        try { if ((Invoke-RestMethod -Uri "http://localhost:$Port/actuator/health" -TimeoutSec 3).status -eq 'UP') { return } } catch { }
    }
    throw "server $Port did not become healthy"
}

function Get-LogText([int] $Port) {
    $dir = Join-Path $runDir "logs-$Port"
    return ((Get-ChildItem -LiteralPath $dir -File -Recurse | Where-Object { $_.Extension -in '.log', '.json', '.jsonl' -and $_.Name -notlike 'product-telemetry*' } |
        ForEach-Object { Get-Content -LiteralPath $_.FullName -Raw -ErrorAction SilentlyContinue }) -join "`n")
}

function Get-SkipCount([int] $Port, [string] $Job) {
    return ([regex]::Matches((Get-LogText $Port), "RUN_ONCE_SKIPPED job=$([regex]::Escape($Job)) reasonCode=RUNNING_ELSEWHERE")).Count
}

# Holds lexavault.run-once:<job> from a session of this script for $Seconds, then lets it go (the session ends).
function Test-RunOnceHeld([string] $Label, [int[]] $Live, [string] $Job = 'retention-purge', [int] $Seconds = 15) {
    $before = @{}; foreach ($p in $Live) { $before[$p] = Get-SkipCount $p $Job }
    # Start-Process joins its arguments with spaces and quotes none of them: the SQL goes in double quotes, or psql gets
    # it in pieces, fails at once and the lock is never held.
    $sql = "select pg_advisory_lock(hashtextextended('lexavault.run-once:$Job', 0)); select pg_sleep($Seconds);"
    $holdStarted = Get-Date
    $holder = Start-Process -FilePath 'docker' -PassThru -WindowStyle Hidden -ArgumentList @('exec', $Container, 'psql', '-U', 'securedoc',
        '-d', 'securedoc', '-tA', '-c', "`"$sql`"")
    $null = $holder.Handle   # keeps the exit code readable after the wait (Windows PowerShell 5.1)
    $holder.WaitForExit(($Seconds + 30) * 1000) | Out-Null
    $heldFor = ((Get-Date) - $holdStarted).TotalSeconds
    if ($holder.ExitCode -ne 0 -or $heldFor -lt $Seconds) {
        Add-Check $Label $false ("the lock was not held: psql exit {0} after {1:N0} s" -f $holder.ExitCode, $heldFor); return
    }
    Start-Sleep -Seconds 2
    $skipped = foreach ($p in $Live) { [pscustomobject]@{ port = $p; skips = (Get-SkipCount $p $Job) - $before[$p] } }
    $detail = ($skipped | ForEach-Object { "$($_.port):$($_.skips)" }) -join ' '
    Add-Check $Label (@($skipped | Where-Object { $_.skips -lt 1 }).Count -eq 0) "job $Job held $Seconds s by this script; skips per server $detail"
}

$servers = @{}
$ai = $null
$containerStarted = $false
$nginxStarted = $false
$exitCode = 1
try {
    # --- 1. throwaway database, install steps, stand-in AI, PDFs -------------------------------------------------------
    foreach ($c in $Container, $NginxContainer) {
        if (@(docker ps -a --filter "name=^/$c$" --format '{{.Names}}').Count -gt 0) { throw "Container $c already exists; remove it first (docker rm -f $c)." }
    }
    $dbPassword = [guid]::NewGuid().ToString('N')
    docker run -d --name $Container -e POSTGRES_DB=securedoc -e POSTGRES_USER=securedoc `
        -e "POSTGRES_PASSWORD=$dbPassword" -p "127.0.0.1:${DbPort}:5432" postgres:16-alpine | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker run failed" }
    $containerStarted = $true
    $deadline = (Get-Date).AddSeconds(60)
    do { Start-Sleep -Seconds 1; docker exec $Container pg_isready -U securedoc -d securedoc 2>$null | Out-Null }
    while ($LASTEXITCODE -ne 0 -and (Get-Date) -lt $deadline)
    Start-Sleep -Seconds 2
    . (Join-Path $repoRoot 'scripts\lib\LexaVaultTools.ps1')
    Initialize-LexaVaultDatabase -Jar $JarPath -DbUrl "jdbc:postgresql://localhost:${DbPort}/securedoc" -DbUser 'securedoc' `
        -DbPassword $dbPassword -StateDir (Join-Path $runDir 'install')

    $ai = Start-Process -FilePath 'powershell.exe' -PassThru -WindowStyle Hidden `
        -ArgumentList @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File',
            (Join-Path $repoRoot 'test-tools\no-redacted-values\Start-FakeValueOllama.ps1'),
            '-Port', $AiPort, '-Model', $Model, '-DelayMs', $AiDelayMs, '-VisionModel', $visionModel, '-VisionDelayMs', $AiDelayMs) `
        -RedirectStandardOutput (Join-Path $runDir 'stand-in-ai.out.log') -RedirectStandardError (Join-Path $runDir 'stand-in-ai.err.log')
    $deadline = (Get-Date).AddSeconds(30); $up = $false
    while (-not $up -and (Get-Date) -lt $deadline) {
        Start-Sleep -Milliseconds 500
        try { Invoke-RestMethod -Uri "http://127.0.0.1:$AiPort/v1/models" -TimeoutSec 2 | Out-Null; $up = $true } catch { }
    }
    if (-not $up) { throw "stand-in AI server did not start" }

    $m2 = Join-Path $env:USERPROFILE '.m2\repository'
    $pdfboxVersion = ([regex]'<pdfbox\.version>([^<]+)<').Match((Get-Content -Raw (Join-Path $repoRoot 'backend\pom.xml'))).Groups[1].Value
    $cp = @("$m2\org\apache\pdfbox\pdfbox\$pdfboxVersion\pdfbox-$pdfboxVersion.jar",
        "$m2\org\apache\pdfbox\fontbox\$pdfboxVersion\fontbox-$pdfboxVersion.jar",
        "$m2\org\apache\pdfbox\pdfbox-io\$pdfboxVersion\pdfbox-io-$pdfboxVersion.jar",
        (Get-ChildItem "$m2\commons-logging\commons-logging" -Recurse -Filter 'commons-logging-*.jar' | Select-Object -First 1).FullName) -join ';'
    $makePdf = Join-Path $repoRoot 'test-tools\two-servers\MakeCasePdf.java'
    $typed = Join-Path $runDir 'typed.pdf'; $scanned = Join-Path $runDir 'scanned.pdf'
    & java -cp $cp $makePdf $typed typed 2
    & java -cp $cp $makePdf $scanned scanned 2
    if (-not (Test-Path $typed) -or -not (Test-Path $scanned)) { throw "test PDFs were not written" }

    # --- 2. three servers ------------------------------------------------------------------------------------------------
    $first = $Ports[0]
    $servers[$first] = Start-Server $first $dbPassword
    Wait-Healthy $servers[$first] $first
    $providers = Invoke-Sql "select count(*) from processing_storage_providers"
    if ($providers -eq '0') { throw "no processing storage provider after the first server's start" }
    Invoke-Sql "update processing_storage_providers set provider_type = 'SHARED_FILESYSTEM'" | Out-Null
    Invoke-Sql "update tenant_redaction_policies set auto_redact_threshold = 0.70" | Out-Null
    foreach ($p in $Ports | Select-Object -Skip 1) { $servers[$p] = Start-Server $p $dbPassword }
    foreach ($p in $Ports | Select-Object -Skip 1) { Wait-Healthy $servers[$p] $p }
    Write-Host "Servers up: $(($Ports | ForEach-Object { "$_ (pid $($servers[$_].Id))" }) -join ', ')"
    Start-Sleep -Seconds 8

    # names and switches
    $nodeIds = @{}
    foreach ($p in $Ports) {
        $line = ([regex]'STARTUP_SETTINGS[^"\r\n]*').Matches((Get-LogText $p)) | Select-Object -Last 1
        $text = if ($line) { $line.Value } else { '' }
        $nodeIds[$p] = ([regex]'nodeId=(\S+)').Match($text).Groups[1].Value
        $ok = $text -match 'watchedFolderCoordination=on' -and $text -match 'runOnce=on' -and $text -match 'stop=graceful/30s' `
            -and $nodeIds[$p] -match "^[A-Za-z0-9._-]+-$p$"
        Add-Check "names-$p" $ok ("nodeId={0} coordination={1} runOnce={2} stop={3}" -f $nodeIds[$p],
            ([regex]'watchedFolderCoordination=(\S+)').Match($text).Groups[1].Value, ([regex]'runOnce=(\S+)').Match($text).Groups[1].Value,
            ([regex]'stop=(\S+)').Match($text).Groups[1].Value)
    }
    Add-Check 'names-distinct' (@($nodeIds.Values | Sort-Object -Unique).Count -eq $Ports.Count) "$(@($nodeIds.Values | Sort-Object -Unique).Count) names for $($Ports.Count) servers"
    foreach ($p in $Ports) {
        $ready = try { (Invoke-RestMethod -Uri "http://localhost:$p/actuator/health/readiness" -TimeoutSec 5).status } catch { "error $($_.Exception.Message)" }
        Add-Check "readiness-$p" ($ready -eq 'UP') "readiness $ready"
    }

    # one scanner
    $lease = Invoke-Sql "select owner_id || '|' || fencing_token from watched_folder_leases where lease_expires_at > clock_timestamp()"
    $leaseRows = @($lease -split "`n" | Where-Object { $_ })
    $holderId = if ($leaseRows.Count -eq 1) { $leaseRows[0].Split('|')[0] } else { '' }
    # The lease owner is <node name>/<process instance> (WatchedFolderScheduler): the server is found by the name part.
$holderPort = @($Ports | Where-Object { $nodeIds[$_] -eq $holderId.Split('/')[0] }) | Select-Object -First 1
    Add-Check 'one-scanner' ($leaseRows.Count -eq 1 -and $holderPort) "lease rows $($leaseRows.Count), holder $holderId"
    if (-not $holderPort) { throw "no single watched-folder lease holder among the three servers" }
    $tokenBefore = [long]$leaseRows[0].Split('|')[1]

    # run-once while all three run
    Test-RunOnceHeld 'run-once-three' $Ports

    # --- 3. drops, and the lease holder killed mid-batch --------------------------------------------------------------
    $suffix = Get-Random -Minimum 100000 -Maximum 999999
    $dropList = for ($i = 1; $i -le $Drops; $i++) {
        $name = 'cluster-{0:D2}-{1}' -f $i, $suffix
        $contract = '7273{0:D2}{1}' -f $i, $suffix
        $dir = Join-Path $prepared $name
        New-Item -ItemType Directory -Force -Path $dir | Out-Null
        Copy-Item $typed (Join-Path $dir "$contract-typed.pdf"); Copy-Item $scanned (Join-Path $dir "$contract-scanned.pdf")
        [ordered]@{ businessIdentifiers = [ordered]@{ contract_number = $contract; member_number = $contract.Substring(1); service_entity = '001' }
            metadata = @{ source = 'task-0273-cluster-check' }; files = @("$contract-typed.pdf", "$contract-scanned.pdf") } |
            ConvertTo-Json -Depth 4 | Set-Content -Encoding utf8 (Join-Path $dir 'manifest.json')
        $hash = [System.BitConverter]::ToString([System.Security.Cryptography.SHA256]::Create().ComputeHash(
            [System.Text.Encoding]::UTF8.GetBytes($name))).Replace('-', '').ToLowerInvariant().Substring(0, 12)
        [pscustomobject]@{ name = $name; contract = $contract; reference = "installed/$hash" }
    }
    $casesBefore = [int](Invoke-Sql "select count(*) from document_packages")
    $half = [int][Math]::Floor($Drops / 2)
    $dropList | Select-Object -First $half | ForEach-Object { Move-Item (Join-Path $prepared $_.name) (Join-Path $watched $_.name) }
    $refs = ($dropList | ForEach-Object { "'$($_.reference)'" }) -join ','
    $deadline = (Get-Date).AddSeconds(120)
    while ((Get-Date) -lt $deadline -and [int](Invoke-Sql "select count(*) from intake_observations where source_reference in ($refs) and package_id is not null") -lt 3) { Start-Sleep -Seconds 1 }
    $dropList | Select-Object -Skip $half | ForEach-Object { Move-Item (Join-Path $prepared $_.name) (Join-Path $watched $_.name) }
    Start-Sleep -Milliseconds 2500
    $takenAtKill = [int](Invoke-Sql "select count(*) from intake_observations where source_reference in ($refs) and package_id is not null")
    Stop-Process -Id $servers[$holderPort].Id -Force
    $killedAt = Get-Date
    Write-Host "Killed the lease holder $holderId (port $holderPort) with $takenAtKill of $Drops drops taken"
    $live = @($Ports | Where-Object { $_ -ne $holderPort })

    $newHolder = ''; $tokenAfter = 0
    $deadline = (Get-Date).AddSeconds([int]($LeaseMs / 1000) + 30)
    while ((Get-Date) -lt $deadline) {
        $row = Invoke-Sql "select owner_id || '|' || fencing_token from watched_folder_leases where lease_expires_at > clock_timestamp() and owner_id <> '$holderId'"
        if ($row) { $newHolder = $row.Split('|')[0]; $tokenAfter = [long]$row.Split('|')[1]; break }
        Start-Sleep -Seconds 1
    }
    Add-Check 'takeover' ($newHolder -and ($live | Where-Object { $nodeIds[$_] -eq $newHolder.Split('/')[0] }) -and $tokenAfter -gt $tokenBefore) `
        ("new holder {0} after {1:N0} s, fencing token {2} -> {3}" -f $newHolder, ((Get-Date) - $killedAt).TotalSeconds, $tokenBefore, $tokenAfter)

    # every drop once, every case finished
    $deadline = (Get-Date).AddSeconds($FinishTimeoutSeconds)
    $packages = @()
    while ((Get-Date) -lt $deadline) {
        $taken = [int](Invoke-Sql "select count(distinct source_reference) from intake_observations where source_reference in ($refs) and package_id is not null")
        $open = [int](Invoke-Sql ("select count(*) from document_packages p join intake_observations o on o.package_id = p.id " +
            "where o.source_reference in ($refs) and p.status not in ('COMPLETED', 'PENDING_REVIEW')"))
        if ($taken -eq $Drops -and $open -eq 0) { break }
        Start-Sleep -Seconds 5
    }
    $perDrop = Invoke-Sql ("select count(*) from (select source_reference from intake_observations where source_reference in ($refs) " +
        "and package_id is not null group by source_reference having count(distinct package_id) <> 1) x")
    # The database is this run's own: every case made since the drops came from them.
    $cases = [int](Invoke-Sql "select count(*) from document_packages") - $casesBefore
    $taken = [int](Invoke-Sql "select count(distinct source_reference) from intake_observations where source_reference in ($refs) and package_id is not null")
    Add-Check 'once-each' ($taken -eq $Drops -and $perDrop -eq '0' -and $cases -eq $Drops) `
        "$taken of $Drops drops taken; $cases cases made since the drops; drops seen with other than one case: $perDrop"
    $statuses = Invoke-Sql ("select string_agg(status || '=' || n, ' ') from (select p.status, count(*) n from document_packages p " +
        "join intake_observations o on o.package_id = p.id where o.source_reference in ($refs) group by p.status) x")
    # A case ends COMPLETED or waiting in Review: with the stand-in AI the final check's vision reading of the scanned
    # page is unsure, so it holds the case for a person (fail closed). Either is an end; PROCESSING is not.
    $ended = [int](Invoke-Sql ("select count(*) from document_packages p join intake_observations o on o.package_id = p.id " +
        "where o.source_reference in ($refs) and p.status in ('COMPLETED', 'PENDING_REVIEW')"))
    Add-Check 'finished' ($ended -eq $Drops) "cases by status: $statuses ($([int]((Get-Date) - $killedAt).TotalSeconds) s after the kill)"
    # Each case finished once, on whichever server: CASE_FINISHED lines in all three servers' logs, the killed one's too.
    # Only the JSON log: the console log carries the same lines.
    $finishedLines = foreach ($p in $Ports) {
        $json = (Get-ChildItem -LiteralPath (Join-Path $runDir "logs-$p") -File -Filter '*.json' | ForEach-Object { Get-Content -LiteralPath $_.FullName -Raw }) -join "`n"
        ([regex]'CASE_FINISHED case=([0-9a-f-]+)').Matches($json) | ForEach-Object { $_.Groups[1].Value }
    }
    $finishedCases = @($finishedLines | Group-Object)
    $twice = @($finishedCases | Where-Object { $_.Count -ne 1 }).Count
    Add-Check 'finished-once' ($finishedCases.Count -eq $Drops -and $twice -eq 0) "$($finishedCases.Count) cases finished across the servers; finished more than once: $twice"

    Test-RunOnceHeld 'run-once-after-kill' $live

    # --- 4. nginx ---------------------------------------------------------------------------------------------------------
    $tls = Join-Path $runDir 'nginx-tls'
    New-Item -ItemType Directory -Force -Path $tls | Out-Null
    $openssl = (Get-Command openssl -ErrorAction SilentlyContinue).Source
    if (-not $openssl) { $openssl = 'C:\Program Files\Git\usr\bin\openssl.exe' }
    # openssl and nginx -t write to stderr when all is well; under 'Stop' Windows PowerShell 5.1 makes that an error.
    # Their exit codes decide instead.
    $ErrorActionPreference = 'Continue'
    & $openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj '/CN=lexavault.example.internal' `
        -keyout (Join-Path $tls 'lexavault.key') -out (Join-Path $tls 'lexavault.crt') 2>$null
    $opensslExit = $LASTEXITCODE
    $sample = Join-Path $repoRoot 'install\cluster\nginx-lexavault.conf'
    $syntax = docker run --rm -v "${sample}:/etc/nginx/conf.d/default.conf:ro" -v "${tls}:/etc/nginx/tls:ro" nginx:1.27-alpine nginx -t 2>&1
    $syntaxExit = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($opensslExit -ne 0) { throw "openssl exited ${opensslExit}: no test certificate" }
    Add-Check 'nginx-sample' ($syntaxExit -eq 0) ((($syntax | Out-String).Trim() -split "`n" | Select-Object -Last 1))

    $conf = (Get-Content -Raw $sample)
    for ($i = 0; $i -lt 3; $i++) { $conf = $conf.Replace("127.0.0.1:808$($i + 1)", "host.docker.internal:$($Ports[$i])") }
    $conf = $conf.Replace('127.0.0.1:5181', 'host.docker.internal:5181').Replace('127.0.0.1:5182', 'host.docker.internal:5182')
    $testConf = Join-Path $runDir 'nginx-test.conf'
    Set-Content -LiteralPath $testConf -Value $conf -Encoding ascii
    docker run -d --name $NginxContainer -p "127.0.0.1:${NginxPort}:443" -v "${testConf}:/etc/nginx/conf.d/default.conf:ro" `
        -v "${tls}:/etc/nginx/tls:ro" nginx:1.27-alpine | Out-Null
    if ($LASTEXITCODE -eq 0) { $nginxStarted = $true }
    Start-Sleep -Seconds 3
    $onePackage = Invoke-Sql "select o.package_id from intake_observations o where o.source_reference in ($refs) and o.package_id is not null limit 1"
    $answers = for ($i = 0; $i -lt 12; $i++) {
        $out = & curl.exe -sk -o NUL -w '%{http_code}' -H "X-Tenant-Id: $tenantId" -H "X-Actor-Id: $actorId" -H "X-Actor-Roles: $roles" `
            "https://127.0.0.1:$NginxPort/api/v1/packages/$onePackage"
        "$out"
    }
    $grouped = ($answers | Group-Object | ForEach-Object { "$($_.Name)x$($_.Count)" }) -join ' '
    Add-Check 'nginx-after-kill' (@($answers | Where-Object { $_ -ne '200' }).Count -eq 0) "12 GETs through nginx with one server dead: $grouped"
    $actuator = & curl.exe -sk -o NUL -w '%{http_code}' "https://127.0.0.1:$NginxPort/actuator/health"
    Add-Check 'nginx-hides-actuator' ("$actuator" -eq '404') "GET /actuator/health through nginx: $actuator"

    $failed = @($checks | Where-Object { -not $_.ok }).Count
    [pscustomobject]@{ drops = $Drops; killed = $holderId; takenAtKill = $takenAtKill; checks = $checks } |
        ConvertTo-Json -Depth 5 | Set-Content -Encoding utf8 (Join-Path $runDir 'summary.json')
    Write-Host ""
    if ($failed -eq 0) { Write-Host "PASS ($($checks.Count) checks)"; $exitCode = 0 } else { Write-Host "FAIL ($failed of $($checks.Count) checks)" }
}
finally {
    foreach ($p in @($servers.Values) + @($ai)) {
        if ($p -and -not $p.HasExited) { Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue }
    }
    if ($nginxStarted) { docker rm -f $NginxContainer | Out-Null; Write-Host "Removed throwaway container $NginxContainer" }
    if ($containerStarted) { docker rm -f $Container | Out-Null; Write-Host "Removed throwaway container $Container" }
    foreach ($name in $serverEnv) { Remove-Item "Env:$name" -ErrorAction SilentlyContinue }
}
exit $exitCode
