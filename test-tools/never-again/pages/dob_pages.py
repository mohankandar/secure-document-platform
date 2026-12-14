"""Design chat 13 Dec 19:41 (B18, the owner's DOB spec LV-ARCH-002 v1.1, DOB-ADR-002 and -003): made-up birth-date
pages with their key, as a small set (watched-drops-dob1) owner-run scores like ts1w.

  - partial birth dates, covered in full (ADR-002): "born in 1985" in a sentence, "Date of birth: May 1985", and a
    masked "XX/XX/1979";
  - a clear "Date of Birth" label over a smudged, faxed value no one can read (ADR-003: covered whole);
  - negatives that must stay: an ordinary year ("Member since 1998"), an invoice date, and a shipping label's Code 39
    barcode with its tracking number (not an ID barcode, so untouched under ADR-001).

Every value is made up and seeded. The pages, their manifests and the key (_index.json, with the values) go into the
test pages folder, never into the repository; this script prints names and counts only. Runs in a throwaway container
(fonts-dejavu-core, pillow), as striped_card.py does:
    python3 -B /tools/never-again/pages/dob_pages.py /out/watched-drops-dob1
"""
import json, os, random, sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont

DPI = 200
W, H = int(8.5 * DPI), int(11 * DPI)
SANS = '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'
BOLD = '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
MONO = '/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf'
F = lambda path, size: ImageFont.truetype(path, size)

# Code 39 (ISO/IEC 16388): each character is 9 elements (bar, space, ... bar), 3 of them wide; '*' starts and stops.
CODE39 = {
    '0': 'nnnwwnwnn', '1': 'wnnwnnnnw', '2': 'nnwwnnnnw', '3': 'wnwwnnnnn', '4': 'nnnwwnnnw', '5': 'wnnwwnnnn',
    '6': 'nnwwwnnnn', '7': 'nnnwnnwnw', '8': 'wnnwnnwnn', '9': 'nnwwnnwnn', 'A': 'wnnnnwnnw', 'B': 'nnwnnwnnw',
    'C': 'wnwnnwnnn', 'D': 'nnnnwwnnw', 'E': 'wnnnwwnnn', 'F': 'nnwnwwnnn', 'G': 'nnnnnwwnw', 'H': 'wnnnnwwnn',
    'I': 'nnwnnwwnn', 'J': 'nnnnwwwnn', 'K': 'wnnnnnnww', 'L': 'nnwnnnnww', 'M': 'wnwnnnnwn', 'N': 'nnnnwnnww',
    'O': 'wnnnwnnwn', 'P': 'nnwnwnnwn', 'Q': 'nnnnnnwww', 'R': 'wnnnnnwwn', 'S': 'nnwnnnwwn', 'T': 'nnnnwnwwn',
    'U': 'wwnnnnnnw', 'V': 'nwwnnnnnw', 'W': 'wwwnnnnnn', 'X': 'nwnnwnnnw', 'Y': 'wwnnwnnnn', 'Z': 'nwwnwnnnn',
    '-': 'nwnnnnwnw', '.': 'wwnnnnwnn', ' ': 'nwwnnnwnn', '*': 'nwnnwnwnn'}


def code39(d, x, y, text, narrow=4, height=160):
    """Draws text as Code 39 at (x, y); returns the barcode's box in pixels."""
    x0 = x
    for ch in f'*{text}*':
        for i, e in enumerate(CODE39[ch]):
            w = narrow * (3 if e == 'w' else 1)
            if i % 2 == 0:
                d.rectangle((x, y, x + w - 1, y + height), fill=0)
            x += w
        x += narrow  # the gap between characters
    return (x0, y, x, y + height)


def frac(b):
    return [round(b[0] / W, 4), round(b[1] / H, 4), round((b[2] - b[0]) / W, 4), round((b[3] - b[1]) / H, 4)]


class Page:
    """One page and its key lists: cover (expected), keep (must_not) and unreadable, each with its place."""

    def __init__(self):
        self.im = Image.new('L', (W, H), 255)
        self.d = ImageDraw.Draw(self.im)
        self.cover, self.keep, self.unreadable, self.places = [], [], [], []
        self.y = 150

    def line(self, text, font=None, gap=60):
        font = font or F(SANS, 32)
        self.d.text((150, self.y), text, font=font, fill=0)
        self.y += gap

    def sentence(self, before, value, after, kind, label, keep=False):
        """A sentence with a value inside it; the value's box is measured where it is drawn."""
        font = F(SANS, 32)
        x = 150
        self.d.text((x, self.y), before, font=font, fill=0)
        x = self.d.textbbox((x, self.y), before, font=font)[2]
        self.d.text((x, self.y), value, font=font, fill=0)
        box = self.d.textbbox((x, self.y), value, font=font)
        self.d.text((box[2], self.y), after, font=font, fill=0)
        self._add(kind, value, box, label, None, keep)
        self.y += 60

    def field(self, label, value, kind, keep=False, smudge=False, shown=None):
        """A label with its value below it; smudge: the value is blurred and struck like a bad fax (no one reads it);
        shown: what is printed when it differs from the key's value (a stray mark inside the number)."""
        lf, vf = F(SANS, 30), F(MONO, 38)
        self.d.text((150, self.y), label, font=lf, fill=0)
        lb = self.d.textbbox((150, self.y), label, font=lf)
        self.d.text((150, self.y + 45), shown or value, font=vf, fill=0)
        vb = self.d.textbbox((150, self.y + 45), shown or value, font=vf)
        if smudge:
            region = (vb[0] - 6, vb[1] - 6, vb[2] + 6, vb[3] + 6)
            part = self.im.crop(region).filter(ImageFilter.GaussianBlur(7))
            pd = ImageDraw.Draw(part)
            for yy in range(0, part.size[1], 4):
                pd.line((0, yy, part.size[0], yy), fill=90, width=2)  # the fax's smeared scan lines
            self.im.paste(part, region[:2])
        self._add(kind, value, vb, label, lb, keep, unreadable=smudge)
        self.y += 150

    def _add(self, kind, value, box, label, label_box, keep, unreadable=False):
        place = dict(label=label, value_box=frac(box), **({'label_box': frac(label_box)} if label_box else {}))
        if keep:
            self.keep.append([kind, value, 1])
            self.places.append(dict(list='must_not', i=len(self.keep) - 1, **place))
        else:
            self.cover.append([kind, value, 1])
            self.places.append(dict(list='expected', i=len(self.cover) - 1, **place))
            if unreadable:
                self.unreadable.append([kind, value, 1, frac(box), 'smudged fax'])


def year(r, lo=1940, hi=2000):
    return str(r.randrange(lo, hi))


def main(out):
    os.makedirs(out, exist_ok=True)
    r = random.Random(20261213)
    months = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October',
              'November', 'December']
    cases = []
    for n, (first, last) in enumerate([('Rosalind', 'Abernathy-Vos'), ('Teodor', 'Quaresma')], 1):
        contract = f'{r.randrange(700, 800)}{r.randrange(100000000, 999999999)}'
        member = str(r.randrange(10 ** 10, 10 ** 11))
        folder = f'dob1-{n:02d}-timeshare-{last.lower()}'
        pages = []
        if n == 1:
            p = Page()
            p.line('OWNER SERVICES - ACCOUNT LETTER', F(BOLD, 44), 110)
            p.line(f'Dear {first} {last},')
            p.sentence('Our records show the applicant, born in ', year(r), ', as the primary owner.', 'Date of birth (year only)', None)
            p.sentence('Member since ', year(r, 1990, 2010), '; thank you for your loyalty.', 'ordinary year', None, keep=True)
            pages.append(('01-owner-letter', p))
            p = Page()
            p.line('MEMBERSHIP APPLICATION', F(BOLD, 44), 110)
            p.field('Applicant', f'{first} {last}', 'name', keep=True)
            p.field('Date of birth', f'{r.choice(months)} {year(r)}', 'Date of birth (month and year)')
            pages.append(('02-membership-application', p))
            p = Page()
            p.line('IDENTITY CHECK (copy for the file)', F(BOLD, 44), 110)
            p.field('DOB', f'XX/XX/{year(r)}', 'Date of birth (day and month masked)')
            pages.append(('03-identity-check', p))
        else:
            p = Page()
            p.line('FAX - OWNER UPDATE FORM', F(BOLD, 44), 110)
            p.field('Owner', f'{first} {last}', 'name', keep=True)
            p.field('Date of Birth', f'{r.randrange(1, 13):02d}/{r.randrange(1, 29):02d}/{year(r)}', 'Date of birth', smudge=True)
            pages.append(('01-fax-owner-update', p))
            p = Page()
            p.line('INVOICE', F(BOLD, 44), 110)
            p.field('Invoice date', f'{r.randrange(1, 13):02d}/{r.randrange(1, 29):02d}/2024', 'invoice date', keep=True)
            p.sentence('Resort established in ', year(r, 1950, 1980), '.', 'ordinary year', None, keep=True)
            p.y += 40
            p.line('Ship to: Owner Services, Suite 400')
            tracking = f'SH{r.randrange(10 ** 9, 10 ** 10)}'
            bar = code39(p.d, 150, p.y, tracking)
            p.places.append(dict(list='must_not_barcode', label='shipping label barcode (not an ID barcode)', value_box=frac(bar)))
            p.y = bar[3] + 20
            p.field('Tracking number', tracking, 'tracking number', keep=True)
            pages.append(('02-invoice-shipping-label', p))
        os.makedirs(os.path.join(out, folder), exist_ok=True)
        files = []
        for name, p in pages:
            file = f'{contract}-{name}.pdf'
            p.im.convert('RGB').save(os.path.join(out, folder, file), resolution=DPI)
            files.append(file)
            cases.append(dict(folder=folder, contract=contract, file=file, type=name.split('-', 1)[1].replace('-', ' '),
                              rendering='scanned (clean)' if not p.unreadable else 'scanned (fax, value smudged)', pages=1,
                              expected=p.cover, must_not=p.keep, not_human_readable=p.unreadable, hard_for_ocr=[],
                              places=p.places))
        with open(os.path.join(out, folder, 'manifest.json'), 'w') as f:
            json.dump({'businessIdentifiers': {'contract_number': contract, 'member_number': member, 'service_entity': '000'},
                       'metadata': {}, 'files': files}, f, indent=2)
    contracts = [dict(n=i + 1, folder=f, contract=next(c['contract'] for c in cases if c['folder'] == f),
                      field_check_expected='pass') for i, f in enumerate(dict.fromkeys(c['folder'] for c in cases))]
    with open(os.path.join(out, '_index.json'), 'w') as f:
        json.dump(dict(set='watched-drops-dob1', built='13 Dec 2026', seed=20261213, generator='test-tools/never-again/pages/dob_pages.py',
                       settings={'mask_ssn_last_four': True}, contracts=contracts, documents=cases), f, indent=1)
    print(f'{len(cases)} pages in {len(contracts)} cases written to {out}')


if __name__ == '__main__':
    main(sys.argv[1])
