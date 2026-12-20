#!/usr/bin/env bash
# Every platform-core file in the local Maven repository must have come from the platform-core repository.
# The resolver's groupId filter lets only that repository serve platform-core's groups, but it cannot keep another
# repository from serving them. Maven records where each file came from in _remote.repositories beside it; this
# reads every record and fails on any other origin, on a folder with files and no record, or when nothing was resolved.
#
# Maven 3.9 records the repository by its id, github-platform-core. Maven 3.10 adds the SHA-1 of the repository's
# address (github-platform-core-<40 hex>), so a repository with the same id but another address records another hash.
# The one hash accepted is computed from the address in the backend pom, so it changes only when that address does.
#
# Usage: check-platform-core-origin.sh [local repository] [pom]   (defaults: ~/.m2/repository, backend/pom.xml)
# Tests: scripts/ci/check-platform-core-origin.test.sh
set -euo pipefail

repo=${1:-$HOME/.m2/repository}
pom=${2:-backend/pom.xml}
fail() { echo "::error::$*"; exit 1; }

urls=$(grep -o 'https://maven\.pkg\.github\.com/[^<[:space:]]*' "$pom" | sort -u || true)
[ -n "$urls" ] || fail "no platform-core repository address in $pom"
[ "$(echo "$urls" | wc -l)" -eq 1 ] || fail "more than one platform-core repository address in $pom"
hash=$(printf %s "$urls" | sha1sum | cut -c1-40)

base="$repo/com/documentplatform"
[ -d "$base" ] || fail "no platform-core files were resolved (no $base)"

# A folder holding a jar or a pom with no record beside it was not checked by anything: refuse it.
missing=$(find "$base" -type f \( -name '*.jar' -o -name '*.pom' \) -printf '%h\n' | sort -u |
    while read -r d; do [ -f "$d/_remote.repositories" ] || echo "$d"; done)
[ -z "$missing" ] || fail "platform-core files with no record of their origin: $(echo "$missing" | tr '\n' ' ')"

records=$(find "$base" -name _remote.repositories)
[ -n "$records" ] || fail "no platform-core files were resolved (no origin records under $base)"
other=$(echo "$records" | tr '\n' '\0' | xargs -0 grep -H '>' |
    grep -vE ">github-platform-core(-$hash)?=\$" || true)
[ -z "$other" ] || fail "platform-core files from another repository: $(echo "$other" | tr '\n' ' ')"

echo "platform-core files checked: $(echo "$records" | wc -l) folders, all from github-platform-core ($urls)"
