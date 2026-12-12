<#
.SYNOPSIS
    Task 0303 (R7): starts a trial on this machine, and later fetches its trial report.
.DESCRIPTION
    -Start records three things in the trial's state file (JSON) and changes nothing else:
      - the trial start (now, UTC);
      - this machine's hardware in one line (processor threads, memory, graphics card or not), from Windows itself;
      - the monthly volume the customer expects (documents a month), if given.
    Then drop the trial's documents into the entity's watched folder.

    -Report asks LexaVault for the trial report (POST /api/v1/compliance-reports/trial) from the recorded start to now,
    with the hardware line and the volume, and saves the PDF. It needs a Business or IT Administrator's access token in
    a file (-TokenFile); the token is read only to send it and is never printed. The same report can be made from the
    API by anyone with those roles.

    Nothing leaves the machine: the report is made by this machine's LexaVault and saved here.
.EXAMPLE
    .\Start-LexaVaultTrial.ps1 -StateFile .\trial.json -Start -MonthlyDocuments 20000
    .\Start-LexaVaultTrial.ps1 -StateFile .\trial.json -Report -BaseUrl https://lexavault.example.local -TokenFile .\token.txt -OutFile .\trial-report.pdf
#>
param(
    [Parameter(Mandatory = $true)][string]$StateFile,
    [switch]$Start,
    [switch]$Report,
    [ValidateRange(1, 10000000)][int]$MonthlyDocuments,
    [string]$BaseUrl = 'https://localhost',
    [string]$TokenFile,
    [string]$OutFile = 'trial-report.pdf'
)

$ErrorActionPreference = 'Stop'

function Get-TrialHardwareLine {
    # Plain words, numbers and a few signs only: the report prints this line as it is (the API refuses anything else).
    $threads = (Get-CimInstance Win32_Processor | Measure-Object -Property NumberOfLogicalProcessors -Sum).Sum
    $memoryGb = [math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory / 1GB)
    $cards = @(Get-CimInstance Win32_VideoController | Where-Object { $_.Name -match 'NVIDIA|Radeon|Arc' })
    $graphics = if ($cards.Count -gt 0) { 'a graphics card' } else { 'no graphics card' }
    return "$threads processor threads, $memoryGb GB memory, $graphics"
}

if ($Start -eq $Report) {
    Write-Output 'TRIAL_REFUSED say -Start or -Report (one of them)'
    exit 2
}

if ($Start) {
    if (Test-Path -LiteralPath $StateFile) {
        Write-Output "TRIAL_REFUSED $StateFile already holds a trial; use a new state file for a new trial"
        exit 2
    }
    $state = [ordered]@{
        start            = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
        hardware         = Get-TrialHardwareLine
        monthlyDocuments = if ($PSBoundParameters.ContainsKey('MonthlyDocuments')) { $MonthlyDocuments } else { $null }
    }
    $state | ConvertTo-Json | Set-Content -LiteralPath $StateFile -Encoding UTF8
    Write-Output "TRIAL_STARTED start=$($state.start) hardware=`"$($state.hardware)`" state=$StateFile"
    Write-Output 'Now drop the trial documents into the entity''s watched folder.'
    exit 0
}

# -Report
if (-not (Test-Path -LiteralPath $StateFile -PathType Leaf)) {
    Write-Output "TRIAL_REFUSED no trial state at $StateFile (run -Start first)"
    exit 2
}
if (-not $TokenFile -or -not (Test-Path -LiteralPath $TokenFile -PathType Leaf)) {
    Write-Output 'TRIAL_REFUSED -TokenFile must name a file holding a Business or IT Administrator''s access token'
    exit 2
}
$state = Get-Content -LiteralPath $StateFile -Raw | ConvertFrom-Json
$volume = if ($PSBoundParameters.ContainsKey('MonthlyDocuments')) { $MonthlyDocuments } else { $state.monthlyDocuments }
$body = [ordered]@{ from = [string]$state.start; hardware = [string]$state.hardware; monthlyDocuments = $volume } |
    ConvertTo-Json -Compress
$token = (Get-Content -LiteralPath $TokenFile -Raw).Trim()
$uri = ($BaseUrl.TrimEnd('/')) + '/api/v1/compliance-reports/trial'
try {
    $answer = Invoke-WebRequest -Uri $uri -Method Post -ContentType 'application/json' -Body $body -OutFile $OutFile `
        -PassThru -Headers @{ Authorization = "Bearer $token"; Accept = 'application/pdf' } -UseBasicParsing
} catch {
    $status = if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode } else { 'no answer' }
    Write-Output "TRIAL_REPORT_FAILED status=$status (403: the token's person is not a Business or IT Administrator)"
    exit 1
}
Write-Output "TRIAL_REPORT_SAVED file=$OutFile sha256=$($answer.Headers['X-Report-File-SHA256'])"
