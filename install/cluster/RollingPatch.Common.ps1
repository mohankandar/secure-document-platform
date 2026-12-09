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
