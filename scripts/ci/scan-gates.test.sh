#!/usr/bin/env bash
# Tests for scan-gates.sh (P1-B security scans, musts 1 and 2). Runs in CI before the scans; locally: bash scripts/ci/scan-gates.test.sh
set -uo pipefail

gate="$(cd "$(dirname "$0")" && pwd)/scan-gates.sh"
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
passed=0 failed=0

expect() { # expect <pass|fail> <expected output or -> <name> <args...>
    local want=$1 out=$2 name=$3; shift 3
    local got code
    got=$(bash "$gate" "$@" 2> "$dir/err"); code=$?
    if { [ "$want" = pass ] && [ $code -eq 0 ] && { [ "$out" = - ] || [ "$got" = "$out" ]; }; } \
        || { [ "$want" = fail ] && [ $code -ne 0 ] && grep -q '::error::' "$dir/err"; }; then
        passed=$((passed + 1))
    else
        failed=$((failed + 1)); echo "FAIL: $name (exit $code, output '$got')"; cat "$dir/err"
    fi
}

# Semgrep
echo '{"results":[],"errors":[]}' > "$dir/sg-clean.json"
echo '{"results":[{"extra":{"severity":"ERROR"}},{"extra":{"severity":"WARNING"}}],"errors":[]}' > "$dir/sg-found.json"
echo '{"results":[],"errors":[{"level":"error","type":"Rule download failed"}]}' > "$dir/sg-error.json"
echo '{"results":[],"errors":[{"level":"warn","type":"Syntax error"}]}' > "$dir/sg-warn.json"
echo '{"results":[]}' > "$dir/sg-no-errors-key.json"
echo 'not json' > "$dir/sg-garbage.json"
: > "$dir/sg-empty.json"

expect pass "0 0" "semgrep: a clean scan passes with its counts" semgrep "$dir/sg-clean.json" 0
expect pass "2 1" "semgrep: findings are counted (the job then fails on the count)" semgrep "$dir/sg-found.json" 1
expect pass "0 0" "semgrep: a warning-level error does not stop the scan" semgrep "$dir/sg-warn.json" 0
expect fail - "semgrep: an error-level error fails" semgrep "$dir/sg-error.json" 0
expect fail - "semgrep: exit code 2 (fatal) fails even with empty results" semgrep "$dir/sg-clean.json" 2
expect fail - "semgrep: exit code 7 (config) fails" semgrep "$dir/sg-clean.json" 7
expect fail - "semgrep: no results file fails" semgrep "$dir/missing.json" 0
expect fail - "semgrep: an empty results file fails" semgrep "$dir/sg-empty.json" 0
expect fail - "semgrep: a file that is not JSON fails" semgrep "$dir/sg-garbage.json" 0
expect fail - "semgrep: a report without its errors list fails" semgrep "$dir/sg-no-errors-key.json" 0

# npm audit
today=$(date -u +%Y-%m-%d)
printf '# accepted\nGHSA-aaaa-bbbb-cccc exp:2999-01-01 reason\nGHSA-dddd-eeee-ffff exp:2000-01-01 expired\n' > "$dir/accepted"
echo '{"auditReportVersion":2,"vulnerabilities":{},"metadata":{}}' > "$dir/na-clean.json"
cat > "$dir/na-found.json" <<'EOF'
{"auditReportVersion":2,"vulnerabilities":{
 "a":{"via":[{"severity":"high","url":"https://github.com/advisories/GHSA-aaaa-bbbb-cccc"}]},
 "b":{"via":[{"severity":"critical","url":"https://github.com/advisories/GHSA-dddd-eeee-ffff"}]},
 "c":{"via":[{"severity":"high","url":"https://github.com/advisories/GHSA-1111-2222-3333"},"a"]},
 "d":{"via":[{"severity":"moderate","url":"https://github.com/advisories/GHSA-4444-5555-6666"}]}}}
EOF
echo '{"error":{"code":"ENOAUDIT","summary":"audit endpoint returned an error"}}' > "$dir/na-error.json"
echo '{"message":"Service Unavailable"}' > "$dir/na-other.json"
echo '{"vulnerabilities":{},"error":{"code":"E500"}}' > "$dir/na-both.json"
: > "$dir/na-empty.json"

expect pass "0" "npm audit: a clean report passes with 0" npm-audit "$dir/na-clean.json" "$dir/accepted"
expect pass "2" "npm audit: High/Critical counted; an accepted id in date is left out, an expired one is not" npm-audit "$dir/na-found.json" "$dir/accepted"
expect fail - "npm audit: a registry error answer fails (it used to count 0)" npm-audit "$dir/na-error.json" "$dir/accepted"
expect fail - "npm audit: an answer without vulnerabilities fails" npm-audit "$dir/na-other.json" "$dir/accepted"
expect fail - "npm audit: a report that carries an error fails" npm-audit "$dir/na-both.json" "$dir/accepted"
expect fail - "npm audit: empty output fails" npm-audit "$dir/na-empty.json" "$dir/accepted"
expect fail - "npm audit: no report fails" npm-audit "$dir/none.json" "$dir/accepted"
expect fail - "npm audit: a missing accepted list fails" npm-audit "$dir/na-clean.json" "$dir/no-such-list"
expect fail - "usage: an unknown gate fails" trivy x y

echo "scan-gates: ${passed} passed, ${failed} failed (as of ${today})"
[ "$failed" = 0 ]
