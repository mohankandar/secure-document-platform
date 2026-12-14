#!/bin/sh
# The made-up ID set (idgen.py) in the throwaway container timeshare/build-ts1.sh uses:
#   docker run --rm -v "<worktree>/test-tools:/tools:ro" -v "C:/dev/lexavault/test-pdfs:/out" \
#     -v "<home>/.m2/repository/com/google/zxing/core/3.5.3:/zxing:ro" python:3.13-slim sh /tools/idset/build-id1.sh
# B17: the licence back's PDF417 is drawn and read by ../lib/barcode/Barcode.java with ZXing core 3.5.3 (the product's own
# dependency, mounted from the local Maven repository) on the container's JDK.
# Writes /out/watched-drops-id1w with its _index.json (the answer key, values inside: never paste it into a queue).
set -eu
apt-get update -qq >/dev/null
DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends openjdk-21-jdk-headless poppler-utils tesseract-ocr fonts-liberation fonts-crosextra-carlito \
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

cd /tools/idset
python3 -B idgen_test.py
[ "${TESTS_ONLY:-0}" = 1 ] && exit 0
SETNAME=id1w python3 -B idgen.py "${ID_OUT:-/out/watched-drops-id1w}" 20261213 28
