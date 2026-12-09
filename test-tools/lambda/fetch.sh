#!/usr/bin/env bash
# Task 0306: copies the proof machine's round results home (runs on the owner's machine, Git Bash).
#   test-tools/lambda/fetch.sh <ip> <local-folder>
# Brings the scorecards (owner-run's results folder) and the last run's log; no document, no database.
set -euo pipefail
ip=$1; dest=$2
key=~/.ssh/lexavault-lambda
mkdir -p "$dest"
scp -q -r -i "$key" -o BatchMode=yes "ubuntu@$ip:lexavault/repo/test-tools/owner-run/results" "$dest/"
scp -q -i "$key" -o BatchMode=yes "ubuntu@$ip:lexavault/last-run.log" "$dest/" || true
echo "fetched to $dest: $(ls "$dest/results" | wc -l) result files"
