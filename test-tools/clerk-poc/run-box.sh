#!/usr/bin/env bash
# 0329 step 1 on a GPU box (B operates; made-up sets only). Usage: bash run-box.sh <step> ...
#   libs                      extract the round-13 jar's libraries once (needs the jar built at $JAR)
#   ask <set> <V1|V3> [par]   ask every page of ~/lexavault/test-pdfs/watched-drops-<set>; resumes where it stopped
#   pack                      tar the answers for home: ~/clerk-0329-answers.tgz
# The answers hold the model's text about made-up pages only. Nothing else leaves the box.
set -euo pipefail
L=${L:-$HOME/lexavault}; JAR=${JAR:-$L/repo/backend/securedoc-api/target/securedoc-api-0.1.0-SNAPSHOT.jar}
H=$(cd "$(dirname "$0")" && pwd); LIBS=$HOME/clerk-0329-libs; OUT=$HOME/clerk-0329-answers
case "$1" in
  libs) mkdir -p "$LIBS" && cd "$LIBS" && unzip -q -o "$JAR" 'BOOT-INF/lib/*' && ls BOOT-INF/lib | wc -l ;;
  ask)  java -cp "$LIBS/BOOT-INF/lib/*" "$H/ClerkAsk.java" --in "$L/test-pdfs/watched-drops-$2" --set "$2" \
          --out "$OUT" --variant "$3" --parallel "${4:-1}" 2>&1 | grep -v -E '^\s+at |DEBUG|INFO ' ;;
  pack) tar -czf "$HOME/clerk-0329-answers.tgz" -C "$HOME" clerk-0329-answers && ls -la "$HOME/clerk-0329-answers.tgz" ;;
  *) echo "libs | ask <set> <V1|V3> [parallel] | pack"; exit 2 ;;
esac
