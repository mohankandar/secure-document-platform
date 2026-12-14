<#
.SYNOPSIS
    Task 0285: the one-machine cluster's health check. Reads only; changes nothing.
.DESCRIPTION
    For each part, one line HEALTH_OK or HEALTH_FAIL with what was asked and the answer (a state, never a value):
      - each Windows service is running (API servers, the reading service, nginx);
      - each API server answers readiness UP and health UP, asked of the server itself (CLUSTER.md section 3);
      - the reading service answers its health check;
      - each UI site serves the screens and config.json;
      - the front (nginx, https) serves the screens, sends /api/ to the API servers, and keeps /actuator/ closed.
    -WaitSeconds waits until every check passes or the time is up (after a start). Exit 0 when all pass, 1 otherwise.
#>
param(
    [Parameter(Mandatory = $true)][string]$SettingsFile,
    [int]$WaitSeconds = 0
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'OneMachine.Common.ps1')
$read = Read-OneMachineSettings $SettingsFile
if ($read.Refusals.Count -gt 0) {
    foreach ($why in $read.Refusals) { Write-Output "HEALTH_REFUSED $why" }
    exit 2
}
$s = $read.Settings

# The front's certificate is the customer's (or the kit's test authority's): Windows PowerShell checks it with the
# machine's trust. A name that does not match fails the check, as it would in a browser.
function Get-FrontState([string]$path) {
    $url = "https://$($s.front.serverName):$($s.front.port)$path"
    try {
        $r = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 10 -MaximumRedirection 0
        return [pscustomobject]@{ Code = [int]$r.StatusCode; Body = [string]$r.Content }
    } catch {
        $resp = $_.Exception.Response
        if ($resp -and $resp.StatusCode) { return [pscustomobject]@{ Code = [int]$resp.StatusCode; Body = '' } }
        return [pscustomobject]@{ Code = 0; Body = ''; Why = $_.Exception.GetType().Name }
    }
}

function Get-Checks {
    $checks = New-Object System.Collections.Generic.List[object]
    function Add([string]$what, [bool]$ok, [string]$answer) { $checks.Add([pscustomobject]@{ What = $what; Ok = $ok; Answer = $answer }) }
    $services = @(@($s.api) | ForEach-Object { [string]$_.service }) + @('LexaVaultNginx')
    if ($s.reader) { $services += 'LexaVaultReader' }
    foreach ($name in $services) {
        $svc = Get-Service -Name $name -ErrorAction SilentlyContinue
        $state = if ($svc) { [string]$svc.Status } else { 'NOT_INSTALLED' }
        Add "service $name" ($state -eq 'Running') $state
    }
    foreach ($a in @($s.api)) {
        $ready = Get-HealthState "http://127.0.0.1:$($a.port)/actuator/health/readiness"
        Add "$($a.name) readiness (127.0.0.1:$($a.port))" ($ready -eq 'UP') $ready
        $health = Get-HealthState "http://127.0.0.1:$($a.port)/actuator/health"
        Add "$($a.name) health" ($health -eq 'UP') $health
    }
    if ($s.reader) {
        $r = 'NO_ANSWER'
        try {
            $answer = Invoke-WebRequest -Uri "http://127.0.0.1:$($s.reader.port)/v1/health" -UseBasicParsing -TimeoutSec 5
            # Task C1: OK only with the engine every proof ran with (doctr, answered as doctr+tesseract-sparse).
            $r = if ($answer.Content -notmatch '"status"\s*:\s*"ok"') { "HTTP_$($answer.StatusCode)" }
                 elseif ($answer.Content -notmatch '"engine"\s*:\s*"doctr(\+[^"]*)?"') { 'OTHER_ENGINE' } else { 'OK' }
        } catch { $r = 'NO_ANSWER' }
        Add "reading service (127.0.0.1:$($s.reader.port))" ($r -eq 'OK') $r
    }
    foreach ($u in @($s.ui)) {
        $page = 'NO_ANSWER'; $config = 'NO_ANSWER'
        try { $p = Invoke-WebRequest -Uri "http://127.0.0.1:$($u.port)/" -UseBasicParsing -TimeoutSec 5; $page = if ($p.Content -match '<div id="root"') { 'SCREENS' } else { 'OTHER_PAGE' } } catch { }
        try { $c = Invoke-WebRequest -Uri "http://127.0.0.1:$($u.port)/config.json" -UseBasicParsing -TimeoutSec 5; $config = if ($c.Content -match '"oidcIssuer"') { 'CONFIG' } else { 'NOT_CONFIG' } } catch { }
        Add "$($u.name) screens (127.0.0.1:$($u.port))" ($page -eq 'SCREENS') $page
        Add "$($u.name) config.json" ($config -eq 'CONFIG') $config
    }
    $front = Get-FrontState '/'
    Add "front https $($s.front.serverName):$($s.front.port) screens" ($front.Code -eq 200 -and $front.Body -match '<div id="root"') $(if ($front.Code) { "HTTP_$($front.Code)" } else { "NO_ANSWER $($front.Why)" })
    # Without a token the API answers 401: it reached an API server through nginx (a 502 would mean none answered).
    $api = Get-FrontState '/api/v1/me'
    Add 'front /api/ reaches an API server (401 without a token)' ($api.Code -eq 401) $(if ($api.Code) { "HTTP_$($api.Code)" } else { 'NO_ANSWER' })
    $act = Get-FrontState '/actuator/health'
    Add 'front keeps /actuator/ closed (404)' ($act.Code -eq 404) $(if ($act.Code) { "HTTP_$($act.Code)" } else { 'NO_ANSWER' })
    return $checks
}

$until = (Get-Date).AddSeconds($WaitSeconds)
do {
    $checks = Get-Checks
    $failed = @($checks | Where-Object { -not $_.Ok }).Count
    if ($failed -eq 0 -or (Get-Date) -ge $until) { break }
    Start-Sleep -Seconds 5
} while ($true)

foreach ($c in $checks) { Write-Output "$(if ($c.Ok) { 'HEALTH_OK  ' } else { 'HEALTH_FAIL' }) $($c.What): $($c.Answer)" }
if ($failed -gt 0) { Write-Output "HEALTH_FAILED $failed of $($checks.Count)"; exit 1 }
Write-Output "HEALTH_PASSED $($checks.Count) checks"
