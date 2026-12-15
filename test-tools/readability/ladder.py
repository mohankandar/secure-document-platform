"""Readability damage ladder (owner 14 Dec 15:15-15:20, order B part 2).

Four made-up pages (credit application, ACH form, state disclosure, voided check) from ts1w contracts outside the
working 10 and the held-back second 10, each at five damage kinds x five levels, rendered at 150 dpi (the scorer's
normal zoom). Every page picture and its damage settings are written beside each other, so the truth marks can be
checked against the settings.

Runs in a throwaway Linux container (poppler and Pillow):
  docker run --rm -v "<test-tools>:/tools:ro" -v "C:/dev/lexavault/test-pdfs:/pdfs" python:3.13-slim \
    sh /tools/readability/build-ladder.sh
Writes /pdfs/readability-ladder/<source>/<kind>-L<n>.png, the level-0 picture, and ladder.json (settings and the key's
value places; never the values).
"""
import json
import os
import random
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFilter

DPI = 150
LEVELS = [1, 2, 3, 4, 5]
SOURCES = [  # (folder, file, page, type): typed pages, plus a voided check (a picture page)
    ('ts1w-21-timeshare-brightwater', '736664450258-04-ts-credit-app.pdf', 1, 'credit application'),
    ('ts1w-24-timeshare-eastman', '736629468384-03-ts-ach-down-payment.pdf', 1, 'ACH form'),
    ('ts1w-21-timeshare-brightwater', '736664450258-03-state-disclosure-sc-signed.pdf', 1, 'state disclosure'),
    ('ts1w-04-timeshare-westbrook', '739011652010-04-voided-check.pdf', 1, 'voided check'),
]

# The settings of each level, written into ladder.json with every picture.
SETTINGS = {
    'stripes': {1: dict(bands=3, height_px=2, shade=255), 2: dict(bands=6, height_px=3, shade=255),
                3: dict(bands=10, height_px=4, shade=255), 4: dict(bands=16, height_px=5, shade=255),
                5: dict(bands=25, height_px=7, shade=255)},
    'fax': {1: dict(threshold=170, speckle=0.002, half_rows=False), 2: dict(threshold=150, speckle=0.006, half_rows=False),
            3: dict(threshold=135, speckle=0.012, half_rows=True), 4: dict(threshold=120, speckle=0.025, half_rows=True),
            5: dict(threshold=105, speckle=0.045, half_rows=True)},
    'blur': {1: dict(radius_px=0.6), 2: dict(radius_px=1.0), 3: dict(radius_px=1.5), 4: dict(radius_px=2.2),
             5: dict(radius_px=3.0)},
    'low-contrast': {1: dict(ink_share=0.6), 2: dict(ink_share=0.4), 3: dict(ink_share=0.25), 4: dict(ink_share=0.15),
                     5: dict(ink_share=0.08)},
    'smudge': {1: dict(alpha=0.25, shade=60), 2: dict(alpha=0.45, shade=60), 3: dict(alpha=0.65, shade=50),
               4: dict(alpha=0.82, shade=40), 5: dict(alpha=0.95, shade=30)},
}


def render(pdf, page):
    with tempfile.TemporaryDirectory() as t:
        subprocess.run(['pdftoppm', '-f', str(page), '-l', str(page), '-r', str(DPI), '-gray', '-png', pdf,
                        os.path.join(t, 'p')], check=True)
        name = [f for f in os.listdir(t) if f.endswith('.png')][0]
        return Image.open(os.path.join(t, name)).convert('L').copy()


def stripes(im, s, rng):
    im = im.copy()
    d = ImageDraw.Draw(im)
    W, H = im.size
    for _ in range(s['bands']):
        y = rng.uniform(0, H - s['height_px'])
        d.rectangle([0, y, W, y + s['height_px']], fill=s['shade'])
    return im


def fax(im, s, rng):
    if s['half_rows']:
        W, H = im.size
        im = im.resize((W, H // 2), Image.BILINEAR).resize((W, H), Image.NEAREST)
    im = im.point(lambda v: 0 if v < s['threshold'] else 255)
    px = im.load()
    W, H = im.size
    for _ in range(int(W * H * s['speckle'])):
        x, y = rng.randrange(W), rng.randrange(H)
        px[x, y] = 0 if px[x, y] else 255
    return im


def blur(im, s, rng):
    return im.filter(ImageFilter.GaussianBlur(s['radius_px']))


def low_contrast(im, s, rng):
    k = s['ink_share']
    return im.point(lambda v: int(255 - (255 - v) * k))


def smudge(im, s, rng, box):
    """A smudge over one value: an ellipse of dark ink over the value's place, blended at the level's strength."""
    W, H = im.size
    x0, y0, w, h = box[0] * W, box[1] * H, box[2] * W, box[3] * H
    mask = Image.new('L', im.size, 0)
    d = ImageDraw.Draw(mask)
    d.ellipse([x0 - 0.08 * w, y0 - 0.6 * h, x0 + 1.08 * w, y0 + 1.6 * h], fill=int(255 * s['alpha']))
    mask = mask.filter(ImageFilter.GaussianBlur(max(2, h * 0.2)))
    ink = Image.new('L', im.size, s['shade'])
    return Image.composite(ink, im, mask)


KINDS = {'stripes': stripes, 'fax': fax, 'blur': blur, 'low-contrast': low_contrast}


def main(key_path, pdfs, out):
    key = json.load(open(key_path))
    docs = {d['file']: d for d in key['documents']}
    ladder = {'dpi': DPI, 'settings': SETTINGS, 'pages': []}
    for folder, file, page, kind_of_page in SOURCES:
        d = docs[file]
        places = [dict(list=p['list'], i=p['i'], label=(d['expected'] if p['list'] == 'expected' else d['must_not'])[p['i']][0],
                       box=p['value_box'])
                  for p in d.get('places', []) if (d['expected'] if p['list'] == 'expected' else d['must_not'])[p['i']][2] == page]
        if not places:
            sys.exit(f'STOPPED: {file} p{page} has no key places')
        # The smudge goes over the first value to cover that has a place, else the first place.
        target = next((p for p in places if p['list'] == 'expected'), places[0])
        base = render(os.path.join(pdfs, 'watched-drops-ts1w', folder, file), page)
        name = file.rsplit('.', 1)[0]
        os.makedirs(os.path.join(out, name), exist_ok=True)
        base.save(os.path.join(out, name, 'L0.png'))
        ladder['pages'].append(dict(source=file, folder=folder, page=page, page_type=kind_of_page, kind='none', level=0,
                                    picture=f'{name}/L0.png', places=places))
        for kind in list(KINDS) + ['smudge']:
            for level in LEVELS:
                rng = random.Random(f'{file}|{kind}|{level}')
                s = SETTINGS[kind][level]
                im = smudge(base, s, rng, target['box']) if kind == 'smudge' else KINDS[kind](base, s, rng)
                pic = f'{name}/{kind}-L{level}.png'
                im.save(os.path.join(out, pic))
                ladder['pages'].append(dict(source=file, folder=folder, page=page, page_type=kind_of_page, kind=kind,
                                            level=level, settings=s, picture=pic, places=places,
                                            **({'smudged': dict(list=target['list'], i=target['i'], label=target['label'])}
                                               if kind == 'smudge' else {})))
    json.dump(ladder, open(os.path.join(out, 'ladder.json'), 'w'), indent=1)
    print('pictures', len(ladder['pages']))


if __name__ == '__main__':
    main(*sys.argv[1:4])
