<#
Task 0278: checks install\windows-service's scripts in dry run (-WhatIf) only. Nothing is registered, no folder right
changes: every run is a dry run, on a made-up install folder in the temporary folder, with a service name no install uses.
Exit 0 when every check passes.
#>
param()

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path))
$scripts = Join-Path $root 'install\windows-service'
$install = Join-Path ([System.IO.Path]::GetTempPath()) ("lexavault-0278-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
$name = 'LexaVaultDryRunTest'
$reader = 'LexaVaultDryRunReader'
$marker = 'made-up-marker-7f3c'
$failures = 0

function Check([bool]$ok, [string]$what) {
    if ($ok) { Write-Host "PASS $what" -ForegroundColor Green }
    else { Write-Host "FAIL $what" -ForegroundColor Red; $script:failures++ }
}

function Run([string]$script, [string[]]$arguments) {
    $out = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $scripts $script) @arguments -WhatIf 2>&1 | Out-String
    return [pscustomobject]@{ Text = $out; Code = $LASTEXITCODE }
}

function Settings([string[]]$lines) {
    Set-Content -LiteralPath (Join-Path $install 'config\service-settings.env') -Value $lines -Encoding ASCII
}

try {
    New-Item -ItemType Directory -Force -Path $install, (Join-Path $install 'config'), (Join-Path $install 'service'),
        (Join-Path $install 'java\bin\server'), (Join-Path $install 'reading-service'), (Join-Path $install 'python') | Out-Null
    foreach ($file in 'lexavault.jar', 'service\prunsrv.exe', 'java\bin\server\jvm.dll', 'config\application.properties',
            'reading-service\reading_service.py', 'python\python.exe') {
        Set-Content -LiteralPath (Join-Path $install $file) -Value 'made-up' -Encoding ASCII
    }
    $common = @('-InstallFolder', $install, '-JavaHome', (Join-Path $install 'java'), '-ServiceName', $name)
    Settings @('# made-up', "SPRING_DATASOURCE_URL=jdbc:postgresql://db.example.internal:5432/$marker",
        'SPRING_DATASOURCE_USERNAME=lexavault_app', 'PLATFORM_CRYPTO_VAULT_SECRETIDFILE=C:\made-up\secret-id')

    # 1. The plan for LexaVault alone.
    $run = Run 'Install-LexaVaultService.ps1' $common
    $t = $run.Text
    Check ($run.Code -eq 0) 'a dry run with good settings ends with 0'
    Check ($t -match 'SERVICE_INSTALL_DRY_RUN steps=7 nothing was changed') 'seven steps planned, nothing changed'
    Check ($t -match 'SERVICE_CHECK prunsrv=NOT_SIGNED \(a real install refuses it\)') 'an unsigned prunsrv.exe is named (a real install refuses it)'
    Check ($t -match [regex]::Escape("//IS//$name")) 'the service is registered with procrun'
    Check ($t -match '--StartMode jvm --StartClass org\.springframework\.boot\.loader\.launch\.JarLauncher --StartMethod main') 'jvm mode through the jar launcher'
    Check ($t -match [regex]::Escape('--StartParams --lexavault.service=start;--spring.config.additional-location=file:') + '[^ ]*/config/') 'the start argument and the protected settings folder'
    Check ($t -match '--StopParams --lexavault.service=stop --StopTimeout 60') 'the stop argument, and 60 s before procrun ends the process'
    Check ($t -match '--LogPath [^ ]*\\logs --LogPrefix lexavault-service') "procrun's log in the install's log folder"
    Check ($t -match [regex]::Escape("sc.exe config $name obj= ""NT SERVICE\$name""")) 'the service runs as its own virtual account'
    Check ($t -match [regex]::Escape("sc.exe failure $name reset= 86400 actions= restart/60000/restart/60000/restart/300000")) 'restart on failure'
    Check ($t -match [regex]::Escape("sc.exe failureflag $name 1")) 'an exit with an error code counts as a failure'
    Check ($t -match [regex]::Escape('*S-1-5-18:(OI)(CI)F *S-1-5-32-544:(OI)(CI)F')) 'config\ readable by SYSTEM, Administrators and the service only'
    Check ($t -match '\+\+Environment SECUREDOC_LOG_DIR=\(hidden\)')'the log folder is set, its value not shown'
    Check ($t -match 'SERVICE_SETTINGS keys=PLATFORM_CRYPTO_VAULT_SECRETIDFILE,PLATFORM_TENANT_CONFIG,SECUREDOC_LOG_DIR,SECUREDOC_LOGGING_CONFIG,SPRING_DATASOURCE_URL,SPRING_DATASOURCE_USERNAME') 'the settings named by key, the log defaults added'
    Check ($t -notmatch $marker -and $t -notmatch 'lexavault_app') 'no setting value is printed'
    Check ($t -notmatch 'LexaVaultDryRunReader' -and $t -notmatch 'StartMode exe') 'no reading service unless asked'
    Check ($t -notmatch 'Start-Service') 'nothing is started unless asked'

    # 2. With the reading service, delayed start, and a start at the end.
    $run = Run 'Install-LexaVaultService.ps1' ($common + @('-ReaderFolder', (Join-Path $install 'reading-service'),
            '-Python', (Join-Path $install 'python\python.exe'), '-ReaderServiceName', $reader, '-ReaderArguments', '--port 8766',
            '-Startup', 'delayed', '-Start'))
    $t = $run.Text
    Check ($run.Code -eq 0) 'a dry run with the reading service ends with 0'
    Check ($t -match 'SERVICE_INSTALL_DRY_RUN steps=17 ') 'seventeen steps planned'
    Check ($t -match [regex]::Escape("//IS//$reader")) 'the reading service is registered too'
    Check ($t -match '--StartMode exe --StartImage [^ ]*\\python\\python\.exe --StartPath [^ ]*\\reading-service --StartParams reading_service\.py;--port;8766 --StopTimeout 10 --LogPath [^ ]*\\logs\\reader ') 'the reading service in exe mode, with its options and its own log folder'
    Check ($t -match [regex]::Escape("sc.exe failure $reader reset= 86400")) 'the reading service restarts on failure'
    Check ($t -match [regex]::Escape("sc.exe config $name start= delayed-auto")) 'delayed start'
    Check ($t -match "Start-Service $reader[\s\S]*Start-Service $name") 'the reading service starts before LexaVault'

    # 3. Refused, and nothing changed: a secret in the settings, a separator, a missing jar, a wrong account.
    Settings @("SPRING_DATASOURCE_URL=jdbc:postgresql://db.example.internal/lexavault", "SPRING_DATASOURCE_PASSWORD=$marker",
        "SECUREDOC_AI_SETTINGS=C:\a;$marker", "SECUREDOC_SECURITY_OIDC_AUDIENCE=x", "SECUREDOC_SECURITY_OIDC_AUDIENCE=y", "lower=1",
        "SPRING_DATASOURCE_URL2=jdbc:postgresql://db/x?password=$marker")
    $run = Run 'Install-LexaVaultService.ps1' $common
    $t = $run.Text
    Check ($run.Code -eq 2) 'refused with exit 2'
    Check ($t -match 'settings line 2: SPRING_DATASOURCE_PASSWORD is a secret') 'a password in the settings is refused'
    Check ($t -match "settings line 3: SECUREDOC_AI_SETTINGS's value holds ; or # or '") 'a separator in a value is refused'
    Check ($t -match 'settings line 5: SECUREDOC_SECURITY_OIDC_AUDIENCE given twice') 'a setting given twice is refused'
    Check ($t -match 'settings line 6: not KEY=VALUE') 'a line that is not KEY=VALUE is refused'
    Check ($t -match "settings line 7: SPRING_DATASOURCE_URL2's value holds a secret") 'a password inside a value is refused'
    Check ($t -match 'SERVICE_INSTALL_REFUSED count=5 nothing was changed') 'every refusal is listed'
    Check ($t -notmatch 'SERVICE_PLAN') 'no step is planned once refused'
    Check ($t -notmatch $marker) 'a refused value is never printed'

    Settings @('SPRING_DATASOURCE_USERNAME=lexavault_app')
    Remove-Item -LiteralPath (Join-Path $install 'lexavault.jar')
    $run = Run 'Install-LexaVaultService.ps1' ($common + @('-Account', 'EXAMPLE\person'))
    Check ($run.Code -eq 2 -and $run.Text -match 'SERVICE_INSTALL_REFUSED no lexavault\.jar') 'no jar: refused'
    Check ($run.Text -match "account 'EXAMPLE\\person'") 'an account with a password is refused'
    Set-Content -LiteralPath (Join-Path $install 'lexavault.jar') -Value 'made-up' -Encoding ASCII

    $run = Run 'Install-LexaVaultService.ps1' ($common + @('-Account', 'EXAMPLE\lexavault-gmsa$'))
    Check ($run.Code -eq 0 -and $run.Text -match [regex]::Escape("obj= EXAMPLE\lexavault-gmsa$")) 'a group managed service account is taken'

    Remove-Item -LiteralPath (Join-Path $install 'config\application.properties')
    $run = Run 'Install-LexaVaultService.ps1' $common
    Check ($run.Code -eq 0 -and $run.Text -match 'SERVICE_CHECK secretsFile=MISSING \(a real install refuses') 'a missing password file is named (a real install refuses it)'

    # 4. Removal: nothing installed under these names, so nothing to do.
    $run = Run 'Remove-LexaVaultService.ps1' @('-InstallFolder', $install, '-ServiceName', $name, '-ReaderServiceName', $reader)
    Check ($run.Code -eq 0) 'a dry-run removal ends with 0'
    Check ($run.Text -match "SERVICE_CHECK service=$name NOT_INSTALLED" -and $run.Text -match "SERVICE_CHECK service=$reader NOT_INSTALLED") 'services not installed are named'
    Check ($run.Text -match 'SERVICE_REMOVE_DRY_RUN steps=0 nothing was changed') 'nothing to remove, nothing changed'
    Check (-not (Get-Service -Name $name -ErrorAction SilentlyContinue)) 'no service was registered'
}
finally {
    Remove-Item -LiteralPath $install -Recurse -Force -ErrorAction SilentlyContinue
}

if ($failures -gt 0) { Write-Host "FAILED $failures check(s)" -ForegroundColor Red; exit 1 }
Write-Host 'PASS - Windows service scripts (dry run)' -ForegroundColor Green
