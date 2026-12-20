<#
.SYNOPSIS
    Task 0285: installs LexaVault on one Windows machine as a small cluster, in a customer's shape: three API servers and
    the reading service as Windows services, two UI sites and the front, all behind nginx (docs/install/ONE-MACHINE.md).
.DESCRIPTION
    A dry run unless -Apply is given: it checks everything and prints every step, changing nothing.

    It uses the package's own installer pieces, as a customer would, and no development shortcut:
      - the schema step (owner account), setup (licence, sign-in file, customer keys in the key service) and the first
        entity, from INSTALL.md steps 2 and 3;
      - each API server as a Windows service through install\windows-service\Install-LexaVaultService.ps1 (task 0278),
        on its own port, with its own folder and jar (so install\cluster's rolling patch, task 0284, works on them);
      - nginx from install\cluster\nginx-lexavault.conf (task 0273) with this machine's ports, plus the UI sites with
        the screens' config.json (task 0277); nginx runs as a Windows service too.
    It needs what a customer brings: the database with its two accounts, the key service, the login system on https,
    the licence and the sign-in file (INSTALL.md "What you need"). It never creates those.

    Every check is made before the first change. Secrets are only ever named by their file: the kit reads a secret
    file only to hand its value to a child process's environment (or to the service's config\application.properties,
    as task 0278 does), and never prints it. Stops at the first step that fails, and says which.
.EXAMPLE
    .\Install-LexaVaultOneMachine.ps1 -SettingsFile .\one-machine.json
    .\Install-LexaVaultOneMachine.ps1 -SettingsFile .\one-machine.json -Apply
#>
param(
    [Parameter(Mandatory = $true)][string]$SettingsFile,
    [switch]$Apply,
    # The JVM trust store (JKS, read without a password) with the login system's certificate authority, for every Java
    # process of the kit: the token check reads the login system with Java's own trust (finding 1 of report 0282).
    [string]$TrustStore,
    # Start nothing at the end (the services are installed, set to start with Windows).
    [switch]$NoStart,
    [int]$ReadyTimeoutSeconds = 240
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'OneMachine.Common.ps1')
$dryRun = -not $Apply
$refusals = New-Object System.Collections.Generic.List[string]
function Refuse([string]$why) { $refusals.Add($why) }
function Note([string]$what) { Write-Output "ONE_MACHINE_CHECK $what" }
# What the customer brings or downloads: a dry run names what is missing; a real run refuses it.
function Need([string]$why) { if ($dryRun) { Note "MISSING $why (a real run refuses)" } else { Refuse $why } }
function Test-File([string]$path) { return $path -and (Test-Path -LiteralPath $path -PathType Leaf) }

# ---- Checks: all of them, before any change ----
$read = Read-OneMachineSettings $SettingsFile
foreach ($why in $read.Refusals) { Refuse $why }
$s = $read.Settings
if (-not $s) {
    foreach ($why in $refusals) { Write-Output "ONE_MACHINE_REFUSED $why" }
    Write-Output "ONE_MACHINE_REFUSED count=$($refusals.Count) nothing was changed"
    exit 2
}
$layout = Get-OneMachineLayout $s
$package = [string]$s.package
$serviceScripts = Join-Path $package 'install\windows-service'

# The package: what a customer receives (INSTALL.md "What you need").
foreach ($f in 'lexavault.jar', 'lexavault-setup.jar', 'VERSION', 'ui\index.html', 'install\product-roles.json',
    'install\cluster\nginx-lexavault.conf', 'install\windows-service\Install-LexaVaultService.ps1',
    'install\windows-service\LexaVaultService.Common.ps1', 'install\windows-service\downloads.json') {
    if (-not (Test-File (Join-Path $package $f))) { Refuse "the package has no $f" }
}
if (Test-Path -LiteralPath (Join-Path $package 'ui\config.json')) { Note 'package ui\config.json is there: the kit writes its own in the UI folder' }

# Java 21, procrun, nginx.
$java = Join-Path ([string]$s.javaHome) 'bin\java.exe'
$javaThere = (Test-File $java) -and (Test-File (Join-Path ([string]$s.javaHome) 'bin\server\jvm.dll'))
if (-not $javaThere) { Need 'no Java 21 at javaHome (bin\java.exe and bin\server\jvm.dll)' }
if (Test-File (Join-Path $serviceScripts 'LexaVaultService.Common.ps1')) {
    . (Join-Path $serviceScripts 'LexaVaultService.Common.ps1')
    # P1-B install must 1: Java 21 itself, not only a java.exe (Java 17 used to pass here and fail later).
    if ($javaThere) {
        $javaVersion = Test-JavaVersion ([string]$s.javaHome)
        Note "java=$javaVersion"
        if ($javaVersion -ne 'JAVA_21') { Refuse "javaHome is not Java 21 ($javaVersion; LexaVault runs on Java 21 only)" }
    }
    $zipState = Test-ProcrunZip ([string]$s.procrunZip) (Get-ProcrunSha512 (Join-Path $serviceScripts 'downloads.json'))
    Note "procrunZip=$zipState"
    if ($zipState -ne 'CHECKSUM_MATCHES') { Need "the procrun zip $zipState (INSTALL.md, Windows service, step 1)" }
}
$nginxState = Test-NginxZip ([string]$s.nginxZip) (Join-Path $serviceScripts 'downloads.json')
Note "nginxZip=$nginxState"
if ($nginxState -ne 'CHECKSUM_MATCHES') { Need "the nginx zip $nginxState (ONE-MACHINE.md, what you need)" }

# What the customer brings: licence, sign-in file, secret files, certificates. Only their presence is checked here.
$signin = $null
if (-not (Test-File ([string]$s.setup.licence))) { Need 'no licence file (setup.licence)' }
if (-not (Test-File ([string]$s.setup.signin))) {
    Need 'no sign-in file (setup.signin)'
    # A dry run still shows every server's settings, with the sign-in file's values named.
    $signin = [pscustomobject]@{ Issuer = 'https://from-the-sign-in-file'; ProviderId = 'from-the-sign-in-file'
        Audience = 'from-the-sign-in-file'; BrowserClientId = 'from-the-sign-in-file'; Refusals = @() }
} else {
    $signin = Read-OneMachineSignin ([string]$s.setup.signin)
    foreach ($why in $signin.Refusals) { Refuse $why }
}
foreach ($pair in @(@('database.ownerPasswordFile', $s.database.ownerPasswordFile), @('database.appPasswordFile', $s.database.appPasswordFile),
        @('keyService.setupTokenFile', $s.keyService.setupTokenFile), @('keyService.appSecretIdFile', $s.keyService.appSecretIdFile),
        @('front.certificate', $s.front.certificate), @('front.certificateKey', $s.front.certificateKey))) {
    if (-not (Test-File ([string]$pair[1]))) { Need "no file at $($pair[0])" }
}
if ($s.privateCaFile -and -not (Test-File ([string]$s.privateCaFile))) { Need 'no file at privateCaFile' }
if ($s.front.senderCa -and -not (Test-File ([string]$s.front.senderCa))) { Need 'no file at front.senderCa' }
if ($TrustStore -and -not (Test-File $TrustStore)) { Need 'no file at -TrustStore' }
if ($TrustStore -and [string]$TrustStore -match "[;#']") { Refuse "-TrustStore's path holds ; or # or '" }
if ($s.privateCaFile -and -not $TrustStore) { Note 'trustStore=NOT_GIVEN (a login system with a private certificate authority also needs -TrustStore: finding 1 of report 0282)' }
if ($s.reader) {
    if (-not (Test-File (Join-Path ([string]$s.reader.folder) 'reading_service.py'))) { Need 'no reading_service.py in reader.folder' }
    if (-not (Test-File ([string]$s.reader.python))) { Need 'no python.exe at reader.python' }
    elseif ([string]$s.reader.python -match '\\WindowsApps\\') { Refuse 'reader.python is the Microsoft Store stub (READING-SERVICE.md)' }
    # Task C1 (R4/R6): the engine every proof ran with; LexaVault refuses pages read by another one.
    if ([string]$s.reader.arguments -notmatch '(^|\s)--engine\s+doctr(\s|$)') { Refuse 'reader.arguments must say --engine doctr (READING-SERVICE.md section 5)' }
}

# This machine: the root is new (or the kit's own from a run that stopped), the ports are free, the services are not there.
if (Test-Path -LiteralPath $layout.Root) {
    $entries = @(Get-ChildItem -LiteralPath $layout.Root -Force -ErrorAction SilentlyContinue)
    $packageInside = (Get-OneMachineFullPath $package).StartsWith((Get-OneMachineFullPath $layout.Root).TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)
    $others = @($entries | Where-Object { -not ($packageInside -and (Get-OneMachineFullPath $_.FullName) -eq (Get-OneMachineFullPath $package)) -and @('tls', 'secrets', 'customer', 'config') -notcontains $_.Name })
    if ($others.Count -gt 0 -and -not (Test-File $layout.Marker)) { Refuse 'root is not empty and was not made by this kit (choose a new folder)' }
    if (Test-File $layout.Marker) { Refuse 'root holds an install of this kit: remove it first (Remove-LexaVaultOneMachine.ps1)' }
}
$ports = @(@($s.api) | ForEach-Object { [int]$_.port }) + @(@($s.ui) | ForEach-Object { [int]$_.port }) + @([int]$s.front.port)
if ($s.reader) { $ports += [int]$s.reader.port }
foreach ($p in $ports) { if (Test-PortInUse $p) { Refuse "port $p is in use on this machine" } }
$services = @(@($s.api) | ForEach-Object { [string]$_.service }) + @('LexaVaultNginx')
if ($s.reader) { $services += 'LexaVaultReader' }
foreach ($name in $services) {
    if (Get-Service -Name $name -ErrorAction SilentlyContinue) {
        if ($dryRun) { Note "service=$name EXISTS (a real install refuses)" } else { Refuse "the service $name exists" }
    }
}
if (-not $dryRun) {
    $admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
    if (-not $admin) { Refuse 'run this as an administrator' }
}

# What the kit will write: the nginx files, each server's settings (checked as the service script checks them).
$nginx = $null
if (Test-File (Join-Path $package 'install\cluster\nginx-lexavault.conf')) {
    $nginx = New-OneMachineNginxConf ([System.IO.File]::ReadAllText((Join-Path $package 'install\cluster\nginx-lexavault.conf'))) $s
    foreach ($why in $nginx.Refusals) { Refuse $why }
}
$serverSettings = @{}
if ($signin -and $signin.Refusals.Count -eq 0) {
    foreach ($a in @($s.api)) {
        $settings = Get-ApiServerSettings $s $a $signin
        $serverSettings[[string]$a.name] = $settings
        if (Get-Command Read-ServiceSettings -ErrorAction SilentlyContinue) {
            $tmp = [System.IO.Path]::GetTempFileName()
            try {
                [System.IO.File]::WriteAllText($tmp, (Format-SettingsFile $settings 'check'))
                foreach ($why in (Read-ServiceSettings $tmp).Refusals) { Refuse "server $($a.name)'s settings: $why" }
            } finally { Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue }
        }
    }
}

# P1-B install must 2: the database, reached and PostgreSQL 16, before anything is written (it used to be reached
# first at the schema step, after the folders and jars). The package's own check-db, as the owner account; it reads
# one setting and changes nothing. Only its result line is shown.
$packageJar = Join-Path $package 'lexavault.jar'
if ($javaVersion -eq 'JAVA_21' -and (Test-File $packageJar) -and (Test-File ([string]$s.database.ownerPasswordFile)) -and $s.database.url) {
    $dbVars = @{ LEXAVAULT_SCHEMA_DB_URL = [string]$s.database.url; LEXAVAULT_SCHEMA_DB_USER = [string]$s.database.ownerUser
        LEXAVAULT_SCHEMA_DB_PASSWORD = ([System.IO.File]::ReadAllText([string]$s.database.ownerPasswordFile)).Trim() }
    $dbSaved = @{}
    foreach ($k in $dbVars.Keys) { $dbSaved[$k] = [Environment]::GetEnvironmentVariable($k); [Environment]::SetEnvironmentVariable($k, $dbVars[$k]) }
    $dbErrors = $ErrorActionPreference; $ErrorActionPreference = 'Continue' # its refusal comes on stderr: read, not thrown
    try {
        $dbTrust = @(); if ($TrustStore) { $dbTrust = @("-Djavax.net.ssl.trustStore=$TrustStore", '-Djavax.net.ssl.trustStoreType=JKS') }
        $dbLines = & $java @($dbTrust + @('-cp', $packageJar, '-Dloader.main=com.securedoc.install.SchemaStep',
            'org.springframework.boot.loader.launch.PropertiesLauncher', 'check-db')) 2>&1 | ForEach-Object { "$_" }
        $dbCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $dbErrors
        foreach ($k in $dbSaved.Keys) { [Environment]::SetEnvironmentVariable($k, $dbSaved[$k]) }
    }
    $dbVerdict = @($dbLines | ForEach-Object { "$_" } | Where-Object { $_ -match '^(SCHEMA_DB_CHECK |DB_[A-Z_]+: )' }) | Select-Object -First 1
    Note "database=$(if ($dbCode -eq 0) { 'POSTGRESQL_16' } else { "REFUSED exit=$dbCode" }) $dbVerdict"
    if ($dbCode -ne 0) { Need "the database: $dbVerdict (INSTALL.md: PostgreSQL 16, reached with the owner account)" }
} else {
    Note 'database=NOT_CHECKED (needs Java 21, the package jar and the owner password file)'
}

if ($refusals.Count -gt 0) {
    foreach ($why in $refusals) { Write-Output "ONE_MACHINE_REFUSED $why" }
    Write-Output "ONE_MACHINE_REFUSED count=$($refusals.Count) nothing was changed"
    exit 2
}

# ---- The steps ----
$steps = New-Object System.Collections.Generic.List[object]
# A step's own values (a loop's server) are given in its third argument and set as variables when it runs. Not
# GetNewClosure: a closure runs in a module of its own and cannot see this script's functions (Grant, Invoke-JavaStep).
function Step([string]$text, [scriptblock]$action, [hashtable]$with = @{}) { $steps.Add([pscustomobject]@{ Text = $text; Action = $action; With = $with }) }
function Invoke-Step($step) { & { foreach ($k in $step.With.Keys) { Set-Variable -Name $k -Value $step.With[$k] }; & $step.Action } }
$jvmTrust = @(); if ($TrustStore) { $jvmTrust = @("-Djavax.net.ssl.trustStore=$TrustStore", '-Djavax.net.ssl.trustStoreType=JKS') }
$api1 = @($s.api)[0]
$api1Folder = Get-ApiServerFolder $s $api1

# A Java run of the package's own commands. Secrets come from their files into the child's environment only.
function Invoke-JavaStep([string[]]$arguments, [hashtable]$plain, [hashtable]$fromFiles, [string]$why) {
    $saved = @{}
    $all = @{}; foreach ($k in $plain.Keys) { $all[$k] = $plain[$k] }
    foreach ($k in $fromFiles.Keys) { $all[$k] = ([System.IO.File]::ReadAllText($fromFiles[$k])).Trim() }
    foreach ($k in $all.Keys) { $saved[$k] = [Environment]::GetEnvironmentVariable($k); [Environment]::SetEnvironmentVariable($k, $all[$k]) }
    try {
        $out = & $java @($jvmTrust + $arguments) 2>&1 | ForEach-Object { "$_" }
        $code = $LASTEXITCODE
    } finally {
        foreach ($k in $saved.Keys) { [Environment]::SetEnvironmentVariable($k, $saved[$k]) }
    }
    # Only the commands' own result lines are shown: codes and counts, never a value.
    $out | Where-Object { $_ -match '^(SCHEMA_|SETUP_|ACTIVATED|UNCHANGED|APP_SCHEMA_|ENTITY_|LICENCE_|Expand step|PLAN|APPLY)' } | ForEach-Object { Write-Output "    | $_" }
    if ($code -ne 0) { throw "$why ended with exit code $code" }
}
function Grant([string]$path, [string]$account, [string]$rights) {
    & icacls.exe $path /grant "${account}:$rights" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "icacls on $path ended with $LASTEXITCODE" }
}

Step "make the folders: storage, work, erase log, logs, UI, nginx (under $($layout.Root))" {
    foreach ($d in $layout.Root, $layout.Storage, $layout.Work, $layout.EraseLog, $layout.Logs, $layout.Ui, $layout.Nginx) { New-Item -ItemType Directory -Force -Path $d | Out-Null }
    [System.IO.File]::WriteAllText($layout.Marker, "Made by LexaVault's one-machine kit (task 0285). Remove-LexaVaultOneMachine.ps1 removes what it made.`r`n")
}
foreach ($a in @($s.api)) {
    $folder = Get-ApiServerFolder $s $a; $text = Format-SettingsFile $serverSettings[[string]$a.name] "API server $($a.name)"
    Step "$($a.name): its folder with the package's jar, install\ and its settings (config\service-settings.env, config\application.properties)" {
        New-Item -ItemType Directory -Force -Path (Join-Path $folder 'config') | Out-Null
        Copy-Item -LiteralPath (Join-Path $package 'lexavault.jar') -Destination (Join-Path $folder 'lexavault.jar') -Force
        Copy-Item -LiteralPath (Join-Path $package 'install') -Destination (Join-Path $folder 'install') -Recurse -Force
        [System.IO.File]::WriteAllText((Join-Path $folder 'config\service-settings.env'), $text)
        $pw = ([System.IO.File]::ReadAllText([string]$s.database.appPasswordFile)).Trim()
        [System.IO.File]::WriteAllText((Join-Path $folder 'config\application.properties'), "# Made by the one-machine kit (task 0285).`r`nspring.datasource.password=$pw`r`n")
    } @{ folder = $folder; text = $text }
}
$schemaEnv = @{ LEXAVAULT_SCHEMA_DB_URL = [string]$s.database.url; LEXAVAULT_SCHEMA_DB_USER = [string]$s.database.ownerUser }
$schemaSecret = @{ LEXAVAULT_SCHEMA_DB_PASSWORD = [string]$s.database.ownerPasswordFile }
Step "the schema step with the owner account: apply --runtime-user $($s.database.appUser) (INSTALL.md step 2)" {
    Invoke-JavaStep @('-cp', (Join-Path $api1Folder 'lexavault.jar'), '-Dloader.main=com.securedoc.install.SchemaStep',
        'org.springframework.boot.loader.launch.PropertiesLauncher', 'apply', '--runtime-user', [string]$s.database.appUser) $schemaEnv $schemaSecret 'the schema step'
}
$setupEnv = @{ PLATFORM_SETUP_DB_URL = [string]$s.database.url; PLATFORM_SETUP_DB_USER = [string]$s.database.appUser
    PLATFORM_SETUP_VAULT_ADDR = [string]$s.keyService.address; PLATFORM_SETUP_VAULT_TOKEN_FILE = [string]$s.keyService.setupTokenFile }
if ($s.privateCaFile) { $setupEnv['PLATFORM_OUTBOUND_PRIVATE_CA_FILE'] = [string]$s.privateCaFile; $setupEnv['PLATFORM_OUTBOUND_ALLOW_INTERNAL_ADDRESSES'] = 'true' }
$setupSecret = @{ PLATFORM_SETUP_DB_PASSWORD = [string]$s.database.appPasswordFile }
$setupArgs = @('-cp', (Join-Path $package 'lexavault-setup.jar'), '-Dloader.main=com.documentplatform.setup.SetupCommand',
    'org.springframework.boot.loader.launch.PropertiesLauncher', '<command>', '--licence', [string]$s.setup.licence, '--signin', [string]$s.setup.signin,
    '--product', 'LEXAVAULT', '--product-roles', (Join-Path $package 'install\product-roles.json'), '--config-out', $layout.TenantConfig)
Step 'setup plan, then setup apply, with the everyday account: licence, sign-in, customer keys (INSTALL.md step 3)' {
    Invoke-JavaStep @($setupArgs | ForEach-Object { if ($_ -eq '<command>') { 'plan' } else { $_ } }) $setupEnv $setupSecret 'setup plan'
    Invoke-JavaStep @($setupArgs | ForEach-Object { if ($_ -eq '<command>') { 'apply' } else { $_ } }) $setupEnv $setupSecret 'setup apply'
}
$firstEnv = @{}; foreach ($k in $serverSettings[[string]$api1.name].Keys) { $firstEnv[$k] = $serverSettings[[string]$api1.name][$k] }
Step "activate and name the first entity $($s.firstEntity.slot) (INSTALL.md step 3)" {
    Invoke-JavaStep @('-jar', (Join-Path $api1Folder 'lexavault.jar'), '--activate-first-entity', "--entity-slot=$($s.firstEntity.slot)",
        "--entity-name=$($s.firstEntity.name)", '--server.port=0', '--server.address=127.0.0.1') $firstEnv @{ SPRING_DATASOURCE_PASSWORD = [string]$s.database.appPasswordFile } 'the first entity'
}
$uiConfig = New-OneMachineUiConfig $signin
Step "the screens: the package's ui\ into $($layout.Ui), with config.json (task 0277: issuer and the screens' client only)" {
    Copy-Item -Path (Join-Path $package 'ui\*') -Destination $layout.Ui -Recurse -Force
    [System.IO.File]::WriteAllText((Join-Path $layout.Ui 'config.json'), $uiConfig)
}
$nginxConf = $nginx.Text; $nginxMain = New-OneMachineNginxMain $s
Step "nginx: the checked zip into $($layout.Nginx), its files (front on 127.0.0.1:$($s.front.port), UI sites, the API upstream), nginx -t" {
    $tmp = Join-Path $layout.Root '.nginx-unzip'
    Expand-Archive -LiteralPath ([string]$s.nginxZip) -DestinationPath $tmp -Force
    $inner = @(Get-ChildItem -LiteralPath $tmp -Directory) | Select-Object -First 1
    Copy-Item -Path (Join-Path $inner.FullName '*') -Destination $layout.Nginx -Recurse -Force
    Remove-Item -LiteralPath $tmp -Recurse -Force
    [System.IO.File]::WriteAllText((Join-Path $layout.Nginx 'conf\nginx.conf'), $nginxMain)
    [System.IO.File]::WriteAllText($layout.NginxConf, $nginxConf)
    & (Join-Path $layout.Nginx 'nginx.exe') -p ($layout.Nginx + '\') -t 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "nginx -t ended with $LASTEXITCODE (its log: $($layout.Nginx)\logs\error.log)" }
}
$serversJson = New-OneMachineRollingServers $s
Step "the rolling patch's servers file (task 0284): $($layout.Root)\servers.json" {
    [System.IO.File]::WriteAllText((Join-Path $layout.Root 'servers.json'), $serversJson)
}
$first = $true
foreach ($a in @($s.api)) {
    $folder = Get-ApiServerFolder $s $a
    $svcArgs = @{ InstallFolder = $folder; ProcrunZip = [string]$s.procrunZip; JavaHome = [string]$s.javaHome; ServiceName = [string]$a.service
        DisplayName = "LexaVault $($a.name)" }
    if ($jvmTrust.Count -gt 0) { $svcArgs['JvmOption'] = $jvmTrust }
    $withReader = $first -and $s.reader
    if ($withReader) {
        $svcArgs['ReaderFolder'] = [string]$s.reader.folder; $svcArgs['Python'] = [string]$s.reader.python
        $svcArgs['ReaderArguments'] = (("--port $($s.reader.port) " + [string]$s.reader.arguments).Trim())
    }
    Step "$($a.name): the Windows service $($a.service) on port $($a.port)$(if ($withReader) { ', and the reading service LexaVaultReader' }) (task 0278's script)" {
        # In this process, so -JvmOption stays a list; the script's exit ends only the script.
        $global:LASTEXITCODE = 0
        $out = & (Join-Path $folder 'install\windows-service\Install-LexaVaultService.ps1') @svcArgs -Start:$false 2>&1 | ForEach-Object { "$_" }
        $code = $LASTEXITCODE
        $out | Where-Object { $_ -match '^SERVICE_(INSTALL|CHECK|SETTINGS)' } | ForEach-Object { Write-Output "    | $_" }
        if ($code -ne 0) { throw "the service script ended with $code" }
    } @{ folder = $folder; svcArgs = $svcArgs }
    $acct = "NT SERVICE\$($a.service)"
    Step "$($a.name): let $acct change storage, work and erase log, and read setup's file and the key service's secret-id file" {
        foreach ($d in $layout.Storage, $layout.Work, $layout.EraseLog) { Grant $d $acct '(OI)(CI)M' }
        foreach ($f in @($layout.TenantConfig, [string]$s.keyService.appSecretIdFile, [string]$s.privateCaFile, $TrustStore) | Where-Object { $_ }) { Grant $f $acct 'R' }
    } @{ acct = $acct }
    $first = $false
}
$prunsrv = Join-Path $api1Folder 'service\prunsrv.exe'
$nginxExe = Join-Path $layout.Nginx 'nginx.exe'
Step 'nginx: the Windows service LexaVaultNginx (procrun, exe mode; nginx -s quit at stop), its account may read the UI and write its own logs' {
    $prefix = $layout.Nginx + '\'
    & $prunsrv "//IS//LexaVaultNginx" --DisplayName 'LexaVault nginx' --Description 'The front and the UI sites of LexaVault (task 0285).' `
        --Startup auto --StartMode exe --StartImage $nginxExe --StartPath $layout.Nginx --StartParams "-p;$prefix" `
        --StopMode exe --StopImage $nginxExe --StopPath $layout.Nginx --StopParams "-p;$prefix;-s;quit" --StopTimeout 30 `
        --LogPath (Join-Path $layout.Nginx 'logs') --LogPrefix 'lexavault-nginx-service' --StdOutput auto --StdError auto | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "procrun ended with $LASTEXITCODE" }
    & sc.exe config LexaVaultNginx obj= 'NT SERVICE\LexaVaultNginx' | Out-Null
    & sc.exe failure LexaVaultNginx reset= 86400 actions= restart/60000/restart/60000/restart/300000 | Out-Null
    Grant $layout.Ui 'NT SERVICE\LexaVaultNginx' '(OI)(CI)RX'
    Grant $layout.Nginx 'NT SERVICE\LexaVaultNginx' '(OI)(CI)M'
    foreach ($f in [string]$s.front.certificate, [string]$s.front.certificateKey) { Grant $f 'NT SERVICE\LexaVaultNginx' 'R' }
    if ($s.front.senderCa) { Grant ([string]$s.front.senderCa) 'NT SERVICE\LexaVaultNginx' 'R' }
}
if (-not $NoStart) {
    $startOrder = @(); if ($s.reader) { $startOrder += 'LexaVaultReader' }
    $startOrder += @(@($s.api) | ForEach-Object { [string]$_.service }); $startOrder += 'LexaVaultNginx'
    Step "start $($startOrder -join ', '); then the health check (Test-LexaVaultOneMachine.ps1)" {
        foreach ($name in $startOrder) { Start-Service -Name $name }
        & (Join-Path $PSScriptRoot 'Test-LexaVaultOneMachine.ps1') -SettingsFile $SettingsFile -WaitSeconds $ReadyTimeoutSeconds
        if ($LASTEXITCODE -ne 0) { throw 'the health check did not pass' }
    }
}

Write-Output "ONE_MACHINE_SETTINGS api=$(@($s.api).Count) ui=$(@($s.ui).Count) front=$($s.front.port) reader=$(if ($s.reader) { $s.reader.port } else { 'none' }) keys=$((($serverSettings[[string]$api1.name]).Keys | Sort-Object) -join ',')"
$count = $steps.Count
for ($i = 0; $i -lt $count; $i++) { Write-Output "ONE_MACHINE_PLAN $($i + 1)/$count $($steps[$i].Text)" }
if ($dryRun) {
    Write-Output "ONE_MACHINE_DRY_RUN steps=$count nothing was changed"
    exit 0
}
for ($i = 0; $i -lt $count; $i++) {
    try { Invoke-Step $steps[$i] }
    catch {
        Write-Output "ONE_MACHINE_FAILED step=$($i + 1)/$count ($($steps[$i].Text)): $($_.Exception.Message); the steps before it were done (Remove-LexaVaultOneMachine.ps1 takes them away)"
        exit 1
    }
    Write-Output "ONE_MACHINE_DONE $($i + 1)/$count $($steps[$i].Text)"
}
Write-Output "ONE_MACHINE_INSTALLED https://$($s.front.serverName):$($s.front.port)/"
