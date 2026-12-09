#!/usr/bin/env bash
# Task 0306: packs what a Lambda proof machine needs and copies it there (runs on the owner's machine, Git Bash).
#
#   test-tools/lambda/push.sh <ip> <code-worktree> <set-folder>...
#   e.g. test-tools/lambda/push.sh 68.209.104.105 /c/dev/lexavault/lv-b-merge-r11 watched-drops-v6d watched-drops-v6 watched-drops-v6e
#
# <code-worktree> is the checkout under test, with its jar already built (mvn -Pdev-build verify). Its commit goes over
# as a git bundle; owner-run's Linux support (this checkout's change, until merged) goes as a patch.
# Sent: the bundle, the API jar, lexavault-ai.properties (AI server link and model names; no key or password in it,
# checked below), the named made-up test sets and their answer keys, docTR's model files, the scorer's PDFBox jars.
# Never sent: anything under C:\dev\sdv\secrets, any .env file, ts1h unless it is named, any real document.
set -euo pipefail
ip=$1; code=$2; shift 2
[ $# -gt 0 ] || { echo 'name at least one set folder'; exit 1; }
here=$(cd "$(dirname "$0")" && pwd); tools=$(cd "$here/../.." && pwd)
key=~/.ssh/lexavault-lambda
ssh_() { ssh -i "$key" -o StrictHostKeyChecking=accept-new -o BatchMode=yes "ubuntu@$ip" "$@"; }
pdfs=/c/dev/lexavault/test-pdfs; sets=/c/dev/lexavault/queue/test-sets
models=/c/dev/lexavault/secure-document-platform/reading-service/models
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
for s in "$@"; do
  case "$s" in watched-drops-*) ;; *) echo "STOPPED: $s is not a made-up watched-drops set"; exit 1 ;; esac
  case "$s" in *ts1h*) [ "${LV_SEND_TS1H:-}" = yes ] || { echo 'STOPPED: ts1h goes only when asked (LV_SEND_TS1H=yes)'; exit 1; } ;; esac
  [ -d "$pdfs/$s" ] || { echo "STOPPED: no $pdfs/$s"; exit 1; }
done
props="$code/lexavault-ai.properties"
[ -f "$props" ] || { echo "STOPPED: no lexavault-ai.properties in $code"; exit 1; }
if grep -qiE '(key|token|password|secret)[^=]*=' "$props"; then echo 'STOPPED: the settings file holds a key, token or password line; not sent'; exit 1; fi
jar=$(ls "$code"/backend/securedoc-api/target/securedoc-api-*-SNAPSHOT.jar)

git -C "$code" rev-parse HEAD > "$out/commit"
git -C "$code" bundle create "$out/repo.bundle" HEAD 2>/dev/null
mkdir "$out/jars"; cp "$jar" "$out/jars/"
# The database install step runs the setup jar (scripts/lib/LexaVaultTools.ps1).
cp "$code"/backend/securedoc-setup/target/securedoc-setup-*-SNAPSHOT.jar "$out/jars/"
cp "$props" "$out/"
# owner-run's Linux support as a patch (applied on the instance only where the commit lacks it), so a branch's own
# sets and options stay as they are.
git -C "$tools" diff "$(git -C "$tools" merge-base HEAD origin/next)" -- test-tools/owner-run/owner-run.mjs test-tools/owner-run/readings.mjs > "$out/linux.patch"
tar -czf "$out/sets.tgz" -C "$pdfs" "$@"
( cd "$sets" && ls "${@/%/-expected.json}" 2>/dev/null | xargs -r tar -czf "$out/expected.tgz" ) || true
[ -f "$out/expected.tgz" ] || tar -czf "$out/expected.tgz" -T /dev/null
tar -czf "$out/reading-models.tgz" -C "$models" .
pdfbox=$(grep -oE '<pdfbox\.version>[^<]+' "$code/backend/pom.xml" | cut -d'>' -f2)
m2=~/.m2/repository
( cd "$m2" && tar -czf "$out/m2-scorer.tgz" org/apache/pdfbox/{pdfbox,fontbox,pdfbox-io}/"$pdfbox" commons-logging/commons-logging )
cp "$here/setup.sh" "$here/run.sh" "$out/"
echo "sending $(du -sh "$out" | cut -f1) (commit $(cut -c1-8 "$out/commit"), sets: $*)"
ssh_ 'mkdir -p ~/lv-in'
scp -q -r -i "$key" -o BatchMode=yes "$out"/* "ubuntu@$ip:lv-in/"
echo 'sent; next: ssh ... bash ~/lv-in/setup.sh'
