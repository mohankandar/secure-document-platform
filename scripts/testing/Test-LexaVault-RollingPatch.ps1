<#
Task 0284: checks install\cluster's rolling patch in dry run, and its refusals (also those of -Apply, which refuses
before any change here: the made-up services do not exist and no schema database is set). Nothing is started, stopped,
registered or reloaded; every file is made up, in a temporary folder removed at the end.
#>
param()

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path))
$script = Join-Path $root 'install\cluster\Invoke-LexaVaultRollingPatch.ps1'
. (Join-Path $root 'install\cluster\RollingPatch.Common.ps1')
$work = Join-Path ([System.IO.Path]::GetTempPath()) ("lexavault-0284-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
$failures = 0

function Check([bool]$ok, [string]$what, [string]$output = '') {
    if ($ok) { Write-Host "PASS $what" -ForegroundColor Green }
    else {
        Write-Host "FAIL $what" -ForegroundColor Red; $script:failures++
        if ($output) { Write-Host ($output.TrimEnd() -replace '(?m)^', '    | ') }
    }
}

function Run([string[]]$arguments) {
    # The schema database settings are left out, so check-app is never run here.
    $saved = @{}
    foreach ($v in 'LEXAVAULT_SCHEMA_DB_URL', 'LEXAVAULT_SCHEMA_DB_USER', 'LEXAVAULT_SCHEMA_DB_PASSWORD') {
        $saved[$v] = [Environment]::GetEnvironmentVariable($v); [Environment]::SetEnvironmentVariable($v, $null)
    }
    try {
        $out = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $script @arguments 2>&1 | Out-String
        return [pscustomobject]@{ Text = $out; Code = $LASTEXITCODE }
    } finally {
        foreach ($v in $saved.Keys) { [Environment]::SetEnvironmentVariable($v, $saved[$v]) }
    }
}

function Hashes() {
    return (Get-ChildItem -LiteralPath $work -Recurse -File | Sort-Object FullName |
        ForEach-Object { $_.FullName + '=' + $_.Length + '=' + [System.IO.File]::ReadAllText($_.FullName).GetHashCode() }) -join ';'
}

$conf = @"
upstream lexavault_api {
    server 127.0.0.1:8081 max_fails=2 fail_timeout=10s;
    server 127.0.0.1:8082 max_fails=2 fail_timeout=10s;
    server 127.0.0.1:8083 max_fails=2 fail_timeout=10s;
    # server 127.0.0.1:8084 max_fails=2 fail_timeout=10s;
    keepalive 16;
}
"@

try {
    # 1. nginx's file: down added and taken away on one line only.
    $r = Set-UpstreamServerDown $conf '127.0.0.1:8082' $true
    Check ($r.Count -eq 1 -and $r.Changed -and $r.Text -match 'server 127\.0\.0\.1:8082 max_fails=2 fail_timeout=10s down;') 'down is added to the server''s line'
    Check (([regex]::Matches($r.Text, ' down;')).Count -eq 1) 'only that line changes'
    $again = Set-UpstreamServerDown $r.Text '127.0.0.1:8082' $true
    Check ($again.Count -eq 1 -and -not $again.Changed) 'a server already down is left as it is'
    $up = Set-UpstreamServerDown $r.Text '127.0.0.1:8082' $false
    Check ($up.Changed -and $up.Text -eq $conf) 'taking down away gives the file back as it was'
    Check ((Set-UpstreamServerDown $conf '127.0.0.1:808' $true).Count -eq 0) 'an address is matched whole (127.0.0.1:808 is not 127.0.0.1:8081)'
    Check ((Set-UpstreamServerDown $conf '127.0.0.1:8084' $true).Count -eq 0) 'a commented-out line does not count'
    Check ((Set-UpstreamServerDown ($conf + "`nupstream b { server 127.0.0.1:8081; }") '127.0.0.1:8081' $true).Count -eq 2) 'an address on two lines is counted twice (the script refuses it)'
    $plain = Set-UpstreamServerDown "    server 10.0.0.5:8081;" '10.0.0.5:8081' $true
    Check ($plain.Text -eq "    server 10.0.0.5:8081 down;") 'a line with no options gets down too'

    # 2. Made-up files: nginx's file and program, three servers' jars, the new jar.
    New-Item -ItemType Directory -Force -Path $work | Out-Null
    $confPath = Join-Path $work 'nginx-lexavault.conf'
    [System.IO.File]::WriteAllText($confPath, $conf)
    Set-Content -LiteralPath (Join-Path $work 'nginx.exe') -Value 'made-up' -Encoding ASCII
    # A server's table copied by hand: Windows PowerShell 5.1's ordered tables have no Clone().
    function Copy-Server($s) { $c = [ordered]@{}; foreach ($k in $s.Keys) { $c[$k] = $s[$k] }; return $c }
    $servers = @()
    foreach ($i in 1..3) {
        New-Item -ItemType Directory -Force -Path (Join-Path $work "api-$i") | Out-Null
        $jar = Join-Path $work "api-$i\lexavault.jar"
        Set-Content -LiteralPath $jar -Value "made-up old $i" -Encoding ASCII
        $servers += [ordered]@{ name = "api-$i"; address = "127.0.0.1:808$i"; service = "LexaVaultRollingTest$i"; jar = $jar }
    }
    $newJar = Join-Path $work 'new\lexavault.jar'
    New-Item -ItemType Directory -Force -Path (Join-Path $work 'new') | Out-Null
    Set-Content -LiteralPath $newJar -Value 'made-up new' -Encoding ASCII
    function Write-Servers($list) {
        $record = [ordered]@{ nginx = [ordered]@{ exe = (Join-Path $work 'nginx.exe'); prefix = $work; conf = $confPath }; servers = @($list) }
        $path = Join-Path $work 'servers.json'
        [System.IO.File]::WriteAllText($path, ($record | ConvertTo-Json -Depth 5))
        return $path
    }
    $serversFile = Write-Servers $servers
    $before = Hashes

    # 3. The dry run of a patch: every step, in order, and nothing changed.
    $run = Run @('-ServersFile', $serversFile, '-NewJar', $newJar)
    $t = $run.Text
    Check ($run.Code -eq 0 -and $t -match 'ROLLING_PATCH_DRY_RUN patch servers=3 steps=16 nothing was changed') 'a dry run of a patch plans 16 steps and changes nothing' $t
    Check ($t -match 'ROLLING_PLAN 1/16 keep a copy of nginx') 'nginx''s file is copied first' $t
    $order = @('api-1: take it out of nginx', 'api-1: stop the service LexaVaultRollingTest1 gracefully', 'api-1: keep the running jar as <jar>.previous',
        'api-1: start the service LexaVaultRollingTest1, wait until ready', 'api-1: back into nginx', 'api-2: take it out of nginx', 'api-3: back into nginx')
    $at = -1; $inOrder = $true
    foreach ($o in $order) { $next = $t.IndexOf($o); if ($next -le $at) { $inOrder = $false }; $at = $next }
    Check $inOrder 'one server at a time: out of nginx, graceful stop, jar, start and ready, back in; then the next' $t
    Check ($t -match 'server=api-1 service=NOT_INSTALLED \(a real run refuses') 'a server that is not a Windows service is named (a real run refuses it)' $t
    Check ($t -match 'checkApp=NOT_CHECKED \(a real run refuses without LEXAVAULT_SCHEMA_DB_URL') 'without the schema settings, check-app is named as not checked' $t
    Check ((Hashes) -eq $before) 'the dry run changed no file (nginx''s file, jars; no .previous, no copy)'

    # 4. Roll back: needs <jar>.previous on every server.
    $run = Run @('-ServersFile', $serversFile, '-RollBack')
    Check ($run.Code -eq 2 -and $run.Text -match 'server api-1: no <jar>.previous to roll back to') 'a roll back without <jar>.previous is refused' $run.Text
    foreach ($s in $servers) { Set-Content -LiteralPath ($s.jar + '.previous') -Value 'made-up previous' -Encoding ASCII }
    Set-Content -LiteralPath ($servers[1].jar + '.previous') -Value 'another previous' -Encoding ASCII
    $run = Run @('-ServersFile', $serversFile, '-RollBack')
    Check ($run.Code -eq 2 -and $run.Text -match "the servers' <jar>.previous are not the same release \(2 different files\)") 'a roll back is refused when the servers'' <jar>.previous differ (check-app would check one release, the servers would run two)' $run.Text
    Set-Content -LiteralPath ($servers[1].jar + '.previous') -Value 'made-up previous' -Encoding ASCII
    $before = Hashes
    $run = Run @('-ServersFile', $serversFile, '-RollBack')
    Check ($run.Code -eq 0 -and $run.Text -match 'ROLLING_PATCH_DRY_RUN roll back servers=3 steps=16' -and $run.Text -match 'api-2: put <jar>.previous back') 'a roll back puts <jar>.previous back, one server at a time' $run.Text
    Check ((Hashes) -eq $before) 'the roll-back dry run changed nothing'

    # 5. Refusals, before any step is planned.
    $run = Run @('-ServersFile', $serversFile)
    Check ($run.Code -eq 2 -and $run.Text -match 'give -NewJar \(a patch\) or -RollBack') 'neither -NewJar nor -RollBack is refused' $run.Text
    $run = Run @('-ServersFile', $serversFile, '-NewJar', $newJar, '-RollBack')
    Check ($run.Code -eq 2 -and $run.Text -match 'give -NewJar or -RollBack, not both') 'both are refused' $run.Text
    $run = Run @('-ServersFile', $serversFile, '-NewJar', (Join-Path $work 'no-such.jar'))
    Check ($run.Code -eq 2 -and $run.Text -match 'no new jar at -NewJar') 'a missing new jar is refused' $run.Text
    Check ($run.Text -notmatch 'ROLLING_PLAN') 'no step is planned once refused' $run.Text

    $one = Write-Servers @($servers[0])
    $run = Run @('-ServersFile', $one, '-NewJar', $newJar)
    Check ($run.Code -eq 2 -and $run.Text -match 'needs two servers or more') 'one server is refused (stop, patch, start instead)' $run.Text
    $twice = Copy-Server $servers[1]; $twice.name = 'api-9'; $twice.service = 'LexaVaultRollingTest9'; $twice.jar = $servers[0].jar
    $dup = Write-Servers @($servers[0], $servers[1], $twice)
    $run = Run @('-ServersFile', $dup, '-NewJar', $newJar)
    Check ($run.Code -eq 2 -and $run.Text -match 'two servers share one address' -and $run.Text -match 'two servers share one jar') 'two servers with one address or one jar are refused' $run.Text
    $missing = Copy-Server $servers[2]; $missing.address = '127.0.0.1:8089'
    $notInConf = Write-Servers @($servers[0], $servers[1], $missing)
    $run = Run @('-ServersFile', $notInConf, '-NewJar', $newJar)
    Check ($run.Code -eq 2 -and $run.Text -match "server api-3: its address stands on 0 server lines in nginx's file") 'an address not in nginx''s file is refused' $run.Text
    $noService = Copy-Server $servers[2]; $noService.Remove('service')
    $run = Run @('-ServersFile', (Write-Servers @($servers[0], $servers[1], $noService)), '-NewJar', $newJar)
    Check ($run.Code -eq 2 -and $run.Text -match 'server 3 has no service') 'a server without a service is refused' $run.Text
    $serversFile = Write-Servers $servers

    # 6. -Apply here refuses before any change: the services do not exist and no schema database is set.
    $before = Hashes
    $run = Run @('-ServersFile', $serversFile, '-NewJar', $newJar, '-Apply')
    $t = $run.Text
    Check ($run.Code -eq 2 -and $t -match 'server api-1: no Windows service LexaVaultRollingTest1 \(a graceful stop needs one') '-Apply refuses a server that is not a Windows service' $t
    Check ($t -match 'ROLLING_PATCH_REFUSED count=') 'every refusal is listed' $t
    Check ((Hashes) -eq $before -and $t -notmatch 'ROLLING_DONE') '-Apply refused: nothing was changed' $t
    foreach ($i in 1..3) { Check (-not (Get-Service -Name "LexaVaultRollingTest$i" -ErrorAction SilentlyContinue)) "no service LexaVaultRollingTest$i exists" }

    # 7. The jar step run again after a stop part way never loses the jar a roll back needs.
    $swap = Join-Path $work 'swap'; New-Item -ItemType Directory -Path $swap -Force | Out-Null
    $old = Join-Path $swap 'old.bin'; $new = Join-Path $swap 'new.bin'; $jarHere = Join-Path $swap 'api.jar'
    [System.IO.File]::WriteAllText($old, 'release 1'); [System.IO.File]::WriteAllText($new, 'release 2')
    Copy-Item -LiteralPath $old -Destination $jarHere
    $r1 = Invoke-JarSwap $jarHere $new $false
    Check ($r1 -eq 'SWAPPED' -and [System.IO.File]::ReadAllText($jarHere) -eq 'release 2' -and [System.IO.File]::ReadAllText($jarHere + '.previous') -eq 'release 1') 'a patch keeps the running jar as <jar>.previous and copies the new jar in'
    $r2 = Invoke-JarSwap $jarHere $new $false
    Check ($r2 -eq 'ALREADY_NEW' -and [System.IO.File]::ReadAllText($jarHere + '.previous') -eq 'release 1') 'a re-run on a server already on the new jar leaves <jar>.previous as the release before (it used to become the new jar)'
    Check (@(Get-ChildItem -LiteralPath $swap -Filter '*.incoming').Count -eq 0) 'no part-written copy is left behind'
    $b1 = Invoke-JarSwap $jarHere $null $true
    Check ($b1 -eq 'ROLLED_BACK' -and [System.IO.File]::ReadAllText($jarHere) -eq 'release 1' -and [System.IO.File]::ReadAllText($jarHere + '.rolled-back') -eq 'release 2') 'a roll back puts <jar>.previous back and keeps the jar it replaces as <jar>.rolled-back'
    $b2 = Invoke-JarSwap $jarHere $null $true
    Check ($b2 -eq 'ALREADY_ROLLED_BACK' -and [System.IO.File]::ReadAllText($jarHere + '.rolled-back') -eq 'release 2') 'a roll back run again leaves <jar>.rolled-back as the newer release'
    # A copy that does not arrive whole is refused before it takes the file's name (a full disk cuts it short).
    function Copy-Item { param([string]$LiteralPath, [string]$Destination, [switch]$Force)
        [System.IO.File]::WriteAllText($Destination, 'cut sho') }
    $cut = $null; try { Copy-FileWhole $new ($jarHere + '.previous') } catch { $cut = $_.Exception.Message }
    Remove-Item Function:\Copy-Item
    Check ($cut -match 'is not whole' -and [System.IO.File]::ReadAllText($jarHere + '.previous') -eq 'release 1') 'a copy cut short is refused and the file it would replace is left as it was'
    Check (@(Get-ChildItem -LiteralPath $swap -Filter '*.incoming').Count -eq 0) 'the cut copy is removed'
}
finally {
    Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
}

if ($failures -gt 0) { Write-Host "FAILED $failures check(s)" -ForegroundColor Red; exit 1 }
Write-Host 'PASS - rolling patch (dry run, refusals, jar step run again)' -ForegroundColor Green
