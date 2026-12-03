<#
.SYNOPSIS
  Task 0181: replays one test-set document, or some of its pages, through LexaVault's own steps and writes the
  development debug trace's bundle (page text, words, values, AI and vision answers, every decision, the final check).

.DESCRIPTION
  Runs the test-scope class PageReplayTool (backend\securedoc-api\src\test\...\api\debug) with Maven, offline. Nothing
  of it is in the product's jar. No database, no running app. Test-set documents only: the bundle holds the values.

  The bundle goes to <repo>\.run\debug\<Case>\<file>\page-<n>\ (trace.json, trace.md, routed.png, straightened.png,
  boxes.png) and <repo>\.run\debug\<Case>\<file>\finished.pdf.

.EXAMPLE
  .\test-tools\page-replay\Replay-Page.ps1 -File C:\dev\lexavault\test-pdfs\watched-drops-v6d\v6d-26-mortgage-lindgren\463633326710-02-paystub.pdf -Pages 1
.EXAMPLE
  # The same page again with the AI and vision answers the first run recorded (no model is asked):
  .\test-tools\page-replay\Replay-Page.ps1 -File <pdf> -Pages 1 -Case again -Answers .run\debug\replay\463633326710-02-paystub.pdf
#>
param(
    [Parameter(Mandatory = $true)][string]$File,
    # "3", "1,4-6"; empty: every page.
    [string]$Pages = "",
    # The case folder's name under the trace folder.
    [string]$Case = "replay",
    # off: rules only (default). live: the models in lexavault-ai.properties. Answers set: the recorded answers.
    [ValidateSet("off", "live")][string]$Ai = "off",
    # An earlier bundle's file folder (<trace>\<case>\<file>): its AI proposals and vision items are used again.
    [string]$Answers = "",
    # Kinds on, comma separated (EntityType names). Empty: the catalog's defaults and the benchmark's extra kinds.
    [string]$Kinds = "",
    [switch]$LastFourOff,
    # Where the bundle goes. Default: <repo>\.run\debug.
    [string]$Out = ""
)

$ErrorActionPreference = "Stop"
$root = Resolve-Path (Join-Path $PSScriptRoot "..\..")
$backend = Join-Path $root "backend"
if (-not (Test-Path -LiteralPath $File)) { throw "Not found: $File" }
if ($Answers -and -not (Test-Path -LiteralPath $Answers -PathType Container)) { throw "Not an earlier bundle folder: $Answers" }
if (-not $Out) { $Out = Join-Path $root ".run\debug" }

$env:REPLAY_FILE = (Resolve-Path -LiteralPath $File).Path
$env:REPLAY_PAGES = $Pages
$env:REPLAY_CASE = $Case
$env:REPLAY_OUT = $Out
$env:REPLAY_KINDS = $Kinds
$env:REPLAY_MASK_LAST_FOUR = $(if ($LastFourOff) { "false" } else { "true" })
$env:REPLAY_AI_SETTINGS = Join-Path $root "lexavault-ai.properties"
if ($Answers) {
    $env:REPLAY_AI = "recorded"
    $env:REPLAY_ANSWERS = (Resolve-Path -LiteralPath $Answers).Path
} else {
    $env:REPLAY_AI = $Ai
    $env:REPLAY_ANSWERS = ""
}

Write-Host "Replaying $($env:REPLAY_FILE) pages [$(if ($Pages) { $Pages } else { 'all' })], AI $($env:REPLAY_AI) -> $Out\$Case" -ForegroundColor Cyan
Write-Host "Development only: the bundle holds page text and values. Test-set documents only." -ForegroundColor Yellow

Push-Location $backend
try {
    $log = Join-Path $env:TEMP "lexavault-page-replay.log"
    & mvn -o -B -Pdev-build test -pl securedoc-api -am "-Dtest=PageReplayTool" "-Dsurefire.failIfNoSpecifiedTests=false" `
        "-Dsurefire.useFile=false" *> $log
    $code = $LASTEXITCODE
    Select-String -Path $log -Pattern "REPLAY_BUNDLE|REPLAY_FINDING|Tests run:.*PageReplayTool|BUILD|ERROR\]" | ForEach-Object { $_.Line }
    if ($code -ne 0) { throw "The replay failed (exit $code). Full log: $log" }
} finally {
    Pop-Location
    foreach ($name in "REPLAY_FILE", "REPLAY_PAGES", "REPLAY_CASE", "REPLAY_OUT", "REPLAY_KINDS", "REPLAY_MASK_LAST_FOUR",
            "REPLAY_AI_SETTINGS", "REPLAY_AI", "REPLAY_ANSWERS") {
        Remove-Item "Env:$name" -ErrorAction SilentlyContinue
    }
}
