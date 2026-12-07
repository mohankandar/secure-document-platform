# Task 0278: the parts Install-LexaVaultService.ps1 and Remove-LexaVaultService.ps1 share. Dot-sourced, not run.

function Get-FullPath([string]$path) {
    return [System.IO.Path]::GetFullPath($path).TrimEnd('\')
}

# procrun separates the values of one option with ; or #, and the steps quote with '.
function Test-HasSeparator([string]$text) {
    return $text -match "[;#'`r`n]"
}

# The service's own virtual account (NT SERVICE\<name>, no password) or a group managed service account (DOMAIN\name$).
function Test-ServiceAccount([string]$account) {
    return ($account -match '^NT SERVICE\\[A-Za-z][A-Za-z0-9_-]{0,79}$') -or ($account -match '^[A-Za-z0-9.-]{1,64}\\[A-Za-z0-9._-]{1,19}\$$')
}

function Test-Administrator {
    $identity = [System.Security.Principal.WindowsIdentity]::GetCurrent()
    return (New-Object System.Security.Principal.WindowsPrincipal($identity)).IsInRole([System.Security.Principal.WindowsBuiltInRole]::Administrator)
}

# prunsrv.exe as downloaded from Apache: there, with a valid signature of The Apache Software Foundation.
function Test-Prunsrv([string]$path) {
    if (-not $path -or -not (Test-Path -LiteralPath $path -PathType Leaf)) { return 'MISSING' }
    $signature = Get-AuthenticodeSignature -LiteralPath $path
    if ($signature.Status -ne 'Valid') { return 'NOT_SIGNED' }
    if ($signature.SignerCertificate.Subject -notmatch 'O="?The Apache Software Foundation') { return 'NOT_SIGNED_BY_APACHE' }
    return 'SIGNED_BY_APACHE'
}

# The service's settings: KEY=VALUE lines (INSTALL.md step 4), # for a comment. Refuses anything that looks like a secret:
# procrun keeps a service's environment in the registry. Refusals name the line and the key, never a value.
function Read-ServiceSettings([string]$file) {
    $settings = [ordered]@{}
    $refusals = New-Object System.Collections.Generic.List[string]
    $n = 0
    foreach ($line in [System.IO.File]::ReadAllLines($file)) {
        $n++
        $text = $line.Trim()
        if ($text -eq '' -or $text.StartsWith('#')) { continue }
        $at = $text.IndexOf('=')
        $key = if ($at -gt 0) { $text.Substring(0, $at).Trim() } else { '' }
        if ($key -cnotmatch '^[A-Z][A-Z0-9_]*$') { $refusals.Add("settings line ${n}: not KEY=VALUE"); continue }
        $value = $text.Substring($at + 1).Trim()
        if ($key -match 'PASSWORD|PASSWD|TOKEN|SECRET|PRIVATE|CREDENTIAL|API_?KEY' -and $key -notmatch 'FILE$') {
            $refusals.Add("settings line ${n}: $key is a secret; it never goes in the service's settings (INSTALL.md)"); continue
        }
        if ($value -match '(?i)password=|secret=|token=') {
            $refusals.Add("settings line ${n}: ${key}'s value holds a secret; it never goes in the service's settings"); continue
        }
        if (Test-HasSeparator $value) { $refusals.Add("settings line ${n}: ${key}'s value holds ; or # or '"); continue }
        if ($settings.Contains($key)) { $refusals.Add("settings line ${n}: $key given twice"); continue }
        $settings[$key] = $value
    }
    return [pscustomobject]@{ Settings = $settings; Refusals = $refusals }
}

function Split-Arguments([string]$text) {
    if (-not $text) { return @() }
    return @($text -split '\s+' | Where-Object { $_ -ne '' })
}

function New-Step([string]$what, [string]$program, [object[]]$arguments) {
    return [pscustomobject]@{ What = $what; Program = $program; Arguments = @($arguments) }
}

# How a step is shown: an environment value is never shown, only its key.
function Format-Step($step) {
    $shown = New-Object System.Collections.Generic.List[string]
    for ($i = 0; $i -lt $step.Arguments.Count; $i++) {
        $arg = [string]$step.Arguments[$i]
        if ($i -gt 0 -and $step.Arguments[$i - 1] -eq '++Environment') { $arg = $arg.Split('=')[0] + '=(hidden)' }
        if ($arg -match '\s') { $arg = '"' + $arg + '"' }
        $shown.Add($arg)
    }
    return "$($step.Program) $($shown -join ' ')"
}

# Prints every step; runs them only when this is not a dry run. Stops at the first step that fails.
function Invoke-Steps($steps, [string]$prefix, [bool]$dryRun) {
    $count = $steps.Count
    for ($i = 0; $i -lt $count; $i++) {
        Write-Output "SERVICE_PLAN $($i + 1)/$count $($steps[$i].What): $(Format-Step $steps[$i])"
    }
    if ($dryRun) {
        Write-Output "${prefix}_DRY_RUN steps=$count nothing was changed"
        return
    }
    for ($i = 0; $i -lt $count; $i++) {
        $step = $steps[$i]
        $code = 0
        switch ($step.Program) {
            'mkdir' { New-Item -ItemType Directory -Force -Path $step.Arguments[0] | Out-Null }
            'Start-Service' { Start-Service -Name $step.Arguments[0] }
            'Stop-Service' { Stop-Service -Name $step.Arguments[0] }
            default {
                & $step.Program @($step.Arguments) | Out-Null
                $code = $LASTEXITCODE
            }
        }
        if ($code -ne 0) {
            Write-Output "${prefix}_FAILED step=$($i + 1)/$count exit=$code ($($step.What)); the steps before it were done"
            exit 1
        }
        Write-Output "SERVICE_DONE $($i + 1)/$count $($step.What)"
    }
    Write-Output "${prefix}_DONE steps=$count"
}
