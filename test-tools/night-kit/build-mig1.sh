#!/bin/sh
# Task 0299: builds the night kit's made-up migration set `mig1` with B's timeshare generator (task 0289), read-only.
# Runs inside a throwaway Linux container; the setup lines are copied from test-tools/timeshare/build-ts1.sh (B asked
# that script be left as it is). The generator's folders come from B's branch, exported to a scratch folder:
#   git archive <0289 commit> test-tools/timeshare test-tools/v6b test-tools/owner-run/sets | tar -x -C <scratch>
#   docker run --rm --name lexavault-0299-gen --cpus 2 -v "<scratch>/test-tools:/tools:ro" \
#     -v "C:/dev/lexavault/test-pdfs:/out" -v "<this folder>:/kit:ro" -e CASES=250 python:3.13-slim sh /kit/build-mig1.sh
# Writes /out/migration-mig1 with its _index.json and /out/mig1-check.log (it holds values: never paste it anywhere).
# Its own seed, far from ts1w's and ts1h's; never writes or reads their folders.
set -eu
SEED=77029901
CASES=${CASES:-250}
OUT=/out/migration-mig1
case "$OUT" in *ts1w*|*ts1h*) echo "STOPPED: never the timeshare parts"; exit 1;; esac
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
python3 -B -c "import re,os,sys; src=open('/tools/v6b/v6bgen.py').read(); fd=re.search(r\"FD = '([^']+)'\",src).group(1); miss=[fd+f for f in re.findall(r\"FD \+ '([^']+)'\",src) if not os.path.exists(fd+f)]; print('missing fonts:',miss) if miss else None; sys.exit(1 if miss else 0)"
[ -e "$OUT" ] && { echo "STOPPED: $OUT exists; remove it by hand first"; exit 1; }
cd /tools/timeshare
SETNAME=mig1 python3 -B tsgen.py "$OUT" "$SEED" "$CASES"
python3 -B /tools/owner-run/sets/check_v6.py "$OUT" --annotate > /out/mig1-check.log
# Counts only on the screen.
python3 -B ts_counts.py "$OUT/_index.json" | head -40
echo "pdfs: $(find "$OUT" -name '*.pdf' | wc -l)"
