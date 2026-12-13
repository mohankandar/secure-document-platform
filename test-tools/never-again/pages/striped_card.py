"""Design chat 13 Dec 18:10, for 0344's bar: made-up never-again pages with a card number on a striped, faxed scan,
which the picture AI can read and OCR cannot. Each page is a one-page card authorisation, all of it made up (seeded),
rendered at 200 dpi and then struck through with a fax's dropped scan lines and a dot-matrix head's columns, in a few
strengths. The answer key (with the values) goes beside the pages as _index.json in the test pages folder, never into
the repository; this script prints names and counts only.

Runs in a throwaway container (fonts-dejavu-core, pillow):
    docker run --rm -v "C:/dev/lexavault/lv-b-batches/test-tools:/tools:ro" -v "C:/dev/lexavault/test-pdfs:/out" \
      python:3.13-slim sh -c "apt-get update -qq >/dev/null && apt-get install -y -qq fonts-dejavu-core >/dev/null \
        && pip install -q --root-user-action=ignore pillow && python3 -B /tools/never-again/pages/striped_card.py /out/watched-drops-na1"
"""
import json, os, random, sys
from PIL import Image, ImageDraw, ImageFont

DPI = 200
W, H = int(8.5 * DPI), int(11 * DPI)
MONO = '/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf'
SANS = '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'
BOLD = '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
# (name, keep every n-th pixel column of the print head, scan lines dropped every n rows, line thickness, speckle share,
#  values only: a clean pre-printed form whose values a dot-matrix printer filled in, so only the values are striped)
STRENGTHS = [('light', 2, 5, 1, 0.0002, False), ('medium', 2, 4, 1, 0.004, False), ('heavy', 3, 4, 2, 0.006, False),
             ('worst', 3, 3, 2, 0.008, False), ('form-values-2', 2, 6, 1, 0.0, True), ('form-values-3', 3, 6, 1, 0.0, True)]
FIRST = ['Marguerite', 'Desmond', 'Ingrid', 'Thaddeus', 'Odalys', 'Wendell']
LAST = ['Quillfeather', 'Barrowcliffe', 'Tennant-Ruiz', 'Okonkwo-Hale', 'Vasquez-Lind', 'Prewitt']


def luhn_card(r, prefix, length):
    digits = [int(c) for c in prefix] + [r.randrange(10) for _ in range(length - len(prefix) - 1)]
    total = 0
    for i, d in enumerate(reversed(digits)):
        d = d * 2 if i % 2 == 0 else d
        total += d - 9 if d > 9 else d
    return ''.join(map(str, digits)) + str((10 - total % 10) % 10)


def grouped(card):
    return ' '.join(card[i:i + 4] for i in range(0, len(card), 4))


def page(r):
    """The clean page and its key: cover (card number, expiry) and must-not (contract number, phone), with boxes."""
    im = Image.new('L', (W, H), 255)
    d = ImageDraw.Draw(im)
    f_head, f_lab, f_val = ImageFont.truetype(BOLD, 46), ImageFont.truetype(SANS, 30), ImageFont.truetype(MONO, 38)
    d.text((150, 150), 'CREDIT CARD AUTHORIZATION', font=f_head, fill=0)
    d.text((150, 230), 'Please fax the signed form to the resort office.', font=f_lab, fill=0)
    name = f'{r.choice(FIRST)} {r.choice(LAST)}'
    contract = f'{r.randrange(700, 800)}-{r.randrange(100000, 999999)}-{r.randrange(100, 999)}'
    phone = f'(555) 01{r.randrange(10)}-{r.randrange(1000, 9999)}'
    card = luhn_card(r, r.choice(['4', '51', '52', '53']), 16)
    expiry = f'{r.randrange(1, 13):02d}/{r.randrange(27, 32)}'
    cover, keep, places, value_px = [], [], [], []
    y = 360
    for label, value, kind in [('Cardholder name', name, None), ('Agreement No.', contract, 'keep'), ('Telephone', phone, 'keep'),
                               ('Card number', grouped(card), 'cover'), ('Expiration date', expiry, 'cover')]:
        d.text((150, y), label, font=f_lab, fill=0)
        lb = d.textbbox((150, y), label, font=f_lab)
        d.text((150, y + 45), value, font=f_val, fill=0)
        vb = d.textbbox((150, y + 45), value, font=f_val)
        value_px.append(vb)
        frac = lambda b: [round(b[0] / W, 4), round(b[1] / H, 4), round((b[2] - b[0]) / W, 4), round((b[3] - b[1]) / H, 4)]
        if kind == 'cover':
            cover.append(['Credit card number' if label == 'Card number' else 'Card expiry', value, 1])
            places.append(dict(list='expected', i=len(cover) - 1, label=label, value_box=frac(vb), label_box=frac(lb)))
        elif kind == 'keep':
            keep.append(['contract number' if label.startswith('Agreement') else 'phone', value, 1])
            places.append(dict(list='must_not', i=len(keep) - 1, label=label, value_box=frac(vb), label_box=frac(lb)))
        y += 150
    d.text((150, y + 60), 'Cardholder signature ____________________________   Date ____________', font=f_lab, fill=0)
    return im, cover, keep, places, value_px


def striped(im, r, column, gap, thick, speckle, only=None):
    """A dot-matrix print (only every column-th pixel column inked) sent by fax (a scan line dropped every gap rows).
    only: the boxes (pixels) the dot-matrix printer filled in, striped both ways; elsewhere the page is the clean
    pre-printed form."""
    px = im.load()
    out = Image.new('L', (W, H), 255)
    o = out.load()
    inside = lambda x, y: only is None or any(b[0] <= x <= b[2] and b[1] <= y <= b[3] for b in only)
    for yy in range(H):
        dropped = yy % gap < thick  # the fax dropped this scan line (or, on a form, the print head skipped it)
        if dropped and only is None:
            continue
        for xx in range(W):
            if px[xx, yy] < 128 and (not inside(xx, yy) or (xx % column == 0 and not dropped)):
                o[xx, yy] = 0
    for _ in range(int(W * H * speckle)):
        o[r.randrange(W), r.randrange(H)] = 0
    return out


def main(out_dir):
    os.makedirs(out_dir, exist_ok=True)
    r = random.Random(20261213)
    documents = []
    for n, (name, column, gap, thick, speckle, values_only) in enumerate(STRENGTHS, 1):
        clean, cover, keep, places, value_px = page(r)
        file = f'na1-{n:02d}-striped-fax-card-{name}.pdf'
        striped(clean, r, column, gap, thick, speckle, value_px if values_only else None).convert('RGB').save(os.path.join(out_dir, file), resolution=DPI)
        documents.append(dict(folder='', file=file, type='Credit card authorization (never-again page)',
                              rendering=f'scanned (striped fax: column {column}, line gap {gap}, thickness {thick}'
                              + (', values only on a clean form)' if values_only else ')'),
                              pages=1, expected=cover, must_not=keep, not_human_readable=[], places=places))
    with open(os.path.join(out_dir, '_index.json'), 'w') as f:
        json.dump(dict(set='watched-drops-na1', about='never-again pages (design chat 13 Dec 18:10); made-up values',
                       documents=documents), f, indent=1)
    print(f'{len(documents)} pages written to {out_dir}')


if __name__ == '__main__':
    main(sys.argv[1])
