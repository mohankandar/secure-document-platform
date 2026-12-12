#!/bin/sh
# Task 0331 (design chat 11 Dec 20:22; owner 16:35: the final held-back proof set grows to about 1,000 contracts):
# the second held-back parts, two-thirds timeshare and one-third financial, from the same generators as ts1 (0289) and
# fs1 (0321) with their own seeds. Never tuned or calibrated on: owner-run scores them only with --held-back, alone.
# Run from Windows (Git Bash) in a throwaway container, as build-ts1.sh and build-fs1.sh are:
#   docker run --rm -v "C:/dev/lexavault/<checkout>/test-tools:/tools:ro" -v "C:/dev/lexavault/test-pdfs:/out" \
#     python:3.13-slim sh /tools/heldback/build-hb1k.sh
# Writes /out/watched-drops-ts2h (667 cases) and /out/watched-drops-fs2h (333 cases), each with its _index.json (the
# answer key), and the check logs /out/ts2h-check.log and /out/fs2h-check.log (they hold values: never paste them into a
# queue or chat). Counts only on the screen.
set -eu
apt-get update -qq >/dev/null
DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends poppler-utils tesseract-ocr fonts-liberation fonts-crosextra-carlito \
  fonts-crosextra-caladea fonts-dejavu-core fonts-humor-sans fonts-liberation-sans-narrow >/dev/null
pip install -q --no-cache-dir --root-user-action=ignore pillow reportlab
G=/usr/share/fonts/truetype/google-fonts/ofl
mkdir -p $G/crimsontext $G/comicrelief
ln -sf /usr/share/fonts/truetype/crosextra/Caladea-Regular.ttf $G/crimsontext/CrimsonText-Regular.ttf
ln -sf /usr/share/fonts/truetype/crosextra/Caladea-Bold.ttf $G/crimsontext/CrimsonText-Bold.ttf
HAND=/usr/share/fonts/truetype/humor-sans/Humor-Sans.ttf
[ -f "$HAND" ] || { echo "STOPPED: no handwriting TTF at $HAND"; exit 1; }
ln -sf "$HAND" $G/comicrelief/ComicRelief-Regular.ttf
for o in /out/watched-drops-ts2h /out/watched-drops-fs2h; do [ -e "$o" ] && { echo "STOPPED: $o exists (never overwritten)"; exit 1; }; done
echo "ts2h start $(date -u +%H:%M:%S)"
( cd /tools/timeshare && SETNAME=ts2h python3 -B tsgen.py /out/watched-drops-ts2h 20270107 667 > /dev/null )
echo "fs2h start $(date -u +%H:%M:%S)"
( cd /tools/finset && SETNAME=fs2h python3 -B fsgen.py /out/watched-drops-fs2h 20270114 333 > /out/fs2h-counts.txt )
python3 -B /tools/owner-run/sets/check_v6.py /out/watched-drops-ts2h --annotate > /out/ts2h-check.log
python3 -B /tools/owner-run/sets/check_v6.py /out/watched-drops-fs2h --annotate > /out/fs2h-check.log
grep -E '^(documents|typed docs|image/scanned)' /out/ts2h-check.log | sed 's/^/ts2h: /'
grep -E '^(documents|typed docs|image/scanned)' /out/fs2h-check.log | sed 's/^/fs2h: /'
echo "done $(date -u +%H:%M:%S)"
