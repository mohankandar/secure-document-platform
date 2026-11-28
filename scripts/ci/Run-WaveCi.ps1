#requires -Version 5.1
<#
.SYNOPSIS
    Task 0123: one full CI run on a branch (by default the wave branch `next`), waited for, with the result.
.DESCRIPTION
    Starts .github/workflows/ci.yml on the branch (workflow_dispatch), waits until it ends, then prints the
    `ci-passed` result, the jobs that failed and the failed tests found in their logs. Needs the GitHub CLI (`gh`)
    signed in. Changes nothing in the repository. Exit code 0 when `ci-passed` succeeded, 1 otherwise.
    Steps around it: docs/process/WAVE-MERGE.md.
.PARAMETER Ref
    The branch to run on. Default: next.
.EXAMPLE
    .\scripts\ci\Run-WaveCi.ps1
#>
[CmdletBinding()]
param([string] $Ref = 'next')
$ErrorActionPreference = 'Stop'

# gh writes progress to stderr ("Created workflow_dispatch event ..."). Windows PowerShell 5.1 turns a native command's
# stderr into error records when the output is redirected, and 'Stop' would end the script on them: only the exit code counts.
function Invoke-Gh {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { $output = & gh @args 2>$null } finally { $ErrorActionPreference = $previous }
    if ($LASTEXITCODE -ne 0) { throw "gh $($args -join ' ') failed (exit $LASTEXITCODE)" }
    return $output
}

$head = (Invoke-Gh api "repos/{owner}/{repo}/commits/$Ref" --jq '.sha').Trim()
Write-Host "CI on $Ref at $head"
$started = (Get-Date).ToUniversalTime().AddSeconds(-5)
Invoke-Gh workflow run ci.yml --ref $Ref | Out-Null

# The run shows up a few seconds after the request: the newest dispatch run on this branch and commit.
$runId = $null
for ($i = 0; $i -lt 30 -and -not $runId; $i++) {
    Start-Sleep -Seconds 5
    $runs = Invoke-Gh run list --workflow ci.yml --branch $Ref --event workflow_dispatch --limit 5 `
        --json databaseId,headSha,createdAt | ConvertFrom-Json
    $match = $runs | Where-Object { $_.headSha -eq $head -and ([datetime]$_.createdAt).ToUniversalTime() -ge $started } |
        Select-Object -First 1
    if ($match) { $runId = $match.databaseId }
}
if (-not $runId) { throw "The CI run on $Ref did not appear within 150 seconds." }
Write-Host "Run $runId started; waiting (about 30 minutes)."

do {
    Start-Sleep -Seconds 60
    $run = Invoke-Gh run view $runId --json status,conclusion,jobs | ConvertFrom-Json
} while ($run.status -ne 'completed')

$passed = $run.jobs | Where-Object { $_.name -eq 'ci-passed' } | Select-Object -First 1
$result = if ($passed) { $passed.conclusion } else { 'missing' }
Write-Host "ci-passed: $result (run $runId, $Ref at $head)"
$failed = @($run.jobs | Where-Object { $_.conclusion -and $_.conclusion -ne 'success' -and $_.conclusion -ne 'skipped' -and $_.name -ne 'ci-passed' })
foreach ($job in $failed) {
    Write-Host "Failed job: $($job.name) ($($job.conclusion))"
    $log = Invoke-Gh run view $runId --job $job.databaseId --log
    $log | Select-String -Pattern '<<< (FAILURE|ERROR)!|✘|##\[error\]' | Select-Object -First 20 |
        ForEach-Object { Write-Host "  $(($_.Line -split "`t")[-1].Trim())" }
}
if ($result -eq 'success') { exit 0 }
exit 1
