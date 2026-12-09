"""Task 0289: leak traps for the timeshare set, in the trap runner's format (test-tools/leak-traps/traps.json).

Each trap is one value on a page of the WORKING part (ts1w; the held-back part is never used). The value's place comes
from the page's own text (pdftotext -bbox) or, on a scan or picture, from tesseract's words. The trap file holds the
page and the place only, never the value; this script prints counts and names only.

Runs in the same throwaway container as build-ts1.sh (poppler and tesseract):

    python3 ts_traps.py /out/watched-drops-ts1w /out/traps-ts1w.json
"""
import json, os, re, subprocess, sys, tempfile
from xml.etree import ElementTree

# Where the January archive is hardest (owner 8 Dec 20:57 and 21:21): one trap for each.
# (name, era or None, document type, rendering, label); the three patterns are regular expressions.
SPECS = [
    ('typewriter-era scan, SSN', '1975-1989', r'^Timeshare (purchase|points)', r'^scanned', r'^SSN$'),
    ('card imprint slip, card number', None, r'^Card imprint slip', r'', r'^Credit card number$'),
    ('handwritten credit form, licence number', None, r'^Handwritten credit form', r'', r"^Driver's license number$"),
    ('handwritten owner profile, SSN', None, r'^Handwritten owner profile', r'', r'^SSN$'),
    ('old licence copy, licence number', '1975-1989', r'^US driver license copy', r'', r"^Driver's license number$"),
    ('foreign passport, passport number', None, r'^Foreign passport data page', r'', r'^Passport number$'),
    ('picture inside a typed page, card or licence number', None, r'^ID and payment verification', r'',
     r"^(Credit card number|Driver's license number)$"),
    ('state disclosure, SSN in a sentence', None, r'^State disclosure', r'^typed', r'^SSN$'),
    ('microfilm scan, date of birth', None, r'', r'microfilm', r'^Date of birth$'),
    ('dot-matrix scan, card number', None, r'', r'dotmatrix', r'^Credit card number$'),
    ('ACH down payment, routing number', None, r'^Timeshare ACH', r'', r'^Bank routing number$'),
    ('card authorisation, CVV', None, r'^Credit card authorization', r'', r'^CVV$'),
    ('credit application, credit score', None, r'^Timeshare credit application', r'', r'^Credit score$'),
    ('fax scan, SSN', None, r'', r'fax', r'^SSN$'),
    ('voided check, account number', None, r'^Voided check', r'', r'^Bank account number$'),
    ('recent typed contract, SSN', '2006-2026', r'^Timeshare (purchase|points)', r'^typed', r'^SSN$'),
]
KINDS = 'SSN,DATE_OF_BIRTH,CREDIT_CARD_NUMBER,CREDIT_SCORE,CVV,PIN,BANK_ROUTING_NUMBER,BANK_ACCOUNT_NUMBER,DRIVERS_LICENSE_NUMBER,PASSPORT_NUMBER'
PAD = 0.004
FOLD = str.maketrans('OQDIL|SZB', '000111528')


def norm(s, fold=False):
    s = re.sub(r'[^0-9A-Za-z]', '', s).upper()
    return s.translate(FOLD) if fold else s


def text_words(pdf, page):
    """Words of the page's own text, with places as parts of the page."""
    out = subprocess.run(['pdftotext', '-bbox', '-f', str(page), '-l', str(page), pdf, '-'], capture_output=True, text=True).stdout
    out = re.sub(r'<!DOCTYPE[^>]*>', '', out).replace(' xmlns="http://www.w3.org/1999/xhtml"', '')
    try:
        root = ElementTree.fromstring(out)
    except ElementTree.ParseError:
        return []
    pg = root.find('.//page')
    if pg is None:
        return []
    w, h = float(pg.get('width')), float(pg.get('height'))
    return [(x.text or '', float(x.get('xMin')) / w, float(x.get('yMin')) / h, float(x.get('xMax')) / w, float(x.get('yMax')) / h)
            for x in pg.iter('word')]


def ocr_words(pdf, page):
    """Words tesseract reads on the page at 300 dpi, with places as parts of the page."""
    with tempfile.TemporaryDirectory() as tmp:
        base = os.path.join(tmp, 'p')
        subprocess.run(['pdftoppm', '-r', '300', '-gray', '-png', '-f', str(page), '-l', str(page), '-singlefile', pdf, base], check=True)
        out = subprocess.run(['tesseract', base + '.png', '-', '--psm', '11', 'tsv'], capture_output=True, text=True).stdout
    rows = [r.split('\t') for r in out.splitlines()[1:]]
    if not rows:
        return []
    pw, ph = next((int(r[8]), int(r[9])) for r in rows if r[0] == '1')
    return [(r[11], int(r[6]) / pw, int(r[7]) / ph, (int(r[6]) + int(r[8])) / pw, (int(r[7]) + int(r[9])) / ph)
            for r in rows if len(r) == 12 and r[11].strip()]


def distance(a, b):
    """Edit distance (insert, delete, change one character)."""
    row = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        prev, row[0] = row[0], i
        for j, cb in enumerate(b, 1):
            prev, row[j] = row[j], min(row[j] + 1, row[j - 1] + 1, prev + (ca != cb))
    return row[-1]


def place(words, value, fold):
    """The box of the first run of words (up to 6, on one line) whose characters are the value's. On OCR words (fold)
    a run that differs by at most one character in eight also counts: OCR misreads handwriting and faint print, and the
    box only has to be in the right place."""
    want = norm(value, fold)
    if len(want) < 3:
        return None
    slack = max(1, len(want) // 8) if fold and len(want) >= 6 else 0
    for i in range(len(words)):
        got = ''
        for j in range(i, min(i + 6, len(words))):
            if j > i and abs(words[j][2] - words[i][2]) > 0.01:
                break
            got += norm(words[j][0], fold)
            hit = want == got or (j == i and len(got) <= len(want) + 4 and want in got)
            if not hit and slack and abs(len(got) - len(want)) <= slack:
                hit = distance(want, got) <= slack
            if hit:
                run = words[i:j + 1]
                x0, y0 = min(r[1] for r in run), min(r[2] for r in run)
                x1, y1 = max(r[3] for r in run), max(r[4] for r in run)
                x0, y0 = max(0.0, x0 - PAD), max(0.0, y0 - PAD)
                return [round(x0, 4), round(y0, 4), round(min(1.0, x1 + PAD) - x0, 4), round(min(1.0, y1 + PAD) - y0, 4)]
            if len(got) > len(want) + slack:
                break
    return None


def pick(part):
    idx = json.load(open(os.path.join(part, '_index.json'), encoding='utf-8'))
    if idx['set'] != 'ts1w':
        sys.exit(f"traps come from the working part ts1w only, not {idx['set']} (task 0289: the held-back part is never used)")
    era = {c['folder']: c['era'] for c in idx['contracts']}
    traps, used = [], set()
    for name, want_era, typ, rend, label in SPECS:
        found, tried = None, 0
        for d in idx['documents']:
            if found or d['folder'] in used or (want_era and era[d['folder']] != want_era):
                continue
            if not (re.search(typ, d['type']) and re.search(rend, d['rendering'])):
                continue
            pdf = os.path.join(part, d['folder'], d['file'])
            for k, (lab, value, page) in enumerate(d['expected']):
                if not re.search(label, lab):
                    continue
                tried += 1
                how = 'text'
                box = place(text_words(pdf, page), value, False) if d['rendering'].startswith('typed') else None
                if box is None:
                    how, box = 'ocr', place(ocr_words(pdf, page), value, True)
                if box:
                    found = dict(pdf=f"watched-drops-ts1w/{d['folder']}/{d['file']}", page=page, cover=k, box=box,
                                 what=name, era=era[d['folder']], placed_by=how)
                    break
        if found:
            used.add(found['pdf'].split('/')[1])
            traps.append(found)
        print(f"{'found' if found else 'NOT FOUND'}: {name}"
              + (f" ({found['era']}, placed by {found['placed_by']})" if found else f' ({tried} values tried)'))
    return traps


if __name__ == '__main__':
    traps = pick(sys.argv[1])
    doc = dict(about='Task 0289: leak traps on the timeshare working part ts1w (made-up values; the held-back part ts1h is '
                     'never used). Built by test-tools/timeshare/ts_traps.py. cover is the value\'s place in the document\'s '
                     'expected list; what, era and placed_by are notes for the reader. NATIONAL_ID_NUMBER joins once the app '
                     'has the kind (task 0291).',
               kinds=KINDS, traps=traps)
    with open(sys.argv[2], 'w', encoding='utf-8') as f:
        json.dump(doc, f, indent=1)
    print(f'{len(traps)} of {len(SPECS)} traps placed')
