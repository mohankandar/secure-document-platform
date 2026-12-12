param(
    [string]$ScannerMode = "",
    [switch]$PullModelIfMissing,
    [switch]$SkipAiWarmup,
    [string]$AiModel = "",
    [ValidateSet("Readable", "Json")]
    [string]$LoggingFormat = "Json",
    [ValidateSet("TRACE", "DEBUG", "INFO", "WARN", "ERROR")]
    # Task 0152: INFO by default (DEBUG stays available).
    [string]$LogLevel = "INFO",
    # Task 0152: the app writes a rolling log file into <repo>\.run\logs by default; -NoFileLog turns it off.
    [switch]$NoFileLog,
    # Kept so older commands still work: the file log is on by default now.
    [switch]$EnableRollingFileLog,
    # Start the backend with the AI model off: the existing provider setting (securedoc.ai.provider) is set to
    # "heuristic", the built-in rules-only reader, so no AI server is needed or called. LOCAL testing only.
    [switch]$AiOff,
    # Task 0181: the development debug trace (local only, test-set cases only): every page's reading, AI and vision
    # requests and answers and every decision, values included, written to <repo>\.run\debug. Never for real uploads.
    [switch]$DebugTrace
)

$ErrorActionPreference = "Stop"

$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$BackendDir = Join-Path $ProjectRoot "backend"
$ApiTargetDir = Join-Path $BackendDir "securedoc-api\target"
$FrontendDir = Join-Path $ProjectRoot "frontend\securedoc-ui"
$ComposeFile = Join-Path $ProjectRoot "docker\compose\postgres.yml"
$RunDir = Join-Path $ProjectRoot ".run"
$WatchedIntakeDir = Join-Path $BackendDir "watched-intake"
$ScannerBridgeStartScript = Join-Path $ProjectRoot "Start-LexaVault-ScannerBridge.ps1"
$ScannerBridgeStopScript = Join-Path $ProjectRoot "Stop-LexaVault-ScannerBridge.ps1"
$ScannerBridgePidFile = Join-Path $RunDir "scanner-bridge-shell.pid"
$scannerBridgePortText = if ($env:SECUREDOC_SCAN_BRIDGE_PORT) { $env:SECUREDOC_SCAN_BRIDGE_PORT } else { "10090" }
$ScannerBridgePort = 0
if (-not [int]::TryParse($scannerBridgePortText, [ref]$ScannerBridgePort) -or $ScannerBridgePort -le 0) {
    throw "SECUREDOC_SCAN_BRIDGE_PORT must be a positive integer."
}
$scannerModeCandidate = if ($ScannerMode) { $ScannerMode } elseif ($env:SECUREDOC_SCAN_BRIDGE_MODE) { $env:SECUREDOC_SCAN_BRIDGE_MODE } else { "SIMULATOR" }
$scannerModeCandidate = $scannerModeCandidate.ToUpperInvariant()
if ($scannerModeCandidate -eq "PRINTER") { $scannerModeCandidate = "PHYSICAL" }
if ($scannerModeCandidate -notin @("SIMULATOR", "PHYSICAL")) {
    throw "Scanner mode must be SIMULATOR, PHYSICAL, or PRINTER."
}
$EffectiveScannerMode = $scannerModeCandidate
# Task 0139: the product names no model. Local development names its models in lexavault-ai.properties at the
# repository root (not committed; see README.md, "AI settings"), or with -AiModel / SECUREDOC_AI_* variables.
$AiSettingsFile = Join-Path $ProjectRoot "lexavault-ai.properties"
$AiSettings = @{}
if (Test-Path $AiSettingsFile) {
    foreach ($line in Get-Content -LiteralPath $AiSettingsFile) {
        if ($line -match '^\s*([A-Za-z0-9.\-]+)\s*[=:]\s*(.*?)\s*$' -and -not $line.TrimStart().StartsWith("#")) {
            $AiSettings[$Matches[1]] = $Matches[2]
        }
    }
}
$Model = if ($AiModel) { $AiModel } elseif ($env:SECUREDOC_AI_MODEL) { $env:SECUREDOC_AI_MODEL } elseif ($AiSettings["securedoc.ai.model"]) { $AiSettings["securedoc.ai.model"] } else { "" }
# Task 0149: local runs turn a thinking model's thinking off (the standard reasoning_effort "none"), as before 0139.
$AiReasoningEffort = if ($env:SECUREDOC_AI_REASONING_EFFORT) { $env:SECUREDOC_AI_REASONING_EFFORT } elseif ($AiSettings["securedoc.ai.reasoning-effort"]) { $AiSettings["securedoc.ai.reasoning-effort"] } else { "none" }
$AiBaseUrl = if ($env:SECUREDOC_AI_BASE_URL) { $env:SECUREDOC_AI_BASE_URL } elseif ($AiSettings["securedoc.ai.base-url"]) { $AiSettings["securedoc.ai.base-url"] } else { "http://localhost:11434" }
if (-not $AiOff -and -not $Model) {
    throw "No text model is named. Set securedoc.ai.model in $AiSettingsFile (see README.md, 'AI settings'), pass -AiModel, or use -AiOff."
}
. (Join-Path $PSScriptRoot "scripts\LexaVault-OllamaParallel.ps1")
$AiRequestsAtOnce = Get-LexaVaultAiRequestsAtOnce
# Task 0139: how long a model stays loaded and its context length are the local AI server's own settings now (the chat
# format carries neither); the server this script starts gets them, so local runs behave as before.
$AiKeepAlive = if ($env:OLLAMA_KEEP_ALIVE) { $env:OLLAMA_KEEP_ALIVE } else { "30m" }
$AiContextLength = if ($env:OLLAMA_CONTEXT_LENGTH) { $env:OLLAMA_CONTEXT_LENGTH } else { "8192" }
$aiParallelismText = if ($env:SECUREDOC_AI_PARALLELISM) { $env:SECUREDOC_AI_PARALLELISM } else { "2" }
$AiParallelism = 0
# Task 0111: the vision model that reads routed pages must be pulled too. Task 0139: named locally, like the text model.
$VisionModel = if ($env:SECUREDOC_AI_VISION_MODEL) { $env:SECUREDOC_AI_VISION_MODEL } elseif ($AiSettings["securedoc.ai.vision.model"]) { $AiSettings["securedoc.ai.vision.model"] } else { "" }
if (-not [int]::TryParse($aiParallelismText, [ref]$AiParallelism) -or $AiParallelism -lt 1 -or $AiParallelism -gt 16) {
    throw "SECUREDOC_AI_PARALLELISM must be an integer between 1 and 16."
}
# Task 0111: batch size 2 unless set (the validated local setting).
$aiPageBatchSizeText = if ($env:SECUREDOC_AI_PAGE_BATCH_SIZE) { $env:SECUREDOC_AI_PAGE_BATCH_SIZE } else { "2" }
$AiPageBatchSize = 0
if (-not [int]::TryParse($aiPageBatchSizeText, [ref]$AiPageBatchSize) -or $AiPageBatchSize -lt 1 -or $AiPageBatchSize -gt 8) {
    throw "SECUREDOC_AI_PAGE_BATCH_SIZE must be an integer between 1 and 8."
}
$aiPageBatchMaxCharactersText = if ($env:SECUREDOC_AI_PAGE_BATCH_MAX_CHARACTERS) { $env:SECUREDOC_AI_PAGE_BATCH_MAX_CHARACTERS } else { "14000" }
$AiPageBatchMaxCharacters = 0
if (-not [int]::TryParse($aiPageBatchMaxCharactersText, [ref]$AiPageBatchMaxCharacters) -or $AiPageBatchMaxCharacters -lt 1000 -or $AiPageBatchMaxCharacters -gt 200000) {
    throw "SECUREDOC_AI_PAGE_BATCH_MAX_CHARACTERS must be an integer between 1000 and 200000."
}
if ($NoFileLog -and $EnableRollingFileLog) {
    throw "-NoFileLog and -EnableRollingFileLog contradict each other (the file log is on by default)."
}
# Task 0152: a rolling log file by default (daily and 50 MB files, 7 days, 1 GB), in either console format.
$FileLog = -not $NoFileLog
$LogDir = Join-Path $RunDir "logs"
$LogFile = if (-not $FileLog) { "" } elseif ($LoggingFormat -eq "Readable") { Join-Path $LogDir "securedoc-platform.log" } else { Join-Path $LogDir "securedoc-platform.json" }
$LoggingConfig = if ($LoggingFormat -eq "Readable") {
    if ($FileLog) { "classpath:logback-local-rolling.xml" } else { "classpath:logback-local.xml" }
}
elseif ($FileLog) {
    "classpath:logback-json-rolling.xml"
}
else {
    "classpath:logback-json.xml"
}
$BannerMode = if ($LoggingFormat -eq "Json") { "off" } else { "console" }
# Task 0139: one connector, the OpenAI-compatible chat format; the "local and pinned" check is an install option
# (SECUREDOC_AI_PIN_ENABLED), off by default.
$AiProvider = if ($AiOff) { "heuristic" } else { "openai-compatible" }
$AiSummary = if ($AiOff) { "off (heuristic reader, no AI server)" } else { "$AiBaseUrl / $Model" + $(if ($VisionModel) { " / vision $VisionModel" } else { " / no vision model (routed pages go to a person)" }) }

New-Item -ItemType Directory -Force -Path $RunDir | Out-Null
if ($FileLog) { New-Item -ItemType Directory -Force -Path $LogDir | Out-Null }
New-Item -ItemType Directory -Force -Path $WatchedIntakeDir | Out-Null

function Test-TcpPort {
    param([string]$HostName, [int]$Port, [int]$TimeoutMs = 750)

    # Try IPv4 and IPv6. TcpClient() on Windows PowerShell is IPv4 only, while Vite (Node 22) may listen on ::1
    # alone for "localhost"; checking only IPv4 gave the false "Frontend did not become ready" stop (U004, U018).
    $addresses = if ($HostName -eq "localhost") {
        @([System.Net.IPAddress]::Loopback, [System.Net.IPAddress]::IPv6Loopback)
    }
    else {
        try { @([System.Net.Dns]::GetHostAddresses($HostName)) } catch { @() }
    }
    foreach ($address in $addresses) {
        $client = New-Object System.Net.Sockets.TcpClient($address.AddressFamily)
        try {
            $async = $client.BeginConnect($address, $Port, $null, $null)
            if ($async.AsyncWaitHandle.WaitOne($TimeoutMs, $false)) {
                $client.EndConnect($async)
                return $true
            }
        }
        catch { }
        finally { $client.Close() }
    }
    return $false
}

# Task 0263 (owner 6 Dec 18:13): the reading service's health, GET <url>/v1/health: 200 with contract 1.
function Test-ReadingService {
    param([string]$Url, [int]$TimeoutSeconds = 3)
    try {
        $answer = Invoke-WebRequest -UseBasicParsing -Uri ($Url.TrimEnd("/") + "/v1/health") -TimeoutSec $TimeoutSeconds
        return ($answer.StatusCode -eq 200) -and ((ConvertFrom-Json $answer.Content).contract -eq "1")
    }
    catch { return $false }
}

# Task 0263 (owner 6 Dec 18:13): with the Python reading, the reading service must run. When it does not answer at its
# address on this machine, it is started as its own window-less process (it outlives this window and any session),
# its log in .run\logs, and a marker so Stop-LexaVault-Local.ps1 stops only a service this script started. The app
# starts either way: without the service cases wait (task 0270; the app says so loudly and tries to start it).
# Task 0270 (owner 6 Dec 23:43): the app starts the reading service again itself while it is down, with the same
# program, folder and arguments as this script, and writes the same process-number files (so Stop stops it too).
# Only for the Python reading at an address on this machine; otherwise empty (the app then never starts it).
function Get-ReadingRestart {
    param([string]$Engine, [string]$Url, [hashtable]$Settings)
    $none = @{ Python = ""; Directory = ""; Args = ""; Log = ""; Pid = ""; Marker = "" }
    if ($Engine.ToUpperInvariant() -ne "PYTHON" -or -not $Url) { return $none }
    $address = [Uri]$Url
    if ($address.Host -notin @("127.0.0.1", "localhost", "::1")) { return $none }
    $python = if ($env:LEXAVAULT_READING_PYTHON) { $env:LEXAVAULT_READING_PYTHON } elseif ($Settings["reading-service.python"]) { $Settings["reading-service.python"] } else { "python" }
    $extra = if ($env:LEXAVAULT_READING_ARGS) { $env:LEXAVAULT_READING_ARGS } elseif ($Settings["reading-service.args"]) { $Settings["reading-service.args"] } else { "" }
    # Task C1: the reading service runs the engine every proof ran with (the app refuses pages from another one).
    if ($extra -notmatch '(^|\s)--engine(\s|=)') { $extra = ("--engine doctr " + $extra).Trim() }
    return @{
        Python = $python
        Directory = (Join-Path $ProjectRoot "reading-service")
        Args = ("reading_service.py --port " + [string]$address.Port + " " + $extra).Trim()
        Log = (Join-Path $LogDir "reading-service.log")
        Pid = (Join-Path $RunDir "reading-service.pid")
        Marker = (Join-Path $RunDir "reading-service-started-by-script")
    }
}

function Start-ReadingServiceIfNeeded {
    param([string]$Engine, [string]$Url, [hashtable]$Settings)
    if ($Engine.ToUpperInvariant() -ne "PYTHON" -or -not $Url) { return }
    if (Test-ReadingService -Url $Url) {
        Write-Host "Reading service: UP at $Url" -ForegroundColor Green
        return
    }
    $address = [Uri]$Url
    if ($address.Host -notin @("127.0.0.1", "localhost", "::1")) {
        Write-Host "READING SERVICE DOWN at $Url (not on this machine: start it there). Cases wait until it answers (task 0270)." -ForegroundColor Yellow
        return
    }
    $serviceDir = Join-Path $ProjectRoot "reading-service"
    $python = if ($env:LEXAVAULT_READING_PYTHON) { $env:LEXAVAULT_READING_PYTHON } elseif ($Settings["reading-service.python"]) { $Settings["reading-service.python"] } else { "python" }
    $extra = if ($env:LEXAVAULT_READING_ARGS) { $env:LEXAVAULT_READING_ARGS } elseif ($Settings["reading-service.args"]) { $Settings["reading-service.args"] } else { "" }
    # Task C1: the reading service runs the engine every proof ran with (the app refuses pages from another one).
    if ($extra -notmatch '(^|\s)--engine(\s|=)') { $extra = ("--engine doctr " + $extra).Trim() }
    $arguments = @("reading_service.py", "--port", [string]$address.Port) + @($extra -split '\s+' | Where-Object { $_ })
    New-Item -ItemType Directory -Force -Path $LogDir | Out-Null
    $log = Join-Path $LogDir "reading-service.log"
    Write-Host "Reading service not answering at $Url; starting it ($python $($arguments -join ' '))..."
    try {
        $service = Start-Process -FilePath $python -ArgumentList $arguments -WorkingDirectory $serviceDir `
            -WindowStyle Hidden -RedirectStandardError $log -RedirectStandardOutput "$log.out" -PassThru
    }
    catch {
        Write-Host "READING SERVICE NOT STARTED: $($_.Exception.Message). Cases wait until it answers; the app tries to start it." -ForegroundColor Yellow
        return
    }
    Set-Content -Path (Join-Path $RunDir "reading-service.pid") -Value $service.Id
    Set-Content -Path (Join-Path $RunDir "reading-service-started-by-script") -Value $service.Id
    $deadline = (Get-Date).AddSeconds(120)
    while ((Get-Date) -lt $deadline) {
        if (Test-ReadingService -Url $Url) {
            Write-Host "Reading service: UP at $Url (started by this script, PID $($service.Id))" -ForegroundColor Green
            return
        }
        if ($service.HasExited) { break }
        Start-Sleep -Seconds 2
    }
    Write-Host ""
    Write-Host "************************************************************************" -ForegroundColor Yellow
    Write-Host "READING SERVICE DOWN at ${Url}: it did not answer (log: $log)." -ForegroundColor Yellow
    Write-Host "LexaVault starts anyway; cases wait until it answers, and the app tries to start it again." -ForegroundColor Yellow
    Write-Host "************************************************************************" -ForegroundColor Yellow
    Write-Host ""
}

function Wait-ForPort {
    param([string]$Name, [string]$HostName, [int]$Port, [int]$MaxSeconds)

    $deadline = (Get-Date).AddSeconds($MaxSeconds)
    while ((Get-Date) -lt $deadline) {
        if (Test-TcpPort -HostName $HostName -Port $Port) {
            Write-Host "$Name is ready on $HostName`:$Port" -ForegroundColor Green
            return
        }
        Start-Sleep -Seconds 1
    }
    throw "$Name did not become ready on $HostName`:$Port."
}

function Get-ScannerBridgeConfiguration {
    param([int]$PortNumber)

    try {
        return Invoke-RestMethod -Uri "http://127.0.0.1:$PortNumber/api/v1/configuration" -Method Get -TimeoutSec 3
    }
    catch {
        return $null
    }
}

function Require-Command {
    param([string]$Name)
    if (-not (Get-Command $Name -ErrorAction SilentlyContinue)) {
        throw "Required command '$Name' was not found in PATH."
    }
}

function Resolve-Tesseract {
    $cmd = Get-Command "tesseract" -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }

    $candidates = @(
        "C:\Program Files\Tesseract-OCR\tesseract.exe",
        "C:\Program Files (x86)\Tesseract-OCR\tesseract.exe",
        "$env:LOCALAPPDATA\Programs\Tesseract-OCR\tesseract.exe",
        "$env:LOCALAPPDATA\Tesseract-OCR\tesseract.exe"
    )

    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path $candidate)) {
            $dir = Split-Path -Parent $candidate
            $env:PATH = "$dir;$env:PATH"
            $tessdata = Join-Path $dir "tessdata"
            if (Test-Path $tessdata) {
                $env:TESSDATA_PREFIX = $tessdata
            }
            return $candidate
        }
    }

    return $null
}

function Resolve-ApiJar {
    if (-not (Test-Path $ApiTargetDir)) { return $null }

    $jars = Get-ChildItem -Path $ApiTargetDir -File -Filter "securedoc-api-*.jar" -ErrorAction SilentlyContinue |
        Where-Object {
            $_.Name -notmatch '\.original$' -and
            $_.Name -notmatch '-sources\.jar$' -and
            $_.Name -notmatch '-javadoc\.jar$'
        } |
        Sort-Object LastWriteTime -Descending

    return $jars | Select-Object -First 1
}

Write-Host ""
Write-Host "=== LexaVault LOCAL startup ===" -ForegroundColor Cyan
Write-Host "Project root: $ProjectRoot"
Write-Host "Logging:      $LoggingFormat ($LoggingConfig)"
Write-Host "App log level: $LogLevel"
Write-Host "Log file:      $(if ($FileLog) { $LogFile } else { 'off (-NoFileLog)' })"
Write-Host "Scanner mode:  $EffectiveScannerMode"
Write-Host "AI:            $AiSummary"

if (-not (Test-Path $BackendDir)) {
    throw "Backend folder not found: $BackendDir"
}
if (-not (Test-Path $FrontendDir)) {
    throw "Frontend folder not found: $FrontendDir"
}

Require-Command "java"
Require-Command "node"
Require-Command "npm"
if (-not $AiOff) { Require-Command "ollama" }

# Tesseract
$tesseractExe = Resolve-Tesseract
if (-not $tesseractExe) {
    throw "Tesseract OCR was not found. Add its install directory to PATH or install Tesseract."
}
$tesseractVersion = (& $tesseractExe --version 2>&1 | Select-Object -First 1)
Write-Host "Tesseract available: $tesseractVersion" -ForegroundColor Green

# PostgreSQL
if (Test-TcpPort -HostName "localhost" -Port 5432) {
    Write-Host "PostgreSQL already available on localhost:5432." -ForegroundColor Green
}
else {
    Require-Command "docker"
    if (-not (Test-Path $ComposeFile)) {
        throw "PostgreSQL is not running and compose file was not found: $ComposeFile"
    }

    Write-Host "Starting PostgreSQL with Docker Compose..."
    # Task 0055: an existing container is started as it is, never made again for a changed setting.
    & docker compose -f $ComposeFile up -d --no-recreate
    if ($LASTEXITCODE -ne 0) { throw "Docker Compose failed to start PostgreSQL." }

    Set-Content -Path (Join-Path $RunDir "postgres-started-by-script") -Value "true"
    Wait-ForPort -Name "PostgreSQL" -HostName "localhost" -Port 5432 -MaxSeconds 45
}

# Ollama (skipped with -AiOff)
if ($AiOff) {
    Write-Host "AI is off: the AI server is not checked, started or warmed up." -ForegroundColor Yellow
}
elseif (Test-TcpPort -HostName "localhost" -Port 11434) {
    Write-Host "Ollama already available on localhost:11434." -ForegroundColor Green
    Write-RunningOllamaParallel -RequestsAtOnce $AiRequestsAtOnce
}
else {
    Write-Host "Starting Ollama (context length $AiContextLength, keep-alive $AiKeepAlive)..."
    $env:OLLAMA_CONTEXT_LENGTH = $AiContextLength
    $env:OLLAMA_KEEP_ALIVE = $AiKeepAlive
    $ollamaProcess = Start-LexaVaultOllama -RequestsAtOnce $AiRequestsAtOnce
    Set-Content -Path (Join-Path $RunDir "ollama.pid") -Value $ollamaProcess.Id
    Set-Content -Path (Join-Path $RunDir "ollama-started-by-script") -Value "true"
    Wait-ForPort -Name "Ollama" -HostName "localhost" -Port 11434 -MaxSeconds 30
}

if (-not $AiOff) {
    $tags = Invoke-RestMethod -Uri "$($AiBaseUrl.TrimEnd('/'))/v1/models" -Method Get -TimeoutSec 5
    $modelNames = @($tags.data | ForEach-Object { $_.id })

    if ($modelNames -notcontains $Model) {
        if ($PullModelIfMissing) {
            Write-Host "Pulling required model $Model ..."
            & ollama pull $Model
            if ($LASTEXITCODE -ne 0) { throw "Failed to pull Ollama model $Model." }
        }
        else {
            throw "Required Ollama model '$Model' is not installed. Run 'ollama pull $Model'."
        }
    }
    Write-Host "Ollama model $Model is installed." -ForegroundColor Green

    if ($VisionModel -and $modelNames -notcontains $VisionModel) {
        if ($PullModelIfMissing) {
            Write-Host "Pulling vision model $VisionModel ..."
            & ollama pull $VisionModel
            if ($LASTEXITCODE -ne 0) { throw "Failed to pull Ollama vision model $VisionModel." }
        }
        else {
            throw "Required Ollama vision model '$VisionModel' is not installed. Run 'ollama pull $VisionModel'."
        }
    }
    if ($VisionModel) { Write-Host "Ollama vision model $VisionModel is installed." -ForegroundColor Green }

    if (-not $SkipAiWarmup) {
        # Task 0139: through the connector's own format, one one-word request.
        Write-Host "Warming model $Model..."
        $warmupBody = @{ model = $Model; stream = $false; max_tokens = 1; messages = @(@{ role = "user"; content = "ok" }) } | ConvertTo-Json -Compress -Depth 5
        try {
            Invoke-RestMethod -Uri "$($AiBaseUrl.TrimEnd('/'))/v1/chat/completions" -Method Post `
                -ContentType "application/json" -Body $warmupBody -TimeoutSec 300 | Out-Null
            Write-Host "Model $Model is warm." -ForegroundColor Green
        }
        catch {
            throw "Model warm-up failed for '$Model': $($_.Exception.Message)"
        }
    }
    else {
        Write-Host "Skipping model warm-up by request." -ForegroundColor Yellow
    }
}

# Backend - run the already-built executable Spring Boot JAR.
$backendPidFile = Join-Path $RunDir "backend-shell.pid"

if (Test-TcpPort -HostName "localhost" -Port 8080) {
    if ($AiOff) {
        # Fail closed: a backend that is already running keeps its own AI setting, so -AiOff would not take effect.
        throw "-AiOff needs a fresh backend, but one is already running on localhost:8080. Run .Stop-LexaVault-Local.ps1 first."
    }
    Write-Host "Backend already appears to be running on http://localhost:8080." -ForegroundColor Yellow
}
else {
    $apiJar = Resolve-ApiJar

    if (-not $apiJar) {
        Write-Host ""
        Write-Host "Built API JAR was not found under:" -ForegroundColor Red
        Write-Host "  $ApiTargetDir"
        Write-Host ""
        Write-Host "Run this first from the project root:"
        Write-Host "  .\build-all.cmd"
        Write-Host ""
        throw "Backend has not been built yet."
    }

    Write-Host "Using backend JAR: $($apiJar.FullName)" -ForegroundColor DarkGray

    # Task 0263: the reading service, before the app (which reports it UP or DOWN at start).
    $readingEngine = if ($env:SECUREDOC_READING_ENGINE) { $env:SECUREDOC_READING_ENGINE } elseif ($AiSettings["securedoc.reading.engine"]) { $AiSettings["securedoc.reading.engine"] } else { "PYTHON" }
    $readingUrl = if ($env:SECUREDOC_READING_PYTHON_URL) { $env:SECUREDOC_READING_PYTHON_URL } elseif ($AiSettings["securedoc.reading.python.url"]) { $AiSettings["securedoc.reading.python.url"] } else { "http://127.0.0.1:8765" }
    Start-ReadingServiceIfNeeded -Engine $readingEngine -Url $readingUrl -Settings $AiSettings
    $readingRestart = Get-ReadingRestart -Engine $readingEngine -Url $readingUrl -Settings $AiSettings

    # Task 0037: the schema step, and on a fresh database setup and the demo step, before the backend starts.
    & (Join-Path $ProjectRoot "scripts\Initialize-LexaVault-LocalDatabase.ps1") -JarPath $apiJar.FullName

    $jarPathEscaped = $apiJar.FullName.Replace("'", "''")
    $backendDirEscaped = $BackendDir.Replace("'", "''")
    $effectivePath = $env:PATH.Replace("'", "''")
    $tessdataPrefix = if ($env:TESSDATA_PREFIX) { $env:TESSDATA_PREFIX.Replace("'", "''") } else { "" }

    $backendCommand = @"
`$Host.UI.RawUI.WindowTitle = 'LexaVault Backend - LOCAL'
Set-Location -LiteralPath '$backendDirEscaped'
`$env:PATH = '$effectivePath'
`$env:TESSDATA_PREFIX = '$tessdataPrefix'
`$env:SECUREDOC_AI_PROVIDER = '$AiProvider'
`$env:SECUREDOC_AI_SETTINGS = '$($AiSettingsFile.Replace("'", "''"))'
`$env:SECUREDOC_AI_BASE_URL = '$AiBaseUrl'
`$env:SECUREDOC_AI_MODEL = '$Model'
`$env:SECUREDOC_AI_REASONING_EFFORT = '$AiReasoningEffort'
`$env:SECUREDOC_AI_VISION_MODEL = '$VisionModel'
`$env:SECUREDOC_AI_PARALLELISM = '$AiParallelism'
`$env:SECUREDOC_AI_REQUESTS_AT_ONCE = '$AiRequestsAtOnce'
`$env:SECUREDOC_AI_PAGE_BATCH_SIZE = '$AiPageBatchSize'
`$env:SECUREDOC_AI_PAGE_BATCH_MAX_CHARACTERS = '$AiPageBatchMaxCharacters'
# This launcher already performs (or explicitly skips) the warm-up above; prevent a duplicate one in the app.
`$env:SECUREDOC_AI_WARMUP_ENABLED = 'false'
`$env:SECUREDOC_READING_PYTHON_RESTART_PYTHON = '$($readingRestart.Python.Replace("'", "''"))'
`$env:SECUREDOC_READING_PYTHON_RESTART_DIRECTORY = '$($readingRestart.Directory.Replace("'", "''"))'
`$env:SECUREDOC_READING_PYTHON_RESTART_ARGS = '$($readingRestart.Args.Replace("'", "''"))'
`$env:SECUREDOC_READING_PYTHON_RESTART_LOG_FILE = '$($readingRestart.Log.Replace("'", "''"))'
`$env:SECUREDOC_READING_PYTHON_RESTART_PID_FILE = '$($readingRestart.Pid.Replace("'", "''"))'
`$env:SECUREDOC_READING_PYTHON_RESTART_MARKER_FILE = '$($readingRestart.Marker.Replace("'", "''"))'
`$env:SECUREDOC_LOGGING_CONFIG = '$LoggingConfig'
`$env:SECUREDOC_LOG_LEVEL_APP = '$LogLevel'
`$env:SECUREDOC_LOG_DIR = '$($LogDir -replace "'", "''")'
`$env:LEXAVAULT_DEBUG_TRACE = '$(if ($DebugTrace) { "true" } else { "false" })'
`$env:LEXAVAULT_DEBUG_TRACE_DIR = '$((Join-Path $RunDir "debug").Replace("'", "''"))'
java -jar '$jarPathEscaped' --spring.profiles.active=local --spring.main.banner-mode=$BannerMode
"@

    if ($DebugTrace) {
        Write-Host ""
        Write-Host "DEBUG TRACE IS ON (task 0181): test-set cases write page text, values, images and AI answers to" -ForegroundColor Yellow
        Write-Host "  $(Join-Path $RunDir 'debug')   Development only. Do not upload real documents." -ForegroundColor Yellow
        Write-Host ""
    }
    Write-Host "Starting backend JAR in a separate PowerShell window..."
    $backendShell = Start-Process -FilePath "powershell.exe" `
        -ArgumentList @("-NoProfile", "-NoExit", "-Command", $backendCommand) `
        -PassThru

    Set-Content -Path $backendPidFile -Value $backendShell.Id
    Wait-ForPort -Name "Backend" -HostName "localhost" -Port 8080 -MaxSeconds 120
}

# Scanner Bridge - one-command local startup for simulator or physical-scanner mode.
if (-not (Test-Path $ScannerBridgeStartScript)) {
    throw "Scanner Bridge startup script not found: $ScannerBridgeStartScript"
}

$runningBridgeConfig = Get-ScannerBridgeConfiguration -PortNumber $ScannerBridgePort
if ($runningBridgeConfig) {
    $runningMode = [string]$runningBridgeConfig.captureMode
    if (-not [string]::IsNullOrWhiteSpace($runningMode) -and $runningMode.ToUpperInvariant() -ne $EffectiveScannerMode) {
        if (Test-Path $ScannerBridgePidFile) {
            Write-Host "Scanner Bridge is running in $runningMode mode; restarting it in $EffectiveScannerMode mode..." -ForegroundColor Yellow
            & $ScannerBridgeStopScript
            Start-Sleep -Milliseconds 750
        }
        else {
            throw "Scanner Bridge is already running in $runningMode mode on port $ScannerBridgePort and was not started by this project. Stop it before switching to $EffectiveScannerMode mode."
        }
    }
}
elseif (Test-TcpPort -HostName "127.0.0.1" -Port $ScannerBridgePort) {
    throw "Port $ScannerBridgePort is in use, but the LexaVault Scanner Bridge configuration endpoint is not available."
}

Write-Host "Starting Scanner Bridge in $EffectiveScannerMode mode as part of local startup..."
& $ScannerBridgeStartScript -Mode $EffectiveScannerMode

# Frontend
$frontendPidFile = Join-Path $RunDir "frontend-shell.pid"

if (Test-TcpPort -HostName "localhost" -Port 5173) {
    Write-Host "Frontend already appears to be running on http://localhost:5173." -ForegroundColor Yellow
}
else {
    $frontendPathEscaped = $FrontendDir.Replace("'", "''")
    $frontendCommand = @"
`$Host.UI.RawUI.WindowTitle = 'LexaVault Frontend - LOCAL'
Set-Location -LiteralPath '$frontendPathEscaped'
if (-not (Test-Path 'node_modules')) {
    npm ci
    if (`$LASTEXITCODE -ne 0) { throw 'npm ci failed.' }
}
npm run dev
"@

    Write-Host "Starting frontend in a separate PowerShell window..."
    $frontendShell = Start-Process -FilePath "powershell.exe" `
        -ArgumentList @("-NoProfile", "-NoExit", "-Command", $frontendCommand) `
        -PassThru

    Set-Content -Path $frontendPidFile -Value $frontendShell.Id
    Wait-ForPort -Name "Frontend" -HostName "localhost" -Port 5173 -MaxSeconds 60
}

Write-Host ""
Write-Host "=== LexaVault LOCAL is ready ===" -ForegroundColor Green
Write-Host "UI:      http://localhost:5173"
Write-Host "Backend: http://localhost:8080"
Write-Host "AI:      $AiSummary"
Write-Host "AI batch: parallelism=$AiParallelism / pages=$AiPageBatchSize / maxChars=$AiPageBatchMaxCharacters"
Write-Host "OCR:     $tesseractExe"
Write-Host "Logging: $LoggingFormat / app=$LogLevel"
Write-Host "Log file: $(if ($FileLog) { $LogFile } else { 'off (-NoFileLog)' })"
Write-Host "Watched intake: $WatchedIntakeDir (LOCAL automatic scan; default every 10 seconds)"
Write-Host "Scanner Bridge: http://127.0.0.1:$ScannerBridgePort / $EffectiveScannerMode"
if ($EffectiveScannerMode -eq "SIMULATOR") {
    Write-Host "Scanner usage: Start Scan -> Select Test PDF." -ForegroundColor Cyan
}
else {
    Write-Host "Scanner usage: PHYSICAL mode selected. The bridge will use Windows WIA to acquire the paper package and consolidate it into one PDF." -ForegroundColor Yellow
}
Write-Host ""
