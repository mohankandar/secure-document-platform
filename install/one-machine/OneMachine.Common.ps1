# Task 0285: the one-machine kit's own functions (Install-, Test- and Remove-LexaVaultOneMachine.ps1 and the kit's test).
# Nothing here changes anything by itself: each function reads, or returns text for the caller to write. No function
# prints or returns a secret's value: secrets are named by the file that holds them.

$script:OneMachineSecretWords = 'PASSWORD|SECRET|TOKEN|CREDENTIAL|PRIVATE_KEY|APIKEY|API_KEY'

function Get-OneMachineFullPath([string]$path) { return [System.IO.Path]::GetFullPath($path) }
function Test-OneMachineName([string]$text) { return $text -match '^[A-Za-z][A-Za-z0-9_-]{0,39}$' }
function Test-OneMachinePort($port) { return ($port -is [int] -or $port -is [long]) -and $port -ge 1024 -and $port -le 65535 }

# The settings file (one-machine.example.json). Answers the settings and every reason to refuse them; never a value.
function Read-OneMachineSettings([string]$path) {
    $refusals = New-Object System.Collections.Generic.List[string]
    $empty = [pscustomobject]@{ Settings = $null; Refusals = $refusals }
    if (-not $path -or -not (Test-Path -LiteralPath $path -PathType Leaf)) { $refusals.Add('no settings file'); return $empty }
    try { $s = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json }
    catch { $refusals.Add('the settings file is not JSON'); return $empty }

    foreach ($field in 'root', 'package', 'javaHome', 'procrunZip', 'nginxZip') {
        if (-not $s.$field) { $refusals.Add("the settings need $field") }
        elseif (-not [System.IO.Path]::IsPathRooted([string]$s.$field)) { $refusals.Add("$field must be a full path") }
    }
    if ($s.root -and ([string]$s.root -match "[;#']")) { $refusals.Add("root holds ; or # or ' (procrun separates values with them)") }

    $api = @($s.api); $ui = @($s.ui)
    if ($api.Count -lt 2) { $refusals.Add('api: two servers or more (one server: INSTALL.md alone)') }
    if ($ui.Count -lt 1) { $refusals.Add('ui: one server or more') }
    $ports = @{}; $names = @{}
    function Add-Port([string]$who, $port) {
        if (-not (Test-OneMachinePort $port)) { $refusals.Add("$who`: port 1024-65535") ; return }
        if ($ports.ContainsKey([int]$port)) { $refusals.Add("$who`: port $port is also $($ports[[int]$port])") }
        else { $ports[[int]$port] = $who }
    }
    $i = 0
    foreach ($a in $api) {
        $i++
        if (-not (Test-OneMachineName $a.name)) { $refusals.Add("api server $i`: name of letters, digits, - and _") }
        elseif ($names.ContainsKey(([string]$a.name).ToLowerInvariant())) { $refusals.Add("api server $i`: name used twice") }
        else { $names[([string]$a.name).ToLowerInvariant()] = $true }
        if (-not (Test-OneMachineName $a.service)) { $refusals.Add("api server $i`: service of letters, digits, - and _") }
        elseif ($names.ContainsKey(([string]$a.service).ToLowerInvariant())) { $refusals.Add("api server $i`: service name used twice") }
        else { $names[([string]$a.service).ToLowerInvariant()] = $true }
        Add-Port "api server $i" $a.port
    }
    $i = 0
    foreach ($u in $ui) {
        $i++
        if (-not (Test-OneMachineName $u.name)) { $refusals.Add("ui server $i`: name of letters, digits, - and _") }
        Add-Port "ui server $i" $u.port
    }
    if (-not $s.front) { $refusals.Add('the settings need front') }
    else {
        Add-Port 'front' $s.front.port
        if (-not $s.front.serverName -or ([string]$s.front.serverName -notmatch '^[A-Za-z0-9.-]{1,253}$')) { $refusals.Add('front.serverName: a host name') }
        foreach ($f in 'certificate', 'certificateKey') { if (-not $s.front.$f) { $refusals.Add("front.$f`: the file's full path") } }
        # Task 0309b, optional: the CA bundle that signs the senders' client certificates.
        if ($s.front.senderCa -and [string]$s.front.senderCa -match '[";#'']') { $refusals.Add("front.senderCa's path holds `" or ; or # or '") }
    }
    if ($s.reader) {
        Add-Port 'reader' $s.reader.port
        foreach ($f in 'folder', 'python') { if (-not $s.reader.$f) { $refusals.Add("reader.$f`: a full path") } }
        if ([string]$s.reader.arguments -match "[;#']") { $refusals.Add("reader.arguments holds ; or # or '") }
    }

    if (-not $s.database) { $refusals.Add('the settings need database') }
    else {
        # P1-B install (with P1-A S2): a database on another machine is reached over verified TLS, so the address may end in
        # ?sslmode=verify-full or ?sslmode=verify-full&sslrootcert=<the CA's file> (INSTALL.md); one on another machine without it is refused.
        $dbUrl = [string]$s.database.url
        if ($dbUrl -notmatch '^jdbc:postgresql://(?<host>\[[0-9A-Fa-f:]+\]|[A-Za-z0-9.-]+)(:[0-9]{1,5})?/[A-Za-z0-9_]+(?<tls>\?sslmode=verify-full(&sslrootcert=[A-Za-z]:[/\\][A-Za-z0-9 ._/\\-]+)?)?$') {
            $refusals.Add('database.url: jdbc:postgresql://host:port/name, then for a database on another machine ?sslmode=verify-full&sslrootcert=<CA file>')
        } elseif (-not $Matches['tls'] -and @('localhost', '[::1]') -notcontains $Matches['host'].ToLowerInvariant() -and $Matches['host'] -notmatch '^127\.[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}$') {
            $refusals.Add('database.url: a database on another machine needs ?sslmode=verify-full&sslrootcert=<CA file> (INSTALL.md)')
        }
        foreach ($f in 'ownerUser', 'appUser') { if ([string]$s.database.$f -notmatch '^[a-z_][a-z0-9_]{0,62}$') { $refusals.Add("database.$f`: a database user name") } }
        if ($s.database.ownerUser -and $s.database.ownerUser -eq $s.database.appUser) { $refusals.Add('database: the owner and the everyday account must differ (INSTALL.md step 1)') }
        foreach ($f in 'ownerPasswordFile', 'appPasswordFile') { if (-not $s.database.$f) { $refusals.Add("database.$f`: the file that holds it") } }
    }
    if (-not $s.keyService) { $refusals.Add('the settings need keyService') }
    else {
        if ([string]$s.keyService.address -notmatch '^https?://[A-Za-z0-9.\[\]:-]+(:[0-9]{1,5})?/?$') { $refusals.Add('keyService.address: https://host:port') }
        foreach ($f in 'setupTokenFile', 'appSecretIdFile') { if (-not $s.keyService.$f) { $refusals.Add("keyService.$f`: the file that holds it") } }
        if (-not $s.keyService.appRoleId) { $refusals.Add('keyService.appRoleId: LexaVault''s AppRole role id') }
    }
    if (-not $s.setup -or -not $s.setup.licence -or -not $s.setup.signin) { $refusals.Add('setup.licence and setup.signin: the files') }
    if (-not $s.firstEntity -or [string]$s.firstEntity.slot -notmatch '^ENT-[A-Za-z0-9-]{1,60}$' -or -not $s.firstEntity.name) {
        $refusals.Add('firstEntity: slot ENT-... and a name')
    }

    # Extra settings for every API server: never a secret, never one the kit sets itself.
    if ($s.settings) {
        foreach ($p in $s.settings.PSObject.Properties) {
            if ($p.Name -notmatch '^[A-Z][A-Z0-9_]{0,99}$') { $refusals.Add("settings: '$($p.Name)' is not a setting name") }
            elseif ($p.Name -match $script:OneMachineSecretWords) { $refusals.Add("settings: $($p.Name) is a secret (put it in a file, never in the settings)") }
            elseif ((Get-OneMachineKitSettingNames) -contains $p.Name) { $refusals.Add("settings: $($p.Name) is set by the kit") }
        }
    }
    return [pscustomobject]@{ Settings = $s; Refusals = $refusals }
}

# The setting names the kit itself gives each API server (Get-ApiServerSettings).
function Get-OneMachineKitSettingNames {
    return @('SERVER_PORT', 'SECUREDOC_NODE_ID', 'SPRING_DATASOURCE_URL', 'SPRING_DATASOURCE_USERNAME',
        'SECUREDOC_SECURITY_OIDC_ISSUER_URI', 'SECUREDOC_SECURITY_OIDC_AUDIENCE', 'SECUREDOC_SECURITY_OIDC_PROVIDER_ID',
        'SECUREDOC_STORAGE_LOCAL_ROOT_PATH', 'SECUREDOC_WORK_FOLDER', 'PLATFORM_ERASELOG_LOCATION',
        'PLATFORM_CRYPTO_VAULT_ADDRESS', 'PLATFORM_CRYPTO_VAULT_ROLEID', 'PLATFORM_CRYPTO_VAULT_SECRETIDFILE',
        'PLATFORM_TENANT_CONFIG', 'SECUREDOC_LOGGING_CONFIG', 'SECUREDOC_LOG_DIR', 'SECUREDOC_READING_PYTHON_URL',
        'PLATFORM_OUTBOUND_PRIVATE_CA_FILE', 'PLATFORM_OUTBOUND_ALLOW_INTERNAL_ADDRESSES',
        'SECUREDOC_INTAKE_CLIENT_CERTIFICATE_TRUSTED_PROXIES')
}

# The sign-in file: the login system and LexaVault's part of it (setup reads the same file, so they never differ).
function Read-OneMachineSignin([string]$path) {
    $refusals = New-Object System.Collections.Generic.List[string]
    try { $f = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json } catch { $refusals.Add('the sign-in file is not JSON'); return [pscustomobject]@{ Refusals = $refusals } }
    $lv = if ($f.products) { $f.products.LEXAVAULT } else { $null }
    $issuer = if ($f.loginSystem) { [string]$f.loginSystem.issuer } else { '' }
    if ($issuer -notmatch '^https://') { $refusals.Add('the sign-in file''s issuer must be https (a production licence takes no http one)') }
    if (-not $f.loginSystem -or -not $f.loginSystem.providerId) { $refusals.Add('the sign-in file has no loginSystem.providerId') }
    if (-not $lv -or -not $lv.apiAudience -or -not $lv.browserClientId) { $refusals.Add('the sign-in file has no products.LEXAVAULT apiAudience and browserClientId') }
    return [pscustomobject]@{
        Issuer = $issuer; ProviderId = [string]$f.loginSystem.providerId
        Audience = [string]$lv.apiAudience; BrowserClientId = [string]$lv.browserClientId; Refusals = $refusals
    }
}

function Get-OneMachineLayout($s) {
    $root = [string]$s.root
    return [pscustomobject]@{
        Root = $root
        Storage = Join-Path $root 'storage'
        Work = Join-Path $root 'storage\.work'
        EraseLog = Join-Path $root 'erase-log'
        Ui = Join-Path $root 'ui'
        Nginx = Join-Path $root 'nginx'
        NginxConf = Join-Path $root 'nginx\conf\lexavault.conf'
        Service = Join-Path $root 'service'
        Logs = Join-Path $root 'logs'
        TenantConfig = Join-Path $root 'platform-tenant.properties'
        Marker = Join-Path $root 'lexavault-one-machine.txt'
    }
}

function Get-ApiServerFolder($s, $server) { return Join-Path ([string]$s.root) ([string]$server.name) }

# One API server's settings (INSTALL.md step 4, CLUSTER.md section 1) as ordered KEY=VALUE pairs, without any secret.
function Get-ApiServerSettings($s, $server, $signin) {
    $layout = Get-OneMachineLayout $s
    $folder = Get-ApiServerFolder $s $server
    $out = [ordered]@{
        SERVER_PORT = [string]$server.port
        SECUREDOC_NODE_ID = [string]$server.name
        SPRING_DATASOURCE_URL = [string]$s.database.url
        SPRING_DATASOURCE_USERNAME = [string]$s.database.appUser
        SECUREDOC_SECURITY_OIDC_ISSUER_URI = $signin.Issuer
        SECUREDOC_SECURITY_OIDC_AUDIENCE = $signin.Audience
        SECUREDOC_SECURITY_OIDC_PROVIDER_ID = $signin.ProviderId
        SECUREDOC_STORAGE_LOCAL_ROOT_PATH = $layout.Storage
        SECUREDOC_WORK_FOLDER = $layout.Work
        PLATFORM_ERASELOG_LOCATION = $layout.EraseLog
        PLATFORM_CRYPTO_VAULT_ADDRESS = [string]$s.keyService.address
        PLATFORM_CRYPTO_VAULT_ROLEID = [string]$s.keyService.appRoleId
        PLATFORM_CRYPTO_VAULT_SECRETIDFILE = [string]$s.keyService.appSecretIdFile
        PLATFORM_TENANT_CONFIG = 'file:' + ($layout.TenantConfig -replace '\\', '/')
        SECUREDOC_LOGGING_CONFIG = 'classpath:logback-json-rolling.xml'
        SECUREDOC_LOG_DIR = Join-Path $folder 'logs'
    }
    if ($s.reader) { $out['SECUREDOC_READING_PYTHON_URL'] = "http://127.0.0.1:$($s.reader.port)" }
    if ($s.privateCaFile) {
        $out['PLATFORM_OUTBOUND_PRIVATE_CA_FILE'] = [string]$s.privateCaFile
        $out['PLATFORM_OUTBOUND_ALLOW_INTERNAL_ADDRESSES'] = 'true'
    }
    # Task 0309b: with senders' certificates on, the app takes the certificate header from this machine's nginx only.
    if ($s.front -and $s.front.senderCa) { $out['SECUREDOC_INTAKE_CLIENT_CERTIFICATE_TRUSTED_PROXIES'] = '127.0.0.1' }
    if ($s.settings) { foreach ($p in $s.settings.PSObject.Properties) { $out[$p.Name] = [string]$p.Value } }
    return $out
}

function Format-SettingsFile($settings, [string]$about) {
    $lines = @("# $about", '# Made by the one-machine kit (task 0285). No password, token or secret here.')
    foreach ($k in $settings.Keys) { $lines += "$k=$($settings[$k])" }
    return ($lines -join "`r`n") + "`r`n"
}

# The front nginx file: 0273's sample with this machine's ports, the UI sites added, and Windows paths.
function New-OneMachineNginxConf([string]$sample, $s) {
    $refusals = New-Object System.Collections.Generic.List[string]
    $text = $sample -replace "`r`n", "`n"
    $apiLines = (@($s.api) | ForEach-Object { "    server 127.0.0.1:$($_.port) max_fails=2 fail_timeout=10s;" }) -join "`n"
    $uiLines = (@($s.ui) | ForEach-Object { "    server 127.0.0.1:$($_.port) max_fails=2 fail_timeout=10s;" }) -join "`n"
    $edits = @(
        @('(?m)(^    server 127\.0\.0\.1:808[0-9] max_fails=2 fail_timeout=10s;\n)+', ($apiLines + "`n"), 'the API server lines'),
        @('(?m)(^    server 127\.0\.0\.1:518[0-9] max_fails=2 fail_timeout=10s;\n)+', ($uiLines + "`n"), 'the UI server lines'),
        @('(?m)^server \{\n    listen 80;\n(.*\n)*?\}\n\n', '', 'the port 80 server'),
        @('(?m)^    listen 443 ssl;$', "    listen 127.0.0.1:$($s.front.port) ssl;", 'listen 443'),
        @('(?m)^    server_name lexavault\.example\.internal;$', "    server_name $($s.front.serverName);", 'server_name'),
        @('(?m)^    ssl_certificate     \S+;$', ('    ssl_certificate     "' + ($s.front.certificate -replace '\\', '/') + '";'), 'ssl_certificate'),
        @('(?m)^    ssl_certificate_key \S+;$', ('    ssl_certificate_key "' + ($s.front.certificateKey -replace '\\', '/') + '";'), 'ssl_certificate_key'))
    # Task 0309b: senders' client certificates, only when front.senderCa names the CA bundle; otherwise the lines stay off.
    if ($s.front.senderCa) {
        $edits += , @('(?m)^    # ssl_client_certificate \S+;$', ('    ssl_client_certificate "' + ($s.front.senderCa -replace '\\', '/') + '";'), 'ssl_client_certificate')
        $edits += , @('(?m)^    # ssl_verify_client optional;$', '    ssl_verify_client optional;', 'ssl_verify_client')
    }
    foreach ($e in $edits) {
        $m = [regex]::Matches($text, $e[0])
        if ($m.Count -ne 1) { $refusals.Add("the nginx sample changed: $($e[2]) found $($m.Count) times (one needed)"); continue }
        $text = $text.Substring(0, $m[0].Index) + $e[1] + $text.Substring($m[0].Index + $m[0].Length)
    }

    # The UI sites (CLUSTER.md section 2): the package's ui/ folder, index.html for any address that is not a file, and
    # config.json (task 0277) never cached for long.
    $uiRoot = ((Get-OneMachineLayout $s).Ui -replace '\\', '/')
    $sites = @("", "# The UI servers (CLUSTER.md section 2), one site each, on this machine only.")
    foreach ($u in @($s.ui)) {
        $sites += @(
            "server {",
            "    listen 127.0.0.1:$($u.port);",
            "    server_name $($u.name);",
            "    root `"$uiRoot`";",
            "    location = /config.json { add_header Cache-Control `"no-cache`"; }",
            "    location / { try_files `$uri /index.html; }",
            "}")
    }
    $header = "# Made by the one-machine kit (task 0285) from install/cluster/nginx-lexavault.conf (task 0273).`n"
    return [pscustomobject]@{ Text = ($header + $text.TrimEnd("`n") + "`n" + ($sites -join "`n") + "`n") -replace "`n", "`r`n"; Refusals = $refusals }
}

# nginx's main file: only the kit's file in its http block. Paths with forward slashes, as nginx on Windows takes them.
function New-OneMachineNginxMain($s) {
    $layout = Get-OneMachineLayout $s
    $conf = ($layout.NginxConf -replace '\\', '/')
    return (@(
        '# Made by the one-machine kit (task 0285).',
        'worker_processes 1;',
        'events { worker_connections 1024; }',
        'http {',
        '    include mime.types;',
        '    default_type application/octet-stream;',
        '    sendfile on;',
        '    server_tokens off;',
        "    include `"$conf`";",
        '}') -join "`r`n") + "`r`n"
}

# The screens' sign-in settings (task 0277, INSTALL.md): the login system and the screens' public client, nothing else.
function New-OneMachineUiConfig($signin) {
    return ([ordered]@{ oidcIssuer = $signin.Issuer; oidcClientId = $signin.BrowserClientId } | ConvertTo-Json) + "`r`n"
}

# The servers file of the rolling patch (task 0284), so a later release can be put on these servers one at a time.
function New-OneMachineRollingServers($s) {
    $layout = Get-OneMachineLayout $s
    $record = [ordered]@{
        nginx = [ordered]@{ exe = (Join-Path $layout.Nginx 'nginx.exe'); prefix = $layout.Nginx; conf = $layout.NginxConf }
        servers = @(@($s.api) | ForEach-Object {
                [ordered]@{ name = $_.name; address = "127.0.0.1:$($_.port)"; service = $_.service; jar = (Join-Path (Get-ApiServerFolder $s $_) 'lexavault.jar') } })
    }
    return ($record | ConvertTo-Json -Depth 5) + "`r`n"
}

# Is something already listening on this port of this machine?
function Test-PortInUse([int]$port) {
    try {
        $c = Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction Stop
        return @($c).Count -gt 0
    } catch { return $false }
}

# The nginx zip: its SHA-256 must be the one in install\windows-service\downloads.json (taken when the version was
# chosen; nginx.org publishes signatures, not checksums). The record's file name must match too.
function Get-FileSha256([string]$path) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    $stream = [System.IO.File]::OpenRead($path)
    try { return (($sha.ComputeHash($stream) | ForEach-Object { $_.ToString('x2') }) -join '') }
    finally { $stream.Dispose(); $sha.Dispose() }
}

function Test-NginxZip([string]$zip, [string]$downloads) {
    if (-not $zip -or -not (Test-Path -LiteralPath $zip -PathType Leaf)) { return 'MISSING' }
    try { $record = Get-Content -LiteralPath $downloads -Raw | ConvertFrom-Json } catch { return 'NO_DOWNLOADS_RECORD' }
    $nginx = @($record.downloads | Where-Object { $_.name -like 'nginx*' })
    if ($nginx.Count -ne 1) { return 'NO_DOWNLOADS_RECORD' }
    if ([string]$nginx[0].sha256 -notmatch '^[0-9a-f]{64}$') { return 'NO_CHECKSUM_SET' }
    if ([System.IO.Path]::GetFileName($zip) -ne [string]$nginx[0].file) { return 'OTHER_FILE_NAME' }
    if ((Get-FileSha256 $zip) -ne [string]$nginx[0].sha256) { return 'CHECKSUM_DIFFERS' }
    return 'CHECKSUM_MATCHES'
}

# A health answer from one address: UP, or why not. Never throws.
function Get-HealthState([string]$url, [int]$timeoutSec = 5) {
    try {
        $r = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec $timeoutSec
        if ($r.StatusCode -eq 200 -and $r.Content -match '"status"\s*:\s*"UP"') { return 'UP' }
        return "HTTP_$($r.StatusCode)"
    } catch {
        $resp = $_.Exception.Response
        if ($resp -and $resp.StatusCode) { return "HTTP_$([int]$resp.StatusCode)" }
        return 'NO_ANSWER'
    }
}
