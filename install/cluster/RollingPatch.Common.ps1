# Task 0284: the rolling patch's own functions (Invoke-LexaVaultRollingPatch.ps1 and its dry-run test). Nothing here
# changes anything by itself: each function reads, or returns new text for the caller to write.

# One server's line in nginx's upstream with `down` added or taken away. The address must stand on exactly one server line
# that is not a comment; anything else is refused (Count says how many lines matched). Other lines are left as they are.
# A server written after `{` or `;` on the same line counts too (`upstream b { server ...; }`), unless a `#` comes first.
function Set-UpstreamServerDown([string]$text, [string]$address, [bool]$down) {
    $pattern = '(?m)(?<=^|^[^#\r\n]*[{;])(?<lead>[ \t]*server[ \t]+' + [regex]::Escape($address) + ')(?<rest>(?:[ \t][^;\r\n]*)?);'
    $found = [regex]::Matches($text, $pattern)
    if ($found.Count -ne 1) { return [pscustomobject]@{ Text = $text; Count = $found.Count; Changed = $false } }
    $m = $found[0]
    $rest = $m.Groups['rest'].Value
    $isDown = $rest -match '(^|[ \t])down([ \t]|$)'
    if ($down -eq $isDown) { return [pscustomobject]@{ Text = $text; Count = 1; Changed = $false } }
    $newRest = if ($down) { $rest + ' down' } else { ($rest -replace '[ \t]+down(?=[ \t]|$)', '') }
    $line = $m.Groups['lead'].Value + $newRest + ';'
    $newText = $text.Substring(0, $m.Index) + $line + $text.Substring($m.Index + $m.Length)
    return [pscustomobject]@{ Text = $newText; Count = 1; Changed = $true }
}

# The servers file (servers.example.json): nginx's program and folder, and each API server's name, address, Windows
# service and jar. Returns the servers and every reason to refuse; values are never printed, only names.
function Read-RollingServers([string]$path) {
    $refusals = New-Object System.Collections.Generic.List[string]
    $empty = [pscustomobject]@{ Nginx = $null; Servers = @(); Refusals = $refusals }
    if (-not $path -or -not (Test-Path -LiteralPath $path -PathType Leaf)) { $refusals.Add('no servers file'); return $empty }
    try { $record = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json }
    catch { $refusals.Add('the servers file is not JSON'); return $empty }
    if (-not $record.nginx -or -not $record.nginx.exe -or -not $record.nginx.conf) {
        $refusals.Add('the servers file needs nginx.exe and nginx.conf')
    }
    $servers = @($record.servers)
    if ($servers.Count -lt 2) { $refusals.Add('a rolling patch needs two servers or more (one server: stop, patch, start)') }
    $seen = @{}
    $i = 0
    foreach ($s in $servers) {
        $i++
        foreach ($field in 'name', 'address', 'service', 'jar') {
            if (-not $s.$field) { $refusals.Add("server $i has no $field") }
        }
        if ($s.name -and $s.name -notmatch '^[A-Za-z0-9_-]{1,40}$') { $refusals.Add("server $i's name: letters, digits, - and _ only") }
        if ($s.address -and $s.address -notmatch '^[A-Za-z0-9.-]+:[0-9]{1,5}$') { $refusals.Add("server $i's address: host:port") }
        if ($s.service -and $s.service -notmatch '^[A-Za-z][A-Za-z0-9_-]{0,79}$') { $refusals.Add("server $i's service: a Windows service name") }
        foreach ($field in 'name', 'address', 'service', 'jar') {
            if (-not $s.$field) { continue }
            $key = "$field=" + ([string]$s.$field).ToLowerInvariant()
            if ($seen.ContainsKey($key)) { $refusals.Add("two servers share one $field") } else { $seen[$key] = $true }
        }
    }
    return [pscustomobject]@{ Nginx = $record.nginx; Servers = $servers; Refusals = $refusals }
}

# A server's readiness, asked of the server itself (CLUSTER.md: nginx does not pass /actuator/ on).
function Test-ServerReady([string]$address) {
    try {
        $answer = Invoke-WebRequest -Uri "http://$address/actuator/health/readiness" -UseBasicParsing -TimeoutSec 5
        return $answer.StatusCode -eq 200 -and $answer.Content -match '"status"\s*:\s*"UP"'
    } catch { return $false }
}

# P1-B install must 4: one server's jar step, safe to run again after a stop part way. A patch leaves a server that
# already runs the new jar as it is, so a re-run never copies the new jar over <jar>.previous (the jar a roll back puts
# back); a roll back leaves a server already on <jar>.previous as it is. Every copy goes to <file>.incoming first, is
# checked whole by its SHA-256 (a full disk cuts a copy short) and only then takes the file's name, so neither the jar
# nor <jar>.previous is ever left part-written. Returns SWAPPED, ALREADY_NEW, ROLLED_BACK or ALREADY_ROLLED_BACK.
function Get-FileSha256([string]$path) { return (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash }

function Copy-FileWhole([string]$from, [string]$to) {
    $want = Get-FileSha256 $from
    $incoming = $to + '.incoming'
    try {
        Copy-Item -LiteralPath $from -Destination $incoming -Force
        if ((Get-FileSha256 $incoming) -ne $want) {
            throw "the copy to $(Split-Path -Leaf $to) is not whole (a full disk?); $(Split-Path -Leaf $to) is left as it was"
        }
        Move-Item -LiteralPath $incoming -Destination $to -Force
    } finally {
        if (Test-Path -LiteralPath $incoming) { Remove-Item -LiteralPath $incoming -Force }
    }
}

function Invoke-JarSwap([string]$jar, [string]$newJar, [bool]$rollBack) {
    $previous = $jar + '.previous'
    if ($rollBack) {
        if ((Get-FileSha256 $jar) -eq (Get-FileSha256 $previous)) { return 'ALREADY_ROLLED_BACK' }
        Copy-FileWhole $jar ($jar + '.rolled-back')
        Copy-FileWhole $previous $jar
        return 'ROLLED_BACK'
    }
    if ((Get-FileSha256 $jar) -eq (Get-FileSha256 $newJar)) { return 'ALREADY_NEW' }
    Copy-FileWhole $jar $previous
    Copy-FileWhole $newJar $jar
    return 'SWAPPED'
}
