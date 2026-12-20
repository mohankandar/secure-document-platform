#!/usr/bin/env bash
# Tests for check-platform-core-origin.sh. Runs in CI before the check; locally:
# bash scripts/ci/check-platform-core-origin.test.sh
set -uo pipefail

check="$(cd "$(dirname "$0")" && pwd)/check-platform-core-origin.sh"
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
passed=0 failed=0
url=https://maven.pkg.github.com/example-owner/platform-core
hash=$(printf %s "$url" | sha1sum | cut -c1-40)
other=$(printf %s "$url-other" | sha1sum | cut -c1-40)

pom() { # pom <file> <url lines...>
    local f=$1; shift
    { echo '<project><repositories>'; for u in "$@"; do echo "<repository><url>$u</url></repository>"; done
      echo '</repositories></project>'; } > "$f"
}

# fresh <case>: a local repository with one good version folder, a pom naming $url
fresh() {
    local c="$dir/$1"; rm -rf "$c"
    mkdir -p "$c/m2/com/documentplatform/platform/a/1.0"
    : > "$c/m2/com/documentplatform/platform/a/1.0/a-1.0.jar"
    : > "$c/m2/com/documentplatform/platform/a/1.0/a-1.0.pom"
    printf '#NOTE: x\n#date\na-1.0.jar>github-platform-core=\na-1.0.pom>github-platform-core-%s=\n' "$hash" \
        > "$c/m2/com/documentplatform/platform/a/1.0/_remote.repositories"
    pom "$c/pom.xml" "$url"
    echo "$c"
}

expect() { # expect <pass|fail> <name> <case dir>
    local want=$1 name=$2 c=$3 code
    bash "$check" "$c/m2" "$c/pom.xml" > "$dir/out" 2>&1; code=$?
    if { [ "$want" = pass ] && [ $code -eq 0 ]; } || { [ "$want" = fail ] && [ $code -ne 0 ] && grep -q '::error::' "$dir/out"; }; then
        passed=$((passed + 1))
    else
        failed=$((failed + 1)); echo "FAIL: $name (exit $code)"; cat "$dir/out"
    fi
}
rec() { echo "$1/m2/com/documentplatform/platform/a/1.0/_remote.repositories"; }

c=$(fresh plain); expect pass "the plain name and the name with this address's hash pass" "$c"

c=$(fresh other-hash); echo "a-1.0.jar>github-platform-core-$other=" >> "$(rec "$c")"
expect fail "the same name with another address's hash fails" "$c"

c=$(fresh one-digit); echo "a-1.0.jar>github-platform-core-${hash%?}0=" >> "$(rec "$c")"
[ "${hash: -1}" = 0 ] && sed -i "s/${hash%?}0=/${hash%?}1=/" "$(rec "$c")"
expect fail "the hash with one other hex digit fails" "$c"

c=$(fresh central); echo "a-1.0.jar>central=" >> "$(rec "$c")"; expect fail "a file from central fails" "$c"
c=$(fresh evil); echo "a-1.0.jar>github-platform-core-evil=" >> "$(rec "$c")"; expect fail "a look-alike name fails" "$c"
c=$(fresh local); echo "a-1.0.jar>=" >> "$(rec "$c")"; expect fail "a file installed locally fails" "$c"

c=$(fresh no-record); mkdir -p "$c/m2/com/documentplatform/platform/b/2.0"; : > "$c/m2/com/documentplatform/platform/b/2.0/b-2.0.jar"
expect fail "a version folder with a jar and no origin record fails" "$c"

c=$(fresh no-files); rm -rf "$c/m2/com/documentplatform"; expect fail "no platform-core files at all fails" "$c"
c=$(fresh no-url); pom "$c/pom.xml"; expect fail "a pom naming no platform-core address fails" "$c"
c=$(fresh two-urls); pom "$c/pom.xml" "$url" "$url-other"; expect fail "a pom naming two platform-core addresses fails" "$c"

echo "check-platform-core-origin tests: $passed passed, $failed failed"
[ "$failed" -eq 0 ]
