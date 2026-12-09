#!/bin/sh
# Task 0289: builds the timeshare set's two parts inside a throwaway Linux container (fonts and poppler as v6bgen.py needs).
# Run from Windows (Git Bash), with the repository's test-tools and the test-pdfs folder mounted:
#   docker run --rm -v "C:/dev/lexavault/lv-b-0289/test-tools:/tools:ro" -v "C:/dev/lexavault/test-pdfs:/out" \
#     python:3.13-slim sh /tools/timeshare/build-ts1.sh
# Writes /out/watched-drops-ts1w and /out/watched-drops-ts1h, each with its _index.json (the expected file), and the
# check logs /out/ts1w-check.log and /out/ts1h-check.log (they hold values: never paste them into a queue or chat).
set -eu
apt-get update -qq >/dev/null
DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends poppler-utils tesseract-ocr fonts-liberation fonts-crosextra-carlito \
  fonts-crosextra-caladea fonts-dejavu-core fonts-humor-sans fonts-liberation-sans-narrow >/dev/null
pip install -q --no-cache-dir --root-user-action=ignore pillow reportlab
# v6bgen.py names two fonts by their Google Fonts paths. Stand-ins from the Debian packages above (all free licences):
# Caladea for Crimson Text, Humor Sans (a TTF; Comic Neue ships only as OTF, which reportlab cannot load) for the
# handwriting font.
G=/usr/share/fonts/truetype/google-fonts/ofl
mkdir -p $G/crimsontext $G/comicrelief
ln -sf /usr/share/fonts/truetype/crosextra/Caladea-Regular.ttf $G/crimsontext/CrimsonText-Regular.ttf
ln -sf /usr/share/fonts/truetype/crosextra/Caladea-Bold.ttf $G/crimsontext/CrimsonText-Bold.ttf
HAND=/usr/share/fonts/truetype/humor-sans/Humor-Sans.ttf
[ -f "$HAND" ] || { echo "STOPPED: no handwriting TTF at $HAND"; exit 1; }
ln -sf "$HAND" $G/comicrelief/ComicRelief-Regular.ttf

# Every font file v6bgen.py names must be there before anything is built.
python3 -B -c "import re,os,sys; src=open('/tools/v6b/v6bgen.py').read(); fd=re.search(r\"FD = '([^']+)'\",src).group(1); miss=[fd+f for f in re.findall(r\"FD \+ '([^']+)'\",src) if not os.path.exists(fd+f)]; print('missing fonts:',miss) if miss else None; sys.exit(1 if miss else 0)"

cd /tools/timeshare
python3 -B tsgen_test.py
python3 -B ts_traps_test.py
# TESTS_ONLY=1: stop after the tests (no build).
[ "${TESTS_ONLY:-0}" = 1 ] && exit 0
SETNAME=ts1w python3 -B tsgen.py /out/watched-drops-ts1w 20261209 60
SETNAME=ts1h python3 -B tsgen.py /out/watched-drops-ts1h 20261231 30
python3 -B /tools/owner-run/sets/check_v6.py /out/watched-drops-ts1w --annotate > /out/ts1w-check.log
python3 -B /tools/owner-run/sets/check_v6.py /out/watched-drops-ts1h --annotate > /out/ts1h-check.log
# Counts only on the screen.
grep -E '^(documents|typed docs|image/scanned)' /out/ts1w-check.log | sed 's/^/ts1w: /'
grep -E '^(documents|typed docs|image/scanned)' /out/ts1h-check.log | sed 's/^/ts1h: /'
