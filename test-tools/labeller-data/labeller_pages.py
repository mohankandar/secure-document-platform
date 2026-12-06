"""Task 0226 (design docs/architecture/TRAINED-LABELLER.md §6.1, §12, §13 step 1): made-up labelled pages for the word
labeller's training data and the owner's print pack.

Every value is made up, from a recorded seed. Every word on a page is recorded with its box and its label (BIO tags,
§3): the values *and* their label words, and the look-alikes that must stay (OTHER_ID, OTHER_DATE). Each page carries
its page code (``LVP1-037``) bottom right and the footer "Test document: made-up data. Not a real person or account."

Standard library only. Text is set in Courier (one width for every letter, 0.6 em), so each word's box is exact with no
font measuring. The layouts are our own generated forms, never a copy of a real form's design. No model, no training,
no product switch: a test-tools script.
"""
import json
import random
import re

PAGE_W, PAGE_H = 612.0, 792.0          # US letter, points
CHAR_EM = 0.6                           # Courier's advance, in em
FOOTER = "Test document: made-up data. Not a real person or account."

# §3: the classes. OTHER_ID and OTHER_DATE are value only.
KINDS = ("SSN", "ITIN", "EIN", "DOB", "CARD", "CVV", "PIN", "ROUTING", "ACCOUNT", "DL", "PASSPORT", "SCORE")
VALUE_ONLY = ("OTHER_ID", "OTHER_DATE")
CLASSES = KINDS + VALUE_ONLY


def allowed_tags():
    """Every tag a word may carry: O, and B-/I- of each class's VALUE and (not for the value-only classes) LABEL."""
    tags = {"O"}
    for c in CLASSES:
        parts = ("VALUE",) if c in VALUE_ONLY else ("VALUE", "LABEL")
        for p in parts:
            tags.add(f"B-{c}-{p}")
            tags.add(f"I-{c}-{p}")
    return tags


# ---------------------------------------------------------------------------------------------------- page codes

PAGE_CODE = re.compile(r"^LVP(\d+)-(\d{3})$")


def page_code(pack, number):
    """The page code printed on a page: ``LVP<pack>-<nnn>``, e.g. ``LVP1-037``."""
    if pack < 1 or not 1 <= number <= 999:
        raise ValueError("pack >= 1 and page number 1..999")
    return f"LVP{pack}-{number:03d}"


def parse_page_code(text):
    """(pack, number) from a page code as printed, or as OCR reads it (O for 0, I or l for 1, spaces); None otherwise."""
    if text is None:
        return None
    t = text.strip().upper().replace(" ", "")
    if not t.startswith("LVP"):
        return None
    head, rest = t[:3], t[3:].replace("O", "0").replace("I", "1").replace("L", "1")
    m = PAGE_CODE.match(head + rest)
    return (int(m.group(1)), int(m.group(2))) if m else None


# ---------------------------------------------------------------------------------------------------- made-up values

class Values:
    """Made-up values from one seed: issuable SSNs, 9xx ITINs, ABA-valid routing numbers, Luhn-valid cards."""

    def __init__(self, seed):
        self.r = random.Random(seed)

    def digits(self, n):
        return "".join(self.r.choice("0123456789") for _ in range(n))

    def ssn(self):
        while True:
            area, group, serial = self.r.randint(1, 899), self.r.randint(1, 99), self.r.randint(1, 9999)
            if area != 666:
                return f"{area:03d}-{group:02d}-{serial:04d}"

    def itin(self):
        return f"9{self.r.randint(0, 99):02d}-{self.r.choice([50, 51, 52, 53, 54, 55, 56, 57, 58, 59, 60, 61, 62, 63, 64, 65, 70, 71, 72, 73, 74, 75, 76, 77, 78, 79, 80, 81, 82, 83, 84, 85, 86, 87, 88, 90, 91, 92, 94, 95, 96, 97, 98, 99])}-{self.r.randint(0, 9999):04d}"

    def ein(self):
        return f"{self.r.randint(10, 99)}-{self.digits(7)}"

    def date(self, lo, hi):
        y = self.r.randint(lo, hi)
        m = self.r.randint(1, 12)
        d = self.r.randint(1, 28)
        return f"{m:02d}/{d:02d}/{y}"

    def dob(self):
        return self.date(1945, 2003)

    def other_date(self):
        return self.date(2019, 2026)

    def routing(self):
        while True:
            first8 = f"{self.r.choice([0, 1, 2, 3])}{self.r.randint(0, 9)}" + self.digits(6)
            for check in range(10):
                d = [int(c) for c in first8 + str(check)]
                if (3 * (d[0] + d[3] + d[6]) + 7 * (d[1] + d[4] + d[7]) + d[2] + d[5] + d[8]) % 10 == 0:
                    return first8 + str(check)

    def account(self):
        return str(self.r.randint(1, 9)) + self.digits(self.r.randint(8, 11))

    def card(self):
        body = self.r.choice(["4", "51", "52", "53", "54", "55"])
        body += self.digits(15 - len(body))
        check = luhn_check_digit(body)
        n = body + str(check)
        return " ".join(n[i:i + 4] for i in range(0, 16, 4))

    def cvv(self):
        return self.digits(3)

    def pin(self):
        return self.digits(4)

    def dl(self):
        return self.r.choice("ABCDEFGHJKLMNPRSTWY") + self.digits(self.r.choice([7, 8, 12]))

    def passport(self):
        return self.digits(9)

    def score(self):
        return str(self.r.randint(520, 830))

    def other_id(self):
        return self.digits(self.r.choice([8, 10, 12]))

    def name(self):
        first = self.r.choice(["Ana", "Brook", "Cyrus", "Dalia", "Elio", "Farah", "Gideon", "Hana", "Ivo", "Juno"])
        last = self.r.choice(["Example", "Sample", "Testwell", "Madeup", "Placeholder", "Specimen"])
        return f"{first} {last}"


def luhn_check_digit(body):
    total = 0
    for i, c in enumerate(reversed(body)):
        d = int(c)
        if i % 2 == 0:
            d *= 2
            if d > 9:
                d -= 9
        total += d
    return (10 - total % 10) % 10


def luhn_valid(number):
    digits = [c for c in number if c.isdigit()]
    return luhn_check_digit("".join(digits[:-1])) == int(digits[-1])


def aba_valid(routing):
    d = [int(c) for c in routing]
    return len(d) == 9 and (3 * (d[0] + d[3] + d[6]) + 7 * (d[1] + d[4] + d[7]) + d[2] + d[5] + d[8]) % 10 == 0


# ---------------------------------------------------------------------------------------------------- one page

class Page:
    """A page being set: every word with its place (points, top-left origin) and its tag."""

    def __init__(self, code, form, seed):
        self.code, self.form, self.seed = code, form, seed
        self.words = []   # dicts: text, x, y (baseline), size, tag

    def text(self, x, y, text, size=10, kind=None, part=None):
        """Sets ``text`` word by word from ``x`` on the baseline ``y``; tagged B-/I-<kind>-<part>, or O. The end x."""
        first = True
        for word in text.split():
            tag = "O" if kind is None else f"{'B' if first else 'I'}-{kind}-{part}"
            self.words.append({"text": word, "x": x, "y": y, "size": size, "tag": tag})
            x += (len(word) + 1) * CHAR_EM * size
            first = False
        return x - CHAR_EM * size

    def field(self, x, y, label, value, kind, size=10, label_kind=None):
        """A label and its value on one row. ``kind`` names the class of both; a value-only class leaves the label O."""
        end = self.text(x, y, label, size, None if kind in VALUE_ONLY or kind is None else (label_kind or kind),
                        "LABEL")
        self.text(end + 2 * CHAR_EM * size, y, value, size, kind, "VALUE" if kind else None)

    def finish(self, pack, number):
        self.text(36, PAGE_H - 24, FOOTER, 7)
        code = page_code(pack, number)
        self.text(PAGE_W - 36 - len(code) * CHAR_EM * 8, PAGE_H - 24, code, 8)

    def label_record(self):
        """The page's label file: every word's text, box (fractions of the page: left, top, width, height) and tag."""
        words = []
        for w in self.words:
            width = len(w["text"]) * CHAR_EM * w["size"]
            top = w["y"] - 0.75 * w["size"]
            words.append({"text": w["text"], "tag": w["tag"],
                          "box": [round(w["x"] / PAGE_W, 5), round(top / PAGE_H, 5), round(width / PAGE_W, 5),
                                  round(w["size"] / PAGE_H, 5)]})
        return {"code": self.code, "form": self.form, "seed": self.seed, "page": [PAGE_W, PAGE_H], "words": words}


def spans(record):
    """The labelled spans of a label record: (class, part, text) per B- word and its I- words."""
    out = []
    for w in record["words"]:
        tag = w["tag"]
        if tag.startswith("B-"):
            _, cls, part = tag.split("-")
            out.append([cls, part, w["text"]])
        elif tag.startswith("I-"):
            out[-1][2] += " " + w["text"]
    return [tuple(s) for s in out]


def check_record(record):
    """Problems with a label record (empty: none): unknown tags, an I- without its B-, a box off the page."""
    problems = []
    tags = allowed_tags()
    previous = "O"
    for i, w in enumerate(record["words"]):
        tag = w["tag"]
        if tag not in tags:
            problems.append(f"word {i}: unknown tag {tag}")
        if tag.startswith("I-") and previous[2:] != tag[2:]:
            problems.append(f"word {i}: {tag} after {previous}")
        left, top, width, height = w["box"]
        if left < 0 or top < 0 or left + width > 1 or top + height > 1 or width <= 0 or height <= 0:
            problems.append(f"word {i}: box off the page")
        previous = tag
    if parse_page_code(record["code"]) is None:
        problems.append("no page code")
    return problems


def write_label_file(record, path):
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(record, f, ensure_ascii=False, indent=1)
        f.write("\n")


def read_label_file(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


# ---------------------------------------------------------------------------------------------------- forms
# Our own generated layouts in the §12 families. Each fills one page from ``v`` and returns it.

def _header(page, v, title):
    page.text(36, 54, title, 14)
    page.text(36, 74, "Made-up form for training and tests. Reference copy.", 8)


def loan_application(page, v):
    _header(page, v, "Uniform Loan Application - Borrower Information")
    y = 110
    page.field(36, y, "Borrower Name", v.name(), None)
    page.field(330, y, "Loan No.", v.other_id(), "OTHER_ID")
    y += 26
    page.field(36, y, "Social Security Number", v.ssn(), "SSN")
    page.field(330, y, "Date of Birth (mm/dd/yyyy)", v.dob(), "DOB")
    y += 26
    page.field(36, y, "Application Date", v.other_date(), "OTHER_DATE")
    page.field(330, y, "Credit Score", v.score(), "SCORE")
    y += 26
    page.field(36, y, "Driver's License No.", v.dl(), "DL")
    page.field(330, y, "Case Number", v.other_id(), "OTHER_ID")
    y += 40
    page.text(36, y, "Co-Borrower Information", 12)
    y += 26
    page.field(36, y, "Co-Borrower Name", v.name(), None)
    y += 26
    page.field(36, y, "SSN", v.ssn(), "SSN")
    page.field(330, y, "DOB", v.dob(), "DOB")
    y += 26
    page.field(36, y, "Taxpayer ID (ITIN)", v.itin(), "ITIN")
    y += 40
    page.text(36, y, "I certify that the information in this application is true and complete.", 9)
    y += 30
    page.field(36, y, "Date Signed", v.other_date(), "OTHER_DATE")
    return page


def wage_statement(page, v):
    _header(page, v, "Wage and Tax Statement")
    y = 110
    page.field(36, y, "a Employee's social security number", v.ssn(), "SSN")
    y += 26
    page.field(36, y, "b Employer identification number (EIN)", v.ein(), "EIN")
    y += 26
    page.field(36, y, "c Employer's name", "Specimen Holdings LLC", None)
    y += 26
    page.field(36, y, "d Control number", v.other_id(), "OTHER_ID")
    y += 26
    page.field(36, y, "1 Wages, tips, other compensation", f"{v.r.randint(21000, 140000)}.00", None)
    y += 26
    page.field(36, y, "2 Federal income tax withheld", f"{v.r.randint(1000, 22000)}.00", None)
    return page


def paystub(page, v):
    _header(page, v, "Earnings Statement")
    y = 110
    page.field(36, y, "Employee", v.name(), None)
    page.field(330, y, "Employee ID", v.other_id(), "OTHER_ID")
    y += 22
    page.field(36, y, "SSN", "XXX-XX-" + v.ssn()[-4:], "SSN", size=9)
    page.field(330, y, "Pay Date", v.other_date(), "OTHER_DATE", size=9)
    y += 22
    page.field(36, y, "Direct Deposit Account #", v.account(), "ACCOUNT", size=9)
    y += 22
    page.field(36, y, "Routing Number", v.routing(), "ROUTING", size=9)
    y += 30
    for item in ("Regular", "Overtime", "Federal Tax", "State Tax", "Net Pay"):
        page.text(36, y, item, 9)
        page.text(330, y, f"{v.r.randint(10, 4000)}.{v.r.randint(0, 99):02d}", 9)
        y += 16
    return page


def bank_statement(page, v):
    _header(page, v, "Monthly Account Statement")
    y = 110
    page.field(36, y, "Account Holder", v.name(), None)
    y += 22
    page.field(36, y, "Account Number", v.account(), "ACCOUNT")
    page.field(330, y, "Statement Date", v.other_date(), "OTHER_DATE")
    y += 22
    page.field(36, y, "ABA Routing", v.routing(), "ROUTING")
    page.field(330, y, "Customer ID", v.other_id(), "OTHER_ID")
    y += 22
    page.field(36, y, "Debit Card No.", v.card(), "CARD")
    page.field(330, y, "CVV", v.cvv(), "CVV")
    y += 22
    page.field(36, y, "Card PIN", v.pin(), "PIN")
    return page


def id_lookalike(page, v):
    """A made-up identity card look-alike: never a real state's or nation's design."""
    _header(page, v, "IDENTIFICATION CARD (SPECIMEN)")
    y = 120
    page.field(60, y, "4d DLN", v.dl(), "DL")
    y += 22
    page.field(60, y, "3 DOB", v.dob(), "DOB")
    y += 22
    page.field(60, y, "4a ISS", v.other_date(), "OTHER_DATE")
    page.field(260, y, "4b EXP", v.other_date(), "OTHER_DATE")
    y += 22
    page.field(60, y, "5 DD", v.other_id(), "OTHER_ID")
    y += 40
    page.field(60, y, "Passport No.", v.passport(), "PASSPORT")
    return page


def timeshare_contract(page, v):
    _header(page, v, "Vacation Ownership Purchase Agreement")
    y = 110
    page.field(36, y, "Contract No.", v.other_id(), "OTHER_ID")
    page.field(330, y, "Contract Date", v.other_date(), "OTHER_DATE")
    y += 24
    page.field(36, y, "Purchaser", v.name(), None)
    y += 24
    page.field(36, y, "Purchaser SSN", v.ssn(), "SSN")
    page.field(330, y, "Birth Date", v.dob(), "DOB")
    y += 30
    for line in ("Purchaser agrees to pay the purchase price in monthly installments as set out below.",
                 "Payments are drawn from the account named here unless Purchaser gives written notice."):
        page.text(36, y, line, 9)
        y += 14
    y += 10
    page.field(36, y, "Bank Account No.", v.account(), "ACCOUNT")
    page.field(330, y, "Routing No.", v.routing(), "ROUTING")
    return page


FORMS = {
    "loan-application": loan_application,
    "wage-statement": wage_statement,
    "paystub": paystub,
    "bank-statement": bank_statement,
    "id-lookalike": id_lookalike,
    "timeshare-contract": timeshare_contract,
}


def make_page(pack, number, form, seed):
    """One finished page of ``form`` from ``seed``, with its footer and page code."""
    code = page_code(pack, number)
    page = FORMS[form](Page(code, form, seed), Values(seed))
    page.finish(pack, number)
    return page


# ---------------------------------------------------------------------------------------------------- PDF

def _pdf_string(text):
    return "(" + text.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)") + ")"


def pdf_bytes(pages):
    """A PDF of the pages, each word set in Courier at its place (standard library only)."""
    objects = []

    def add(body):
        objects.append(body)
        return len(objects)

    font = add(b"<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>")
    pages_id = add(b"")  # filled below
    kids = []
    for page in pages:
        ops = []
        for w in page.words:
            y = PAGE_H - w["y"]
            ops.append(f"BT /F1 {w['size']:g} Tf {w['x']:.2f} {y:.2f} Td {_pdf_string(w['text'])} Tj ET")
        stream = "\n".join(ops).encode("cp1252", errors="replace")
        content = add(b"<< /Length " + str(len(stream)).encode() + b" >>\nstream\n" + stream + b"\nendstream")
        kids.append(add(f"<< /Type /Page /Parent {pages_id} 0 R /MediaBox [0 0 {PAGE_W:g} {PAGE_H:g}] "
                        f"/Resources << /Font << /F1 {font} 0 R >> >> /Contents {content} 0 R >>".encode()))
    objects[pages_id - 1] = (f"<< /Type /Pages /Kids [{' '.join(f'{k} 0 R' for k in kids)}] /Count {len(kids)} >>"
                             .encode())
    catalog = add(f"<< /Type /Catalog /Pages {pages_id} 0 R >>".encode())
    out = bytearray(b"%PDF-1.4\n")
    offsets = []
    for i, body in enumerate(objects, start=1):
        offsets.append(len(out))
        out += f"{i} 0 obj\n".encode() + body + b"\nendobj\n"
    xref = len(out)
    out += f"xref\n0 {len(objects) + 1}\n0000000000 65535 f \n".encode()
    for off in offsets:
        out += f"{off:010d} 00000 n \n".encode()
    out += f"trailer\n<< /Size {len(objects) + 1} /Root {catalog} 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()
    return bytes(out)
