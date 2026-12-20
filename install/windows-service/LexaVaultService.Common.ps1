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

# P1-B install must 1: the Java a folder holds, read from its own `release` file (JAVA_VERSION="21.0.5"), without
# running it. JAVA_21 for Java 21; NO_RELEASE_FILE or VERSION_UNREADABLE when it can't be told; JAVA_<n> for another
# (LexaVault runs on Java 21 only: INSTALL.md). Only the version is read; nothing is printed from the file.
function Test-JavaVersion([string]$javaHome) {
    if (-not $javaHome) { return 'NO_RELEASE_FILE' }
    $release = Join-Path $javaHome 'release'
    if (-not (Test-Path -LiteralPath $release -PathType Leaf)) { return 'NO_RELEASE_FILE' }
    $line = @(Get-Content -LiteralPath $release | Where-Object { $_ -match '^JAVA_VERSION=' }) | Select-Object -First 1
    if ($line -notmatch '^JAVA_VERSION="?(1\.)?([0-9]+)') { return 'VERSION_UNREADABLE' }
    return "JAVA_$($Matches[2])"
}

# prunsrv.exe as downloaded from Apache: there, with a valid signature of The Apache Software Foundation.
function Test-Prunsrv([string]$path) {
    if (-not $path -or -not (Test-Path -LiteralPath $path -PathType Leaf)) { return 'MISSING' }
    $signature = Get-AuthenticodeSignature -LiteralPath $path
    if ($signature.Status -ne 'Valid') { return 'NOT_SIGNED' }
    if ($signature.SignerCertificate.Subject -notmatch 'O="?The Apache Software Foundation') { return 'NOT_SIGNED_BY_APACHE' }
    return 'SIGNED_BY_APACHE'
}

# Task 0278 (design chat 09:33): Apache's download zip, checked against the SHA-512 Apache publishes for it (kept in
# downloads.json), before prunsrv.exe is taken out of it. Never run; no value but the result is printed.
# The SHA-512 of a stream, upper-case hex. Not Get-FileHash: under -WhatIf, Windows PowerShell's Get-FileHash
# only says what it would do and returns no hash, so every dry run would see CHECKSUM_DIFFERS.
function Get-Sha512Hex([System.IO.Stream]$stream) {
    $sha = [System.Security.Cryptography.SHA512]::Create()
    try { return [System.BitConverter]::ToString($sha.ComputeHash($stream)) -replace '-', '' } finally { $sha.Dispose() }
}

function Get-FileSha512([string]$path) {
    $stream = [System.IO.File]::OpenRead($path)
    try { return Get-Sha512Hex $stream } finally { $stream.Dispose() }
}

function Test-ProcrunZip([string]$path, [string]$expected) {
    if (-not $path -or -not (Test-Path -LiteralPath $path -PathType Leaf)) { return 'MISSING' }
    if ($expected -notmatch '^[0-9a-fA-F]{128}$') { return 'NO_PUBLISHED_CHECKSUM' }
    $actual = Get-FileSha512 (Get-Item -LiteralPath $path).FullName
    if ($actual -ne $expected.ToUpperInvariant()) { return 'CHECKSUM_DIFFERS' }
    return 'CHECKSUM_MATCHES'
}

# The published SHA-512 of the procrun download, from downloads.json next to the scripts.
function Get-ProcrunSha512([string]$downloads) {
    $record = Get-Content -LiteralPath $downloads -Raw | ConvertFrom-Json
    $procrun = @($record.downloads | Where-Object { $_.name -like 'Apache Commons Daemon procrun*' })
    if ($procrun.Count -ne 1) { return '' }
    return [string]$procrun[0].sha512
}

# The one amd64/prunsrv.exe entry in the zip, or $null.
function Get-PrunsrvEntry($archive) {
    $entry = @($archive.Entries | Where-Object { $_.FullName -match '(^|/)amd64/prunsrv\.exe$' })
    if ($entry.Count -ne 1) { return $null }
    return $entry[0]
}

# Takes amd64\prunsrv.exe out of the checked zip into $target (the install's service folder).
function Expand-Prunsrv([string]$zip, [string]$target) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [System.IO.Compression.ZipFile]::OpenRead($zip)
    try {
        $entry = Get-PrunsrvEntry $archive
        if (-not $entry) { throw 'PROCRUN_ZIP_HAS_NO_AMD64_PRUNSRV' }
        New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
        [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $target, $true)
    } finally {
        $archive.Dispose()
    }
}

# Whether $exe is byte for byte the amd64\prunsrv.exe in the checked zip (the removal's check of an extracted copy).
function Test-PrunsrvMatchesZip([string]$exe, [string]$zip) {
    if (-not (Test-Path -LiteralPath $exe -PathType Leaf)) { return 'MISSING' }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [System.IO.Compression.ZipFile]::OpenRead($zip)
    try {
        $entry = Get-PrunsrvEntry $archive
        if (-not $entry) { return 'NOT_IN_ZIP' }
        $stream = $entry.Open()
        try { $fromZip = Get-Sha512Hex $stream } finally { $stream.Dispose() }
    } finally {
        $archive.Dispose()
    }
    if ((Get-FileSha512 (Get-Item -LiteralPath $exe).FullName) -ne $fromZip) { return 'DIFFERS_FROM_ZIP' }
    return 'SAME_AS_ZIP'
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
            'Expand-Prunsrv' { Expand-Prunsrv $step.Arguments[0] $step.Arguments[1] }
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
