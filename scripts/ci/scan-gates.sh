#!/usr/bin/env bash
# P1-B security scans, musts 1 and 2 (docs/work/P1-B-security-scans.md): the CI scan gates fail when the scanner fails.
# A scan that did not run, or ran with errors, never counts as "nothing found".
#
#   scan-gates.sh semgrep <results.json> <semgrep exit code>
#       Prints "<results> <results at ERROR>". Fails (exit 1, with a ::error:: line) when the exit code is not 0 or 1,
#       the file is missing or not Semgrep's JSON, or Semgrep reports an error of level "error".
#   scan-gates.sh npm-audit <audit.json> <accepted file (.trivyignore)>
#       Prints the number of High or Critical advisories not accepted (a GHSA id in the accepted file whose line has an
#       exp:YYYY-MM-DD date not yet passed). Fails when the file is missing or is not npm audit's report (an error answer
#       from the registry, empty output, anything without a "vulnerabilities" object).
#
# Counts only: no finding's name or place is printed (docs/install/ci.md).
set -euo pipefail

fail() { echo "::error::$1" >&2; exit 1; }

semgrep_gate() {
    local results=$1 code=$2
    case "$code" in 0|1) ;; *) fail "code scan: Semgrep stopped with exit code ${code}; the scan did not finish" ;; esac
    [ -s "$results" ] || fail "code scan: Semgrep wrote no results file"
    jq -e 'type == "object" and (.results | type == "array") and (.errors | type == "array")' "$results" > /dev/null 2>&1 \
        || fail "code scan: the results file is not Semgrep's report"
    local errors
    errors=$(jq '[.errors[] | select((.level // "error") == "error")] | length' "$results")
    [ "$errors" = 0 ] || fail "code scan: Semgrep reported ${errors} error(s); the scan is incomplete"
    jq -r '"\(.results | length) \([.results[] | select(.extra.severity == "ERROR")] | length)"' "$results"
}

npm_audit_gate() {
    local report=$1 accepted=$2
    [ -s "$report" ] || fail "npm audit: no report (npm audit wrote nothing)"
    [ -f "$accepted" ] || fail "npm audit: the accepted list ${accepted} is missing"
    jq -e 'type == "object" and (.vulnerabilities | type == "object") and (has("error") | not)' "$report" > /dev/null 2>&1 \
        || fail "npm audit: the answer is not an audit report (registry error or no data); the audit did not run"
    jq --rawfile acc "$accepted" '(now | strftime("%Y-%m-%d")) as $today
        | ($acc | split("\n") | map(select(startswith("#") | not)
            | select(((first(scan("exp:([0-9]{4}-[0-9]{2}-[0-9]{2})")) // [null])[0]) as $d | $d != null and $d >= $today))
          | join(" ") | [scan("GHSA-[0-9a-z]{4}-[0-9a-z]{4}-[0-9a-z]{4}")]) as $ok
        | [.vulnerabilities[]?.via[]? | objects | select(.severity == "high" or .severity == "critical") | .url
           | select(. as $u | any($ok[]; . as $g | $u | endswith($g)) | not)] | unique | length' "$report"
}

case "${1:-}" in
    semgrep) [ $# -eq 3 ] || fail "usage: scan-gates.sh semgrep <results.json> <exit code>"; semgrep_gate "$2" "$3" ;;
    npm-audit) [ $# -eq 3 ] || fail "usage: scan-gates.sh npm-audit <audit.json> <accepted file>"; npm_audit_gate "$2" "$3" ;;
    *) fail "usage: scan-gates.sh semgrep|npm-audit ..." ;;
esac
