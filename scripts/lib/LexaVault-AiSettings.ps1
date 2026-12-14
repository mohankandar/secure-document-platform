# Task 0139: the product names no AI model. Development scripts and test tools that start the app against a REAL AI
# server, or measure one, take the AI link and the model names from, in this order:
#   1. the script's own parameter (passed in as -Link / -Model / -VisionModel),
#   2. the app's variables SECUREDOC_AI_BASE_URL, SECUREDOC_AI_MODEL, SECUREDOC_AI_VISION_MODEL,
#      SECUREDOC_AI_VISION_BASE_URL,
#   3. lexavault-ai.properties at the repository root (git-ignored; keys securedoc.ai.base-url, securedoc.ai.model,
#      securedoc.ai.vision.model, securedoc.ai.vision.base-url), the same file Start-LexaVault-Local.ps1 reads.
# A link given nowhere is http://localhost:11434, as in Start-LexaVault-Local.ps1. A model given nowhere is '' and the
# caller stops with Assert-LexaVaultAiModel. Dot-source this file.

function Get-LexaVaultAiSettingsFile {
    return (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) 'lexavault-ai.properties')
}

function Read-LexaVaultAiSettingsFile([string] $Path = (Get-LexaVaultAiSettingsFile)) {
    $settings = @{}
    if (Test-Path -LiteralPath $Path) {
        foreach ($line in Get-Content -LiteralPath $Path) {
            if ($line -match '^\s*([A-Za-z0-9.\-]+)\s*[=:]\s*(.*?)\s*$' -and -not $line.TrimStart().StartsWith('#')) {
                $settings[$Matches[1]] = $Matches[2]
            }
        }
    }
    return $settings
}

function Get-LexaVaultAiSettings([string] $Link = '', [string] $Model = '', [string] $VisionModel = '') {
    $file = Read-LexaVaultAiSettingsFile
    $pick = { param($values) foreach ($v in $values) { if ($v -and "$v".Trim()) { return "$v".Trim() } }; return '' }
    $baseUrl = & $pick @($Link, $env:SECUREDOC_AI_BASE_URL, $file['securedoc.ai.base-url'], 'http://localhost:11434')
    return [pscustomobject]@{
        BaseUrl       = $baseUrl
        Model         = & $pick @($Model, $env:SECUREDOC_AI_MODEL, $file['securedoc.ai.model'])
        VisionModel   = & $pick @($VisionModel, $env:SECUREDOC_AI_VISION_MODEL, $file['securedoc.ai.vision.model'])
        VisionBaseUrl = & $pick @($env:SECUREDOC_AI_VISION_BASE_URL, $file['securedoc.ai.vision.base-url'], $baseUrl)
        File          = Get-LexaVaultAiSettingsFile
    }
}

function Assert-LexaVaultAiModel([string] $Value, [string] $What = 'text model', [string] $Parameter = '-Model') {
    if ($Value) { return $Value }
    $variable = if ($What -like '*vision*') { 'SECUREDOC_AI_VISION_MODEL' } else { 'SECUREDOC_AI_MODEL' }
    $key = if ($What -like '*vision*') { 'securedoc.ai.vision.model' } else { 'securedoc.ai.model' }
    throw "No $What is named. Pass $Parameter, set $variable, or set $key in $(Get-LexaVaultAiSettingsFile) (not committed; see README.md, 'AI settings'). The product and its tools name no model."
}

# The server's root (where /v1/models is asked), as the app makes it from an AI link.
function Get-LexaVaultAiServerRoot([string] $Link) {
    $root = $Link.Trim().TrimEnd('/')
    if ($root.EndsWith('/chat/completions')) { $root = $root.Substring(0, $root.Length - '/chat/completions'.Length) }
    if ($root.EndsWith('/v1')) { $root = $root.Substring(0, $root.Length - 3) }
    return $root
}

# The model ids an AI server offers (GET {root}/v1/models, the OpenAI-compatible list). Throws when it is not reachable.
function Get-LexaVaultAiServerModels([string] $Link, [int] $TimeoutSec = 5) {
    $list = Invoke-RestMethod -Uri "$(Get-LexaVaultAiServerRoot $Link)/v1/models" -Method Get -TimeoutSec $TimeoutSec
    return @($list.data | ForEach-Object { $_.id })
}
