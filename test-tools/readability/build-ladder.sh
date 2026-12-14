#!/bin/sh
# Builds the readability damage ladder (ladder.py) inside a throwaway container. Run from Git Bash:
#   docker run --rm -v "C:/dev/lexavault/lv-b-batches/test-tools:/tools:ro" -v "C:/dev/lexavault/test-pdfs:/pdfs" \
#     -v "C:/dev/lexavault/queue/test-sets:/keys:ro" python:3.13-slim sh /tools/readability/build-ladder.sh
set -eu
apt-get update -qq >/dev/null
DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends poppler-utils >/dev/null
pip install -q --no-cache-dir --root-user-action=ignore pillow
rm -rf /pdfs/readability-ladder
python3 -B /tools/readability/ladder.py /keys/watched-drops-ts1w-expected.json /pdfs /pdfs/readability-ladder
