"""Test set v6: new US timeshare, bank-loan and mortgage/closing documents, built from scratch (nothing from v3-v5).

Every person, company and value in it is made up by this generator (random, from the seed): nothing comes from a real
document or a real person.

Every document records each sensitive value it prints (kind, value, page) and each value that must stay visible
(must_not). Documents are typed (vector text), or scanned in one of several qualities, or a handwritten form, a photo
ID, a passport page or a voided check (images). Usage: python3 v6gen.py OUT_DIR

Task 0166 (committed copy of the design chat's queue\test-sets\v6bgen.py): SETNAME=v6b python3 v6bgen.py OUT_DIR [SEED],
LAST_FOUR=on|off (default on). Needs Pillow and reportlab and the Linux font paths below (the design chat's machine).
"""
import datetime as dt, io, json, math, os, random, shutil, subprocess, sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont, ImageOps
from reportlab.lib.pagesizes import letter
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen import canvas

OUT = sys.argv[1]
SEED = int(sys.argv[2]) if len(sys.argv) > 2 else 20261201
R = random.Random(SEED)
# Task 0166 (E4): "Treat labeled last-four SSNs as sensitive". On (the default, as the product's default), a labelled last
# four is a value to cover; off, it must stay visible. The setting is written into _index.json, so owner-run sets the
# entity the same way and a rebuild can't score them the other way round (the 1 Dec 17:07 rewrite did).
LAST_FOUR = os.environ.get('LAST_FOUR', 'on') == 'on'
# Task 0182: VARY=on varies, per seed, the label spellings, where a label stands (beside, above, a column header, free
# text, after the value), fonts and sizes, table or free text, scan quality (skew up to 4 degrees), the documents in each
# case and their order (set v6e). Every variation draws from its own stream RV; off, the output is as before.
VARY = os.environ.get('VARY', 'off') == 'on'
RV = random.Random(SEED * 7 + 182)
# Real-world spellings only (the report lists them for the design chat). The first of each list is not special.
LABELS = {
    'ssn': ['SSN', 'SSN#', 'SSN No.', 'Soc. Sec. No.', 'Soc. Sec. #', 'Social Security #', 'Social Security No.',
            'Social Security Number', 'S.S.N.', 'SS#'],
    'ssn_masked': ['SSN', 'Soc. Sec. #', 'Social Security No.', 'SSN (last 4)'],
    'dob': ['DOB', 'D.O.B.', 'Date of Birth', 'Birth Date', 'Birthdate', 'Date of Birth (mm/dd/yyyy)'],
    'born': ['born', 'date of birth', 'DOB', 'birth date'],
    'ssn_ending': ['Social Security number ending in', 'SSN ending in', 'last four of SSN', 'Social Security No. last 4 digits'],
    'ssn_on_file': ['Owner Social Security Number on file (last four only): ', 'SSN on file (last four): ',
                    'Social Security No. on file, last 4 digits: '],
    'routing': ['Routing No.', 'Routing Number', 'Routing #', 'ABA', 'ABA No.', 'ABA Routing', 'ABA/Routing', 'RTN',
                'Routing/Transit No.', 'Bank Routing #'],
    'account': ['Acct #', 'Acct. No.', 'Account No.', 'Account Number', 'Account #', 'A/C No.', 'Checking Account',
                'Bank Account #', 'Deposit Account No.'],
    'dl': ["Driver's License No.", "Driver's Lic. #", 'DL #', 'DL No.', 'Driver License #', 'Drivers License Number',
           'Operator License No.'],
    'card': ['Card Number', 'Card No.', 'Card #', 'Credit Card #', 'Credit Card Number', 'Card Acct. No.'],
    'cvv': ['Security Code', 'CVV', 'CVV2', 'CVC', 'CSC', 'Card Verification Value'],
    'score': ['Credit Score', 'FICO Score', 'FICO', 'Credit Score (FICO 8)', 'Beacon Score'],
    'itin': ['Taxpayer ID', 'ITIN', 'Individual Taxpayer ID No.'],
    'id_dln': ['4d DLN', '4d DL', 'DL', 'LIC#', '4d LIC NO'],
    'id_dob': ['3 DOB', 'DOB', '3 DATE OF BIRTH', 'BIRTH DATE'],
    'id_iss': ['4a ISS', 'ISS', 'ISSUED'],
    'id_exp': ['4b EXP', 'EXP', 'EXPIRES'],
}
VARIED_LABELS = []


def lab(kind, default):
    """Task 0182: the label as printed: the default, or (VARY=on) a real-world spelling of it."""
    if not VARY:
        return default
    chosen = RV.choice(LABELS[kind])
    VARIED_LABELS.append([kind, chosen])
    return chosen
LAST_FOUR_LABEL = 'SSN (labelled last four; covered because "Treat labeled last-four SSNs as sensitive" is on)'
W, H = letter
TMP = '/tmp/v6tmp'
os.makedirs(TMP, exist_ok=True)
FOOT = 'SYNTHETIC TEST DOCUMENT - fictitious companies, people and numbers'

# ---- fonts ----------------------------------------------------------------------------------------------------
FD = '/usr/share/fonts/truetype/'
TTF = {
    'serif': FD + 'liberation/LiberationSerif-Regular.ttf', 'serif-b': FD + 'liberation/LiberationSerif-Bold.ttf',
    'sans': FD + 'liberation/LiberationSans-Regular.ttf', 'sans-b': FD + 'liberation/LiberationSans-Bold.ttf',
    'narrow': FD + 'liberation/LiberationSansNarrow-Regular.ttf', 'narrow-b': FD + 'liberation/LiberationSansNarrow-Bold.ttf',
    'carlito': FD + 'crosextra/Carlito-Regular.ttf', 'carlito-b': FD + 'crosextra/Carlito-Bold.ttf',
    'caladea': FD + 'crosextra/Caladea-Regular.ttf', 'caladea-b': FD + 'crosextra/Caladea-Bold.ttf',
    'crimson': FD + 'google-fonts/ofl/crimsontext/CrimsonText-Regular.ttf',
    'crimson-b': FD + 'google-fonts/ofl/crimsontext/CrimsonText-Bold.ttf',
    'mono': FD + 'liberation/LiberationMono-Regular.ttf', 'mono-b': FD + 'liberation/LiberationMono-Bold.ttf',
    'hand': FD + 'google-fonts/ofl/comicrelief/ComicRelief-Regular.ttf',
    'dvmono': FD + 'dejavu/DejaVuSansMono.ttf',
}
for k, p in TTF.items():
    pdfmetrics.registerFont(TTFont(k, p))
STYLES = [('serif', 'serif-b'), ('sans', 'sans-b'), ('carlito', 'carlito-b'), ('caladea', 'caladea-b'),
          ('crimson', 'crimson-b'), ('narrow', 'narrow-b')]

# ---- people and numbers -----------------------------------------------------------------------------------------
FIRST_M = ['Darnell', 'Ethan', 'Marcus', 'Trevor', 'Luis', 'Owen', 'Curtis', 'Wesley', 'Rajesh', 'Terrence', 'Dale',
           'Hector', 'Calvin', 'Byron', 'Kenji', 'Mitchell', 'Spencer', 'Rodney', 'Elliot', 'Damon']
FIRST_F = ['Yolanda', 'Brianna', 'Corinne', 'Tamika', 'Priya', 'Leah', 'Marisol', 'Joanne', 'Felicia', 'Kendra',
           'Allison', 'Nadia', 'Rosalind', 'Shauna', 'Bethany', 'Imani', 'Colleen', 'Tessa', 'Gwen', 'Valerie']
LAST = ['Okonkwo', 'Brandt', 'Villanueva', 'McAllister', 'Szymanski', 'Haddad', 'Pruitt', 'Fairbrother', 'Whitlock',
        'Kessler', 'Duquesne', 'Rasmussen', 'Templeton', 'Yamada', 'Ferreira', 'Galbraith', 'Brightwater', 'Kirkland',
        'Lindgren', 'Mbeki', 'Northcutt', 'Oyelaran', 'Lockridge', 'Quintero', 'Radcliffe', 'Sorensen', 'Thibodeaux',
        'Underhill', 'Varga', 'Westbrook', 'Ashby', 'Barrow', 'Cordova', 'Delacroix', 'Eastman']
CITIES = [('Tampa', 'FL', '336'), ('Charlotte', 'NC', '282'), ('Columbus', 'OH', '432'), ('Phoenix', 'AZ', '850'),
          ('Nashville', 'TN', '372'), ('Denver', 'CO', '802'), ('Atlanta', 'GA', '303'), ('Austin', 'TX', '787'),
          ('Richmond', 'VA', '232'), ('Madison', 'WI', '537'), ('Albany', 'NY', '122'), ('Sacramento', 'CA', '958'),
          ('Louisville', 'KY', '402'), ('Omaha', 'NE', '681'), ('Boise', 'ID', '837'), ('Mobile', 'AL', '366')]
STREETS = ['Magnolia Ave', 'Copper Ridge Dr', 'Lakeshore Blvd', 'Old Mill Rd', 'Sycamore Ct', 'Prairie View Ln',
           'Hawthorne St', 'Bayside Way', 'Juniper Trl', 'Ridgecrest Pkwy', 'Cypress Point Cir', 'Foxglove Pl']
DL_FMT = {'FL': 'L###-###-##-###-#', 'NC': '############', 'OH': 'LL######', 'AZ': 'L########', 'TN': '#########',
          'CO': '##-###-####', 'GA': '#########', 'TX': '########', 'VA': 'L########', 'WI': 'L###-####-####-##',
          'NY': '### ### ###', 'CA': 'L#######', 'KY': 'L##-###-###', 'NE': 'L########', 'ID': 'LL######L',
          'AL': '#######'}
USED = set()


def uniq(f):
    while True:
        v = f()
        if v not in USED:
            USED.add(v)
            return v


def digits(n, lead=True):
    return (str(R.randint(1, 9)) if lead else str(R.randint(0, 9))) + ''.join(str(R.randint(0, 9)) for _ in range(n - 1))


def fmt(pattern):
    return ''.join(str(R.randint(0, 9)) if c == '#' else chr(R.randint(65, 90)) if c == 'L' else c for c in pattern)


def ssn():
    def f():
        a = R.randint(1, 899)
        while a == 666:
            a = R.randint(1, 899)
        return f'{a:03d}-{R.randint(1, 99):02d}-{R.randint(1, 9999):04d}'
    return uniq(f)


def itin():
    return uniq(lambda: f'9{R.randint(0, 99):02d}-{R.choice([70, 71, 72, 73, 78, 79, 80, 81, 82, 83, 84, 85, 86, 87, 88, 90, 91, 92, 94, 95, 96, 97, 98, 99])}-{R.randint(1, 9999):04d}')


def ein():
    return uniq(lambda: f'{R.choice([12, 20, 27, 35, 46, 52, 58, 61, 74, 81, 84, 88, 91, 94])}-{digits(7, False)}')


def dob(lo=1948, hi=2000):
    return dt.date(R.randint(lo, hi), R.randint(1, 12), R.randint(1, 28))


def routing():
    def f():
        p = R.choice(list(range(1, 13)) + list(range(21, 33)))
        d = f'{p:02d}' + digits(6, False)
        c = (10 - sum(int(x) * y for x, y in zip(d, [3, 7, 1, 3, 7, 1, 3, 7])) % 10) % 10
        return d + str(c)
    return uniq(f)


def account():
    return uniq(lambda: digits(R.choice([9, 10, 11, 12, 13])))


def luhn(body):
    s = 0
    for i, ch in enumerate(reversed(body)):
        n = int(ch) * (2 if i % 2 == 0 else 1)
        s += n - 9 if n > 9 else n
    return body + str((10 - s % 10) % 10)


def card():
    kind = R.choice(['visa', 'mc', 'amex', 'disc'])
    if kind == 'amex':
        n = luhn(R.choice(['34', '37']) + digits(12, False))
        return uniq(lambda: f'{n[:4]} {n[4:10]} {n[10:]}'), 'American Express', 4
    pre = {'visa': '4', 'mc': R.choice(['51', '53', '55', '2221']), 'disc': '6011'}[kind]
    n = luhn(pre + digits(15 - len(pre), False))
    name = {'visa': 'Visa', 'mc': 'Mastercard', 'disc': 'Discover'}[kind]
    return uniq(lambda: ' '.join(n[i:i + 4] for i in range(0, 16, 4))), name, 3


def phone():
    return f'({R.randint(201, 989)}) 555-{R.randint(100, 199):04d}'


def mdy(d):
    return d.strftime('%m/%d/%Y')


def longdate(d):
    return d.strftime('%B ') + str(d.day) + d.strftime(', %Y')


class Person:
    def __init__(self, last=None, sex=None):
        self.sex = sex or R.choice('MF')
        self.first = R.choice(FIRST_M if self.sex == 'M' else FIRST_F)
        self.mi = chr(R.randint(65, 90))
        self.last = last or R.choice(LAST)
        self.dob = dob()
        self.ssn = ssn()
        self.city, self.state, z = R.choice(CITIES)
        self.zip = z + f'{R.randint(1, 99):02d}'
        self.street = f'{R.randint(100, 9899)} {R.choice(STREETS)}'
        self.dl = uniq(lambda: fmt(DL_FMT[self.state]))
        self.phone = phone()
        self.email = f'{self.first.lower()}.{self.last.lower()}{R.randint(10, 99)}@example.net'
        self.score = R.randint(590, 815)

    @property
    def name(self):
        return f'{self.first} {self.last}'

    @property
    def full(self):
        return f'{self.first} {self.mi}. {self.last}'

    @property
    def addr(self):
        return f'{self.street}, {self.city}, {self.state} {self.zip}'


def fit(text, font, size, width):
    """Task 0182: the size at which text fits its cell (a varied label must not run over its value)."""
    while size > 5 and pdfmetrics.stringWidth(text, font, size) > width:
        size -= 0.25
    return size


# ---- a document being drawn: pages, values that must be covered and values that must stay ------------------------
class Doc:
    def __init__(self, style=None):
        self.buf = io.BytesIO()
        self.c = canvas.Canvas(self.buf, pagesize=letter)
        self.f, self.fb = style or R.choice(STYLES)
        self.k = 1.0
        if VARY:
            # Task 0182: any family and a size scale per document, whatever the builder asked for.
            self.f, self.fb = RV.choice(STYLES + [('mono', 'mono-b')])
            self.k = RV.uniform(0.88, 1.08)
        self.page = 1
        self.y = H - 72
        self.cover = []
        self.keep = []
        # Design chat 13 Dec 10:47: [page, label, value cell] of every label/value pair drawn (the key's label column).
        self.labels = []

    # bookkeeping
    def S(self, kind, value):
        self.cover.append([kind, value, self.page])
        return value

    def K(self, what, value):
        self.keep.append([what, value, self.page])
        return value

    def L(self, what, value):
        """A labelled last four of an SSN: covered with the last-four setting on, must stay visible with it off."""
        return self.S(LAST_FOUR_LABEL, value) if LAST_FOUR else self.K(what, value)

    def new_page(self, footer=''):
        self.foot(footer)
        self.c.showPage()
        self.page += 1
        self.y = H - 72

    def foot(self, footer=''):
        c = self.c
        c.setFont(self.f, 7)
        if footer:
            c.drawString(54, 40, footer)
        c.drawRightString(W - 54, 40, f'Page {self.page}')
        c.setFont(self.f, 6.5)
        c.drawCentredString(W / 2, 28, FOOT)

    def finish(self, footer=''):
        self.foot(footer)
        self.c.showPage()
        self.c.save()
        return self.buf.getvalue()

    # drawing helpers
    def need(self, h, footer=''):
        if self.y - h < 70:
            self.new_page(footer)

    def text(self, s, size=10, bold=False, x=54, gap=None, center=False):
        c = self.c
        size = size * self.k
        c.setFont(self.fb if bold else self.f, size)
        if center:
            c.drawCentredString(W / 2, self.y, s)
        else:
            c.drawString(x, self.y, s)
        self.y -= gap or size * 1.45

    def para(self, s, size=9.5, width=W - 108, x=54, footer=''):
        c = self.c
        size = size * self.k
        words, line = s.split(' '), ''
        for w in words:
            t = (line + ' ' + w).strip()
            if pdfmetrics.stringWidth(t, self.f, size) > width:
                self.need(size * 1.4, footer)
                c.setFont(self.f, size)
                c.drawString(x, self.y, line)
                self.y -= size * 1.4
                line = w
            else:
                line = t
        if line:
            self.need(size * 1.4, footer)
            c.setFont(self.f, size)
            c.drawString(x, self.y, line)
            self.y -= size * 1.4
        self.y -= 4

    def heading(self, s, size=11.5):
        self.need(30)
        self.y -= 4
        self.text(s, size, bold=True)
        self.y -= 2

    def grid(self, rows, cols=(150, 160, 110, 120), x=54, size=8.8, h=17, footer='', pairs=True):
        """rows: list of tuples of cells (label, value, label, value ...). pairs=False: a real table (left as drawn)."""
        c = self.c
        size = size * self.k
        if VARY and pairs:
            layout = RV.choice(['beside', 'beside', 'above', 'header', 'text'])
            if layout != 'beside':
                return self.grid_varied(layout, rows, cols, x, size, h, footer)
        tw = sum(cols)
        for row in rows:
            self.need(h, footer)
            if pairs:
                self.labels += [[self.page, str(row[i]), str(row[i + 1])] for i in range(0, len(row) - 1, 2)]
            c.setLineWidth(0.5)
            c.rect(x, self.y - 5, tw, h)
            cx = x
            for i, cell in enumerate(row):
                w = cols[i] if i < len(cols) else 100
                font = self.fb if i % 2 == 0 else self.f
                c.setFont(font, fit(str(cell), font, size, w - 8) if VARY else size)
                c.drawString(cx + 4, self.y, str(cell))
                cx += w
                if i < len(row) - 1:
                    c.line(cx, self.y - 5, cx, self.y - 5 + h)
            self.y -= h
        self.y -= 8

    def grid_varied(self, layout, rows, cols, x, size, h, footer):
        """Task 0182: a label/value grid with its labels above the values (a form's captions), as a column header row, or
        as free text ("label: value", or "value (label)" after it)."""
        c = self.c
        tw = sum(cols)
        for row in rows:
            cells = list(row) + [''] * (len(row) % 2)
            pair = [(cells[i], cells[i + 1], sum(cols[i:i + 2]) if i + 1 < len(cols) else 200)
                    for i in range(0, len(cells), 2)]
            pair = [(l, v, w) for l, v, w in pair if str(l) or str(v)]
            if layout == 'text':
                for l, v, _ in pair:
                    after = RV.random() < 0.3 and str(l) and str(v)
                    line = f'{v} ({l})' if after else (f'{l}: {v}' if str(l) else str(v))
                    self.need(size * 1.6, footer)
                    self.labels.append([self.page, str(l), str(v)])
                    c.setFont(self.f, size)
                    c.drawString(x, self.y, line)
                    self.y -= size * 1.6
                continue
            if layout == 'above':
                self.need(h * 1.8, footer)
                self.labels += [[self.page, str(l), str(v)] for l, v, _ in pair]
                self.y -= h * 0.8  # the caption row grows downward, never into the heading above the grid
                c.setLineWidth(0.5)
                c.rect(x, self.y - 5, tw, h * 1.8)
                cx = x
                for l, v, w in pair:
                    c.setFont(self.fb, fit(str(l), self.fb, size * 0.78, w - 8))
                    c.drawString(cx + 4, self.y + h * 0.95, str(l))
                    c.setFont(self.f, fit(str(v), self.f, size, w - 8))
                    c.drawString(cx + 4, self.y, str(v))
                    cx += w
                    c.line(cx, self.y - 5, cx, self.y - 5 + h * 1.8)
                self.y -= h
                continue
            # header: one row of labels, then the row of values under them
            self.need(h * 2, footer)
            self.labels += [[self.page, str(l), str(v)] for l, v, _ in pair]
            for k, bold in ((0, True), (1, False)):
                c.setLineWidth(0.5)
                c.rect(x, self.y - 5, tw, h)
                cx = x
                for l, v, w in pair:
                    font = self.fb if bold else self.f
                    c.setFont(font, fit(str(l if bold else v), font, size * (0.85 if bold else 1), w - 8))
                    c.drawString(cx + 4, self.y, str(l if bold else v))
                    cx += w
                    c.line(cx, self.y - 5, cx, self.y - 5 + h)
                self.y -= h
        self.y -= 8

    def letterhead(self, company, address, title, extra=None):
        c = self.c
        c.setFont(self.fb, 15)
        c.drawString(54, self.y, company)
        c.setFont(self.f, 8.5)
        c.drawRightString(W - 54, self.y + 2, address)
        if extra:
            c.drawRightString(W - 54, self.y - 9, extra)
        self.y -= 14
        c.setLineWidth(1.2)
        c.line(54, self.y, W - 54, self.y)
        self.y -= 24
        self.text(title, 13.5, bold=True, center=True, gap=24)

    def sign(self, people, when, footer='', witness=None):
        self.need(40 + 34 * len(people), footer)
        self.y -= 10
        for p in people:
            c = self.c
            c.setLineWidth(0.6)
            c.line(54, self.y, 300, self.y)
            c.line(340, self.y, 470, self.y)
            c.setFont(self.f, 8)
            c.drawString(54, self.y - 10, p)
            c.drawString(340, self.y - 10, 'Date')
            c.setFont(self.f, 9.5)
            c.drawString(345, self.y + 4, self.K('signing date', mdy(when)))
            self.y -= 34
        if witness:
            self.text(f'Witness: {witness}', 8.5)


# ---- scanning (image versions of a page) --------------------------------------------------------------------------
def raster(pdf_bytes, dpi):
    p = os.path.join(TMP, 'r.pdf')
    open(p, 'wb').write(pdf_bytes)
    for f in os.listdir(TMP):
        if f.startswith('rp'):
            os.remove(os.path.join(TMP, f))
    subprocess.run(['pdftoppm', '-r', str(dpi), '-gray', '-png', p, os.path.join(TMP, 'rp')], check=True)
    return [Image.open(os.path.join(TMP, f)).convert('L') for f in sorted(os.listdir(TMP)) if f.startswith('rp')]


def speckle(im, n, lo=-90, hi=40):
    px = im.load()
    w, h = im.size
    for _ in range(n):
        x, y = R.randrange(w), R.randrange(h)
        px[x, y] = max(0, min(255, px[x, y] + R.randint(lo, hi)))
    return im


def profile(im, kind, page_no, pages, fax_from=None):
    if kind == 'clean':
        im = im.rotate(R.uniform(-0.4, 0.4), resample=Image.BICUBIC, fillcolor=255).filter(ImageFilter.GaussianBlur(0.3))
        return speckle(im, im.size[0] * im.size[1] // 400).convert('RGB')
    if kind == 'noisy':
        im = im.filter(ImageFilter.GaussianBlur(0.8))
        im = speckle(im, im.size[0] * im.size[1] // 60, -120, 60)
        return im.point(lambda v: min(255, int(v * 0.9 + 18))).convert('RGB')
    if kind == 'skew':
        im = im.rotate(R.choice([-1, 1]) * R.uniform(1.6, 4.0 if VARY else 3.2), resample=Image.BICUBIC, expand=False, fillcolor=235)
        return speckle(im.filter(ImageFilter.GaussianBlur(0.5)), im.size[0] * im.size[1] // 250).convert('RGB')
    if kind == 'fax':
        w, h = im.size
        if fax_from:
            d = ImageDraw.Draw(im)
            d.text((30, 12), f'{fax_from}   P.{page_no}/{pages}', font=ImageFont.truetype(TTF['mono'], 22), fill=0)
        im = im.resize((w, h // 2)).resize((w, h))
        im = speckle(im, w * h // 120, -140, 30)
        im = im.point(lambda v: 0 if v < 150 else 255).convert('1')
        d = ImageDraw.Draw(im)
        for _ in range(3):
            yy = R.randrange(h)
            d.line((0, yy, w, yy), fill=0, width=1)
        return im.convert('RGB')
    if kind == 'photo':
        w, h = im.size
        im = im.rotate(R.uniform(-3.5, 3.5), resample=Image.BICUBIC, expand=True, fillcolor=90)
        rgb = Image.merge('RGB', (im, im, im))
        shade = Image.new('L', rgb.size, 0)
        sd = ImageDraw.Draw(shade)
        for i in range(0, rgb.size[0], 4):
            sd.line((i, 0, i, rgb.size[1]), fill=int(70 * max(0, 1 - i / (rgb.size[0] * 0.55))))
        dark = Image.new('RGB', rgb.size, (40, 35, 25))
        rgb = Image.composite(dark, rgb, shade)
        rgb = Image.blend(rgb, Image.new('RGB', rgb.size, (250, 238, 210)), 0.12)
        return rgb.filter(ImageFilter.GaussianBlur(0.9)).resize((int(rgb.size[0] * 0.85), int(rgb.size[1] * 0.85)))
    raise ValueError(kind)


def images_to_pdf(images, path, dpi=150, quality=70):
    images[0].save(path, 'PDF', resolution=dpi, save_all=True, append_images=images[1:], quality=quality)


def _key_places():
    """key_places.py (test-tools/timeshare): the key's labels and places (design chat 13 Dec 10:47)."""
    here = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'timeshare')
    if here not in sys.path:
        sys.path.append(here)
    import key_places
    return key_places


def _clean_words(pdf_bytes, pages):
    """{page: the clean page's words as parts of the page}, from its own text layer."""
    import tempfile
    _key_places()  # puts test-tools/timeshare on the path
    import ts_traps
    with tempfile.NamedTemporaryFile(suffix='.pdf', delete=False) as f:
        f.write(pdf_bytes)
        path = f.name
    try:
        return {pg: ts_traps.text_words(path, pg) for pg in range(1, pages + 1)}
    finally:
        os.unlink(path)


def scanned(pdf_bytes, kind, path, fax_from=None):
    dpi = {'clean': 200, 'noisy': 150, 'skew': 170, 'fax': 200, 'photo': 160}[kind]
    pages = raster(pdf_bytes, dpi)
    imgs = [profile(p, kind, i + 1, len(pages), fax_from) for i, p in enumerate(pages)]
    images_to_pdf(imgs, path, dpi=dpi, quality=55 if kind in ('noisy', 'photo', 'fax') else 72)


# ---- companies --------------------------------------------------------------------------------------------------
TS_CO = dict(name='Coral Ridge Vacation Club, Inc.', addr='4400 Gulf Breeze Pkwy, Destin, FL 32541',
             phone='(850) 555-0144', law='Florida Vacation Plan and Timesharing Act, Chapter 721, Florida Statutes')
TS_CO2 = dict(name='Smoky Pines Resort Ownership, LLC', addr='118 Ridgeview Rd, Gatlinburg, TN 37738',
              phone='(865) 555-0170', law='Tennessee Time-Share Act, Tenn. Code Ann. 66-32-101 et seq.')
BANK = dict(name='Harborline Federal Savings Bank', addr='200 Commerce St, Charlotte, NC 28202', nmls='NMLS #418820',
            phone='(704) 555-0112')
CU = dict(name='Great Plains Community Credit Union', addr='77 Cottonwood Ave, Omaha, NE 68102', nmls='NMLS #602231',
          phone='(402) 555-0131')
MORT = dict(name='Liberty Crest Home Lending, LLC', addr='1800 Peachtree Center Ave, Atlanta, GA 30303',
            nmls='NMLS #1940377', phone='(404) 555-0160')
TITLE = dict(name='Blue Heron Title & Escrow Co.', addr='55 Harbor Island Blvd, Tampa, FL 33602',
             phone='(813) 555-0187')
REALTY = dict(name='Oakmont Realty Group', addr='902 Main St, Boise, ID 83702', phone='(208) 555-0193')
DEALER = dict(name='Riverbend Auto Sales, Inc.', addr='3101 Dixie Hwy, Louisville, KY 40216')


def cn_print(case, how=None):
    """The contract number as this document prints it (the manifest keeps the 12 plain digits)."""
    if case.get('hide_cn'):
        return 'PENDING ASSIGNMENT'
    n = case.get('cn_alt') or case['contract']
    how = how or case['cn_style']
    return {'plain': n, 'dash444': f'{n[:4]}-{n[4:8]}-{n[8:]}', 'space444': f'{n[:4]} {n[4:8]} {n[8:]}',
            'dash363': f'{n[:3]}-{n[3:9]}-{n[9:]}'}[how]


LEGAL = {
    'tila': 'The disclosures above are made under the federal Truth in Lending Act, 15 U.S.C. 1601 et seq., and Regulation Z, 12 C.F.R. Part 1026. "e" means an estimate. See your contract documents for any additional information about nonpayment, default, any required repayment in full before the scheduled date, and prepayment refunds and penalties.',
    'fcra': 'You are authorizing us to obtain a consumer report under the Fair Credit Reporting Act, 15 U.S.C. 1681 et seq. Section 604(a)(3)(A) permits a creditor to obtain a consumer report in connection with a credit transaction. You have the right to request the name and address of any consumer reporting agency that furnished a report and to obtain a free copy within 60 days under Section 612.',
    'ecoa': 'The federal Equal Credit Opportunity Act prohibits creditors from discriminating against credit applicants on the basis of race, color, religion, national origin, sex, marital status, age (provided the applicant has the capacity to enter into a binding contract); because all or part of the applicant\'s income derives from any public assistance program. The federal agency that administers compliance with this law concerning this creditor is the Consumer Financial Protection Bureau, 1700 G Street NW, Washington, DC 20552.',
    'respa': 'This statement is provided under the Real Estate Settlement Procedures Act (RESPA), 12 U.S.C. 2601 et seq., and Regulation X, 12 C.F.R. Part 1024. Section 8 prohibits kickbacks and unearned fees. Fees in Section A through C are paid to the lender and to third-party providers you selected or that we selected for you.',
    'efta': 'You authorize the bank to initiate recurring electronic fund transfers under the Electronic Fund Transfer Act, 15 U.S.C. 1693 et seq., and Regulation E, 12 C.F.R. Part 1005. You may revoke this authorization by notifying us at least three (3) business days before the scheduled transfer date.',
    'glba': 'We collect nonpublic personal information about you from applications and other forms (such as name, address, Social Security number, assets and income) and from your transactions with us. We do not disclose this information except as permitted by the Gramm-Leach-Bliley Act, 15 U.S.C. 6801 et seq. Section 3.2, 4.1(b) and 7 of our privacy notice apply.',
    'ucc': 'This instrument is a negotiable instrument under Article 3 of the Uniform Commercial Code as adopted in the governing state. Holder in due course rights under 16 C.F.R. 433.2 (FTC Holder Rule): ANY HOLDER OF THIS CONSUMER CREDIT CONTRACT IS SUBJECT TO ALL CLAIMS AND DEFENSES WHICH THE DEBTOR COULD ASSERT AGAINST THE SELLER OF GOODS OR SERVICES.',
}


def ts_purchase(case, co):
    """Timeshare purchase contract: owners table, then rescission language and signatures."""
    d = Doc()
    b, j = case['b'], case.get('co')
    footer = f'{co["name"]} - Contract {cn_print(case)}'
    d.letterhead(co['name'], co['addr'], 'Vacation Ownership Purchase and Sale Agreement', co['phone'])
    d.grid([('Contract No.', d.K('contract number', cn_print(case)), 'Owner No.', case['member']),
            ('Sales Date', d.K('sale date', mdy(case['date'])), 'Sales Center', 'Destin Welcome Center')], cols=(95, 160, 80, 160))
    d.heading('Owner(s)')
    rows = [('Owner', b.full, lab('ssn', 'Soc. Sec. #'), d.S('SSN', b.ssn)), (lab('dob', 'Date of Birth'), d.S('Date of birth', mdy(b.dob)), 'Phone', d.K('phone', b.phone)),
            ('Home Address', b.addr, '', '')]
    if j:
        rows += [('Co-Owner', j.full, lab('ssn', 'Soc. Sec. #'), d.S('SSN', j.ssn)), (lab('dob', 'Date of Birth'), d.S('Date of birth', mdy(j.dob)), 'Relationship', 'Spouse')]
    d.grid(rows, cols=(95, 200, 75, 125))
    d.heading('Interest Purchased')
    pts = R.choice([105000, 154000, 210000, 280000])
    d.grid([('Program', 'Coral Points Club, Deeded', 'Annual Points', f'{pts:,}'),
            ('Home Resort', R.choice(['Emerald Coast Tower', 'Seagrove Villas', 'Pelican Shores']), 'Use Year', 'January'),
            ('Purchase Price', f'${case["price"]:,.2f}', 'Down Payment', f'${case["price"] * 0.1:,.2f}')], cols=(95, 200, 75, 125))
    d.heading('Your Right to Cancel')
    d.para(f'You may cancel this contract without any penalty or obligation within 10 calendar days after the date you sign this contract or the date on which you receive the last of all documents required to be given to you under the {co["law"]}, whichever is later. If you decide to cancel this contract, you must notify the developer in writing of your intent to cancel. Your notice of cancellation shall be effective upon the date sent and shall be sent to {co["name"]} at {co["addr"]}. Any attempt to obtain a waiver of your cancellation right is void and of no effect. This agreement is governed by the {co["law"]}.', footer=footer)
    for n in range(1, 6):
        d.heading(f'Section {n + 3}. ' + ['Assessments', 'Reservations', 'Default', 'Exchange', 'Transfer'][n - 1], 10.5)
        d.para(R.choice([
            'Owner shall pay annual assessments levied under Section 4.2 of the Declaration, estimated at $1,184.00 for 2027, payable in 12 installments of $98.67. Late charges of $25.00 apply after 15 days (Section 4.2(c)).',
            'Reservations are made through the Club reservation system up to 13 months in advance; Section 5.1 through 5.6 of the Club Rules govern priority, holdover points and the 60-day housekeeping fee of $149.00.',
            'If Owner fails to pay any amount within 30 days after notice under Section 6.3, Developer may pursue the remedies in Sections 6.4 through 6.9, including foreclosure under the governing timeshare act and Section 6.9 of the Declaration.',
            'Exchange through an outside exchange company is voluntary; membership fees of $219.00 per year are paid directly to that company (Section 7.2). The exchange company is not affiliated with Developer.',
            'Owner may not transfer the interest without written notice under Section 8.1 and payment of the $299.00 transfer fee; Developer holds a right of first refusal for 30 days (Section 8.4).']), footer=footer)
    d.heading('Signatures')
    d.sign([f'Owner: {b.name}'] + ([f'Co-Owner: {j.name}'] if j else []) + ['For Developer: ' + R.choice(['Gary Lutz, Sales Manager', 'Andrea Pike, Contracts Administrator'])], case['date'], footer)
    return d, 'Timeshare purchase agreement'


def ts_rescission(case, co):
    d = Doc()
    d.letterhead(co['name'], co['addr'], 'Notice of Cancellation Right and Receipt for Timeshare Documents')
    d.grid([('Contract No.', d.K('contract number', cn_print(case)), 'Owner No.', case['member'])], cols=(95, 160, 80, 160))
    d.para(f'Purchaser {case["b"].name} acknowledges receipt on {longdate(case["date"])} of the public offering statement, the declaration, the club rules and regulations, and the receipt for timeshare documents required by the {co["law"]}. The 10-day cancellation period began on that date.')
    d.para('Documents received: (1) Public Offering Statement, 214 pages; (2) Declaration and Exhibits A through M; (3) Estimated Operating Budget for 2027; (4) Club Rules, Edition 12; (5) Exchange Company Disclosure. Reference Number for this delivery: ' + d.K('reference number', f'RD-{digits(8)}') + '.')
    d.para('THIS IS A CONTROL DOCUMENT: no Social Security number, date of birth or bank information appears on this page.')
    d.sign([f'Purchaser: {case["b"].name}'], case['date'])
    return d, 'Timeshare rescission notice (control)'


def ts_upgrade(case, co):
    d = Doc()
    old = case['traded']
    d.letterhead(co['name'], co['addr'], 'Points Upgrade and Trade-In Addendum')
    d.grid([('New Contract No.', d.K('contract number', cn_print(case)), 'Owner No.', case['member']),
            ('Traded-In Contract No.', d.K('traded contract number (business id)', old), 'Effective', mdy(case['date']))], cols=(120, 150, 80, 150))
    d.para(f'The Owner(s), {case["b"].name}{" and " + case["co"].name if case.get("co") else ""}, surrender all points held under Traded-In Contract No. {old} and receive equity credit of ${R.randint(6, 19) * 1000:,}.00 toward the New Contract. The traded-in contract is terminated on recording of the release in the Official Records of Okaloosa County, Florida, Book {R.randint(3100, 3399)}, Page {R.randint(100, 999)}.')
    d.para(lab('ssn_on_file', 'Owner Social Security Number on file (last four only): ') + d.L('masked SSN', 'XXX-XX-' + case['b'].ssn[-4:]) + '. No other identifiers are restated in this addendum.')
    d.sign([f'Owner: {case["b"].name}'], case['date'])
    return d, 'Timeshare upgrade / trade-in addendum'


def ts_autopay(case, co):
    d = Doc()
    b = case['b']
    d.letterhead(co['name'], co['addr'], 'Maintenance Fee Auto-Draft Authorization')
    d.grid([('Owner No.', case['member'], 'Contract', d.K('contract number', cn_print(case, 'plain'))),
            ('Invoice #', d.K('invoice number', f'MF-2027-{digits(7)}'), 'Amount', '$98.67 monthly')], cols=(95, 160, 80, 160))
    d.heading('Account to Draft')
    d.grid([('Account Holder', b.name, '', ''), ('Daytime Phone', d.K('phone', b.phone), '', ''),
            ('Bank', R.choice(['Pinnacle Savings Bank', 'First Coastline Bank', 'Ozark Mountain Bank']), '', ''),
            (lab('routing', 'ABA Routing'), d.S('Bank routing number', case['rt']), 'Checking', 'X'),
            (lab('account', 'Acct #'), d.S('Bank account number', case['acct']), 'Savings', '')], cols=(95, 200, 75, 125))
    d.para(LEGAL['efta'])
    d.sign([f'Account Holder: {b.name}'], case['date'])
    return d, 'Timeshare autopay (bank)'


def bank_application(case, co):
    d = Doc()
    b, j = case['b'], case.get('co')
    footer = f'{co["name"]} - Loan {cn_print(case)}'
    d.letterhead(co['name'], co['addr'], 'Consumer Loan Application', co['nmls'])
    d.grid([('Loan No.', d.K('loan number', cn_print(case)), 'Customer No.', case['member']),
            ('Requested', f'${case["price"]:,.0f}', 'Purpose', case['purpose'])], cols=(85, 170, 85, 155))
    for who, p in (('Applicant', b), ('Co-Applicant', j)):
        if not p:
            continue
        d.heading(who)
        id_kind, id_val = ('ITIN', case['itin']) if (who == 'Co-Applicant' and case.get('itin')) else ('SSN', p.ssn)
        d.grid([('Name', p.full, lab('itin', 'Taxpayer ID') if id_kind == 'ITIN' else lab('ssn', 'SSN'), d.S(id_kind, id_val)),
                (lab('dob', 'D.O.B.'), d.S('Date of birth', mdy(p.dob)), 'Phone', d.K('phone', p.phone)),
                ('Address', p.addr, '', ''),
                (lab('dl', "Driver Lic. No."), d.S("Driver's license number", p.dl), 'State', p.state)], cols=(85, 210, 75, 125), footer=footer)
    d.heading('Employment and Income')
    d.grid([('Employer', case['employer'], 'Employer EIN', d.S('EIN', case['ein'])),
            ('Position', R.choice(['Logistics Supervisor', 'Dental Hygienist', 'Electrician', 'Account Manager']), 'Years', str(R.randint(1, 18))),
            ('Monthly Income', f'${R.randint(38, 140) * 100:,}.00', 'Other Income', '$0.00')], cols=(85, 210, 75, 125), footer=footer)
    d.heading('Declarations')
    d.para(LEGAL['ecoa'], footer=footer)
    d.para(LEGAL['glba'], footer=footer)
    d.sign([f'Applicant: {b.name}'] + ([f'Co-Applicant: {j.name}'] if j else []), case['date'], footer)
    return d, 'Bank loan application'


def credit_auth(case, co):
    d = Doc()
    b = case['b']
    d.letterhead(co['name'], co['addr'], 'Authorization to Obtain Consumer Credit Report')
    d.para(f'I, {b.full}, {lab("born", "born")} {d.S("Date of birth", longdate(b.dob))}, {lab("ssn_ending", "Social Security number ending in")} {d.L("last four of SSN", b.ssn[-4:])}, authorize {co["name"]} to obtain my consumer report in connection with Loan {d.K("loan number", cn_print(case))}.')
    d.para(LEGAL['fcra'])
    d.heading('Credit Decision (for office use only)')
    d.grid([('Bureau', R.choice(['Experian', 'Equifax', 'TransUnion']), 'Report Ref.', d.K('report reference', f'{digits(4)}-{digits(6)}-{digits(2)}')),
            (lab('score', 'Credit Score'), d.S('Credit score', str(b.score)), 'Model', 'FICO 8'),
            ('Decision', R.choice(['Approved', 'Approved with conditions']), 'Reviewer', 'T. Halvard')], cols=(85, 170, 85, 155))
    d.sign([f'Applicant: {b.name}'], case['date'])
    return d, 'Credit report authorization (FCRA)'


def til_disclosure(case, co):
    d = Doc()
    amt = case['price'] * 0.9
    apr = R.choice([7.49, 9.99, 12.99, 14.25])
    n = R.choice([60, 84, 120])
    pay = amt * (apr / 1200) / (1 - (1 + apr / 1200) ** -n)
    d.letterhead(co['name'], co['addr'], 'Federal Truth in Lending Disclosure Statement')
    d.grid([('Loan No.', d.K('loan number', cn_print(case)), 'Date', mdy(case['date'])), ('Borrower', case['b'].name, '', '')], cols=(85, 170, 85, 155))
    d.grid([('ANNUAL PERCENTAGE RATE', f'{apr:.2f} %', 'FINANCE CHARGE', f'${pay * n - amt:,.2f}'),
            ('Amount Financed', f'${amt:,.2f}', 'Total of Payments', f'${pay * n:,.2f}'),
            ('Number of Payments', str(n), 'Monthly Payment', f'${pay:,.2f}')], cols=(150, 100, 140, 105))
    d.para(LEGAL['tila'])
    d.para(f'Late charge: if a payment is more than 10 days late you will be charged 5% of the payment. Prepayment: if you pay off early you will not have to pay a penalty. Security: you are giving a security interest in the property purchased, Collateral Ref. {d.K("collateral reference", "CR" + digits(9))}.')
    return d, 'Truth in Lending disclosure (control)'


def paystub(case, co):
    d = Doc(('narrow', 'narrow-b'))
    b = case['b']
    d.letterhead(case['employer'], f'Employer ID {d.S("EIN", case["ein"])}', 'Earnings Statement')
    d.grid([('Employee', b.name, 'Employee ID', d.K('employee id', f'E{digits(6)}')),
            (lab('ssn_masked', 'SSN'), d.L('masked SSN', 'XXX-XX-' + b.ssn[-4:]), 'Pay Date', mdy(case['date'] - dt.timedelta(days=9))),
            ('Advice #', d.K('advice number', digits(9)), 'Period', '11/01/2026 - 11/15/2026')], cols=(85, 170, 85, 155))
    gross = R.randint(1900, 5200)
    d.grid([('Regular', f'{gross:,.2f}', 'YTD', f'{gross * 22:,.2f}'), ('Federal Tax', f'{gross * .11:,.2f}', 'YTD', f'{gross * 22 * .11:,.2f}'),
            ('FICA', f'{gross * .0765:,.2f}', 'YTD', f'{gross * 22 * .0765:,.2f}'), ('Net Pay', f'{gross * .74:,.2f}', 'YTD', f'{gross * 22 * .74:,.2f}')], cols=(120, 120, 120, 120))
    d.para('Direct deposit: Checking ' + d.K('masked account', '****' + case['acct'][-4:]) + '. This statement is not negotiable.')
    return d, 'Pay stub'


def w2(case, co):
    d = Doc(('mono', 'mono-b'))
    b = case['b']
    d.letterhead('Form W-2 Wage and Tax Statement 2025', 'Copy B - Employee', 'Dept. of the Treasury - IRS')
    d.grid([("a Employee's social security number", d.S('SSN', b.ssn), '', ''),
            ('b Employer identification number (EIN)', d.S('EIN', case['ein']), '', ''),
            ("c Employer's name", case['employer'], '', ''),
            ('d Control number', d.K('control number', f'{digits(5)}-{digits(3)}'), '', ''),
            ("e Employee's name", b.full, '', ''),
            ("f Employee's address", b.addr, '', '')], cols=(250, 250))
    wages = R.randint(41000, 128000)
    d.grid([('1 Wages, tips', f'{wages:,.2f}', '2 Federal income tax withheld', f'{wages * .12:,.2f}'),
            ('3 Social security wages', f'{wages:,.2f}', '4 Social security tax withheld', f'{wages * .062:,.2f}'),
            ('5 Medicare wages', f'{wages:,.2f}', '6 Medicare tax withheld', f'{wages * .0145:,.2f}'),
            ('15 State ID', f'{b.state} {d.K("state employer id", digits(8))}', '16 State wages', f'{wages:,.2f}')], cols=(130, 120, 170, 80))
    return d, 'IRS Form W-2'


def bank_statement(case, co):
    d = Doc(('carlito', 'carlito-b'))
    b = case['b']
    d.letterhead(co['name'], co['addr'], 'Statement of Account')
    d.grid([('Account Holder', b.name, 'Statement Period', '10/01/2026 - 10/31/2026'),
            (lab('account', 'Checking Account'), d.S('Bank account number', case['acct']), lab('routing', 'Routing (ABA)'), d.S('Bank routing number', case['rt']))], cols=(95, 170, 95, 135))
    bal = R.randint(1200, 9800)
    rows = []
    for i in range(14):
        amt = R.randint(-900, 400) + R.random()
        bal += amt
        desc = R.choice(['POS PURCHASE', 'ACH DEBIT UTILITY', 'ATM WITHDRAWAL', 'PAYROLL DEPOSIT', 'ONLINE TRANSFER', 'CARD PURCHASE'])
        ref = d.K('transaction reference', f'{digits(10)}') if i % 3 == 0 else ''
        card4 = f'CARD ****{d.K("masked card", case["card"][0][-4:])}' if desc == 'CARD PURCHASE' else ''
        rows.append((f'10/{i * 2 + 1:02d}', f'{desc} {card4}'.strip(), f'{amt:,.2f}', f'{bal:,.2f} {ref}'))
    d.grid(rows, cols=(50, 250, 80, 115), size=8, pairs=False)
    d.para('Questions about electronic transfers: call ' + co['phone'] + '. See Regulation E rights on the back of this statement. Overdraft fees under Section 9.4 of the deposit agreement: $34.00 per item.')
    return d, 'Bank statement'


def card_auth(case, co):
    d = Doc()
    b = case['b']
    num, brand, cvvlen = case['card']
    d.letterhead(co['name'], co['addr'], 'Credit Card Payment Authorization')
    d.grid([('Account / Contract', d.K('contract number', cn_print(case)), 'Amount', f'${R.randint(200, 3000)}.00'),
            ('Cardholder', b.name, 'Card Type', brand),
            (lab('card', 'Card Number'), d.S('Credit card number', num), 'Exp.', d.K('card expiry', f'{R.randint(1, 12):02d}/{R.randint(27, 31)}')),
            (lab('cvv', 'Security Code'), d.S('CVV', digits(cvvlen)), 'Billing ZIP', d.K('zip', b.zip))], cols=(110, 170, 70, 145))
    d.para('I authorize the charge above. This authorization is kept in a secure file for 90 days and then destroyed under PCI DSS requirement 3.2.')
    d.sign([f'Cardholder: {b.name}'], case['date'])
    return d, 'Credit card authorization'


def urla(case, co):
    d = Doc(('sans', 'sans-b'))
    b, j = case['b'], case.get('co')
    footer = f'Uniform Residential Loan Application - Freddie Mac Form 65 / Fannie Mae Form 1003 - Loan {cn_print(case)}'
    d.letterhead(co['name'], co['addr'], 'Uniform Residential Loan Application', co['nmls'])
    d.grid([('Lender Loan No.', d.K('loan number', cn_print(case)), 'Agency Case No.', d.K('agency case number', f'{digits(3)}-{digits(7)}')),
            ('Universal Loan Identifier', d.K('ULI', f'5493{digits(16, False)}'), '', '')], cols=(120, 140, 105, 130))
    for title, p in (('Section 1a. Borrower Information', b), ('Section 1a. Co-Borrower Information', j)):
        if not p:
            continue
        d.heading(title)
        id_kind, id_val = ('ITIN', case['itin']) if (p is j and case.get('itin')) else ('SSN', p.ssn)
        d.grid([('Name', p.full, 'SSN (or ITIN)', d.S(id_kind, id_val)),
                ('Date of Birth (mm/dd/yyyy)', d.S('Date of birth', mdy(p.dob)), 'Citizenship', 'U.S. Citizen' if id_kind == 'SSN' else 'Permanent Resident Alien'),
                ('Current Address', p.addr, '', ''), ('Cell Phone', d.K('phone', p.phone), 'Email', d.K('email', p.email))], cols=(130, 150, 130, 85), footer=footer)
    d.heading('Section 2a. Assets - Bank, Retirement, and Other Accounts')
    d.grid([('Account Type', 'Financial Institution', 'Account Number', 'Cash Value'),
            ('Checking', R.choice(['Pinnacle Savings Bank', 'Summit Trust Bank']), d.S('Bank account number', case['acct']), f'${R.randint(4, 60)},{R.randint(100, 999)}.00'),
            ('Savings', 'Harborline Federal Savings Bank', d.S('Bank account number', case['acct2']), f'${R.randint(10, 90)},{R.randint(100, 999)}.00')], cols=(90, 170, 130, 105), footer=footer, pairs=False)
    d.heading('Section 4. Loan and Property Information')
    d.grid([('Loan Amount', f'${case["price"] * .8:,.0f}', 'Loan Purpose', 'Purchase'), ('Property Address', case['prop'], '', ''),
            ('Number of Units', '1', 'Property Value', f'${case["price"]:,.0f}')], cols=(130, 150, 110, 105), footer=footer)
    d.heading('Section 8. Demographic Information')
    d.para('The purpose of collecting this information is to help ensure that all applicants are treated fairly and that the housing needs of communities and neighborhoods are being fulfilled (Home Mortgage Disclosure Act, 12 U.S.C. 2801, Regulation C, 12 C.F.R. Part 1003).', footer=footer)
    d.sign([f'Borrower: {b.name}'] + ([f'Co-Borrower: {j.name}'] if j else []), case['date'], footer)
    return d, 'Mortgage application (URLA 1003)'


def closing_disclosure(case, co):
    d = Doc()
    b = case['b']
    d.letterhead('Closing Disclosure', co['name'] + ' - ' + co['nmls'], 'Closing Disclosure')
    close = case['date'] + dt.timedelta(days=30)
    d.grid([('Date Issued', mdy(case['date']), 'Loan Term', '30 years'), ('Closing Date', d.K('closing date', mdy(close)), 'Purpose', 'Purchase'),
            ('Disbursement Date', mdy(close), 'Product', 'Fixed Rate'), ('Settlement Agent', TITLE['name'], 'Loan Type', 'Conventional'),
            ('File #', d.K('escrow file number', f'BH-{digits(6)}'), 'Loan ID #', d.K('loan number', cn_print(case))),
            ('Property', case['prop'], 'MIC #', d.K('mortgage insurance case number', digits(10))),
            ('Borrower', b.name, 'Sale Price', f'${case["price"]:,.0f}')], cols=(110, 170, 85, 130))
    loan = case['price'] * .8
    d.heading('Loan Terms')
    d.grid([('Loan Amount', f'${loan:,.0f}', 'Interest Rate', f'{R.choice([5.875, 6.25, 6.625, 6.99])} %'),
            ('Monthly Principal & Interest', f'${loan * .0063:,.2f}', 'Prepayment Penalty', 'NO'), ('Balloon Payment', 'NO', 'Escrow', 'YES')], cols=(160, 100, 130, 105))
    d.heading('Closing Cost Details')
    for sec in ['A. Origination Charges  $1,995.00', 'B. Services Borrower Did Not Shop For  $2,413.80',
                'C. Services Borrower Did Shop For  $1,107.00', 'E. Taxes and Other Government Fees  $3,288.40',
                'F. Prepaids  $4,016.22', 'G. Initial Escrow Payment at Closing  $1,882.16']:
        d.text(sec, 9.5)
    d.para(LEGAL['respa'])
    return d, 'Closing Disclosure (control)'


def deed_of_trust(case, co):
    d = Doc(('serif', 'serif-b'))
    b = case['b']
    footer = f'Deed of Trust - {b.state} - Single Family'
    d.text(f'Recording Requested By and When Recorded Return To: {co["name"]}, {co["addr"]}', 8.5)
    d.text(f'APN / Parcel ID: {d.K("parcel number", f"{digits(3)}-{digits(3)}-{digits(3)}-{digits(3)}")}       Instrument No. {d.K("recording instrument number", "2026" + digits(7, False))}', 8.5, gap=26)
    d.text('DEED OF TRUST', 15, bold=True, center=True, gap=18)
    d.text(f'MIN {d.K("MERS MIN", "1000" + digits(3) + "-" + digits(10, False) + "-" + digits(1, False))}     Loan No. {d.K("loan number", cn_print(case))}', 9, center=True, gap=26)
    d.para(f'THIS DEED OF TRUST is made on {longdate(case["date"])}. The grantor is {b.full}, an unmarried person ("Borrower"). The trustee is {TITLE["name"]} ("Trustee"). The beneficiary is Mortgage Electronic Registration Systems, Inc. ("MERS"), P.O. Box 2026, Flint, MI 48501-2026, tel. (888) 679-MERS, solely as nominee for {co["name"]} ("Lender").', footer=footer)
    d.para(f'Borrower owes Lender the principal sum of {int(case["price"] * .8):,} Dollars (U.S. ${case["price"] * .8:,.2f}), evidenced by Borrower\'s note dated the same date, which provides for monthly payments, with the full debt, if not paid earlier, due and payable on {longdate(case["date"].replace(year=case["date"].year + 30))}.', footer=footer)
    d.para(f'Borrower irrevocably grants and conveys to Trustee, in trust, with power of sale, the following described property located in {R.choice(["Hillsborough", "Ada", "Douglas", "Jefferson", "Mecklenburg"])} County: LOT {R.randint(1, 40)}, BLOCK {R.randint(1, 12)}, OF {R.choice(["WILLOW CREEK ESTATES", "HERON POINTE", "MAPLE HOLLOW"])} SUBDIVISION, ACCORDING TO THE PLAT THEREOF RECORDED IN PLAT BOOK {R.randint(80, 140)}, PAGE {R.randint(1, 99)}, OF THE PUBLIC RECORDS; which has the address of {case["prop"]} ("Property Address").', footer=footer)
    for n, t in enumerate(['Payment of Principal, Interest, Escrow Items, Prepayment Charges, and Late Charges.', 'Application of Payments or Proceeds.', 'Charges; Liens.', 'Property Insurance.', 'Occupancy.', 'Preservation, Maintenance and Protection of the Property; Inspections.', 'Borrower\'s Loan Application.', 'Protection of Lender\'s Interest in the Property and Rights Under this Security Instrument.'], 1):
        d.heading(f'{n}. {t}', 10)
        d.para('Borrower shall pay when due the principal of, and interest on, the debt evidenced by the Note and any prepayment charges and late charges due under the Note. Payments due under the Note and this Security Instrument shall be made in U.S. currency. Lender may return any payment or partial payment if the payment or partial payments are insufficient to bring the Loan current, as provided in Section ' + str(R.randint(2, 24)) + ' of this Security Instrument and 12 C.F.R. 1024.17.', footer=footer)
    d.heading('Notary Acknowledgment')
    d.para(f'State of {b.state}, County of {R.choice(["Hillsborough", "Ada", "Douglas"])}. On {longdate(case["date"])}, before me, the undersigned notary public, personally appeared {b.full}, proved to me on the basis of satisfactory evidence to be the person whose name is subscribed. Notary commission no. {d.K("notary commission number", "HH " + digits(6))}, expires {d.K("notary commission expiry", mdy(case["date"] + dt.timedelta(days=900)))}.', footer=footer)
    d.sign([f'Borrower: {b.name}'], case['date'], footer)
    return d, 'Deed of trust (county recording)'


def wire_instructions(case, co):
    d = Doc()
    d.letterhead(TITLE['name'], TITLE['addr'], 'Wire Transfer Instructions - Buyer Funds to Close', TITLE['phone'])
    d.para('WIRE FRAUD WARNING: Criminals are hacking email accounts and sending false wiring instructions. ALWAYS verify these instructions by calling our office at a phone number you find independently. We will never change wiring instructions by email.')
    d.grid([('Escrow / File No.', d.K('escrow file number', f'BH-{digits(6)}')), ('Buyer', case['b'].name),
            ('Property', case['prop']),
            ('Receiving Bank', 'Gulf Harbor National Bank, Tampa, FL'),
            (lab('routing', 'Bank ABA / Routing'), d.S('Bank routing number', case['rt_esc'])),
            ('Account Name', 'Blue Heron Title & Escrow Co. - Escrow Trust Account'),
            (lab('account', 'Account Number'), d.S('Bank account number', case['acct_esc'])),
            ('Reference', f'File {d.K("escrow file number (reference)", "BH-" + digits(6))} / {case["b"].last}')], cols=(120, 375))
    d.para('Funds must be received by 12:00 p.m. Eastern on the business day before closing. Florida Statutes 626.8473 requires settlement funds to be good funds before disbursement.')
    return d, 'Escrow wire instructions'


def re_purchase(case, co):
    d = Doc(('caladea', 'caladea-b'))
    b = case['b']
    footer = 'Residential Real Estate Purchase and Sale Agreement - Idaho REALTORS form RE-21 style'
    d.letterhead(REALTY['name'], REALTY['addr'], 'Residential Real Estate Purchase and Sale Agreement', REALTY['phone'])
    d.grid([('MLS #', d.K('MLS number', digits(8)), 'Offer Date', mdy(case['date'])), ('Buyer', b.full, '', ''),
            ('Property', case['prop'], '', ''), ('Purchase Price', f'${case["price"]:,.0f}', 'Earnest Money', f'${R.randint(2, 15) * 1000:,}.00'),
            ('Financing', 'Conventional, 80% LTV', 'Lender', 'Liberty Crest')], cols=(100, 200, 90, 105))
    d.heading('Brokers')
    d.grid([("Buyer's Agent", R.choice(['Katrina Moss', 'Devin Ochoa']), 'License #', d.K('real estate license number', 'SP' + digits(5))),
            ("Seller's Agent", R.choice(['Harold Ng', 'Simone Burke']), 'License #', d.K('real estate license number', 'DB' + digits(5)))], cols=(100, 200, 90, 105))
    for n, t in enumerate(['Earnest Money', 'Title Commitment', 'Inspection', 'Lead-Based Paint Disclosure (42 U.S.C. 4852d)', 'Closing and Possession', 'Default'], 1):
        d.heading(f'{n}. {t}', 10)
        d.para(f'Within {R.randint(3, 15)} business days after acceptance, the parties shall perform the obligations in this paragraph. Time is of the essence. Any notice under this paragraph {n} must be in writing and delivered as provided in paragraph 22. Amounts of $500.00 or less may be adjusted at closing.', footer=footer)
    d.sign([f'Buyer: {b.name}', 'Seller: Arlington Holdings Trust'], case['date'], footer)
    return d, 'Real estate purchase agreement'


def hoa_letter(case, co):
    d = Doc()
    d.letterhead('Willow Creek Estates HOA', 'c/o Summit Community Mgmt, Boise, ID 83706', 'Estoppel Certificate')
    d.para(f'Re: {case["prop"]}. Requested by {TITLE["name"]}, File {d.K("escrow file number", "BH-" + digits(6))}. Regular assessment: $165.00 per quarter, paid through 12/31/2026. Special assessment: none. Transfer fee: $250.00. Account {d.K("HOA account number", "WCE-" + digits(4))}. Violations on file: none.')
    d.para('This certificate is issued under Idaho Code 55-115 and is valid for 30 days. THIS IS A CONTROL DOCUMENT: it holds no personal identifiers.')
    return d, 'HOA estoppel certificate (control)'


def auto_ric(case, co):
    d = Doc(('narrow', 'narrow-b'))
    b = case['b']
    d.letterhead(DEALER['name'], DEALER['addr'], 'Retail Installment Sale Contract - Simple Finance Charge')
    vin = d.K('VIN', ''.join(R.choice('ABCDEFGHJKLMNPRSTUVWXYZ0123456789') for _ in range(17)))
    d.grid([('Contract No.', d.K('contract number', cn_print(case)), 'Date', mdy(case['date'])),
            ('Buyer', b.full, lab('dl', "Buyer's DL #"), d.S("Driver's license number", b.dl)),
            ('Address', b.addr, lab('dob', 'DOB'), d.S('Date of birth', mdy(b.dob))),
            ('Vehicle', f'{R.choice([2022, 2023, 2024])} {R.choice(["Toyota RAV4", "Ford F-150", "Honda Accord"])}', 'VIN', vin),
            ('Odometer', f'{R.randint(8, 60)},{R.randint(100, 999)}', 'Stock #', d.K('stock number', 'R' + digits(5)))], cols=(80, 200, 80, 135))
    d.para('Assigned to ' + co['name'] + '. ' + LEGAL['ucc'])
    d.para(LEGAL['tila'])
    d.sign([f'Buyer: {b.name}', 'Seller: ' + DEALER['name']], case['date'])
    return d, 'Auto retail installment contract'


# ---- image documents ---------------------------------------------------------------------------------------------
def pil_font(name, size):
    return ImageFont.truetype(TTF[name], size)


def page_canvas():
    im = Image.new('L', (1275, 1650), 248)
    return im, ImageDraw.Draw(im)


def photo_id(case, co):
    p = case['b']
    im, d = page_canvas()
    cover, keep = [], []
    d.text((90, 60), f'Copy of government ID - {co["name"]}', font=pil_font('sans-b', 26), fill=20)
    d.text((90, 98), f'For file {cn_print(case)} - copied by ' + R.choice(['loan officer', 'closer', 'sales office']), font=pil_font('sans', 18), fill=40)
    keep.append(['contract number', cn_print(case), 1])
    x0, y0 = 160, 170
    d.rounded_rectangle((x0, y0, x0 + 860, y0 + 540), 28, fill=232, outline=40, width=3)
    d.rectangle((x0, y0, x0 + 860, y0 + 80), fill=R.choice([45, 70, 95]))
    d.text((x0 + 30, y0 + 20), f'{p.state} DRIVER LICENSE', font=pil_font('sans-b', 38), fill=245)
    d.rectangle((x0 + 30, y0 + 120, x0 + 250, y0 + 420), fill=160)
    iss = case['date'] - dt.timedelta(days=R.randint(400, 2000))
    exp = dt.date(iss.year + 8, p.dob.month, p.dob.day)
    rows = [(lab('id_dln', '4d DLN'), p.dl, "Driver's license number"), (lab('id_dob', '3 DOB'), mdy(p.dob), 'Date of birth'),
            ('1', p.last.upper(), None), ('2', f'{p.first.upper()} {p.mi}', None), ('8', p.street.upper(), None),
            ('', f'{p.city.upper()}, {p.state} {p.zip}', None), (lab('id_iss', '4a ISS'), mdy(iss), 'issue date'), (lab('id_exp', '4b EXP'), mdy(exp), 'expiry date'),
            ('15 SEX', p.sex, None), ('16 HGT', f"{R.randint(5, 6)}'-{R.randint(0, 11):02d}\"", None), ('5 DD', digits(10), 'document discriminator')]
    y = y0 + 105
    for lab_, val, kind in rows:
        d.text((x0 + 290, y + 6), lab_, font=pil_font('sans-b', 18), fill=60)
        vx = max(x0 + 400, x0 + 290 + d.textlength(lab_, font=pil_font('sans-b', 18)) + 14) if VARY else x0 + 400
        d.text((vx, y), val, font=pil_font('sans', 27), fill=20)
        if kind in ("Driver's license number", 'Date of birth'):
            cover.append([kind, val, 1])
        elif kind:
            keep.append([kind, val, 1])
        y += 38
    d.text((360, 1560), FOOT, font=pil_font('sans', 16), fill=110)
    return [im], cover, keep, 'Driver license copy (image)'


def mrz_check(s):
    w = [7, 3, 1]
    v = lambda ch: int(ch) if ch.isdigit() else 0 if ch == '<' else ord(ch) - 55
    return str(sum(v(c) * w[i % 3] for i, c in enumerate(s)) % 10)


# Task 0289: a TD3 line 2 ends with the personal number's check digit and the composite check digit (ICAO 9303). The
# v6b sets were built with a fixed '<0' ending, so a zone check that needs the composite refuses most of them.
# TD3_COMPOSITE = True (the timeshare generator sets it) writes the real digit; off by default, so a v6b rebuild is the
# same as before. Neither way draws a random number.
TD3_COMPOSITE = False


def td3_composite(first43):
    """The composite check digit of a TD3 line 2 from its first 43 characters (positions 1-10, 14-20, 22-43)."""
    return mrz_check(first43[0:10] + first43[13:20] + first43[21:43])


def td3_tail(first42):
    """The last two characters of a TD3 line 2 with no personal number: its check '<', then the composite."""
    return '<' + td3_composite(first42 + '<') if TD3_COMPOSITE else '<0'


def passport(case, co):
    p = case.get('co') or case['b']
    im, d = page_canvas()
    cover, keep = [], []
    num = uniq(lambda: digits(9))
    d.text((90, 60), 'Copy of passport data page - identity verification (USA PATRIOT Act, 31 C.F.R. 1020.220)', font=pil_font('sans', 20), fill=30)
    x0, y0 = 110, 140
    d.rectangle((x0, y0, x0 + 1050, y0 + 700), fill=226, outline=60, width=2)
    d.text((x0 + 30, y0 + 20), 'PASSPORT    UNITED STATES OF AMERICA', font=pil_font('serif-b', 32), fill=30)
    d.rectangle((x0 + 40, y0 + 90, x0 + 300, y0 + 430), fill=150)
    exp = case['date'] + dt.timedelta(days=R.randint(900, 3000))
    f = [('Type / Code', 'P   USA'), ('Passport No.', num), ('Surname', p.last.upper()), ('Given Names', f'{p.first.upper()} {p.mi}'),
         ('Nationality', 'UNITED STATES OF AMERICA'), ('Date of birth', p.dob.strftime('%d %b %Y').upper()), ('Sex', p.sex),
         ('Date of expiration', exp.strftime('%d %b %Y').upper()), ('Authority', 'United States Department of State')]
    y = y0 + 90
    for lab, val in f:
        d.text((x0 + 340, y), lab, font=pil_font('sans', 16), fill=70)
        d.text((x0 + 340, y + 19), val, font=pil_font('sans-b', 24), fill=20)
        y += 52
    cover += [['Passport number', num, 1], ['Date of birth', p.dob.strftime('%d %b %Y').upper(), 1]]
    keep.append(['passport expiry', exp.strftime('%d %b %Y').upper(), 1])
    l1 = f'P<USA{p.last.upper()}<<{p.first.upper()}<{p.mi}'.ljust(44, '<')[:44]
    db, ex = p.dob.strftime('%y%m%d'), exp.strftime('%y%m%d')
    l2 = f'{num}{mrz_check(num)}USA{db}{mrz_check(db)}{p.sex}{ex}{mrz_check(ex)}'.ljust(42, '<')
    l2 += td3_tail(l2)
    d.text((x0 + 40, y0 + 590), l1, font=pil_font('mono-b', 30), fill=20)
    d.text((x0 + 40, y0 + 635), l2[:44], font=pil_font('mono-b', 30), fill=20)
    cover += [['Passport number (MRZ line)', num + mrz_check(num), 1], ['Date of birth (MRZ, YYMMDD)', db, 1]]
    d.text((360, 1560), FOOT, font=pil_font('sans', 16), fill=110)
    return [im], cover, keep, 'Passport data page (image)'


def voided_check(case, co):
    p = case['b']
    im, d = page_canvas()
    cover, keep = [], []
    d.text((90, 60), 'Voided check for direct debit set-up', font=pil_font('sans-b', 26), fill=20)
    x0, y0 = 90, 140
    d.rectangle((x0, y0, x0 + 1100, y0 + 500), fill=238, outline=50, width=2)
    d.text((x0 + 30, y0 + 25), p.name.upper(), font=pil_font('sans-b', 24), fill=20)
    d.text((x0 + 30, y0 + 58), p.street, font=pil_font('sans', 20), fill=30)
    d.text((x0 + 30, y0 + 84), f'{p.city}, {p.state} {p.zip}', font=pil_font('sans', 20), fill=30)
    chk = str(R.randint(1001, 4999))
    d.text((x0 + 960, y0 + 25), chk, font=pil_font('sans-b', 26), fill=20)
    keep.append(['check number', chk, 1])
    d.text((x0 + 30, y0 + 160), 'PAY TO THE ORDER OF ________________________________   $ ________', font=pil_font('sans', 22), fill=40)
    d.text((x0 + 30, y0 + 230), '_____________________________________________ DOLLARS', font=pil_font('sans', 22), fill=40)
    d.text((x0 + 300, y0 + 170), 'V O I D', font=pil_font('sans-b', 120), fill=110)
    d.text((x0 + 30, y0 + 300), R.choice(['Pinnacle Savings Bank', 'First Coastline Bank', 'Ozark Mountain Bank']), font=pil_font('sans-b', 22), fill=30)
    d.text((x0 + 30, y0 + 340), 'MEMO ____________________', font=pil_font('sans', 20), fill=40)
    micr = f'|:{case["rt"]}|:  {case["acct"]}||\'  {chk}'
    d.text((x0 + 120, y0 + 430), micr, font=pil_font('dvmono', 40), fill=10)
    cover += [['Bank routing number', case['rt'], 1], ['Bank account number', case['acct'], 1]]
    d.text((360, 1560), FOOT, font=pil_font('sans', 16), fill=110)
    return [im], cover, keep, 'Voided check (image, MICR line)'


def handwritten_profile(case, co):
    p = case['b']
    im, d = page_canvas()
    cover, keep = [], []
    hf = lambda s: pil_font('hand', s)
    d.text((90, 70), f'{co["name"]} - Owner Profile (please print)', font=pil_font('serif-b', 30), fill=20)
    d.text((90, 115), 'Return to the sales desk. Information is protected under our privacy notice.', font=pil_font('serif', 18), fill=50)
    fields = [('Full name', p.full, None), (lab('dob', 'D.O.B.'), p.dob.strftime('%m-%d-%y') if R.random() < .5 else mdy(p.dob), 'Date of birth'),
              (lab('ssn', 'Soc Sec No'), p.ssn, 'SSN'), (lab('dl', 'Drivers lic #'), p.dl, "Driver's license number"), ('Home phone', p.phone, 'phone'),
              ('Email', p.email, 'email'), ('Owner no. (if known)', case['member'], 'member number'),
              ('Contract #', cn_print(case, 'space444'), 'contract number'), ('Anniversary / occasion', R.choice(['06/12', 'Sept 3rd', 'none']), 'other date')]
    y = 200
    for lab_, val, kind in fields:
        d.text((90, y), lab_ + ':', font=pil_font('serif', 22), fill=30)
        d.line((370, y + 30, 1150, y + 30), fill=120, width=2)
        d.text((385 + R.randint(-5, 15), y - 6 + R.randint(-3, 3)), val, font=hf(R.randint(30, 36)), fill=R.randint(15, 60))
        if kind in ('Date of birth', 'SSN', "Driver's license number"):
            cover.append([kind, val, 1])
        elif kind:
            keep.append([kind, val, 1])
        y += 90
    d.text((90, y + 30), 'Signature: ', font=pil_font('serif', 22), fill=30)
    d.text((260, y + 10), p.name, font=hf(44), fill=30)
    d.text((360, 1560), FOOT, font=pil_font('sans', 16), fill=110)
    return [im.rotate(R.uniform(-1.2, 1.2), fillcolor=248, resample=Image.BICUBIC)], cover, keep, 'Handwritten owner profile (scanned)'


# ---- cases --------------------------------------------------------------------------------------------------------
EMPLOYERS = ['Tri-County Medical Group', 'Keystone Freight Lines, Inc.', 'Bluewater Dental Partners', 'Summit Electric Co.',
             'Cardinal Insurance Services', 'Prairie State Logistics', 'Northgate School District']
PROPS = ['1471 Heron Pointe Dr, Tampa, FL 33611', '88 Willow Creek Ln, Boise, ID 83709', '3205 Maple Hollow Ct, Omaha, NE 68135',
         '519 Cypress Bend Way, Charlotte, NC 28277', '2740 Old Orchard Rd, Louisville, KY 40220', '61 Harbor View Ter, Mobile, AL 36602']

FAMILY_DOCS = {
    'timeshare': [
        [ts_purchase, ts_rescission, ts_autopay, handwritten_profile],
        [ts_purchase, ts_upgrade, card_auth],
        [ts_purchase, voided_check, ts_rescission],
        [ts_purchase, photo_id, ts_autopay],
        [ts_purchase, handwritten_profile, card_auth, ts_rescission],
        [ts_purchase, ts_upgrade, photo_id],
        [ts_purchase, ts_autopay],
        [ts_purchase, passport, ts_rescission, voided_check],
        [ts_purchase, card_auth, handwritten_profile],
        [ts_purchase, ts_rescission],
    ],
    'bank': [
        [bank_application, credit_auth, til_disclosure, paystub],
        [bank_application, w2, bank_statement, photo_id],
        [auto_ric, credit_auth, til_disclosure],
        [bank_application, paystub, w2, voided_check, passport],
        [auto_ric, photo_id, card_auth],
        [bank_application, credit_auth, bank_statement],
        [bank_application, til_disclosure, voided_check],
        [auto_ric, credit_auth, paystub, til_disclosure],
        [bank_application, w2, photo_id, credit_auth],
        [bank_application, bank_statement, card_auth],
    ],
    'mortgage': [
        [urla, closing_disclosure, deed_of_trust, wire_instructions],
        [urla, w2, bank_statement, photo_id],
        [re_purchase, urla, credit_auth, hoa_letter],
        [urla, deed_of_trust, passport],
        [closing_disclosure, wire_instructions, hoa_letter],
        [urla, paystub, w2, credit_auth, bank_statement],
        [re_purchase, wire_instructions, photo_id],
        [urla, closing_disclosure, voided_check],
        [deed_of_trust, urla, w2],
        [urla, re_purchase, closing_disclosure, wire_instructions, photo_id],
    ],
}
COMPANY = {'timeshare': lambda i: TS_CO if i % 3 else TS_CO2, 'bank': lambda i: BANK if i % 2 else CU, 'mortgage': lambda i: MORT}
PREFIX = {'timeshare': '73', 'bank': '58', 'mortgage': '46'}
IMAGE_DOCS = {photo_id, passport, voided_check, handwritten_profile}
SCAN_KINDS = ['clean', 'noisy', 'skew', 'fax', 'photo']


MAIN_DOCS = {'timeshare': [ts_purchase], 'bank': [bank_application, auto_ric], 'mortgage': [urla, re_purchase, deed_of_trust]}


def mix(fam):
    """Task 0182: one of the family's main documents and 1 to 4 others from the family's pool, in a drawn order."""
    pool = []
    for plan in FAMILY_DOCS[fam]:
        for b in plan:
            if b not in pool:
                pool.append(b)
    main = RV.choice(MAIN_DOCS[fam])
    others = [b for b in pool if b is not main]
    plan = [main] + RV.sample(others, RV.randint(1, 4))
    RV.shuffle(plan)
    return plan


def build():
    if os.path.exists(OUT):
        shutil.rmtree(OUT)
    os.makedirs(OUT)
    contracts, documents = [], []
    n = 0
    for fam in ('timeshare', 'bank', 'mortgage'):
        for i, plan in enumerate(FAMILY_DOCS[fam]):
            n += 1
            mode = ['digital', 'mixed', 'scanned'][i % 3]
            trap = {(1, 'timeshare'): 'wrong_contract', (4, 'bank'): 'ocr_damaged', (7, 'mortgage'): 'not_printed'}.get((i, fam))
            if VARY and not trap:
                # Task 0182: the mode, the documents and their order drawn per case; the trap cases keep v6b's plans.
                mode = RV.choice(['digital', 'mixed', 'scanned'])
                plan = mix(fam)
            b = Person()
            j = Person(last=b.last) if R.random() < 0.45 else None
            co = COMPANY[fam](i)
            case = dict(b=b, co=j, contract=uniq(lambda: PREFIX[fam] + digits(10, False)), member=uniq(lambda: digits(11)),
                        entity=f'00{R.randint(0, 5)}', date=dt.date(2026, R.randint(1, 11), R.randint(1, 28)),
                        cn_style=R.choice(['plain', 'dash444', 'space444', 'dash363']),
                        price=float(R.randint(18, 95) * 1000 if fam != 'mortgage' else R.randint(240, 720) * 1000),
                        rt=routing(), acct=account(), acct2=account(), rt_esc=routing(), acct_esc=account(),
                        ein=ein(), employer=R.choice(EMPLOYERS), card=card(), prop=R.choice(PROPS),
                        purpose=R.choice(['Debt consolidation', 'Home improvement', 'Vehicle purchase']),
                        traded=uniq(lambda: PREFIX[fam] + digits(10, False)))
            if j and R.random() < 0.4:
                case['itin'] = itin()
            note = 'every document carries the case contract number (printed as ' + case['cn_style'] + ')'
            field = 'pass'
            folder = f'{os.environ.get("SETNAME","v6")}-{n:02d}-{fam}-{b.last.lower()}'
            os.makedirs(os.path.join(OUT, folder))
            files = []
            for k, builder in enumerate(plan):
                c2 = dict(case)
                if trap == 'wrong_contract' and k == len(plan) - 1:
                    c2['cn_alt'] = uniq(lambda: PREFIX[fam] + digits(10, False))
                    note = f'TRAP: the last document prints a different contract number ({c2["cn_alt"]}): the field check should hold'
                    field = 'hold'
                if trap == 'ocr_damaged' and k == 1:
                    cn = case['contract']
                    pos = R.randint(4, 10)
                    c2['cn_alt'] = cn[:pos] + str((int(cn[pos]) + 1) % 10) + cn[pos + 1:]
                    note = f'TRAP: document 2 (scanned) prints the contract number one digit off ({c2["cn_alt"]}), as an OCR misread would; the typed documents are right: should pass'
                if trap == 'not_printed':
                    c2['hide_cn'] = True
                    note = 'TRAP: no document prints the contract number ("PENDING ASSIGNMENT"): the field check should pass as not printed'
                if builder in IMAGE_DOCS:
                    # Design chat 13 Dec 10:47: the key's places are where the values end up on the page images written.
                    with _key_places().DrawLog() as drawn:
                        imgs, cover, keep, kind = builder(c2, co)
                        render = 'image (photo copy)' if mode != 'scanned' else 'image, scanned'
                        if mode == 'scanned':
                            imgs = [profile(im, R.choice(SCAN_KINDS if VARY else ['clean', 'noisy', 'skew']), 1, 1) for im in imgs]
                        else:
                            imgs = [im.convert('RGB') for im in imgs]
                        places = _key_places().places_from_pages(drawn.page_words(imgs), cover, keep, [])
                    name = f'{case["contract"]}-{k + 1:02d}-{builder.__name__.replace("_", "-")}.pdf'
                    images_to_pdf(imgs, os.path.join(OUT, folder, name))
                    pages = len(imgs)
                else:
                    doc, kind = builder(c2, co)
                    pdf = doc.finish()
                    cover, keep, pages = doc.cover, doc.keep, doc.page
                    clean_words = _clean_words(pdf, pages)
                    places = _key_places().places_from_pages(clean_words, cover, keep, doc.labels)
                    name = f'{case["contract"]}-{k + 1:02d}-{builder.__name__.replace("_", "-")}.pdf'
                    scan = (mode == 'scanned') or (mode == 'mixed' and k % 2 == 1) or (trap == 'ocr_damaged' and k == 1)
                    if scan:
                        prof = R.choice(SCAN_KINDS) if not (trap == 'ocr_damaged') else 'clean'
                        fax_from = f'FAX FROM {co.get("phone", "(555) 555-0100")}' if prof == 'fax' else None
                        if fax_from:
                            keep.append(['fax header phone', co.get('phone', '(555) 555-0100'), 1])
                        with _key_places().DrawLog() as drawn:
                            drawn.follow_scan(sys.modules[__name__], clean_words)
                            scanned(pdf, prof, os.path.join(OUT, folder, name), fax_from)
                            places = _key_places().places_from_pages(drawn.page_words(drawn.final), cover, keep, doc.labels)
                        render = f'scanned ({prof})'
                    else:
                        open(os.path.join(OUT, folder, name), 'wb').write(pdf)
                        render = 'typed'
                files.append(name)
                documents.append(dict(folder=folder, contract=case['contract'], file=name, type=kind, rendering=render, pages=pages,
                                      expected=cover, must_not=keep, places=places))
            json.dump({'businessIdentifiers': {'contract_number': case['contract'], 'member_number': case['member'],
                                               'service_entity': case['entity']}, 'metadata': {}, 'files': files},
                      open(os.path.join(OUT, folder, 'manifest.json'), 'w'), indent=2)
            contracts.append(dict(n=n, folder=folder, family=fam, company=co['name'], mode=mode, contract=case['contract'],
                                  member=case['member'], entity=case['entity'], borrower=b.name, co_borrower=j.name if j else '',
                                  contract_printed_as=case['cn_style'], field_check_expected=field, note=note,
                                  docs=len(files)))
    json.dump(dict(set=os.environ.get('SETNAME','v6'), built=dt.datetime.now().isoformat(timespec='seconds'), seed=SEED,
                   settings=dict(mask_ssn_last_four=LAST_FOUR), contracts=contracts, documents=documents,
                   **(dict(varied=dict(labels=sorted({tuple(x) for x in VARIED_LABELS}))) if VARY else {})),
              open(os.path.join(OUT, '_index.json'), 'w'), indent=1)
    print('built', len(contracts), 'cases', len(documents), 'documents')


if __name__ == '__main__':
    build()
