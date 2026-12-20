<#
.SYNOPSIS
    Installs LexaVault (and, if asked, the reading service) as Windows services, run by Apache Commons Daemon's procrun.

.DESCRIPTION
    Task 0278. Read docs/install/INSTALL.md, "Run LexaVault as a Windows service", first.

    - LexaVault runs in procrun's jvm mode: it starts with Windows, stops gracefully (work in hand finishes, task 0275),
      and Windows restarts it when it fails (1 minute, 1 minute, then 5 minutes; the count resets after a day).
    - Its log file goes to <install>\logs (SECUREDOC_LOG_DIR), and procrun's own log and the console output too.
    - It runs as its own Windows account, NT SERVICE\<service name> (a virtual account, no password), or as a group
      managed service account (DOMAIN\name$). Accounts with a password are not set by this script.
    - Its settings are those of INSTALL.md step 4, as KEY=VALUE lines in the settings file. Passwords, tokens and secrets
      never go there (they would be kept in the registry): the database password goes in config\application.properties,
      which only the service account, SYSTEM and Administrators may read.

    -WhatIf checks everything and prints every step without changing anything (no service, no folder rights).
    prunsrv.exe is downloaded by you from the Apache Commons Daemon site (it is not in the package): see INSTALL.md.
    The script never prints a setting's value.

.EXAMPLE
    .\Install-LexaVaultService.ps1 -Prunsrv C:\LexaVault\service\prunsrv.exe -WhatIf
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    # The package's folder (lexavault.jar). Default: two folders up from this script (<install>\install\windows-service).
    [string]$InstallFolder = (Join-Path $PSScriptRoot '..\..'),
    # procrun's 64-bit prunsrv.exe (in the download: amd64\prunsrv.exe).
    [string]$Prunsrv,
    # Or Apache's download zip itself (commons-daemon-<version>-bin-windows.zip): checked against the SHA-512 Apache
    # publishes (downloads.json), then amd64\prunsrv.exe is taken out of it into <install>\service. Not with -Prunsrv.
    [string]$ProcrunZip,
    # Java 21. Default: JAVA_HOME.
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$ServiceName = 'LexaVault',
    # The name Services shows. Windows refuses two services with one display name, so several servers on one machine
    # (task 0285) each need their own. Default: LexaVault, or 'LexaVault (<ServiceName>)' for another service name.
    [string]$DisplayName,
    # Default NT SERVICE\<ServiceName>. A group managed service account ends with $.
    [string]$Account,
    # KEY=VALUE lines, INSTALL.md step 4 without the password. Default <install>\config\service-settings.env.
    [string]$SettingsFile,
    [ValidateSet('auto', 'delayed', 'manual')]
    [string]$Startup = 'auto',
    # The largest Java heap in MB; 0 leaves Java's default.
    [int]$MaxHeapMB = 0,
    # The reading service's folder (reading_service.py). Given: the reading service is installed too.
    [string]$ReaderFolder,
    # python.exe for the reading service. Default: python.exe on the PATH.
    [string]$Python,
    [string]$ReaderServiceName = 'LexaVaultReader',
    [string]$ReaderAccount,
    # The reading service's options, as on its command line (READING-SERVICE.md section 1).
    [string]$ReaderArguments = '',
    # More Java options, one per item (task 0285: -Djavax.net.ssl.trustStore=... for a login system with a private
    # certificate authority, finding 1 of report 0282). Only -D and -X options; none may hold a secret.
    [string[]]$JvmOption = @(),
    # Start the services at the end.
    [switch]$Start
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'LexaVaultService.Common.ps1')

$dryRun = [bool]$WhatIfPreference
$refusals = New-Object System.Collections.Generic.List[string]
function Refuse([string]$why) { $refusals.Add($why) }

# ---- Checks: all of them, before any change ----
$install = Get-FullPath $InstallFolder
$jar = Join-Path $install 'lexavault.jar'
$logs = Join-Path $install 'logs'
$config = Join-Path $install 'config'
if (-not $Prunsrv) { $Prunsrv = Join-Path $install 'service\prunsrv.exe' }
if (-not $SettingsFile) { $SettingsFile = Join-Path $config 'service-settings.env' }
if (-not $Account) { $Account = "NT SERVICE\$ServiceName" }
if (-not $ReaderAccount) { $ReaderAccount = "NT SERVICE\$ReaderServiceName" }
if (-not $DisplayName) { $DisplayName = if ($ServiceName -eq 'LexaVault') { 'LexaVault' } else { "LexaVault ($ServiceName)" } }
if ($DisplayName -notmatch '^[A-Za-z0-9 ()_.-]{1,80}$') { Refuse 'display name: letters, digits, spaces, ( ) _ . - only' }
foreach ($o in $JvmOption) {
    if ($o -notmatch '^-[DX][A-Za-z0-9_.:=/\\ -]{1,300}$' -or (Test-HasSeparator $o)) { Refuse "a Java option must start with -D or -X and hold no ; # or '" }
    elseif ($o -match '(?i)password|secret|token') { Refuse 'a Java option may not hold a password, secret or token' }
}

foreach ($name in @($ServiceName) + $(if ($ReaderFolder) { @($ReaderServiceName) } else { @() })) {
    if ($name -notmatch '^[A-Za-z][A-Za-z0-9_-]{0,79}$') { Refuse "service name '$name': letters, digits, - and _ only" }
}
foreach ($acct in @($Account) + $(if ($ReaderFolder) { @($ReaderAccount) } else { @() })) {
    if (-not (Test-ServiceAccount $acct)) { Refuse "account '$acct': NT SERVICE\<name> or a group managed service account (DOMAIN\name$)" }
}
if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) { Refuse "no lexavault.jar in $install" }
if (Test-HasSeparator $install) { Refuse "the install folder's path holds ; or # or ' (procrun separates values with them)" }

# A Java folder ending in \ is taken without it. One holding a quote came through powershell -File with a closing \
# ("C:\...\jdk\" swallows its closing quote and the arguments after it): refused, never guessed.
if ($JavaHome -match '"') { Refuse 'the Java folder holds a quote: give -JavaHome without a closing \ (C:\...\jdk-21, not C:\...\jdk-21\)'; $JavaHome = '' }
$JavaHome = $JavaHome.TrimEnd('\')
$jvm = if ($JavaHome) { Join-Path $JavaHome 'bin\server\jvm.dll' } else { '' }
if (-not $jvm -or -not (Test-Path -LiteralPath $jvm -PathType Leaf)) { Refuse 'no Java 21 jvm.dll (give -JavaHome or set JAVA_HOME)' }
elseif (($javaVersion = Test-JavaVersion $JavaHome) -ne 'JAVA_21') { Refuse "the Java folder is not Java 21 ($javaVersion; LexaVault runs on Java 21 only)" }

if ($ProcrunZip) {
    # Design chat 2026-12-07 09:33: the zip's published SHA-512, or the exe's Apache signature; nothing else.
    if ($PSBoundParameters.ContainsKey('Prunsrv')) { Refuse 'give -Prunsrv or -ProcrunZip, not both' }
    $Prunsrv = Join-Path $install 'service\prunsrv.exe'
    $zipState = Test-ProcrunZip $ProcrunZip (Get-ProcrunSha512 (Join-Path $PSScriptRoot 'downloads.json'))
    Write-Output "SERVICE_CHECK procrunZip=$zipState"
    if ($zipState -ne 'CHECKSUM_MATCHES') { Refuse "the procrun zip $zipState`: download it from the Apache Commons Daemon site (INSTALL.md)" }
} else {
    $prunsrvState = Test-Prunsrv $Prunsrv
    if ($prunsrvState -ne 'SIGNED_BY_APACHE') {
        if ($dryRun) { Write-Output "SERVICE_CHECK prunsrv=$prunsrvState (a real install refuses it)" }
        else { Refuse "prunsrv.exe $prunsrvState`: download it from the Apache Commons Daemon site (INSTALL.md)" }
    }
}

$settings = [ordered]@{}
if (Test-Path -LiteralPath $SettingsFile -PathType Leaf) {
    $read = Read-ServiceSettings $SettingsFile
    foreach ($why in $read.Refusals) { Refuse $why }
    $settings = $read.Settings
} else {
    Refuse "no settings file $SettingsFile (INSTALL.md step 4, as KEY=VALUE lines, without the password)"
}
# Where the log goes and where setup's file is, unless the settings file says otherwise.
foreach ($default in @(
        @('SECUREDOC_LOGGING_CONFIG', 'classpath:logback-json-rolling.xml'),
        @('SECUREDOC_LOG_DIR', $logs),
        @('PLATFORM_TENANT_CONFIG', 'file:' + ((Join-Path $install 'platform-tenant.properties') -replace '\\', '/')))) {
    if (-not $settings.Contains($default[0])) { $settings[$default[0]] = $default[1] }
}

$secrets = Join-Path $config 'application.properties'
if (-not (Test-Path -LiteralPath $secrets -PathType Leaf)) {
    if ($dryRun) { Write-Output "SERVICE_CHECK secretsFile=MISSING (a real install refuses: config\application.properties with spring.datasource.password)" }
    else { Refuse 'no config\application.properties (the database password, spring.datasource.password)' }
}

$readerScript = ''
if ($ReaderFolder) {
    $ReaderFolder = Get-FullPath $ReaderFolder
    $readerScript = Join-Path $ReaderFolder 'reading_service.py'
    if (-not (Test-Path -LiteralPath $readerScript -PathType Leaf)) { Refuse "no reading_service.py in $ReaderFolder" }
    if (Test-HasSeparator $ReaderFolder) { Refuse "the reading service folder's path holds ; or # or '" }
    if (-not $Python) {
        $found = Get-Command python.exe -ErrorAction SilentlyContinue | Select-Object -First 1
        $Python = if ($found) { $found.Source } else { '' }
    }
    if (-not $Python -or -not (Test-Path -LiteralPath $Python -PathType Leaf)) { Refuse 'no python.exe (give -Python)' }
    elseif ($Python -match '\\WindowsApps\\') { Refuse 'python.exe is the Microsoft Store stub: install Python 3.12 from python.org and give -Python' }
    if (Test-HasSeparator $ReaderArguments) { Refuse "the reading service's options hold ; or # or '" }
    # Task C1 (R4/R6): the engine every proof ran with; LexaVault refuses pages read by another one.
    if ($ReaderArguments -notmatch '(^|\s)--engine\s+doctr(\s|$)') { Refuse "-ReaderArguments must say --engine doctr (READING-SERVICE.md section 5)" }
}

foreach ($name in @($ServiceName) + $(if ($ReaderFolder) { @($ReaderServiceName) } else { @() })) {
    if (Get-Service -Name $name -ErrorAction SilentlyContinue) {
        if ($dryRun) { Write-Output "SERVICE_CHECK service=$name EXISTS (a real install refuses: remove it first)" }
        else { Refuse "the service $name exists: run Remove-LexaVaultService.ps1 first" }
    }
}
if (-not $dryRun -and -not (Test-Administrator)) { Refuse 'run this as an administrator' }

if ($refusals.Count -gt 0) {
    foreach ($why in $refusals) { Write-Output "SERVICE_INSTALL_REFUSED $why" }
    Write-Output "SERVICE_INSTALL_REFUSED count=$($refusals.Count) nothing was changed"
    exit 2
}

# ---- The steps ----
$steps = New-Object System.Collections.Generic.List[object]
if ($ProcrunZip) { $steps.Add((New-Step 'take prunsrv.exe out of the checked procrun zip' 'Expand-Prunsrv' @((Get-FullPath $ProcrunZip), $Prunsrv))) }
$springConfig = 'file:' + ($config -replace '\\', '/') + '/'
$launcher = 'org.springframework.boot.loader.launch.JarLauncher'
$appArgs = @(
    "//IS//$ServiceName",
    '--DisplayName', $DisplayName,
    '--Description', 'LexaVault: finds sensitive information in documents, redacts it and delivers the result.',
    '--Startup', $(if ($Startup -eq 'manual') { 'manual' } else { 'auto' }),
    '--Jvm', $jvm,
    '--Classpath', $jar,
    '--StartPath', $install,
    '--StartMode', 'jvm', '--StartClass', $launcher, '--StartMethod', 'main',
    '--StartParams', "--lexavault.service=start;--spring.config.additional-location=$springConfig",
    '--StopMode', 'jvm', '--StopClass', $launcher, '--StopMethod', 'main',
    '--StopParams', '--lexavault.service=stop',
    # Longer than the app's graceful wait (SECUREDOC_SERVER_SHUTDOWN_TIMEOUT, 30 s); procrun ends the process after it.
    '--StopTimeout', '60',
    '--LogPath', $logs, '--LogPrefix', 'lexavault-service', '--LogLevel', 'Info',
    '--StdOutput', 'auto', '--StdError', 'auto',
    '++JvmOptions', '-Xrs', '++JvmOptions', '-Dfile.encoding=UTF-8')
if ($MaxHeapMB -gt 0) { $appArgs += @('--JvmMx', "$MaxHeapMB") }
foreach ($o in $JvmOption) { $appArgs += @('++JvmOptions', $o) }
foreach ($key in $settings.Keys) { $appArgs += @('++Environment', "$key=$($settings[$key])") }
$steps.Add((New-Step "register the service $ServiceName (procrun, jvm mode)" $Prunsrv $appArgs))
$steps.Add((New-Step "run $ServiceName as $Account" 'sc.exe' @('config', $ServiceName, 'obj=', $Account)))
if ($Startup -eq 'delayed') { $steps.Add((New-Step "start $ServiceName a little after boot" 'sc.exe' @('config', $ServiceName, 'start=', 'delayed-auto'))) }
$steps.Add((New-Step "restart $ServiceName when it fails" 'sc.exe' @('failure', $ServiceName, 'reset=', '86400', 'actions=', 'restart/60000/restart/60000/restart/300000')))
$steps.Add((New-Step "count an exit with an error code as a failure" 'sc.exe' @('failureflag', $ServiceName, '1')))
$steps.Add((New-Step "make the log folder" 'mkdir' @($logs)))
$steps.Add((New-Step "let $Account write the log folder" 'icacls.exe' @($logs, '/grant', "${Account}:(OI)(CI)M")))
$steps.Add((New-Step "let only $Account, SYSTEM and Administrators read config" 'icacls.exe' @($config, '/inheritance:r', '/grant:r', '*S-1-5-18:(OI)(CI)F', '*S-1-5-32-544:(OI)(CI)F', "${Account}:(OI)(CI)RX")))

if ($ReaderFolder) {
    $readerLogs = Join-Path $logs 'reader'
    $readerArgs = @(
        "//IS//$ReaderServiceName",
        '--DisplayName', 'LexaVault reading service',
        '--Description', 'Reads page images into words for LexaVault, on this machine only (READING-SERVICE.md).',
        '--Startup', $(if ($Startup -eq 'manual') { 'manual' } else { 'auto' }),
        '--StartMode', 'exe', '--StartImage', $Python, '--StartPath', $ReaderFolder,
        '--StartParams', ((@('reading_service.py') + @(Split-Arguments $ReaderArguments)) -join ';'),
        # It keeps nothing between pages, so procrun may end it after a short wait.
        '--StopTimeout', '10',
        # A folder of its own, so its console files never mix with LexaVault's.
        '--LogPath', $readerLogs, '--LogPrefix', 'lexavault-reader-service', '--LogLevel', 'Info',
        '--StdOutput', 'auto', '--StdError', 'auto')
    $steps.Add((New-Step "register the service $ReaderServiceName (procrun, exe mode)" $Prunsrv $readerArgs))
    $steps.Add((New-Step "run $ReaderServiceName as $ReaderAccount" 'sc.exe' @('config', $ReaderServiceName, 'obj=', $ReaderAccount)))
    if ($Startup -eq 'delayed') { $steps.Add((New-Step "start $ReaderServiceName a little after boot" 'sc.exe' @('config', $ReaderServiceName, 'start=', 'delayed-auto'))) }
    $steps.Add((New-Step "restart $ReaderServiceName when it fails" 'sc.exe' @('failure', $ReaderServiceName, 'reset=', '86400', 'actions=', 'restart/60000/restart/60000/restart/300000')))
    $steps.Add((New-Step "count an exit with an error code as a failure" 'sc.exe' @('failureflag', $ReaderServiceName, '1')))
    $steps.Add((New-Step "make the reading service's log folder" 'mkdir' @($readerLogs)))
    $steps.Add((New-Step "let $ReaderAccount write its log folder" 'icacls.exe' @($readerLogs, '/grant', "${ReaderAccount}:(OI)(CI)M")))
}
if ($Start) {
    if ($ReaderFolder) { $steps.Add((New-Step "start $ReaderServiceName" 'Start-Service' @($ReaderServiceName))) }
    $steps.Add((New-Step "start $ServiceName" 'Start-Service' @($ServiceName)))
}

Write-Output "SERVICE_SETTINGS keys=$(($settings.Keys | Sort-Object) -join ',')"
Invoke-Steps $steps 'SERVICE_INSTALL' $dryRun
