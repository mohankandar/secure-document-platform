#requires -Version 5.1
<#
.SYNOPSIS
    Task 0048 (staged pipeline P2): two LexaVault servers on one database. No case is processed twice, a server killed
    mid-case is finished by the other, and a late save from the killed server is refused.

.DESCRIPTION
    1. Starts a THROWAWAY Postgres container (lexavault-0048-2s-pg, 127.0.0.1:55449). It never touches
       securedoc-postgres or any other container named in CLAUDE.md. Runs the install steps (schema, setup, demo).
    2. Makes the demo entity's processing storage a SHARED_FILESYSTEM in the run folder: two servers may not use
       LOCAL_FILESYSTEM storage (LexaVault refuses it), and both servers here share one folder, as on one file share.
    3. Starts the fake-value stand-in AI server (task 0015) with a delay per answer, so Find jobs take a while.
    4. Starts server A (18048) and server B (18049) from the same jar on that database, pipeline-mode staged,
       export-mode job, claim lease 15 s. Each writes its own logs.
    5. Creates the cases (default 20, 3 documents each: typed, scanned, typed), half through A and half through B,
       one after the other, and submits them.
    6. Waits until server A holds a running Text, Find and Redact job at the same time (read in the database), notes
       those jobs and their claim numbers, and kills A's process (Stop-Process -Force: no shutdown, no clean-up).
    7. Waits until every case is exported. Server B alone does the rest; A's claims run out after 15 s.
    8. Tries A's late saves: the exact fenced update the workers use, with A's old claim numbers. Each must change 0
       rows.
    9. Checks in the database and the audit: every case COMPLETED; per document exactly one TEXT, FIND and REDACT job,
       one set of findings (no duplicate), one redacted copy, one text read, one finding run and one final check (task
       0044) audited; per case one EXPORT job and one delivery; the fake values are in no table (pg_dump).
   10. Task 0049: case 1 also has a 200-page document, split into page batches (20 pages, 2 shared); its batches, one
       gathering per stage and the pages two batches share are checked with the rest.
       Task 0064: each case also has a 3-page document with a pen mark on pages 2 and 3: two VISION jobs. The mock
       answers as the vision model too (task 0139: no digest is stated, so 'not-stated' is recorded). A is killed holding a Vision claim as well; the pages
       are read once each in the result, and their findings are redacted.
   11. Task 0049: a file left by a killed worker. Server B is killed while a Text step has stored its file and cannot
       save its record (the artifacts table is locked). The file's age is set back; B, started again, finishes the case
       and its clean-up sweep removes that file and no file a record points to.
   12. Task 0086: a server killed after it wrote a case's export folder and before it recorded the delivery. A trigger in the
       throwaway database holds exactly that save; when the folder is there, the server that holds the export is killed.
       The other one must finish the case with the folder as it is: one export record, one delivery, nothing written again.
   13. Stops the servers and the mock and removes only the throwaway container.

    Task 0086: with -Encrypted a throwaway Vault (lexavault-0048-2s-vault, dev mode, in memory) is the key service of both
    servers, so every stored file is encrypted (task 0060). The same checks run, and: every stored file is recorded as
    encrypted, and none holds a PDF header or a fake value.

    The container password is generated per run and never printed. The run folder holds fake test values only.

.PARAMETER JarPath
    The backend jar to test.
#>
[CmdletBinding()]
param(
    # Task 0146: the throwaway database container (default: this tool's own). Checked by the shared guard
    # (TestTargetGuard.ps1) before anything runs: a container that holds real development data is refused.
    [string] $Container = 'lexavault-0048-2s-pg',
    # Task 0146: check the target and stop (used by test-tools\lexavault-acceptance\Test-ToolGuards.ps1).
    [switch] $TargetCheckOnly,
    # Task 0146: the throwaway key-service container of -Encrypted runs, checked the same way.
    [string] $VaultContainer = 'lexavault-0048-2s-vault',
    [string] $JarPath,
    [string] $RunRoot = (Join-Path $env:TEMP 'lexavault-0048'),
    [int] $DbPort = 55449,
    [int] $PortA = 18048,
    [int] $PortB = 18049,
    [int] $OllamaPort = 11548,
    [string] $Model = 'text-model',  # task 0139: a neutral stand-in name; the product names no model
    [int] $Cases = 20,
    [int] $AiDelayMs = 800,
    [int] $VisionDelayMs = 600,
    [int] $ClaimLeaseMs = 15000,
    [int] $BigPages = 200,
    [int] $FinishTimeoutSeconds = 1800,
    [switch] $Encrypted,
    [int] $VaultPort = 28248
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

# Task 0146: the shared guard (task 0136) keeps this tool off the containers that hold real development data.
. (Join-Path $PSScriptRoot '..\lexavault-acceptance\helpers\TestTargetGuard.ps1')
$Container = Assert-LvThrowawayContainer -Name $Container -Caller 'Invoke-TwoServerCheck'
$VaultContainer = Assert-LvThrowawayContainer -Name $VaultContainer -Caller 'Invoke-TwoServerCheck'
if ($TargetCheckOnly) { Write-Output "target-ok container=$Container"; return }

$here = $PSScriptRoot
$repoRoot = (Resolve-Path (Join-Path $here '..\..')).Path
if (-not $JarPath) { $JarPath = Join-Path $repoRoot 'backend\securedoc-api\target\securedoc-api-0.1.0-SNAPSHOT.jar' }
if (-not (Test-Path -LiteralPath $JarPath)) { throw "Backend jar not found: $JarPath (build it first)." }


$tenantId = '30216241-b724-5a3a-aef3-3034fd546d17'
$actorId = '00000000-0000-0000-0000-000000000099'
$roles = 'DOCUMENT_PROCESSOR,TENANT_IT_ADMIN'

$runDir = Join-Path $RunRoot (Get-Date -Format 'yyyyMMdd-HHmmss')
# Task 0139: a neutral name; the chat format states no model digest, so the app records 'not-stated' for it.
$visionModel = 'vision-model'
$visionDigest = 'not-stated'
$shared = Join-Path $runDir 'shared-storage'
$exportDir = Join-Path $runDir 'export-folder'
New-Item -ItemType Directory -Force -Path $runDir, $shared, $exportDir | Out-Null
Write-Host "Run folder: $runDir"

function Invoke-Sql([string] $sql) {
    $out = docker exec $Container psql -U securedoc -d securedoc -tA -c $sql
    if ($LASTEXITCODE -ne 0) { throw "psql failed: $sql" }
    return (($out | Out-String).Trim())
}

function Invoke-Api([string] $Backend, [string] $Method, [string] $Path, $Body = $null) {
    $headers = @{ 'X-Tenant-Id' = $tenantId; 'X-Actor-Id' = $actorId; 'X-Actor-Roles' = $roles
        'X-Correlation-Id' = [guid]::NewGuid().ToString() }
    $req = @{ Method = $Method; Uri = "$Backend$Path"; Headers = $headers; UseBasicParsing = $true; TimeoutSec = 60 }
    if ($null -ne $Body) { $req.Body = ($Body | ConvertTo-Json -Depth 8); $req.ContentType = 'application/json' }
    return Invoke-RestMethod @req
}

function Send-Document([string] $Backend, [string] $PackageId, [string] $Pdf, [string] $Name) {
    Add-Type -AssemblyName System.Net.Http
    $client = [System.Net.Http.HttpClient]::new()
    try {
        $client.DefaultRequestHeaders.Add('X-Tenant-Id', $tenantId)
        $client.DefaultRequestHeaders.Add('X-Actor-Id', $actorId)
        $client.DefaultRequestHeaders.Add('X-Actor-Roles', $roles)
        $content = [System.Net.Http.MultipartFormDataContent]::new()
        $file = [System.Net.Http.ByteArrayContent]::new([System.IO.File]::ReadAllBytes($Pdf))
        $file.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::new('application/pdf')
        $content.Add($file, 'file', $Name)
        $response = $client.PostAsync("$Backend/api/v1/packages/$PackageId/documents", $content).GetAwaiter().GetResult()
        if (-not $response.IsSuccessStatusCode) { throw "upload failed: HTTP $([int]$response.StatusCode)" }
    } finally { $client.Dispose() }
}

$vaultAppEnv = @{}
function Invoke-Vault([string] $Method, [string] $Path, $Body = $null, [string] $Token = $vaultRoot) {
    $req = @{ Method = $Method; Uri = "http://127.0.0.1:$VaultPort/v1/$Path"; Headers = @{ 'X-Vault-Token' = $Token }; TimeoutSec = 10 }
    if ($null -ne $Body) { $req.Body = ($Body | ConvertTo-Json -Depth 5); $req.ContentType = 'application/json' }
    return Invoke-RestMethod @req
}
# The three policies of the key service guide (docs/install/KEY_SERVICE.md); the app gets platform-crypto-app only.
function Start-Vault {
    docker run -d --name $VaultContainer --cap-add IPC_LOCK -p "127.0.0.1:${VaultPort}:8200" -e "VAULT_DEV_ROOT_TOKEN_ID=$vaultRoot" `
        -e 'VAULT_DEV_LISTEN_ADDRESS=0.0.0.0:8200' hashicorp/vault:1.17.6 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker run failed (vault)" }
    $script:vaultStarted = $true
    $up = $false
    for ($i = 0; $i -lt 30 -and -not $up; $i++) {
        Start-Sleep -Seconds 1
        try { Invoke-Vault GET 'sys/health' | Out-Null; $up = $true } catch { }
    }
    if (-not $up) { throw "the throwaway Vault did not start" }
    Invoke-Vault POST 'sys/mounts/transit' @{ type = 'transit' } | Out-Null
    Invoke-Vault POST 'sys/auth/approle' @{ type = 'approle' } | Out-Null
    Invoke-Vault PUT 'sys/policies/acl/platform-crypto-app' @{ policy = @'
path "transit/datakey/plaintext/customer-*" { capabilities = ["update"] }
path "transit/decrypt/customer-*" { capabilities = ["update"] }
path "transit/rewrap/customer-*" { capabilities = ["update"] }
path "transit/hmac/customer-*" { capabilities = ["update"] }
path "transit/keys/customer-*" { capabilities = ["read"] }
path "secret/data/platform/*" { capabilities = ["read"] }
'@ } | Out-Null
    Invoke-Vault PUT 'sys/policies/acl/platform-crypto-setup' @{ policy = @'
path "transit/keys/+" { capabilities = ["create", "update", "read"] }
path "transit/keys/+/rotate" { capabilities = ["update"] }
'@ } | Out-Null
    Invoke-Vault POST 'auth/approle/role/app' @{ token_policies = @('platform-crypto-app') } | Out-Null
    $script:vaultAppEnv = @{
        PLATFORM_CRYPTO_VAULT_ADDRESS = "http://127.0.0.1:$VaultPort"
        PLATFORM_CRYPTO_VAULT_ROLEID = (Invoke-Vault GET 'auth/approle/role/app/role-id').data.role_id
        PLATFORM_CRYPTO_VAULT_SECRETID = (Invoke-Vault POST 'auth/approle/role/app/secret-id').data.secret_id
    }
    $env:PLATFORM_SETUP_VAULT_ADDR = "http://127.0.0.1:$VaultPort"
    $env:PLATFORM_SETUP_VAULT_TOKEN = (Invoke-Vault POST 'auth/token/create' @{ policies = @('platform-crypto-setup'); ttl = '1h' }).auth.client_token
}

function Start-Server([string] $Name, [int] $Port, [string] $DbPassword, [int] $PurgeIntervalMs = 900000) {
    $logDir = Join-Path $runDir "logs-$Name"
    New-Item -ItemType Directory -Force -Path $logDir | Out-Null
    $env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:$DbPort/securedoc"
    $env:SPRING_DATASOURCE_USERNAME = 'securedoc'
    $env:SPRING_DATASOURCE_PASSWORD = $DbPassword
    $env:SERVER_PORT = "$Port"
    $env:SECUREDOC_NODE_ID = "node-$Name"
    $env:SECUREDOC_AI_PROVIDER = 'openai-compatible'
    $env:SECUREDOC_AI_BASE_URL = "http://localhost:$OllamaPort"
    $env:SECUREDOC_AI_MODEL = $Model
    # Find and Vision share the limit per AI server; with enough places Redact starts while Text still runs (the kill needs all four).
    $env:SECUREDOC_AI_REQUESTS_AT_ONCE = '6'
    # Task 0067 sets the workers from the queue: up to 11 Text workers finish every document's text before the first case
    # reaches Redact, so no server ever held all four claims. One Text worker, and an AI limit learned quickly, keep the
    # four stages going at the same time.
    $env:SECUREDOC_STAGE_JOBS_TEXT_WORKERS = '1'
    $env:SECUREDOC_AI_LEARN_UP_EVERY_MS = '2000'
    $env:SECUREDOC_AI_VISION_BASE_URL = "http://localhost:$OllamaPort"
    $env:SECUREDOC_AI_VISION_MODEL = $visionModel
    $env:SECUREDOC_AI_WARMUP_ENABLED = 'false'
    $env:SECUREDOC_WATCHED_FOLDER_ENABLED = 'false'
    $env:SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED = 'false'
    $env:SECUREDOC_LOGGING_CONFIG = 'classpath:logback-json-rolling.xml'
    $env:SECUREDOC_LOG_DIR = $logDir
    $env:SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH = (Join-Path $logDir 'product-telemetry.jsonl')
    $env:SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH = $exportDir
    $env:SECUREDOC_PROCESSING_PIPELINE_MODE = 'staged'
    $env:SECUREDOC_PROCESSING_EXPORT_MODE = 'job'
    $env:SECUREDOC_STAGE_JOBS_CLAIM_LEASE_MS = "$ClaimLeaseMs"
    $env:SECUREDOC_EXPORT_JOBS_CLAIM_LEASE_MS = "$ClaimLeaseMs"
    $env:SECUREDOC_STAGE_JOBS_POLL_INTERVAL_MS = '500'
    $env:SECUREDOC_LIFECYCLE_PURGE_INTERVAL_MS = "$PurgeIntervalMs"
    $env:SECUREDOC_EXPORT_JOBS_POLL_INTERVAL_MS = '1000'
    foreach ($name in $vaultAppEnv.Keys) { [Environment]::SetEnvironmentVariable($name, $vaultAppEnv[$name], 'Process') }
    try {
        return Start-Process -FilePath 'java' -PassThru -WindowStyle Hidden -WorkingDirectory $runDir `
            -ArgumentList @('-jar', $JarPath, '--spring.profiles.active=local',
                "--securedoc.storage.local.root-path=$shared", "--platform.erase-log.location=${shared}-erase-log") `
            -RedirectStandardOutput (Join-Path $logDir 'backend.out.log') -RedirectStandardError (Join-Path $logDir 'backend.err.log')
    } finally {
        Remove-Item Env:SPRING_DATASOURCE_PASSWORD -ErrorAction SilentlyContinue
        foreach ($name in $vaultAppEnv.Keys) { Remove-Item "Env:$name" -ErrorAction SilentlyContinue }
    }
}

function Wait-Healthy($Process, [string] $Backend) {
    $deadline = (Get-Date).AddSeconds(180)
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 2
        if ($Process.HasExited) { throw "server $Backend exited during startup" }
        try { if ((Invoke-RestMethod -Uri "$Backend/actuator/health" -TimeoutSec 3).status -eq 'UP') { return } } catch { }
    }
    throw "server $Backend did not become healthy"
}

$serverA = $null
$serverB = $null
$ollama = $null
$containerStarted = $false
$vaultStarted = $false
$vaultRoot = [guid]::NewGuid().ToString('N')
$exitCode = 1
$checks = New-Object System.Collections.ArrayList
function Add-Check([string] $name, [bool] $ok, [string] $detail) {
    [void]$checks.Add([pscustomobject]@{ check = $name; ok = $ok; detail = $detail })
    Write-Host ("  {0} {1}: {2}" -f $(if ($ok) { 'PASS' } else { 'FAIL' }), $name, $detail)
}

try {
    # --- 1. throwaway database ---------------------------------------------------------------
    $existing = @(docker ps -a --filter "name=^/$Container$" --format '{{.Names}}')
    if ($existing.Count -gt 0) { throw "Container $Container already exists; remove it first (docker rm -f -v $Container)." }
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
    if ($Encrypted) {
        if (@(docker ps -a --filter "name=^/$VaultContainer$" --format '{{.Names}}').Count -gt 0) { throw "Container $VaultContainer already exists; remove it first." }
        Start-Vault
    }
    Initialize-LexaVaultDatabase -Jar $JarPath -DbUrl "jdbc:postgresql://localhost:${DbPort}/securedoc" -DbUser 'securedoc' `
        -DbPassword $dbPassword -StateDir (Join-Path $runDir 'install')

    # --- 2. shared processing storage: switched after server A's first start (step 4) creates it ---

    # --- 3. mock AI ----------------------------------------------------------------------------
    $ollama = Start-Process -FilePath 'powershell.exe' -PassThru -WindowStyle Hidden `
        -ArgumentList @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File',
            (Join-Path $repoRoot 'test-tools\no-redacted-values\Start-FakeValueOllama.ps1'),
            '-Port', $OllamaPort, '-Model', $Model, '-DelayMs', $AiDelayMs,
            '-VisionModel', $visionModel, '-VisionDelayMs', $VisionDelayMs) `
        -RedirectStandardOutput (Join-Path $runDir 'mock-ollama.out.log') -RedirectStandardError (Join-Path $runDir 'mock-ollama.err.log')
    $deadline = (Get-Date).AddSeconds(30)
    $up = $false
    while (-not $up -and (Get-Date) -lt $deadline) {
        Start-Sleep -Milliseconds 500
        try { Invoke-RestMethod -Uri "http://127.0.0.1:$OllamaPort/v1/models" -TimeoutSec 2 | Out-Null; $up = $true } catch { }
    }
    if (-not $up) { throw "stand-in AI server did not start" }

    # --- test PDFs -------------------------------------------------------------------------------
    $m2 = Join-Path $env:USERPROFILE '.m2\repository'
    # Task 0157: the PDFBox jars the backend builds with (backend/pom.xml pdfbox.version).
    $pdfboxVersion = ([regex]'<pdfbox\.version>([^<]+)<').Match((Get-Content -Raw (Join-Path $PSScriptRoot '..\..\backend\pom.xml'))).Groups[1].Value
    $cp = @(
        "$m2\org\apache\pdfbox\pdfbox\$pdfboxVersion\pdfbox-$pdfboxVersion.jar",
        "$m2\org\apache\pdfbox\fontbox\$pdfboxVersion\fontbox-$pdfboxVersion.jar",
        "$m2\org\apache\pdfbox\pdfbox-io\$pdfboxVersion\pdfbox-io-$pdfboxVersion.jar",
        (Get-ChildItem "$m2\commons-logging\commons-logging" -Recurse -Filter 'commons-logging-*.jar' | Select-Object -First 1).FullName
    ) -join ';'
    $typed = Join-Path $runDir 'typed.pdf'
    $scanned = Join-Path $runDir 'scanned.pdf'
    & java -cp $cp (Join-Path $here 'MakeCasePdf.java') $typed typed 2
    & java -cp $cp (Join-Path $here 'MakeCasePdf.java') $scanned scanned 2
    $big = Join-Path $runDir 'big.pdf'
    & java -cp $cp (Join-Path $here 'MakeCasePdf.java') $big typed $BigPages
    $marked = Join-Path $runDir 'marked.pdf'
    & java -cp $cp (Join-Path $here 'MakeCasePdf.java') $marked marked 3
    if (-not (Test-Path $marked) -or -not (Test-Path $typed) -or -not (Test-Path $scanned)) { throw "test PDFs were not written" }

    # --- 4. two servers ---------------------------------------------------------------------------
    $backendA = "http://localhost:$PortA"
    $backendB = "http://localhost:$PortB"
    $serverA = Start-Server 'a' $PortA $dbPassword
    Wait-Healthy $serverA $backendA
    # Server A's first start created the entity's processing storage (LOCAL_FILESYSTEM, the run folder). Two servers
    # need SHARED_FILESYSTEM (LexaVault refuses local storage with several active nodes): the same folder, as a share.
    $providers = Invoke-Sql "select count(*) from processing_storage_providers"
    if ($providers -eq '0') { throw "no processing storage provider after server A's start" }
    Invoke-Sql "update processing_storage_providers set provider_type = 'SHARED_FILESYSTEM'" | Out-Null
    Write-Host "Processing storage switched to SHARED_FILESYSTEM ($providers provider(s), folder $shared)"
    # Vision-only findings (confidence 0.75) are redacted without a person in this run, so every case is exported.
    Invoke-Sql "update tenant_redaction_policies set auto_redact_threshold = 0.70" | Out-Null
    $serverB = Start-Server 'b' $PortB $dbPassword
    Wait-Healthy $serverB $backendB
    Write-Host "Server A up on $backendA (pid $($serverA.Id)); server B up on $backendB (pid $($serverB.Id))"
    Start-Sleep -Seconds 5  # both servers' storage checks see two active nodes

    # --- 5. cases ---------------------------------------------------------------------------------
    $packageIds = New-Object System.Collections.ArrayList
    $suffix = Get-Random -Minimum 100000 -Maximum 999999
    for ($i = 1; $i -le $Cases; $i++) {
        $backend = if ($i % 2 -eq 1) { $backendA } else { $backendB }
        $created = Invoke-Api $backend POST '/api/v1/packages' @{
            packageType = 'MANUAL_UPLOAD'
            # The same lengths as the task 0015 check (12 and 11 digits), unique per case.
            businessIdentifiers = @{ contract_number = ('8848{0:D2}{1}' -f $i, $suffix); member_number = ('948{0:D2}{1}' -f $i, $suffix)
                service_entity = '001' }
            metadata = @{ source = 'task-0048-two-servers' } }
        $id = $created.packageId
        Send-Document $backend $id $typed 'typed-1.pdf'
        Send-Document $backend $id $scanned 'scanned.pdf'
        Send-Document $backend $id $typed 'typed-2.pdf'
        Send-Document $backend $id $marked 'marked.pdf'
        if ($i -eq 1) { Send-Document $backend $id $big 'big.pdf' }
        Invoke-Api $backend POST "/api/v1/packages/$id/submit" | Out-Null
        [void]$packageIds.Add($id)
        Start-Sleep -Milliseconds 700
    }
    Write-Host "Submitted $Cases cases ($($Cases * 4 + 1) documents, one of $BigPages pages)"

    # --- 6. kill server A while it holds Text, Find and Redact claims ------------------------------
    $killed = $null
    $deadline = (Get-Date).AddSeconds(300)
    while ((Get-Date) -lt $deadline) {
        $held = Invoke-Sql "select string_agg(distinct stage, ',' order by stage) from pipeline_jobs where status = 'RUNNING' and claim_owner like 'node-a/%' and stage in ('TEXT','FIND','VISION','REDACT')"
        if ($held -eq 'FIND,REDACT,TEXT,VISION') {
            $rows = Invoke-Sql "select id || '|' || stage || '|' || claim_token from pipeline_jobs where status = 'RUNNING' and claim_owner like 'node-a/%' and stage in ('TEXT','FIND','VISION','REDACT')"
            Stop-Process -Id $serverA.Id -Force
            $killed = @($rows -split "`n" | Where-Object { $_ } | ForEach-Object {
                $p = $_.Split('|'); [pscustomobject]@{ id = $p[0]; stage = $p[1]; token = [long]$p[2] } })
            break
        }
        Start-Sleep -Milliseconds 200
    }
    if (-not $killed) { throw "server A never held a Text, Find, Vision and Redact job at the same time (no kill done)" }
    $killedAt = Get-Date
    Write-Host "Killed server A (pid $($serverA.Id)) holding $($killed.Count) claims: $(($killed | ForEach-Object { $_.stage }) -join ', ')"

    # --- 7. server B finishes everything -----------------------------------------------------------
    $ids = ($packageIds | ForEach-Object { "'$_'" }) -join ','
    $deadline = (Get-Date).AddSeconds($FinishTimeoutSeconds)
    $done = 0
    do {
        Start-Sleep -Seconds 3
        $done = [int](Invoke-Sql "select count(*) from document_packages where id in ($ids) and status = 'COMPLETED'")
        $stopped = [int](Invoke-Sql "select count(*) from document_packages where id in ($ids) and status in ('FAILED','CANCELLED','PENDING_REVIEW','IN_REVIEW')")
    } while ($done + $stopped -lt $Cases -and (Get-Date) -lt $deadline)
    Write-Host ("Exports not done: " + (Invoke-Sql "select coalesce(string_agg(status || ' ' || coalesce(last_lv_code, '-'), ', '), 'none') from pipeline_jobs where stage = 'EXPORT' and status <> 'DONE'"))
    $finishedAfter = [int]((Get-Date) - $killedAt).TotalSeconds
    Write-Host "Cases exported: $done of $Cases ($finishedAfter s after the kill)"

    # --- 8. late saves from the killed server --------------------------------------------------------
    $lateSaved = 0
    foreach ($job in $killed) {
        # The workers' fenced save (JdbcPipelineJobRepository.FINISH_SQL's condition), counted by its returned rows.
        $n = Invoke-Sql ("with u as (update pipeline_jobs set status = 'DONE', claim_owner = null, claim_until = null," +
            " updated_at = clock_timestamp() where id = '$($job.id)' and claim_token = $($job.token)" +
            " and status = 'RUNNING' and claim_until > clock_timestamp() returning id) select count(*) from u")
        $lateSaved += [int]$n
    }

    # --- 9. checks ---------------------------------------------------------------------------------------
    Write-Host ""
    Write-Host "Checks:"
    $docIds = "select id from documents where package_id in ($ids)"
    $documentsN = [int](Invoke-Sql "select count(*) from documents where package_id in ($ids)")
    Add-Check 'every case exported' ($done -eq $Cases) "$done of $Cases COMPLETED"
    Add-Check 'server A was killed holding Text, Find, Vision and Redact claims' ($killed.Count -ge 4) (($killed | ForEach-Object { "$($_.stage)#$($_.token)" }) -join ', ')
    Add-Check "late saves with A's old claim numbers refused" ($lateSaved -eq 0) "$lateSaved of $($killed.Count) changed a row"
    $takenOver = Invoke-Sql ("select count(*) from pipeline_jobs where id in (" + (($killed | ForEach-Object { "'$($_.id)'" }) -join ',') +
        ") and status = 'DONE' and claim_expiries >= 1 and attempts >= 1")
    Add-Check "A's jobs finished by B after their claims ran out (one attempt each)" ([int]$takenOver -eq $killed.Count) "$takenOver of $($killed.Count)"
    foreach ($stage in 'TEXT', 'FIND', 'REDACT') {
        # A document with routed pages has its search as one batch of all its pages (task 0064).
        $bad = Invoke-Sql "select count(*) from (select document_id from pipeline_jobs where package_id in ($ids) and stage = '$stage' and (page_from is null or document_id in (select id from documents where file_name = 'marked.pdf')) group by document_id having count(*) <> 1 or bool_or(status <> 'DONE')) x"
        $n = Invoke-Sql "select count(*) from pipeline_jobs where package_id in ($ids) and stage = '$stage'"
        # Text batches do not overlap; Find batches step 18 pages (20 less 2 shared).
        $batches = if ($stage -eq 'TEXT') { [math]::Ceiling($BigPages / 20) } elseif ($stage -eq 'FIND') { [math]::Ceiling(($BigPages - 20) / 18) + 1 } else { 1 }
        $bigDone = Invoke-Sql "select count(distinct page_from) from pipeline_jobs where package_id in ($ids) and stage = '$stage' and page_from is not null and status = 'DONE' and document_id in (select id from documents where file_name = 'big.pdf')"
        $bigWanted = if ($stage -eq 'REDACT') { 0 } else { $batches }
        Add-Check "one $stage job per document or page batch, done" ($bad -eq '0' -and [int]$n -eq ($documentsN - 1 + $batches) -and [int]$bigDone -eq $bigWanted) "$n jobs for $documentsN documents, $bigDone page batches; $bad documents not exactly one done job"
    }
    $visionJobs = Invoke-Sql "select count(*) || ' ' || count(*) filter (where status = 'DONE' and last_lv_code is null) from pipeline_jobs where package_id in ($ids) and stage = 'VISION'"
    Add-Check 'one VISION job per routed page, done' ($visionJobs -eq "$($Cases * 2) $($Cases * 2)") "$visionJobs (jobs, done) for $($Cases * 2) routed pages"
    $visionFindings = Invoke-Sql "select count(*) || ' ' || count(distinct (document_id, page_number)) || ' ' || count(*) filter (where status = 'REDACTED' and ai_models = '$visionModel|vision-prompt-v2|$visionDigest') from findings where document_id in (select id from documents where package_id in ($ids)) and found_by = 'VISION'"
    Add-Check 'each routed page has its vision finding once, redacted, with model, prompt version and digest (not-stated)' ($visionFindings -eq "$($Cases * 2) $($Cases * 2) $($Cases * 2)") "$visionFindings (findings, pages, redacted)"
    $unread = Invoke-Sql "select count(*) from findings where entity_type = 'UNREAD_PAGE'"
    Add-Check 'no page was left unread' ($unread -eq '0') "$unread pages"
    $routesN = Invoke-Sql "select count(*) || ' ' || (select sum(page_count) from documents where package_id in ($ids)) from document_page_routes r join documents d on d.id = r.document_id where d.package_id in ($ids)"
    Add-Check 'every page has its route' ($routesN.Split(' ')[0] -eq $routesN.Split(' ')[1]) "$routesN (routes, pages)"
    # Vision findings have no text place: their place is their box.
    $dupFindings = Invoke-Sql "select count(*) from (select document_id, entity_type, page_number, start_offset, end_offset, bbox_left, bbox_top from findings where document_id in ($docIds) group by 1,2,3,4,5,6,7 having count(*) > 1) d"
    $findingsN = Invoke-Sql "select count(*) from findings where document_id in ($docIds)"
    Add-Check 'no duplicate findings' ($dupFindings -eq '0' -and [int]$findingsN -gt 0) "$findingsN findings, $dupFindings duplicated places"
    $bigFindings = Invoke-Sql "select count(*) from findings f join documents d on d.id = f.document_id where d.package_id in ($ids) and d.file_name = 'big.pdf'"
    $bigPagesWithValues = 1 + @(2..$BigPages | Where-Object { $_ % 19 -le 1 }).Count
    Add-Check "the $BigPages-page document: every value found once, also on shared pages" ([int]$bigFindings -eq (3 * $bigPagesWithValues)) "$bigFindings findings for 3 values on $bigPagesWithValues pages"
    $batchRows = Invoke-Sql "select count(*) from artifacts where artifact_type in ('EXTRACTED_TEXT_BATCH','FINDINGS_BATCH','VISION_PAGE','FIND_PART') and status <> 'DELETED'"
    Add-Check 'no page batch result left' ($batchRows -eq '0') "$batchRows records"
    $redacted = Invoke-Sql "select count(*) from (select document_id from artifacts where document_id in ($docIds) and artifact_type = 'REDACTED' group by document_id having count(*) = 1) x"
    $redactedRows = Invoke-Sql "select count(*) from artifacts where document_id in ($docIds) and artifact_type = 'REDACTED'"
    Add-Check 'one redacted copy per document' ([int]$redacted -eq $documentsN -and [int]$redactedRows -eq $documentsN) "$redactedRows redacted copies for $documentsN documents"
    $textRows = Invoke-Sql "select count(*) from artifacts where document_id in ($docIds) and artifact_type = 'EXTRACTED_TEXT'"
    Add-Check 'one text read stored per document' ([int]$textRows -eq $documentsN) "$textRows for $documentsN documents"
    foreach ($action in 'DOCUMENT_EXTRACTION_COMPLETED', 'DOCUMENT_DETECTION_COMPLETED', 'DOCUMENT_REDACTION_VERIFIED') {
        $bad = Invoke-Sql "select count(*) from (select d.id from documents d left join audit_records a on a.resource_id = d.id::text and a.action = '$action' where d.package_id in ($ids) group by d.id having count(a.id) <> 1) x"
        Add-Check "audit: one $action per document" ($bad -eq '0') "$bad documents not exactly once"
    }
    $exportBad = Invoke-Sql "select count(*) from (select p.id from document_packages p left join pipeline_jobs j on j.package_id = p.id and j.stage = 'EXPORT' where p.id in ($ids) group by p.id having count(j.id) <> 1 or bool_or(j.status <> 'DONE')) x"
    Add-Check 'one EXPORT job per case, done' ($exportBad -eq '0') "$exportBad cases not exactly one done export"
    $deliveryBad = Invoke-Sql "select count(*) from (select p.id from document_packages p left join delivery_submissions s on s.package_id = p.id where p.id in ($ids) group by p.id having count(s.id) > 1) x"
    Add-Check 'no case delivered twice' ($deliveryBad -eq '0') "$deliveryBad cases with more than one delivery"
    $stageJobs = Invoke-Sql "select count(*) from pipeline_jobs where package_id in ($ids) and stage in ('TEXT','FIND','VISION','REDACT')"
    $doneAudits = Invoke-Sql "select count(*) from audit_records where action = 'PIPELINE_JOB_STATUS_CHANGED' and detail like '%from=RUNNING, to=DONE%'"
    Add-Check 'job status changes audited' ($doneAudits -eq $stageJobs) "$doneAudits RUNNING to DONE records for $stageJobs jobs (a refused save leaves none)"
    # The fake values never reach a table (as the task 0015 check, on the whole database).
    $inside = '/tmp/two-servers.sql'
    docker exec $Container pg_dump -U securedoc -d securedoc -f $inside | Out-Null
    $dump = Join-Path $runDir 'dump.sql'
    docker cp "${Container}:$inside" $dump | Out-Null
    $dumpText = [System.IO.File]::ReadAllText($dump)
    $valueHits = 0
    foreach ($needle in '412-55-7531', '4000 0566 5566 5556', '03/14/1962', '412557531', '4000056655665556') {
        $valueHits += ([regex]::Matches($dumpText, [regex]::Escape($needle))).Count
    }
    Add-Check 'no redacted value saved (database dump)' ($valueHits -eq 0) "$valueHits matches"

    # Task 0086: how the stored files are protected, and by which server they were written.
    $protections = Invoke-Sql "select string_agg(distinct protection, ',') from stored_files"
    $unrecorded = Invoke-Sql "select count(*) from artifacts a where a.status <> 'DELETED' and a.storage_key is not null and not exists (select 1 from stored_files s where s.storage_key = a.storage_key)"
    Add-Check 'every stored file has its record' ($unrecorded -eq '0') "$unrecorded without"
    if ($Encrypted) {
        $readable = 0
        $storedFiles = @(Get-ChildItem -LiteralPath $shared -Recurse -File)
        foreach ($file in $storedFiles) {
            $text = [System.Text.Encoding]::GetEncoding(28591).GetString([System.IO.File]::ReadAllBytes($file.FullName))
            foreach ($needle in '%PDF-', '412-55-7531', '4000 0566 5566 5556') { if ($text.Contains($needle)) { $readable++; break } }
        }
        Add-Check 'every stored file is encrypted' ($protections -eq 'ENCRYPTED' -and $readable -eq 0 -and $storedFiles.Count -gt 0) "$protections; $readable of $($storedFiles.Count) files readable"
    }
    else { Add-Check 'the stored files are plain, as recorded' ($protections -eq 'PLAIN') "$protections" }

    # --- 11. a file left by a killed worker, and the clean-up sweep ------------------------------------------
    function Get-StoredKeys {
        @(Get-ChildItem -LiteralPath $shared -Recurse -File | ForEach-Object { $_.FullName.Substring($shared.Length + 1).Replace('\', '/') })
    }
    function Get-Unrecorded {
        $live = @((Invoke-Sql "select storage_key from artifacts where status <> 'DELETED' and storage_key is not null") -split "`n" | ForEach-Object { $_.Trim() })
        @(Get-StoredKeys | Where-Object { $live -notcontains $_ -and $_ -match '/(EXTRACTED_TEXT|EXTRACTED_TEXT_BATCH|FINDINGS_BATCH|VISION_PAGE|REDACTED)/' })
    }
    $leftByA = @(Get-Unrecorded).Count
    $created = Invoke-Api $backendB POST '/api/v1/packages' @{
        packageType = 'MANUAL_UPLOAD'
        businessIdentifiers = @{ contract_number = "884899$suffix"; member_number = "94899$suffix"; service_entity = '001' }
        metadata = @{ source = 'task-0049-sweep' } }
    Send-Document $backendB $created.packageId $typed 'typed.pdf'
    docker exec -d $Container psql -U securedoc -d securedoc -c "begin; lock table artifacts in share mode; select pg_sleep(120); commit;"
    Start-Sleep -Seconds 1
    Invoke-Api $backendB POST "/api/v1/packages/$($created.packageId)/submit" | Out-Null
    $deadline = (Get-Date).AddSeconds(60)
    do { Start-Sleep -Milliseconds 300; $left = @(Get-Unrecorded | Where-Object { $_ -like "*/$($created.packageId)/*" }) } while ($left.Count -eq 0 -and (Get-Date) -lt $deadline)
    Stop-Process -Id $serverB.Id -Force
    Start-Sleep -Seconds 1
    Invoke-Sql "select pg_terminate_backend(pid) from pg_stat_activity where query like '%pg_sleep(120)%' and pid <> pg_backend_pid()" | Out-Null
    Add-Check 'a killed worker left a file with no record' ($left.Count -eq 1) "$($left.Count) (and $leftByA left by server A)"
    $recordedBefore = @(Get-StoredKeys | Where-Object { @(Get-Unrecorded) -notcontains $_ })
    Get-ChildItem -LiteralPath $shared -Recurse -File | ForEach-Object { $_.LastWriteTime = (Get-Date).AddHours(-25) }
    $serverB = Start-Server 'b' $PortB $dbPassword 5000
    Wait-Healthy $serverB $backendB
    $deadline = (Get-Date).AddSeconds(180)
    do {
        Start-Sleep -Seconds 2
        $caseDone = Invoke-Sql "select count(*) from document_packages where id = '$($created.packageId)' and status = 'COMPLETED'"
        $stillThere = @($left | Where-Object { Test-Path -LiteralPath (Join-Path $shared $_) }).Count
    } while (($caseDone -ne '1' -or $stillThere -gt 0) -and (Get-Date) -lt $deadline)
    Add-Check 'the sweep removed the file left by the killed worker' ($left.Count -eq 1 -and $stillThere -eq 0) "$stillThere left"
    $lost = @($recordedBefore | Where-Object { -not (Test-Path -LiteralPath (Join-Path $shared $_)) })
    Add-Check 'the sweep removed no file a record points to' ($lost.Count -eq 0 -and $recordedBefore.Count -gt 0) "$($lost.Count) of $($recordedBefore.Count) gone"
    Add-Check 'the killed case was finished' ($caseDone -eq '1') "$caseDone of 1 exported"
    $sweepAudit = Invoke-Sql "select string_agg(detail, '; ') from audit_records where action = 'UNRECORDED_FILES_CLEANED'"
    Add-Check 'one audit record of the sweep, counts only' ($sweepAudit -match '^Files without a record removed: text=\d+, redacted=\d+$') "$sweepAudit"

    # --- 12. killed between the export folder and its record -------------------------------------------------------
    $serverA = Start-Server 'a' $PortA $dbPassword
    Wait-Healthy $serverA $backendA
    Start-Sleep -Seconds 5
    Invoke-Sql ("create function hold_the_record() returns trigger language plpgsql as 'begin perform pg_sleep(600); return new; end';" +
        " create trigger hold_the_record before update on delivery_submissions for each row when (new.status = 'DELIVERED') execute function hold_the_record()") | Out-Null
    $created = Invoke-Api $backendA POST '/api/v1/packages' @{
        packageType = 'MANUAL_UPLOAD'
        businessIdentifiers = @{ contract_number = "884898$suffix"; member_number = "94898$suffix"; service_entity = '001' }
        metadata = @{ source = 'task-0086-export-kill' } }
    $case = $created.packageId
    Send-Document $backendA $case $typed 'typed-1.pdf'
    Send-Document $backendA $case $scanned 'scanned.pdf'
    Invoke-Api $backendA POST "/api/v1/packages/$case/submit" | Out-Null
    $cycleDir = Join-Path $exportDir (Join-Path $tenantId (Join-Path $case 'cycle-1'))
    $held = '0'
    $deadline = (Get-Date).AddSeconds(180)
    do {
        Start-Sleep -Milliseconds 300
        if (Test-Path -LiteralPath $cycleDir) { $held = Invoke-Sql "select count(*) from pg_stat_activity where wait_event = 'PgSleep' and query ilike '%delivery_submissions%'" }
    } while ($held -eq '0' -and (Get-Date) -lt $deadline)
    $owner = Invoke-Sql "select claim_owner from pipeline_jobs where package_id = '$case' and stage = 'EXPORT' and status = 'RUNNING'"
    if ($owner -like 'node-a/*') { $holder = $serverA; $other = 'B' } elseif ($owner -like 'node-b/*') { $holder = $serverB; $other = 'A' } else { $holder = $null; $other = '' }
    if ($holder) { Stop-Process -Id $holder.Id -Force }
    Start-Sleep -Seconds 1
    Invoke-Sql "select pg_terminate_backend(pid) from pg_stat_activity where wait_event = 'PgSleep' and pid <> pg_backend_pid()" | Out-Null
    Invoke-Sql "drop trigger hold_the_record on delivery_submissions" | Out-Null
    function Get-Exported {
        @(Get-ChildItem -LiteralPath $cycleDir -Recurse -File | Sort-Object FullName | ForEach-Object { "$($_.FullName) $($_.LastWriteTimeUtc.Ticks) $((Get-FileHash -LiteralPath $_.FullName).Hash)" }) -join "`n"
    }
    $before = if (Test-Path -LiteralPath $cycleDir) { Get-Exported } else { '' }
    $recorded = Invoke-Sql "select (select count(*) from package_export_records where package_id = '$case') || ' ' || (select count(*) from delivery_submissions where package_id = '$case' and status = 'DELIVERED') || ' ' || (select count(*) from delivery_submission_documents d join delivery_submissions s on s.id = d.submission_id where s.package_id = '$case' and d.acknowledged)"
    Add-Check 'a server was killed with the export folder written and nothing recorded' ($holder -and $before -ne '' -and $recorded -eq '0 0 0') "holder $(($owner -split '/')[0]), records, deliveries, acknowledgements: $recorded"
    $deadline = (Get-Date).AddSeconds(180)
    do { Start-Sleep -Seconds 2; $caseState = Invoke-Sql "select p.status || ' ' || coalesce((select j.status || ' ' || coalesce(j.last_lv_code, '-') from pipeline_jobs j where j.package_id = p.id and j.stage = 'EXPORT'), '-') from document_packages p where p.id = '$case'" }
    while ($caseState -notmatch '^COMPLETED|NEEDS_IT|WAITING_FOR_YOU' -and (Get-Date) -lt $deadline)
    Add-Check "server $other finished the case, as already there (LV-DLV-009)" ($caseState -eq 'COMPLETED DONE LV-DLV-009') "$caseState"
    Add-Check 'the exported files are the ones the killed server wrote' ($before -ne '' -and (Get-Exported) -eq $before -and @(Get-ChildItem -LiteralPath (Split-Path $cycleDir)).Count -eq 1) "$(@($before -split "`n").Count) files"
    $once = Invoke-Sql "select (select count(*) from package_export_records where package_id = '$case') || ' ' || (select count(*) from document_export_records r join documents d on d.id = r.document_id where d.package_id = '$case') || ' ' || (select count(*) from delivery_submissions where package_id = '$case' and status = 'DELIVERED') || ' ' || (select count(*) from audit_records where action = 'EXPORT_JOB_STATUS_CHANGED' and detail like '%to=DONE%' and case_id = '$case') || ' ' || (select count(*) from audit_records a join documents d on d.id::text = a.resource_id where a.action = 'DOCUMENT_EXPORTED' and d.package_id = '$case')"
    Add-Check 'recorded once: export, documents, delivery, DONE audit, document audits' ($once -eq '1 2 1 1 2') "$once"
    Add-Check 'no export staging left' (@(Get-ChildItem -LiteralPath (Join-Path $exportDir (Join-Path $tenantId '.staging')) -Force -ErrorAction SilentlyContinue).Count -eq 0) ''

    $failed = @($checks | Where-Object { -not $_.ok }).Count
    [pscustomobject]@{ cases = $Cases; documents = $documentsN; killedClaims = $killed; secondsToFinishAfterKill = $finishedAfter
        checks = $checks } | ConvertTo-Json -Depth 5 | Set-Content -Encoding utf8 (Join-Path $runDir 'summary.json')
    Write-Host ""
    if ($failed -eq 0) { Write-Host "PASS ($($checks.Count) checks)"; $exitCode = 0 } else { Write-Host "FAIL ($failed of $($checks.Count) checks)" }
}
finally {
    foreach ($p in $serverA, $serverB, $ollama) {
        if ($p -and -not $p.HasExited) { Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue }
    }
    if ($containerStarted) {
        docker rm -f -v $Container | Out-Null
        Write-Host "Removed throwaway container $Container"
    }
    if ($vaultStarted) {
        docker rm -f -v $VaultContainer | Out-Null
        Write-Host "Removed throwaway container $VaultContainer"
    }
    foreach ($name in 'PLATFORM_SETUP_VAULT_ADDR', 'PLATFORM_SETUP_VAULT_TOKEN', 'SPRING_DATASOURCE_URL', 'SPRING_DATASOURCE_USERNAME', 'SERVER_PORT', 'SECUREDOC_NODE_ID',
            'SECUREDOC_AI_REQUESTS_AT_ONCE', 'SECUREDOC_STAGE_JOBS_TEXT_WORKERS', 'SECUREDOC_AI_LEARN_UP_EVERY_MS', 'SECUREDOC_AI_VISION_BASE_URL', 'SECUREDOC_AI_VISION_MODEL',
            'SECUREDOC_AI_PROVIDER', 'SECUREDOC_AI_BASE_URL', 'SECUREDOC_AI_MODEL', 'SECUREDOC_AI_WARMUP_ENABLED',
            'SECUREDOC_WATCHED_FOLDER_ENABLED', 'SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED', 'SECUREDOC_LOGGING_CONFIG',
            'SECUREDOC_LOG_DIR', 'SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH', 'SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH',
            'SECUREDOC_PROCESSING_PIPELINE_MODE', 'SECUREDOC_PROCESSING_EXPORT_MODE', 'SECUREDOC_STAGE_JOBS_CLAIM_LEASE_MS', 'SECUREDOC_EXPORT_JOBS_CLAIM_LEASE_MS',
            'SECUREDOC_STAGE_JOBS_POLL_INTERVAL_MS', 'SECUREDOC_LIFECYCLE_PURGE_INTERVAL_MS', 'SECUREDOC_EXPORT_JOBS_POLL_INTERVAL_MS') {
        Remove-Item "Env:$name" -ErrorAction SilentlyContinue
    }
}
exit $exitCode
