param(
    [string]$Model = ""
)

$ErrorActionPreference = "Stop"

# Task 0139: no model is named here. -Model, else SECUREDOC_AI_MODEL, else lexavault-ai.properties at the repository
# root (not committed); with none, the model details are left out.
. (Join-Path $PSScriptRoot "lib\LexaVault-AiSettings.ps1")
$Model = (Get-LexaVaultAiSettings -Model $Model).Model

Write-Host "=== LexaVault AI environment ===" -ForegroundColor Cyan

$cpu = Get-CimInstance Win32_Processor | Select-Object -First 1 Name, NumberOfCores, NumberOfLogicalProcessors
$mem = Get-CimInstance Win32_ComputerSystem | Select-Object @{n='TotalMemoryGB';e={[math]::Round($_.TotalPhysicalMemory / 1GB, 1)}}
$gpus = Get-CimInstance Win32_VideoController | Select-Object Name, @{n='AdapterRAMGB';e={if ($_.AdapterRAM) {[math]::Round($_.AdapterRAM / 1GB, 1)} else {$null}}}

$cpu | Format-List
$mem | Format-List
$gpus | Format-Table -AutoSize

if (Get-Command ollama -ErrorAction SilentlyContinue) {
    Write-Host ""
    & ollama --version
    Write-Host ""
    Write-Host "ollama ps:" -ForegroundColor Cyan
    & ollama ps
    Write-Host ""
    if ($Model) {
        Write-Host "Model details: $Model" -ForegroundColor Cyan
        & ollama show $Model
    }
    else {
        Write-Host "No model is named (-Model, SECUREDOC_AI_MODEL or lexavault-ai.properties): model details left out." -ForegroundColor Yellow
    }
}
else {
    Write-Host "ollama not found in PATH" -ForegroundColor Yellow
}

Write-Host ""
Write-Host "This report contains machine/model capability information only; do not add customer document content." -ForegroundColor DarkGray
