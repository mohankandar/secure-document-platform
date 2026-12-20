<#
Task 0285: checks install\one-machine's kit with made-up files only: its settings checks, each API server's settings, the
nginx file made from 0273's sample, the dry run of an install and of a removal (and that -Apply refuses here before any
change), the health check's answers when nothing runs, and the two options added to 0278's service script. Nothing is
installed, started, registered or reloaded; every file is made up, in a temporary folder removed at the end.
#>
param()

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path))
$kit = Join-Path $root 'install\one-machine'
. (Join-Path $kit 'OneMachine.Common.ps1')
. (Join-Path $root 'install\windows-service\LexaVaultService.Common.ps1')
. (Join-Path $root 'install\cluster\RollingPatch.Common.ps1')
$work = Join-Path ([System.IO.Path]::GetTempPath()) ("lexavault-0285-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
$failures = 0
$madeUpSecret = 'made-up-secret-' + [guid]::NewGuid().ToString('N')

function Check([bool]$ok, [string]$what, [string]$output = '') {
    if ($ok) { Write-Host "PASS $what" -ForegroundColor Green }
    else {
        Write-Host "FAIL $what" -ForegroundColor Red; $script:failures++
        if ($output) { Write-Host ($output.TrimEnd() -replace '(?m)^', '    | ') }
    }
}
function Run([string]$script, [string[]]$arguments) {
    $out = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $script @arguments 2>&1 | Out-String
    return [pscustomobject]@{ Text = $out; Code = $LASTEXITCODE }
}
function Hashes() {
    return (Get-ChildItem -LiteralPath $work -Recurse -File | Sort-Object FullName |
        ForEach-Object { $_.FullName + '=' + $_.Length + '=' + $_.LastWriteTimeUtc.Ticks }) -join ';'
}
function Write-Json($object, [string]$path) { [System.IO.File]::WriteAllText($path, ($object | ConvertTo-Json -Depth 8)); return $path }

try {
    New-Item -ItemType Directory -Force -Path $work | Out-Null
    $example = Get-Content -LiteralPath (Join-Path $kit 'one-machine.example.json') -Raw | ConvertFrom-Json

    # 1. The settings checks.
    $r = Read-OneMachineSettings (Join-Path $kit 'one-machine.example.json')
    Check ($r.Refusals.Count -eq 0) 'the example settings pass the checks' ($r.Refusals -join "`n")
    function Bad([scriptblock]$change, [string]$expect, [string]$what) {
        $copy = Get-Content -LiteralPath (Join-Path $kit 'one-machine.example.json') -Raw | ConvertFrom-Json
        & $change $copy
        $path = Write-Json $copy (Join-Path $work 'bad.json')
        $got = (Read-OneMachineSettings $path).Refusals -join "`n"
        Check ($got -match $expect) $what $got
    }
    Bad { param($c) $c.api = @($c.api[0]) } 'two servers or more' 'one API server is refused'
    Bad { param($c) $c.ui[1].port = $c.api[0].port } 'port 18181 is also api server 1' 'a port used twice is refused'
    Bad { param($c) $c.api[1].service = $c.api[0].service } 'service name used twice' 'a service name used twice is refused'
    Bad { param($c) $c.settings | Add-Member -NotePropertyName 'SECUREDOC_AI_API_KEY' -NotePropertyValue 'x' } 'is a secret' 'a secret in the settings is refused'
    Bad { param($c) $c.settings | Add-Member -NotePropertyName 'SERVER_PORT' -NotePropertyValue '1' } 'is set by the kit' 'a setting the kit sets itself is refused'
    Bad { param($c) $c.database.appUser = $c.database.ownerUser } 'must differ' 'one account for owner and everyday is refused'
    Bad { param($c) $c.root = 'C:\Lexa;Vault' } 'root holds' 'a root with ; is refused'
    # P1-B install (with P1-A S2): a database on another machine only over verified TLS; the kit takes that address.
    Bad { param($c) $c.database.url = 'jdbc:postgresql://dbhost:5432/lexavault' } 'another machine needs \?sslmode=verify-full' 'a database on another machine without TLS is refused'
    Bad { param($c) $c.database.url = 'jdbc:postgresql://dbhost:5432/lexavault?sslmode=require' } 'database\.url: jdbc:postgresql' 'sslmode=require (no certificate check) is refused'
    Bad { param($c) $c.database.url = 'jdbc:postgresql://dbhost:5432/lexavault?sslmode=verify-full&password=x' } 'database\.url: jdbc:postgresql' 'anything else after the address is refused'
    foreach ($good in 'jdbc:postgresql://dbhost:5432/lexavault?sslmode=verify-full&sslrootcert=C:/LexaVault/config/db-ca.pem',
            'jdbc:postgresql://dbhost.corp.example:5432/lexavault?sslmode=verify-full', 'jdbc:postgresql://localhost:5432/lexavault',
            'jdbc:postgresql://[::1]:5432/lexavault') {
        $copy = Get-Content -LiteralPath (Join-Path $kit 'one-machine.example.json') -Raw | ConvertFrom-Json
        $copy.database.url = $good
        $got = (Read-OneMachineSettings (Write-Json $copy (Join-Path $work 'good-db.json'))).Refusals -join "`n"
        Check ($got -notmatch 'database\.url') "the kit takes $good" $got
    }
    Bad { param($c) $c.firstEntity.slot = 'slot-1' } 'firstEntity' 'a first entity that is not ENT-... is refused'

    # 2. The sign-in file and each API server's settings.
    $signinPath = Join-Path $work 'signin.json'
    $signinRecord = [ordered]@{ format = 'platform-signin/1'; tenantId = 'TEN-MADE-UP'; mode = 'direct'
        loginSystem = [ordered]@{ type = 'OIDC'; issuer = 'https://localhost:18443/realms/made-up'; providerId = 'made-up-login' }
        products = [ordered]@{ LEXAVAULT = [ordered]@{ browserClientId = 'made-up-web'; apiAudience = 'made-up-api'; roleMappingFile = 'roles.csv' } } }
    Write-Json $signinRecord $signinPath | Out-Null
    $signin = Read-OneMachineSignin $signinPath
    Check ($signin.Refusals.Count -eq 0 -and $signin.Issuer -eq 'https://localhost:18443/realms/made-up') 'the sign-in file gives the issuer, provider, audience and client'
    $http = $signinRecord | ConvertTo-Json -Depth 5 | ConvertFrom-Json; $http.loginSystem.issuer = 'http://localhost:8180/realms/x'
    Check (((Read-OneMachineSignin (Write-Json $http (Join-Path $work 'http.json'))).Refusals -join ' ') -match 'must be https') 'an http issuer is refused (a production licence takes none)'
    $all = @{}
    foreach ($a in @($example.api)) {
        $set = Get-ApiServerSettings $example $a $signin
        $all[$a.name] = $set
        $file = Join-Path $work "$($a.name).env"
        [System.IO.File]::WriteAllText($file, (Format-SettingsFile $set $a.name))
        $check = Read-ServiceSettings $file
        Check ($check.Refusals.Count -eq 0) "$($a.name)'s settings pass the service script's own check (no secret)" ($check.Refusals -join "`n")
        Check ($set.SERVER_PORT -eq [string]$a.port -and $set.SECUREDOC_NODE_ID -eq $a.name) "$($a.name) has its own port and node id"
    }
    Check ($all['api-1'].SECUREDOC_STORAGE_LOCAL_ROOT_PATH -eq $all['api-3'].SECUREDOC_STORAGE_LOCAL_ROOT_PATH -and $all['api-1'].SPRING_DATASOURCE_URL -eq $all['api-2'].SPRING_DATASOURCE_URL) 'the servers share one storage and one database'
    Check ($all['api-1'].SECUREDOC_LOG_DIR -ne $all['api-2'].SECUREDOC_LOG_DIR) 'each server logs to its own folder'
    Check ($all['api-1'].SECUREDOC_SECURITY_OIDC_AUDIENCE -eq 'made-up-api' -and $all['api-1'].SECUREDOC_READING_PYTHON_URL -eq 'http://127.0.0.1:18765') 'the login settings come from the sign-in file; the reading service address from the settings'
    Check ((New-OneMachineUiConfig $signin | ConvertFrom-Json).oidcClientId -eq 'made-up-web') 'config.json holds the issuer and the screens'' client only'

    # 3. nginx's file from 0273's sample.
    $sample = [System.IO.File]::ReadAllText((Join-Path $root 'install\cluster\nginx-lexavault.conf'))
    $n = New-OneMachineNginxConf $sample $example
    Check ($n.Refusals.Count -eq 0) 'the nginx file is made from the sample' ($n.Refusals -join "`n")
    $t = $n.Text
    Check ($t -match 'server 127\.0\.0\.1:18181 max_fails' -and $t -match 'server 127\.0\.0\.1:18183 max_fails' -and $t -notmatch ':8081') 'the API upstream has this machine''s three ports' $t
    Check ($t -match 'listen 127\.0\.0\.1:18443 ssl;' -and $t -notmatch 'listen 80;' -and $t -notmatch 'listen 443') 'the front listens on 127.0.0.1:18443 only' $t
    Check ($t -match 'listen 127\.0\.0\.1:18191;' -and $t -match 'listen 127\.0\.0\.1:18192;' -and $t -match 'try_files \$uri /index\.html') 'two UI sites serve the screens as a single-page app' $t
    Check ($t -match 'location /actuator/ \{\s*return 404;' -and $t -match 'proxy_next_upstream error timeout http_502 http_503;') 'the sample''s closed /actuator/ and its no-repeat rule stay' $t
    foreach ($a in @($example.api)) { Check ((Set-UpstreamServerDown $t "127.0.0.1:$($a.port)" $true).Count -eq 1) "the rolling patch finds $($a.name) on one line (task 0284)" }
    Check ((New-OneMachineNginxConf ($sample -replace 'listen 443 ssl;', 'listen 8443 ssl;') $example).Refusals -join ' ' -match 'listen 443 found 0') 'a changed sample is refused, not guessed'
    # Task 0309b: senders' client certificates. Off unless front.senderCa is given; a header from outside never passes.
    Check ($t -match '(?m)^    # ssl_client_certificate ' -and $t -match '(?m)^    # ssl_verify_client optional;' -and $t -notmatch '(?m)^    ssl_verify_client') 'without front.senderCa nginx asks no sender for a certificate' $t
    Check ($t -match '(?s)location /api/ \{[^}]*proxy_set_header X-Client-Cert "";') 'on /api/ a certificate header sent from outside is cleared' $t
    Check ($t -match '(?s)location ~ \^/api/v1/\(external-intakes\|scanner-intakes\)\(/\|\$\) \{[^}]*proxy_set_header X-Client-Cert \$lexavault_sender_cert;' -and ([regex]::Matches($t, 'X-Client-Cert \$lexavault_sender_cert')).Count -eq 1) 'only the two sender paths pass a certificate on' $t
    Check ($t -match '(?s)map \$ssl_client_verify \$lexavault_sender_cert \{\s*SUCCESS \$ssl_client_escaped_cert;\s*default "";') 'nginx passes on only a certificate it checked itself' $t
    Check (-not (Get-ApiServerSettings $example $example.api[0] $signin).Contains('SECUREDOC_INTAKE_CLIENT_CERTIFICATE_TRUSTED_PROXIES')) 'without front.senderCa the app reads no certificate header'
    $withCa = $example | ConvertTo-Json -Depth 10 | ConvertFrom-Json
    $withCa.front | Add-Member -NotePropertyName senderCa -NotePropertyValue 'C:\LexaVaultCluster\tls\senders-ca.pem'
    $c = New-OneMachineNginxConf $sample $withCa
    Check ($c.Refusals.Count -eq 0 -and $c.Text -match '(?m)^    ssl_client_certificate "C:/LexaVaultCluster/tls/senders-ca\.pem";' -and $c.Text -match '(?m)^    ssl_verify_client optional;') 'with front.senderCa nginx checks senders against that CA bundle' ($c.Refusals -join "`n")
    Check ((Get-ApiServerSettings $withCa $withCa.api[0] $signin).SECUREDOC_INTAKE_CLIENT_CERTIFICATE_TRUSTED_PROXIES -eq '127.0.0.1') 'with front.senderCa the app takes the header from this machine''s nginx only'
    $badCa = $withCa | ConvertTo-Json -Depth 10 | ConvertFrom-Json; $badCa.front.senderCa = 'C:\tls\ca.pem;evil'
    Check (((Read-OneMachineSettings (Write-Json $badCa (Join-Path $work 'bad-ca.json'))).Refusals -join ' ') -match 'front\.senderCa') 'a senderCa path with ; is refused'
    $servers = New-OneMachineRollingServers $example | ConvertFrom-Json
    Check (@($servers.servers).Count -eq 3 -and $servers.servers[1].address -eq '127.0.0.1:18182' -and $servers.servers[1].jar -match 'api-2\\lexavault\.jar$') 'the rolling patch''s servers file lists the three servers, each with its own jar'

    # 4. An install's dry run, with a made-up package and made-up customer files.
    $pkg = Join-Path $work 'package'
    foreach ($d in 'ui', 'install') { New-Item -ItemType Directory -Force -Path (Join-Path $pkg $d) | Out-Null }
    Copy-Item -LiteralPath (Join-Path $root 'install\cluster') -Destination (Join-Path $pkg 'install\cluster') -Recurse
    Copy-Item -LiteralPath (Join-Path $root 'install\windows-service') -Destination (Join-Path $pkg 'install\windows-service') -Recurse
    Copy-Item -LiteralPath (Join-Path $root 'install\product-roles.json') -Destination (Join-Path $pkg 'install\product-roles.json')
    foreach ($f in 'lexavault.jar', 'lexavault-setup.jar', 'VERSION') { Set-Content -LiteralPath (Join-Path $pkg $f) -Value 'made-up' -Encoding ASCII }
    Set-Content -LiteralPath (Join-Path $pkg 'ui\index.html') -Value '<div id="root"></div>' -Encoding ASCII
    $secrets = Join-Path $work 'secrets'; New-Item -ItemType Directory -Force -Path $secrets | Out-Null
    foreach ($f in 'db-owner-password', 'db-app-password', 'vault-setup-token', 'vault-app-secret-id') { Set-Content -LiteralPath (Join-Path $secrets $f) -Value $madeUpSecret -Encoding ASCII }
    foreach ($f in 'front.crt', 'front.key', 'licence.json') { Set-Content -LiteralPath (Join-Path $work $f) -Value 'made-up' -Encoding ASCII }
    $s = Get-Content -LiteralPath (Join-Path $kit 'one-machine.example.json') -Raw | ConvertFrom-Json
    $s.root = Join-Path $work 'cluster'; $s.package = $pkg; $s.javaHome = Join-Path $work 'no-java'
    $s.procrunZip = Join-Path $work 'no-procrun.zip'; $s.nginxZip = Join-Path $work 'nginx-1.28.0.zip'
    $s.front.certificate = Join-Path $work 'front.crt'; $s.front.certificateKey = Join-Path $work 'front.key'
    $s.database.ownerPasswordFile = Join-Path $secrets 'db-owner-password'; $s.database.appPasswordFile = Join-Path $secrets 'db-app-password'
    $s.keyService.setupTokenFile = Join-Path $secrets 'vault-setup-token'; $s.keyService.appSecretIdFile = Join-Path $secrets 'vault-app-secret-id'
    $s.privateCaFile = $null; $s.setup.licence = Join-Path $work 'licence.json'; $s.setup.signin = $signinPath
    $s.reader = $null
    foreach ($a in @($s.api)) { $a.port = [int]$a.port + 30000 - 18000 }      # 30181-30183: not in use on a test machine
    $s.ui[0].port = 30191; $s.ui[1].port = 30192; $s.front.port = 30443
    foreach ($a in @($s.api)) { $a.service = "LexaVaultOneMachineTest$($a.name -replace '-', '')" }
    Set-Content -LiteralPath $s.nginxZip -Value 'made-up' -Encoding ASCII
    $settingsPath = Write-Json $s (Join-Path $work 'one-machine.json')
    $before = Hashes
    $run = Run (Join-Path $kit 'Install-LexaVaultOneMachine.ps1') @('-SettingsFile', $settingsPath)
    $t = $run.Text
    Check ($run.Code -eq 0 -and $t -match 'ONE_MACHINE_DRY_RUN steps=\d+ nothing was changed') 'the dry run plans the install and changes nothing' $t
    Check ($t -match 'MISSING no Java 21' -and $t -match 'nginxZip=NO_CHECKSUM_SET' -and $t -match 'MISSING the procrun zip') 'what is still to download is named (a real run refuses it)' $t
    $order = @('make the folders', 'api-1: its folder', 'the schema step with the owner account', 'setup plan, then setup apply',
        'activate and name the first entity ENT-0001', 'the screens:', 'nginx: the checked zip', 'servers file (task 0284)',
        'api-1: the Windows service', 'api-3: let NT SERVICE', 'nginx: the Windows service LexaVaultNginx', 'start ')
    $at = -1; $inOrder = $true
    foreach ($o in $order) { $next = $t.IndexOf($o); if ($next -le $at) { $inOrder = $false }; $at = $next }
    Check $inOrder 'the steps follow INSTALL.md: folders, servers, schema step, setup, first entity, screens, nginx, services, start' $t
    Check ($t -notmatch [regex]::Escape($madeUpSecret)) 'no secret value is printed' $t
    Check ((Hashes) -eq $before -and -not (Test-Path -LiteralPath $s.root)) 'the dry run made no folder and changed no file'

    Check ($t -match 'database=NOT_CHECKED') 'without Java 21 the database is named as not checked (a real run refuses on the missing Java)' $t

    # 4b. P1-B install must 1: Java 21 itself, read from the Java folder's release file (Java 17 used to pass).
    function Java-Folder([string]$name, [string]$release) {
        $d = Join-Path $work $name; New-Item -ItemType Directory -Force -Path (Join-Path $d 'bin\server') | Out-Null
        foreach ($f in 'bin\java.exe', 'bin\server\jvm.dll') { Set-Content -LiteralPath (Join-Path $d $f) -Value 'made-up' -Encoding ASCII }
        if ($release) { Set-Content -LiteralPath (Join-Path $d 'release') -Value $release -Encoding ASCII }
        return $d
    }
    Check ((Test-JavaVersion (Java-Folder 'jdk21' 'JAVA_VERSION="21.0.5"')) -eq 'JAVA_21') 'Java 21 is read from its release file'
    Check ((Test-JavaVersion (Java-Folder 'jdk17' "IMPLEMENTOR=`"x`"`r`nJAVA_VERSION=`"17.0.2`"")) -eq 'JAVA_17') 'Java 17 is told apart'
    Check ((Test-JavaVersion (Java-Folder 'jdk8' 'JAVA_VERSION="1.8.0_392"')) -eq 'JAVA_8') 'Java 8 (1.8) is told apart'
    Check ((Test-JavaVersion (Java-Folder 'jdk-norelease' $null)) -eq 'NO_RELEASE_FILE') 'a Java folder without its release file is not taken as Java 21'
    Check ((Test-JavaVersion (Java-Folder 'jdk-odd' 'JAVA_VERSION=unknown')) -eq 'VERSION_UNREADABLE') 'an unreadable version is not taken as Java 21'
    $s17 = $s | ConvertTo-Json -Depth 10 | ConvertFrom-Json; $s17.javaHome = Join-Path $work 'jdk17'
    $s17Path = Write-Json $s17 (Join-Path $work 'one-machine-java17.json')
    $before = Hashes   # the made-up Java folders are new files of the test; from here nothing may change
    $run = Run (Join-Path $kit 'Install-LexaVaultOneMachine.ps1') @('-SettingsFile', $s17Path)
    Check ($run.Code -eq 2 -and $run.Text -match 'ONE_MACHINE_CHECK java=JAVA_17' -and $run.Text -match 'javaHome is not Java 21 \(JAVA_17') 'a Java 17 folder is refused at pre-flight, before any step' $run.Text
    Check ((Hashes) -eq $before -and -not (Test-Path -LiteralPath $s.root)) 'refused for Java 17: nothing was changed'

    # 5. Refusals, before any step.
    $run = Run (Join-Path $kit 'Install-LexaVaultOneMachine.ps1') @('-SettingsFile', $settingsPath, '-Apply')
    Check ($run.Code -eq 2 -and $run.Text -match 'ONE_MACHINE_REFUSED count=' -and $run.Text -notmatch 'ONE_MACHINE_DONE') '-Apply here refuses before any change (no Java, no checked zips)' $run.Text
    Check ((Hashes) -eq $before -and -not (Test-Path -LiteralPath $s.root)) '-Apply refused: nothing was changed'
    New-Item -ItemType Directory -Force -Path $s.root | Out-Null; Set-Content -LiteralPath (Join-Path $s.root 'other.txt') -Value 'x'
    $run = Run (Join-Path $kit 'Install-LexaVaultOneMachine.ps1') @('-SettingsFile', $settingsPath)
    Check ($run.Code -eq 2 -and $run.Text -match 'root is not empty and was not made by this kit') 'a root holding other files is refused' $run.Text
    Remove-Item -LiteralPath $s.root -Recurse -Force
    Remove-Item -LiteralPath (Join-Path $pkg 'lexavault-setup.jar')
    $run = Run (Join-Path $kit 'Install-LexaVaultOneMachine.ps1') @('-SettingsFile', $settingsPath)
    Check ($run.Code -eq 2 -and $run.Text -match 'the package has no lexavault-setup.jar') 'a package without the setup jar is refused' $run.Text
    Set-Content -LiteralPath (Join-Path $pkg 'lexavault-setup.jar') -Value 'made-up' -Encoding ASCII
    # Task C1 (R4/R6): a reading service without the proven engine is refused.
    $s.reader = [pscustomobject]@{ folder = $pkg; python = (Join-Path $work 'python.exe'); port = 30765; arguments = '--max-reads 2' }
    $readerPath = Write-Json $s (Join-Path $work 'one-machine-reader.json')
    $run = Run (Join-Path $kit 'Install-LexaVaultOneMachine.ps1') @('-SettingsFile', $readerPath)
    Check ($run.Code -eq 2 -and $run.Text -match 'reader.arguments must say --engine doctr') 'a reading service without --engine doctr is refused (task C1)' $run.Text
    $s.reader = $null
    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 30182); $listener.Start()
    try {
        $run = Run (Join-Path $kit 'Install-LexaVaultOneMachine.ps1') @('-SettingsFile', $settingsPath)
        Check ($run.Code -eq 2 -and $run.Text -match 'port 30182 is in use') 'a port in use is refused' $run.Text
    } finally { $listener.Stop() }

    # 6. Removal: refused without the kit's mark, planned with it; the database and the documents stay.
    $run = Run (Join-Path $kit 'Remove-LexaVaultOneMachine.ps1') @('-SettingsFile', $settingsPath)
    Check ($run.Code -eq 2 -and $run.Text -match 'root has no mark of this kit') 'removal refuses a root the kit did not make' $run.Text
    New-Item -ItemType Directory -Force -Path $s.root | Out-Null
    Set-Content -LiteralPath (Get-OneMachineLayout $s).Marker -Value 'made-up mark' -Encoding ASCII
    $before = Hashes
    $run = Run (Join-Path $kit 'Remove-LexaVaultOneMachine.ps1') @('-SettingsFile', $settingsPath)
    $t = $run.Text
    Check ($run.Code -eq 0 -and $t -match 'ONE_MACHINE_REMOVE_DRY_RUN' -and $t -match 'storage and erase log stay' -and $t -match 'REMOVE_KEEPS the database') 'a removal''s dry run keeps the documents, the database and the keys' $t
    Check ((Hashes) -eq $before) 'the removal''s dry run changed nothing'
    $run = Run (Join-Path $kit 'Remove-LexaVaultOneMachine.ps1') @('-SettingsFile', $settingsPath, '-RemoveDocuments')
    Check ($run.Text -match 'api-1, api-2, api-3, ui, nginx, logs, \.work, storage, erase-log') '-RemoveDocuments also names storage and the erase log' $run.Text

    # 7. The health check when nothing runs: every part fails, and says so.
    $run = Run (Join-Path $kit 'Test-LexaVaultOneMachine.ps1') @('-SettingsFile', $settingsPath)
    $t = $run.Text
    Check ($run.Code -eq 1 -and $t -match 'HEALTH_FAIL service LexaVaultOneMachineTestapi1: NOT_INSTALLED' -and $t -match 'HEALTH_FAIL api-2 readiness \(127\.0\.0\.1:30182\): NO_ANSWER' -and $t -match 'HEALTH_FAILED') 'the health check fails, part by part, when nothing runs' $t

    # 8. 0278's service script: its own display name and Java options (its dry run).
    $svc = Join-Path $work 'svc'
    New-Item -ItemType Directory -Force -Path (Join-Path $svc 'config') | Out-Null
    Set-Content -LiteralPath (Join-Path $svc 'lexavault.jar') -Value 'made-up' -Encoding ASCII
    [System.IO.File]::WriteAllText((Join-Path $svc 'config\service-settings.env'), (Format-SettingsFile $all['api-2'] 'api-2'))
    # Without its closing \: through powershell -File, "C:\...\jdk\" would swallow the closing quote (and the arguments after it).
    $javaHome = if ($env:JAVA_HOME) { $env:JAVA_HOME.TrimEnd('\') } else { '' }
    $run = Run (Join-Path $root 'install\windows-service\Install-LexaVaultService.ps1') @('-InstallFolder', $svc, '-JavaHome', $javaHome,
        '-ServiceName', 'LexaVaultOneMachineTestSvc', '-DisplayName', 'LexaVault api-2', '-JvmOption', '-Djavax.net.ssl.trustStore=C:\made\up\trust.jks', '-WhatIf')
    $t = $run.Text
    if ($javaHome) {
        Check ($t -match '--DisplayName "LexaVault api-2"' -and $t -match '\+\+JvmOptions -Djavax\.net\.ssl\.trustStore=C:\\made\\up\\trust\.jks') 'the service script registers its own display name and the Java option' $t
    } else { Check $false 'JAVA_HOME is set for the service script''s dry run' }
    $run = Run (Join-Path $root 'install\windows-service\Install-LexaVaultService.ps1') @('-InstallFolder', $svc, '-JavaHome', $javaHome,
        '-ServiceName', 'LexaVaultOneMachineTestSvc', '-JvmOption', '-Dx.password=1', '-WhatIf')
    Check ($run.Code -eq 2 -and $run.Text -match 'may not hold a password') 'a Java option with a password is refused' $run.Text
    $run = Run (Join-Path $root 'install\windows-service\Install-LexaVaultService.ps1') @('-InstallFolder', $svc, '-JavaHome', $javaHome,
        '-ServiceName', 'LexaVaultOneMachineTestSvc2', '-WhatIf')
    Check ($run.Text -match '--DisplayName "LexaVault \(LexaVaultOneMachineTestSvc2\)"') 'another service name gets its own display name by default' $run.Text
    foreach ($n in 'LexaVaultOneMachineTestSvc', 'LexaVaultOneMachineTestSvc2', 'LexaVaultOneMachineTestapi1', 'LexaVaultNginx') {
        Check (-not (Get-Service -Name $n -ErrorAction SilentlyContinue)) "no service $n exists"
    }
}
finally {
    Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
}

if ($failures -gt 0) { Write-Host "FAILED $failures check(s)" -ForegroundColor Red; exit 1 }
Write-Host 'PASS - one-machine kit (made-up files, dry runs and refusals)' -ForegroundColor Green
