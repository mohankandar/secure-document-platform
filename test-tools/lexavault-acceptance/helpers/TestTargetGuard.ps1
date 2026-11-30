#requires -Version 5.1
<#
.SYNOPSIS
    Task 0136 (owner C5, REGISTER LV-015): the one guard that keeps test helpers off the owner's real data.

.DESCRIPTION
    Dot-source this file. It gives:
      Get-LvProtectedContainers   the Docker containers that hold real development data (CLAUDE.md)
      Assert-LvThrowawayContainer refuses a missing or protected container name
      Resolve-LvTestDbContainer   the container from -Container or SECUREDOC_DB_CONTAINER; there is NO default
      Resolve-LvTestBaseUrl       the app's base URL from -BaseUrl only; there is NO default

    Every helper that runs SQL or changes an app's settings calls one of these before it does anything,
    so a helper is never pointed at the owner's database or the owner's running app by default.
    Used by test-tools/lexavault-acceptance/helpers and test-tools/compliance-report.
#>

Set-StrictMode -Version Latest

function Get-LvProtectedContainers {
    return @('securedoc-postgres', 'sdv-postgres', 'sdv-vault', 'lexa-keycloak', 'lexa-keycloak-db')
}

function Assert-LvThrowawayContainer {
    [CmdletBinding()]
    param([AllowNull()][AllowEmptyString()][string] $Name, [string] $Caller = 'test helper')
    if ([string]::IsNullOrWhiteSpace($Name)) {
        throw ("{0}: no database container given. Start a throwaway PostgreSQL container and pass -Container <name> " +
            "or set SECUREDOC_DB_CONTAINER. There is no default.") -f $Caller
    }
    $trimmed = $Name.Trim()
    if ((Get-LvProtectedContainers) -contains $trimmed.ToLowerInvariant()) {
        throw ("{0}: refusing the protected container '{1}' (it holds real development data). " +
            "Use a throwaway container.") -f $Caller, $trimmed
    }
    return $trimmed
}

function Resolve-LvTestDbContainer {
    [CmdletBinding()]
    param([AllowNull()][AllowEmptyString()][string] $Container, [string] $Caller = 'test helper')
    $name = $Container
    if ([string]::IsNullOrWhiteSpace($name)) { $name = [Environment]::GetEnvironmentVariable('SECUREDOC_DB_CONTAINER') }
    return (Assert-LvThrowawayContainer -Name $name -Caller $Caller)
}

function Resolve-LvTestBaseUrl {
    [CmdletBinding()]
    param([AllowNull()][AllowEmptyString()][string] $BaseUrl, [string] $Caller = 'test helper')
    if ([string]::IsNullOrWhiteSpace($BaseUrl)) {
        throw ("{0}: no app given. Pass -BaseUrl with the address of a throwaway app (for example " +
            "http://localhost:18017). There is no default, so the owner's own app is never changed by mistake.") -f $Caller
    }
    $url = $BaseUrl.Trim().TrimEnd('/')
    if ($url -notmatch '^https?://[^/\s]+') { throw "${Caller}: -BaseUrl '$url' is not an http(s) address." }
    return $url
}
