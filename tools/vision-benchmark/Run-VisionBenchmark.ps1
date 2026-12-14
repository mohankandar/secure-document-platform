<#
.SYNOPSIS
  Task 0033 vision benchmark: build the harness, then generate samples or run the benchmark.

.EXAMPLE
  .\Run-VisionBenchmark.ps1 -Generate                 # part A: make the synthetic samples
  .\Run-VisionBenchmark.ps1 -Set public               # part A: run the benchmark
  .\Run-VisionBenchmark.ps1 -Set customer             # part B: same run on the owner's approved samples

.NOTES
  Needs: Java 21, Maven, Tesseract on PATH, a local Ollama with the models pulled, and the product modules
  installed in the local Maven repository (cd backend; mvn install -DskipTests).
  Task 0139: no model is named here. -TextModel defaults to SECUREDOC_AI_MODEL or securedoc.ai.model in
  lexavault-ai.properties at the repository root (not committed); -Models (the vision models to compare) must be
  given, or SECUREDOC_AI_VISION_MODEL / securedoc.ai.vision.model is used. -BoxScale 1000|pixels|1 (default 1000, as the
  product asks) replaces the earlier choice of box scale by model name.
  Samples and results stay under -Root, which must be outside any git repository.
#>
param(
    [string]$Root = "C:\dev\benchmark-samples",
    [ValidateSet("public", "customer")]
    [string]$Set = "public",
    [switch]$Generate,
    [string]$TextModel = "",
    [string]$Models = "",
    [double]$Threshold = 0.75,
    [string]$Ollama = "http://localhost:11434",
    [ValidatePattern('^v[0-9]{1,3}$')]
    [string]$Prompt = "v1",
    [string]$Boxes = "",
    [ValidateSet("1000", "pixels", "1")]
    [string]$BoxScale = "1000",
    # Task 0043: v1 = the product's default kinds; all = also the opt-in pattern kinds (routing, account, tax IDs, IDs).
    [ValidateSet("v1", "all")]
    [string]$TextKinds = "v1",
    [switch]$SkipVision
)
$ErrorActionPreference = "Stop"
if (-not $Generate) {
    . (Join-Path $PSScriptRoot "..\..\scripts\lib\LexaVault-AiSettings.ps1")
    $ai = Get-LexaVaultAiSettings -Model $TextModel -VisionModel $Models
    $TextModel = Assert-LexaVaultAiModel $ai.Model 'text model' '-TextModel'
    if (-not $SkipVision) { $Models = Assert-LexaVaultAiModel $ai.VisionModel 'vision model' '-Models' }
}
Push-Location $PSScriptRoot
try {
    mvn -q clean package
    if ($LASTEXITCODE -ne 0) { throw "Harness build or tests failed." }
    $cp = "target/classes;target/lib/*"
    if ($Generate) {
        java -cp $cp com.securedoc.benchmark.BenchmarkMain generate --root $Root
    } else {
        $extra = @()
        if ($Boxes) { $extra = @("--boxes", $Boxes) }
        if ($SkipVision) { $extra += @("--skip-vision") }
        if ($Models) { $extra += @("--models", $Models) }
        java -cp $cp com.securedoc.benchmark.BenchmarkMain run --root $Root --set $Set --text-model $TextModel `
            --threshold $Threshold --ollama $Ollama --prompt $Prompt --box-scale $BoxScale --text-kinds $TextKinds @extra
    }
    if ($LASTEXITCODE -ne 0) { throw "Benchmark stopped (exit $LASTEXITCODE)." }
} finally {
    Pop-Location
}
