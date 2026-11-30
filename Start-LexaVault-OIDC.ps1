param(
    [string]$IssuerUri = $env:SECUREDOC_SECURITY_OIDC_ISSUER_URI,
    [string]$Audience = $env:SECUREDOC_SECURITY_OIDC_AUDIENCE,
    [string]$ProviderId = $(if ($env:SECUREDOC_SECURITY_OIDC_PROVIDER_ID) { $env:SECUREDOC_SECURITY_OIDC_PROVIDER_ID } else { "customer-oidc" }),
    [string]$UsernameClaim = $(if ($env:SECUREDOC_SECURITY_OIDC_USERNAME_CLAIM) { $env:SECUREDOC_SECURITY_OIDC_USERNAME_CLAIM } else { "preferred_username" }),
    [string]$RolesClaim = $(if ($env:SECUREDOC_SECURITY_OIDC_ROLES_CLAIM) { $env:SECUREDOC_SECURITY_OIDC_ROLES_CLAIM } else { "groups" }),
    [string]$WebClientId = $(if ($env:LEXAVAULT_WEB_OIDC_CLIENT_ID) { $env:LEXAVAULT_WEB_OIDC_CLIENT_ID } else { "lexavault-web" }),
    [string]$WebRedirectUri = $(if ($env:LEXAVAULT_WEB_OIDC_REDIRECT_URI) { $env:LEXAVAULT_WEB_OIDC_REDIRECT_URI } else { "http://localhost:5173/" }),
    [string]$ScannerMode = "",
    [switch]$PullModelIfMissing,
    [switch]$SkipAiWarmup,
    [switch]$SkipScannerBridge,
    [switch]$SkipFrontend,
    [string]$AiModel = "",
    [ValidateSet("Readable", "Json")]
    [string]$LoggingFormat = "Json",
    [ValidateSet("TRACE", "DEBUG", "INFO", "WARN", "ERROR")]
    [string]$LogLevel = "DEBUG",
    [switch]$EnableRollingFileLog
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
$AiSettingsFile = Join-Path $PSScriptRoot "lexavault-ai.properties"
$AiSettings = @{}
if (Test-Path $AiSettingsFile) {
    foreach ($line in Get-Content -LiteralPath $AiSettingsFile) {
        if ($line -match '^\s*([A-Za-z0-9.\-]+)\s*[=:]\s*(.*?)\s*$' -and -not $line.TrimStart().StartsWith("#")) {
            $AiSettings[$Matches[1]] = $Matches[2]
        }
    }
}
$Model = if ($AiModel) { $AiModel } elseif ($env:SECUREDOC_AI_MODEL) { $env:SECUREDOC_AI_MODEL } elseif ($AiSettings["securedoc.ai.model"]) { $AiSettings["securedoc.ai.model"] } else { "" }
if (-not $Model) {
    throw "No text model is named. Set securedoc.ai.model in $AiSettingsFile (see README.md, 'AI settings') or pass -AiModel."
}
$VisionModel = if ($env:SECUREDOC_AI_VISION_MODEL) { $env:SECUREDOC_AI_VISION_MODEL } elseif ($AiSettings["securedoc.ai.vision.model"]) { $AiSettings["securedoc.ai.vision.model"] } else { "" }
$AiBaseUrl = if ($env:SECUREDOC_AI_BASE_URL) { $env:SECUREDOC_AI_BASE_URL } elseif ($AiSettings["securedoc.ai.base-url"]) { $AiSettings["securedoc.ai.base-url"] } else { "http://localhost:11434" }
. (Join-Path $PSScriptRoot "scripts\LexaVault-OllamaParallel.ps1")
$AiRequestsAtOnce = Get-LexaVaultAiRequestsAtOnce
# Task 0139: how long a model stays loaded and its context length are the local AI server's own settings now.
$AiKeepAlive = if ($env:OLLAMA_KEEP_ALIVE) { $env:OLLAMA_KEEP_ALIVE } else { "30m" }
$AiContextLength = if ($env:OLLAMA_CONTEXT_LENGTH) { $env:OLLAMA_CONTEXT_LENGTH } else { "8192" }
$aiParallelismText = if ($env:SECUREDOC_AI_PARALLELISM) { $env:SECUREDOC_AI_PARALLELISM } else { "2" }
$AiParallelism = 0
if (-not [int]::TryParse($aiParallelismText, [ref]$AiParallelism) -or $AiParallelism -lt 1 -or $AiParallelism -gt 16) {
    throw "SECUREDOC_AI_PARALLELISM must be an integer between 1 and 16."
}
# Task 0139: no model-specific batch size; 2 unless set.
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
if ($EnableRollingFileLog -and $LoggingFormat -ne "Json") {
    throw "-EnableRollingFileLog requires -LoggingFormat Json."
}
$LoggingConfig = if ($LoggingFormat -eq "Readable") {
    "classpath:logback-local.xml"
}
elseif ($EnableRollingFileLog) {
    "classpath:logback-json-rolling.xml"
}
else {
    "classpath:logback-json.xml"
}
$BannerMode = if ($LoggingFormat -eq "Json") { "off" } else { "console" }

New-Item -ItemType Directory -Force -Path $RunDir | Out-Null
New-Item -ItemType Directory -Force -Path $WatchedIntakeDir | Out-Null

function Test-TcpPort {
    param([string]$HostName, [int]$Port, [int]$TimeoutMs = 750)

    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $async = $client.BeginConnect($HostName, $Port, $null, $null)
        if (-not $async.AsyncWaitHandle.WaitOne($TimeoutMs, $false)) { return $false }
        $client.EndConnect($async)
        return $true
    }
    catch { return $false }
    finally { $client.Close() }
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
Write-Host "=== LexaVault OIDC local-runtime startup ===" -ForegroundColor Cyan
Write-Host "Project root: $ProjectRoot"
Write-Host "Logging:      $LoggingFormat ($LoggingConfig)"
Write-Host "App log level: $LogLevel"
Write-Host "Rolling file:  $EnableRollingFileLog"
Write-Host "Scanner mode:  $EffectiveScannerMode"
if ([string]::IsNullOrWhiteSpace($IssuerUri)) { throw "OIDC issuer URI is required. Pass -IssuerUri or set SECUREDOC_SECURITY_OIDC_ISSUER_URI." }
# Task 0060: outside the LOCAL mode stored documents are always encrypted; the app does not start without a key service.
if ([string]::IsNullOrWhiteSpace($env:PLATFORM_CRYPTO_VAULT_ADDRESS) -or [string]::IsNullOrWhiteSpace($env:PLATFORM_SETUP_VAULT_ADDR)) {
    throw "The OIDC start needs a key service (a development Vault): set PLATFORM_CRYPTO_VAULT_* for the app and PLATFORM_SETUP_VAULT_* for setup, which creates the keys (docs/install/KEY_SERVICE.md)."
}
if ([string]::IsNullOrWhiteSpace($Audience)) { throw "OIDC audience is required. Pass -Audience or set SECUREDOC_SECURITY_OIDC_AUDIENCE." }
Write-Host "OIDC issuer:   $IssuerUri"
Write-Host "OIDC audience: $Audience"
Write-Host "OIDC provider: $ProviderId"

if (-not (Test-Path $BackendDir)) {
    throw "Backend folder not found: $BackendDir"
}
if (-not (Test-Path $FrontendDir)) {
    throw "Frontend folder not found: $FrontendDir"
}

Require-Command "java"
Require-Command "node"
Require-Command "npm"
Require-Command "ollama"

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

# Ollama
if (Test-TcpPort -HostName "localhost" -Port 11434) {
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

# Backend - run the already-built executable Spring Boot JAR.
$backendPidFile = Join-Path $RunDir "backend-shell.pid"

if (Test-TcpPort -HostName "localhost" -Port 8080) {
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

    # Task 0037: the schema step, and on a fresh database setup and the demo step, before the backend starts.
    & (Join-Path $ProjectRoot "scripts\Initialize-LexaVault-LocalDatabase.ps1") -JarPath $apiJar.FullName `
        -OidcIssuer $IssuerUri -OidcProviderId $ProviderId -OidcAudience $Audience -OidcBrowserClientId $WebClientId

    $jarPathEscaped = $apiJar.FullName.Replace("'", "''")
    $backendDirEscaped = $BackendDir.Replace("'", "''")
    $effectivePath = $env:PATH.Replace("'", "''")
    $webClientIdEscaped = $WebClientId.Replace("'", "''")
    $tessdataPrefix = if ($env:TESSDATA_PREFIX) { $env:TESSDATA_PREFIX.Replace("'", "''") } else { "" }

    $backendCommand = @"
`$Host.UI.RawUI.WindowTitle = 'LexaVault Backend - OIDC'
Set-Location -LiteralPath '$backendDirEscaped'
`$env:PATH = '$effectivePath'
`$env:TESSDATA_PREFIX = '$tessdataPrefix'
`$env:SECUREDOC_AI_PROVIDER = 'openai-compatible'
`$env:SECUREDOC_AI_SETTINGS = '$($AiSettingsFile.Replace("'", "''"))'
`$env:SECUREDOC_AI_BASE_URL = '$AiBaseUrl'
`$env:SECUREDOC_AI_MODEL = '$Model'
`$env:SECUREDOC_AI_VISION_MODEL = '$VisionModel'
`$env:SECUREDOC_AI_PARALLELISM = '$AiParallelism'
`$env:SECUREDOC_AI_REQUESTS_AT_ONCE = '$AiRequestsAtOnce'
`$env:SECUREDOC_AI_PAGE_BATCH_SIZE = '$AiPageBatchSize'
`$env:SECUREDOC_AI_PAGE_BATCH_MAX_CHARACTERS = '$AiPageBatchMaxCharacters'
# This launcher already performs (or explicitly skips) the warm-up above; prevent a duplicate one in the app.
`$env:SECUREDOC_AI_WARMUP_ENABLED = 'false'
`$env:SECUREDOC_LOGGING_CONFIG = '$LoggingConfig'
`$env:SECUREDOC_LOG_LEVEL_APP = '$LogLevel'
`$env:SECUREDOC_SECURITY_MODE = 'OIDC'
`$env:SECUREDOC_SECURITY_OIDC_ISSUER_URI = '$IssuerUri'
`$env:SECUREDOC_SECURITY_OIDC_AUDIENCE = '$Audience'
`$env:SECUREDOC_SECURITY_OIDC_BROWSER_CLIENT_ID = '$webClientIdEscaped'
`$env:SECUREDOC_SECURITY_OIDC_PERSISTENT_CONNECTION_ENABLED = 'true'
`$env:SECUREDOC_SECURITY_OIDC_PROVIDER_ID = '$ProviderId'
`$env:SECUREDOC_SECURITY_OIDC_USERNAME_CLAIM = '$UsernameClaim'
`$env:SECUREDOC_SECURITY_OIDC_ROLES_CLAIM = '$RolesClaim'
# Local OIDC diagnostics only. Do not enable verbose Spring Security logging in deployed profiles.
`$env:LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_SECURITY = 'DEBUG'
`$env:LOGGING_LEVEL_COM_SECUREDOC_PLATFORM_API_SECURITY = 'DEBUG'
java -jar '$jarPathEscaped' --spring.profiles.active=local,oidc-local --spring.main.banner-mode=$BannerMode
"@

    Write-Host "Starting backend JAR in a separate PowerShell window..."
    $backendShell = Start-Process -FilePath "powershell.exe" `
        -ArgumentList @("-NoProfile", "-NoExit", "-Command", $backendCommand) `
        -PassThru

    Set-Content -Path $backendPidFile -Value $backendShell.Id
    Wait-ForPort -Name "Backend" -HostName "localhost" -Port 8080 -MaxSeconds 120
}

# Scanner Bridge - optional in OIDC runtime validation. Human OIDC and machine/scanner identity remain separate.
if ($SkipScannerBridge) {
    Write-Host "Skipping Scanner Bridge by request." -ForegroundColor Yellow
}
else {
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

}

# Frontend - optional. When started here it runs in OIDC browser-login mode using Authorization Code + PKCE.
if ($SkipFrontend) {
    Write-Host "Skipping frontend by request." -ForegroundColor Yellow
}
else {
    $frontendPidFile = Join-Path $RunDir "frontend-shell.pid"

    if (Test-TcpPort -HostName "localhost" -Port 5173) {
        Write-Host "Frontend already appears to be running on http://localhost:5173." -ForegroundColor Yellow
    }
    else {
        $frontendPathEscaped = $FrontendDir.Replace("'", "''")
        $issuerEscaped = $IssuerUri.Replace("'", "''")
        $webClientIdEscaped = $WebClientId.Replace("'", "''")
        $webRedirectUriEscaped = $WebRedirectUri.Replace("'", "''")
        $frontendCommand = @"
`$Host.UI.RawUI.WindowTitle = 'LexaVault Frontend - OIDC'
Set-Location -LiteralPath '$frontendPathEscaped'
`$env:VITE_SECURITY_MODE = 'OIDC'
`$env:VITE_OIDC_ISSUER = '$issuerEscaped'
`$env:VITE_OIDC_CLIENT_ID = '$webClientIdEscaped'
`$env:VITE_OIDC_REDIRECT_URI = '$webRedirectUriEscaped'
`$env:VITE_OIDC_SCOPE = 'openid profile email'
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

}

Write-Host ""
Write-Host "=== LexaVault OIDC local runtime is ready ===" -ForegroundColor Green
if (-not $SkipFrontend) { Write-Host "UI:      http://localhost:5173" }
Write-Host "OIDC:    $IssuerUri / audience=$Audience / groups=$RolesClaim"
if (-not $SkipFrontend) { Write-Host "Web:     client=$WebClientId / redirect=$WebRedirectUri / PKCE=S256" }
Write-Host "Backend: http://localhost:8080"
Write-Host "AI:      $AiBaseUrl / $Model"
Write-Host "AI batch: parallelism=$AiParallelism / pages=$AiPageBatchSize / maxChars=$AiPageBatchMaxCharacters"
Write-Host "OCR:     $tesseractExe"
Write-Host "Logging: $LoggingFormat / app=$LogLevel / rollingFile=$EnableRollingFileLog"
Write-Host "Watched intake: $WatchedIntakeDir (LOCAL automatic scan; default every 10 seconds)"
Write-Host "Scanner Bridge: http://127.0.0.1:$ScannerBridgePort / $EffectiveScannerMode"
if (-not $SkipScannerBridge -and $EffectiveScannerMode -eq "SIMULATOR") {
    Write-Host "Scanner usage: Start Scan -> Select Test PDF." -ForegroundColor Cyan
}
elseif (-not $SkipScannerBridge) {
    Write-Host "Scanner usage: PHYSICAL mode selected. The bridge will use Windows WIA to acquire the paper package and consolidate it into one PDF." -ForegroundColor Yellow
}
Write-Host ""
