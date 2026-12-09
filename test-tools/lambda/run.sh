#!/usr/bin/env bash
# Task 0306: one owner-run round on the Lambda proof machine (runs ON THE INSTANCE, after setup.sh).
#   ssh -i ~/.ssh/lexavault-lambda ubuntu@<ip> 'bash ~/lv-in/run.sh --sets v6d,v6,v6e --reading python --fresh-db'
# Any owner-run options pass through; the test sets are read from ~/lexavault/test-pdfs. The log is ~/lexavault/last-run.log.
set -euo pipefail
LV=~/lexavault
curl -sf 127.0.0.1:8765/v1/health >/dev/null || { echo 'STOPPED: the reading service is down; run setup.sh again'; exit 1; }
curl -sf 127.0.0.1:11434/api/tags >/dev/null || { echo 'STOPPED: the AI server is down: sudo systemctl start ollama'; exit 1; }
cd "$LV/repo"
# sg: the docker group from setup.sh applies without logging in again.
sg docker -c "node test-tools/owner-run/owner-run.mjs --test-pdfs $LV/test-pdfs $(printf '%q ' "$@")" 2>&1 | tee "$LV/last-run.log"
