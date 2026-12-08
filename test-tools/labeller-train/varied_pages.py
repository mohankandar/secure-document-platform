"""Task 0256: varied made-up training pages for the word labeller (TRAINED-LABELLER.md, sections 3, 6.1 and 6.2).

0226's six fixed forms (``labeller_pages.FORMS``) are kept for the print pack. A model trained on six layouts would learn the
layouts, so training pages come from here: random forms built from many label wordings, five field layouts and
word-level mess (skew, misread characters, split and glued words, unsure confidence), each from a recorded seed.

A page record is 0226's label file plus a confidence per word:
``{"code", "form", "seed", "page": [w, h], "words": [{"text", "tag", "box": [left, top, width, height], "conf"}]}``.

Held out (section 6.2): the held-out pages come from their own seed range, and ``guard`` refuses a training set that
shares a seed or a page hash with them, so a mix-up fails closed. The product's own sets (v6, v6d, v6e, the leak traps,
the owner's outside documents) are never an input: the trainer reads only records written by this file.

Standard library only. Every value is made up.
"""
import gzip
import hashlib
import json
import math
import os
import random
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "labeller-data"))
import labeller_pages as lp  # noqa: E402

PAGE_W, PAGE_H = lp.PAGE_W, lp.PAGE_H
CHAR_EM = lp.CHAR_EM

# Seed ranges. Training and checking pages never come from the held-out range, and ``guard`` checks it.
TRAIN_SEED_BASE = 1_000_000
CHECK_SEED_BASE = 5_000_000
HELD_OUT_SEED_BASE = 9_000_000

# ---------------------------------------------------------------------------------------------------- label wordings

LABELS = {
    "SSN": ["Social Security Number", "SSN", "Soc. Sec. No.", "SS#", "Social Security No.", "Borrower SSN",
            "Taxpayer SSN", "Employee's social security number", "SSN #", "Social Security #"],
    "ITIN": ["ITIN", "Taxpayer ID (ITIN)", "Individual Taxpayer Identification Number", "ITIN No."],
    "EIN": ["EIN", "Employer ID No.", "Employer identification number (EIN)", "Federal Tax ID (EIN)", "FEIN",
            "Employer EIN"],
    "DOB": ["Date of Birth", "DOB", "D.O.B.", "Birth Date", "Birthdate", "3 DOB", "Date of Birth (mm/dd/yyyy)",
            "Born"],
    "CARD": ["Credit Card #", "Card Number", "Card No.", "Credit Card Number", "Debit Card No.", "Card #",
             "Credit Card"],
    "CVV": ["CVV", "CVV2", "Card Verification Value", "Security Code", "CVC"],
    "PIN": ["PIN", "Card PIN", "Personal Identification Number (PIN)"],
    "ROUTING": ["Routing Number", "ABA", "ABA Routing", "Routing No.", "RTN", "Bank Routing #", "ABA/Routing"],
    "ACCOUNT": ["Account Number", "Account No.", "Acct #", "Bank Account No.", "Checking Account #",
                "Direct Deposit Account #", "Acct. No."],
    "DL": ["Driver's License No.", "DL #", "4d DLN", "License Number", "Drivers Lic. No.", "DLN"],
    "PASSPORT": ["Passport No.", "Passport Number", "Passport #", "Passport"],
    "SCORE": ["Credit Score", "FICO Score", "Credit Score (FICO)", "Bureau Score", "Score"],
}
OTHER_ID_LABELS = ["Loan No.", "Loan Number", "Case Number", "Member ID", "Policy No.", "Contract No.", "Invoice #",
                   "Ref #", "Reference No.", "Customer ID", "Employee ID", "Order No.", "Servicing No.",
                   "Confirmation #", "MIN", "NMLS ID", "Control number", "5 DD", "File No.", "Account Ref."]
OTHER_DATE_LABELS = ["Application Date", "Date Signed", "Issue Date", "Exp.", "Expiration", "Expires", "4b EXP",
                     "4a ISS", "Closing Date", "Statement Date", "Pay Date", "Effective Date", "Sale Date", "Date",
                     "Contract Date", "Due Date"]
# Fields this model leaves to the rules and the AI (section 3): their words are O, values included.
PLAIN = {
    "name": ["Name", "Borrower Name", "Cardholder", "Account Holder", "Employee", "Purchaser", "Applicant"],
    "phone": ["Phone", "Telephone", "Mobile", "Home Phone", "Fax"],
    "zip": ["ZIP", "Billing ZIP", "Postal Code", "Zip Code"],
    "amount": ["Amount", "Balance", "Net Pay", "Monthly Payment", "Purchase Price", "Wages", "Total"],
    "type": ["Card Type", "Account Type", "Loan Type", "Status"],
}
TITLES = ["Uniform Loan Application", "Credit Card Payment Authorization", "Earnings Statement", "Wage and Tax Statement",
          "Monthly Account Statement", "Vacation Ownership Purchase Agreement", "Direct Deposit Form",
          "Identification Card (Specimen)", "Borrower Certification", "Request for Transcript", "Closing Disclosure",
          "Account Verification", "Employment Verification", "Automatic Payment Authorization"]
PROSE = ["I authorize the charge above. This authorization is kept in a secure file.",
         "The information in this application is true and complete to the best of my knowledge.",
         "Payments are drawn from the account named here unless written notice is given.",
         "Please keep this statement for your records. Questions? Call the number on the back of your card.",
         "This form is a made-up example for training and tests."]
SENTENCE = {  # a label inside a sentence: (before, label, after); the value follows "after"
    "SSN": ("Our records show the", "Social Security number", "on file is"),
    "DOB": ("The applicant's", "date of birth", "is"),
    "ACCOUNT": ("Funds will be sent to", "account number", ""),
    "SCORE": ("Your", "credit score", "was"),
    "CARD": ("Charge my", "card number", ""),
}


# Training 4 (owner 7 Dec 07:22), mix v3 only: values shaped like a CVV, PIN, EIN, ITIN or passport under labels that are
# not sensitive. The shadow run (0259) found the labeller tagging these kinds where the rules saw nothing; these pages
# teach that the label decides. Their values are look-alikes (OTHER_ID), never to be covered.
NEGATIVE_LABELS = {
    "NEG_SHORT": ["Unit", "Apt", "Suite", "Ext.", "Qty", "Store #", "Branch", "Lot", "Page", "Check No.", "Seq",
                  "Year", "Branch Code", "Promo Code", "Reason Code", "Tax Code", "Room", "Model", "Term (months)",
                  "Units", "Code", "Item", "Dept.", "Floor", "Gate"],
    "NEG_NINE": ["Loan No.", "Reference No.", "Control number", "Member ID", "Policy No.", "Tracking #", "NMLS ID",
                 "Case Number", "Order No.", "Invoice #", "Claim No.", "Permit No.", "Certificate No.", "Serial No.",
                 "Group No.", "Vehicle ID", "Lease No."],
}
# Mix v3 only: a header row of two or three columns, the first plain (a name, an amount), then a sensitive kind whose
# value may be printed in digit groups (v6e-20's "Buyer | DL No." over the name and the licence), then maybe a plain one.
PAIR_KINDS = ["DL", "PASSPORT", "ACCOUNT", "SSN", "ITIN", "EIN", "CVV", "PIN", "ROUTING", "DOB", "CARD"]
# Only kinds really printed in digit groups are spaced. Training 4 spaced every kind and so made dates of birth like
# "052 619 55"; its shadow run tagged four times as many DOBs the rules did not see (37 -> 145).
SPACED_KINDS = ("DL", "PASSPORT", "ACCOUNT", "CARD", "ROUTING")


# ---------------------------------------------------------------------------------------------------- values

MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]


class VariedValues(lp.Values):
    """0226's made-up values in the formats pages really use."""

    def ssn(self):
        s = super().ssn()
        form = self.r.random()
        if form < 0.15:
            return s.replace("-", "")
        if form < 0.25:
            return s.replace("-", " ")
        if form < 0.32:
            return "XXX-XX-" + s[-4:]
        return s

    def ein(self):
        e = super().ein()
        return e.replace("-", "") if self.r.random() < 0.15 else e

    def _date(self, lo, hi):
        y, m, d = self.r.randint(lo, hi), self.r.randint(1, 12), self.r.randint(1, 28)
        form = self.r.random()
        if form < 0.55:
            return f"{m:02d}/{d:02d}/{y}"
        if form < 0.65:
            return f"{m:02d}-{d:02d}-{y}"
        if form < 0.73:
            return f"{y}-{m:02d}-{d:02d}"
        if form < 0.85:
            return f"{MONTHS[m - 1]} {d}, {y}"
        if form < 0.93:
            return f"{d} {MONTHS[m - 1]} {y}"
        return f"{m}/{d}/{str(y)[2:]}"

    def dob(self):
        return self._date(1940, 2004)

    def other_date(self):
        return self._date(2015, 2027) if self.r.random() < 0.9 else f"{self.r.randint(1, 12):02d}/{self.r.randint(26, 33)}"

    def card(self):
        if self.r.random() < 0.2:  # 15 digits, 4-6-5
            body = self.r.choice(["34", "37"]) + self.digits(12)
            n = body + str(lp.luhn_check_digit(body))
            return f"{n[:4]} {n[4:10]} {n[10:]}"
        c = super().card()
        return c.replace(" ", "") if self.r.random() < 0.15 else c.replace(" ", "-") if self.r.random() < 0.1 else c

    def cvv(self):
        return self.digits(self.r.choice([3, 3, 3, 4]))

    def passport(self):
        return self.digits(9) if self.r.random() < 0.7 else self.r.choice("ACEFGHJKLMNPRTXZ") + self.digits(8)

    def other_id(self):
        form = self.r.random()
        if form < 0.5:
            return self.digits(self.r.choice([6, 8, 9, 10, 12]))
        if form < 0.7:
            return self.r.choice(["LN", "CN", "INV", "M", "P", "REF"]) + "-" + self.digits(self.r.choice([5, 7, 9]))
        if form < 0.85:
            return f"{self.digits(3)}-{self.digits(2)}-{self.digits(4)}"  # SSN-shaped look-alike under another label
        return f"{self.digits(4)} {self.digits(4)} {self.digits(4)}"

    def plain(self, kind):
        if kind == "name":
            return self.name()
        if kind == "phone":
            return f"({self.r.randint(201, 989)}) 555-{self.digits(4)}"
        if kind == "zip":
            return self.digits(5) if self.r.random() < 0.8 else f"{self.digits(5)}-{self.digits(4)}"
        if kind == "amount":
            return f"${self.r.randint(10, 250000):,}.{self.r.randint(0, 99):02d}"
        return self.r.choice(["Visa", "Mastercard", "American Express", "Checking", "Savings", "Fixed", "Active"])

    def negative(self, cls):
        """A look-alike for a training-4 negative label: a short code, or a nine-character id in a sensitive shape."""
        if cls == "NEG_SHORT":
            return self.digits(self.r.choice([3, 3, 4, 4, 4]))
        form = self.r.random()
        if form < 0.3:
            return f"{self.r.randint(10, 99)}-{self.digits(7)}"  # EIN-shaped
        if form < 0.5:
            return f"9{self.digits(2)}-{self.r.randint(50, 99)}-{self.digits(4)}"  # ITIN-shaped
        if form < 0.75:
            return self.digits(9)  # passport-shaped
        return self.r.choice("ACEFGHJKLMNPRTXZ") + self.digits(8)

    def spaced(self, text):
        """A value printed in digit groups with single spaces (v6e-20's licence): 3-3-3 or 4-4-1 runs."""
        digits = "".join(c for c in text if c.isdigit())
        if len(digits) < 7:
            return text
        head = "".join(c for c in text[:3] if c.isalpha())
        step = self.r.choice([3, 3, 4])
        return head + " ".join(digits[i:i + step] for i in range(0, len(digits), step))

    def value(self, cls):
        if cls in NEGATIVE_LABELS:
            return self.negative(cls)
        return {"SSN": self.ssn, "ITIN": self.itin, "EIN": self.ein, "DOB": self.dob, "CARD": self.card,
                "CVV": self.cvv, "PIN": self.pin, "ROUTING": self.routing, "ACCOUNT": self.account, "DL": self.dl,
                "PASSPORT": self.passport, "SCORE": self.score, "OTHER_ID": self.other_id,
                "OTHER_DATE": self.other_date}[cls]()


# ---------------------------------------------------------------------------------------------------- fields

def _pick_field(r, negatives=0.0, extra_labels=()):
    """(class or plain kind, label words, label class or None): a sensitive kind, a look-alike, or a plain field.
    ``negatives`` (mix v3 only) is the share of training-4 look-alikes; at 0 no extra number is drawn, so v1 and v2 pages
    are the same as before. ``extra_labels`` (mix v4) adds look-alike labels."""
    if negatives and r.random() < negatives:
        cls = r.choice(list(NEGATIVE_LABELS))
        return cls, r.choice(NEGATIVE_LABELS[cls]), None
    roll = r.random()
    if roll < 0.55:
        cls = r.choice(lp.KINDS)
        return cls, r.choice(LABELS[cls]), cls
    if roll < 0.70:
        return "OTHER_ID", r.choice(OTHER_ID_LABELS + list(extra_labels)), None
    if roll < 0.82:
        return "OTHER_DATE", r.choice(OTHER_DATE_LABELS), None
    kind = r.choice(list(PLAIN))
    return kind, r.choice(PLAIN[kind]), None


def _value_tag_class(cls):
    if cls in NEGATIVE_LABELS:
        return "OTHER_ID"
    return cls if cls in lp.CLASSES else None


class Layout:
    """Places fields on a page and tags their words (0226's ``Page``)."""

    def __init__(self, page, v):
        self.page, self.v, self.r = page, v, v.r

    def label(self, x, y, words, label_cls, size, colon):
        text = words + (":" if colon and not words.endswith((":", "#", ".")) else "")
        return self.page.text(x, y, text, size, label_cls, "LABEL" if label_cls else None)

    def value(self, x, y, cls, size, spaced=False):
        tag_cls = _value_tag_class(cls)
        text = self.v.value(cls) if tag_cls else self.v.plain(cls)
        if spaced and tag_cls in SPACED_KINDS:
            text = self.v.spaced(text)
        return self.page.text(x, y, text, size, tag_cls, "VALUE" if tag_cls else None)

    def left(self, x, y, field, size):
        cls, words, label_cls = field
        end = self.label(x, y, words, label_cls, size, self.r.random() < 0.6)
        gap = self.r.choice([1, 2, 2, 3, 6]) * CHAR_EM * size
        return self.value(end + gap, y, cls, size)

    def above(self, x, y, field, size):
        cls, words, label_cls = field
        self.label(x, y, words, label_cls, size - self.r.choice([0, 1, 2]), False)
        self.value(x + self.r.choice([0, 0, 4]), y + size * 1.5, cls, size)

    def header_row(self, y, fields, size):
        """Labels side by side on one row, their values on the row below (v6e-09's card row)."""
        xs = self._columns(len(fields))
        for x, (cls, words, label_cls) in zip(xs, fields):
            self.label(x, y, words, label_cls, size - 1, False)
        for x, (cls, _, _) in zip(xs, fields):
            self.value(x, y + size * 1.5, cls, size)

    def table(self, y, fields, rows, size):
        """Column headers, then ``rows`` rows of values under them."""
        xs = self._columns(len(fields))
        for x, (cls, words, label_cls) in zip(xs, fields):
            self.label(x, y, words, label_cls, size - 1, False)
        for i in range(rows):
            for x, (cls, _, _) in zip(xs, fields):
                self.value(x, y + (i + 1) * size * 1.6, cls, size)
        return y + (rows + 1) * size * 1.6

    def pair_row(self, y, size):
        """Mix v3: a plain column, a sensitive column, maybe a plain one; labels on one row, values on the next, the
        columns close together, the sensitive value spaced in digit groups half the time (v6e-20)."""
        first = self.r.choice(["name", "name", "amount", "type"])
        cls = self.r.choice(PAIR_KINDS)
        fields = [(first, self.r.choice(PLAIN[first]), None), (cls, self.r.choice(LABELS[cls]), cls)]
        if self.r.random() < 0.5:
            last = self.r.choice(["phone", "amount", "zip", "NEG_NINE", "OTHER_DATE"])
            words = self.r.choice(NEGATIVE_LABELS[last] if last in NEGATIVE_LABELS
                                  else OTHER_DATE_LABELS if last == "OTHER_DATE" else PLAIN[last])
            fields.append((last, words, None))
        left, step = 36, self.r.uniform(150, 230)
        xs = [left + i * step + self.r.uniform(-4, 4) for i in range(len(fields))]
        for x, (_, words, label_cls) in zip(xs, fields):
            self.label(x, y, words, label_cls, size - self.r.choice([0, 1]), False)
        spaced = self.r.random() < 0.5
        for i, (x, (c, _, _)) in enumerate(zip(xs, fields)):
            self.value(x, y + size * 1.5, c, size, spaced and i == 1)

    def sentence(self, x, y, cls, size):
        before, label, after = SENTENCE[cls]
        end = self.page.text(x, y, before, size)
        end = self.page.text(end + CHAR_EM * size, y, label, size, cls, "LABEL")
        if after:
            end = self.page.text(end + CHAR_EM * size, y, after, size)
        end = self.page.text(end + CHAR_EM * size, y, self.v.value(cls), size, cls, "VALUE")
        self.page.text(end, y, ".", size)

    def _columns(self, n):
        left, right = 36, PAGE_W - 150
        step = (right - left) / max(n - 1, 1)
        return [left + i * step + self.r.uniform(-6, 6) for i in range(n)]


# How often each block layout is drawn: the upper bounds of label-left, label-above, header row, table and sentence (the
# rest is prose). v1: training 1's pages. v2 (training 2, after training 1 missed most in tables and header rows): more of
# both. Checking and held-out pages stay v1, so models are compared on the same pages.
MIXES = {"v1": (0.35, 0.52, 0.70, 0.82, 0.90), "v2": (0.25, 0.37, 0.62, 0.87, 0.94),
         "v3": (0.25, 0.37, 0.62, 0.87, 0.94), "v4": (0.25, 0.37, 0.62, 0.87, 0.94),
         "v5": (0.25, 0.37, 0.62, 0.87, 0.94)}
# Mix v3 (training 4): v2's layouts, plus a share of pair rows (drawn first) and of look-alike fields.
PAIR_SHARE = {"v3": 0.18, "v4": 0.18, "v5": 0.18}
NEGATIVE_SHARE = {"v3": 0.15, "v4": 0.15, "v5": 0.15}


def varied_page(code, seed, mix="v1"):
    """One varied page from ``seed``: a title, then blocks of fields in random layouts, prose, a footer. Mix v4: some
    pages are one of training 5's page kinds instead."""
    if mix == "v5":
        special = v5_page(code, seed)
        if special is not None:
            return special
    if mix in ("v4", "v5"):
        special = v4_page(code, seed)
        if special is not None:
            return special
    v = VariedValues(seed)
    r = v.r
    page = lp.Page(code, "varied", seed)
    lay = Layout(page, v)
    pair_share, negatives = PAIR_SHARE.get(mix, 0.0), NEGATIVE_SHARE.get(mix, 0.0)
    extra = V4_OTHER_ID_LABELS if mix in ("v4", "v5") else ()
    pick = (lambda rr: _pick_field(rr, negatives, extra)) if negatives else _pick_field
    page.text(36, 54, r.choice(TITLES), r.choice([12, 14, 16]))
    if r.random() < 0.5:
        page.text(36, 72, "Made-up form for training and tests. Reference copy.", 8)
    y = 100.0
    while y < PAGE_H - 90:
        size = r.choice([8, 9, 9, 10, 10, 11])
        block = r.random()
        left_to, above_to, header_to, table_to, sentence_to = MIXES[mix]
        if pair_share and r.random() < pair_share:
            lay.pair_row(y, size)
            y += size * 3.6
        elif block < left_to:  # two columns of label-left fields
            for _ in range(r.randint(1, 4)):
                lay.left(36, y, pick(r), size)
                if r.random() < 0.6:
                    lay.left(PAGE_W / 2 + r.uniform(-20, 20), y, pick(r), size)
                y += size * r.uniform(2.0, 2.8)
        elif block < above_to:
            for _ in range(r.randint(1, 3)):
                lay.above(36, y, pick(r), size)
                if r.random() < 0.5:
                    lay.above(PAGE_W / 2, y, pick(r), size)
                y += size * 3.4
        elif block < header_to:
            lay.header_row(y, [pick(r) for _ in range(r.randint(2, 3))], size)
            y += size * 3.6
        elif block < table_to:
            y = lay.table(y, [pick(r) for _ in range(r.randint(2, 4))], r.randint(1, 4), size) + size
        elif block < sentence_to:
            lay.sentence(36, y, r.choice(list(SENTENCE)), size)
            y += size * 2.2
        else:
            page.text(36, y, r.choice(PROSE), size)
            y += size * 2.2
        if r.random() < 0.25:
            page.text(36, y, r.choice(["Section", "Part", "Borrower", "Co-Borrower", "Payment", "Employer"])
                      + " " + str(r.randint(1, 6)), size + 2)
            y += size * 2.2
    page.text(36, PAGE_H - 24, lp.FOOTER, 7)
    page.text(PAGE_W - 36 - len(code) * CHAR_EM * 8, PAGE_H - 24, code, 8)
    record = page.label_record()
    for w in record["words"]:
        w["conf"] = 1.0
    return record


# ---------------------------------------------------------------------------------------------------- mix v4

# Training 5 (design chat 7 Dec 20:20; A's shadow truth count 20:22): the page kinds the labeller failed on in the shadow
# runs. All four are mix v4 only, chosen by a draw of their own, so v1-v3 pages are the same as before.
V4_OTHER_ID_LABELS = ["Transaction Ref.", "Escrow File No.", "Agency Case Number", "ULI", "Real Estate License No.",
                      "Document Discriminator", "DD", "Stock #", "VIN", "Check No.", "State Employer ID",
                      "Report Reference", "Contract No.", "Loan No."]
# The check's bottom line as OCR reads it: the transit and on-us marks come out as one of these, or not at all.
MICR_MARKS = [("\u2446", "\u2448"), (":", ":"), ("|:", "||"), ("C", "A"), ("", ""), ("'", "'"), ("1:", "11")]


def check_page(page, v):
    """A voided check: payer, date, check number, pay-to, amount, VOID, memo, then the bottom line: routing, account,
    check number. Routing and account are tagged; the check number, amount and date are not."""
    r = v.r
    size = r.choice([9, 10, 11])
    number = str(r.randint(101, 9999))
    page.text(36, 60, v.name(), size + 1)
    page.text(36, 60 + size * 1.5, f"{r.randint(10, 9999)} {r.choice(['Oak', 'Main', 'Elm', 'Pine'])} St", size)
    page.text(PAGE_W - 120, 60, number, size + 1)
    page.text(PAGE_W - 220, 60 + size * 3, "Date " + v.other_date(), size)
    page.text(36, 60 + size * 6, "Pay to the order of", size)
    page.text(36, 60 + size * 7.5, r.choice(["VOID", "V O I D", "VOIDED"]), size + 8)
    page.text(PAGE_W - 160, 60 + size * 6, f"${r.randint(0, 9999):,}.{r.randint(0, 99):02d}", size)
    page.text(36, 60 + size * 10, r.choice(["Dollars", "DOLLARS"]), size)
    page.text(36, 60 + size * 12, r.choice(["First Sample Bank", "Example Credit Union", "Test Savings Bank"]), size)
    page.text(36, 60 + size * 14, "Memo " + r.choice(["rent", "deposit", "", "payroll"]), size)
    t, o = r.choice(MICR_MARKS)
    y = 60 + size * 17
    routing, account = v.routing(), v.account()
    order = r.random()
    x = page.text(50, y, t + routing + t, size + 2, "ROUTING", "VALUE")
    x = page.text(x + CHAR_EM * (size + 2) * 2, y, account + o, size + 2, "ACCOUNT", "VALUE")
    if order < 0.7:
        page.text(x + CHAR_EM * (size + 2) * 2, y, number, size + 2)
    if r.random() < 0.4:  # a direct deposit slip: the same numbers again under their labels
        page.field(36, y + size * 4, r.choice(LABELS["ROUTING"]), routing, "ROUTING", size)
        page.field(36, y + size * 6, r.choice(LABELS["ACCOUNT"]), account, "ACCOUNT", size)


W2_BOXES = [("1 Wages, tips, other compensation", "amount"), ("2 Federal income tax withheld", "amount"),
            ("3 Social security wages", "amount"), ("4 Social security tax withheld", "amount"),
            ("5 Medicare wages and tips", "amount"), ("6 Medicare tax withheld", "amount"),
            ("12a", "code"), ("16 State wages, tips, etc.", "amount"), ("17 State income tax", "amount")]


def w2_page(page, v):
    """A wage statement in boxes: the employee's SSN in box a, the employer's EIN in box b, then the control number,
    the state employer id and wage boxes (amounts and codes), never sensitive."""
    r = v.r
    size = r.choice([8, 9])
    page.text(36, 50, r.choice(["W-2 Wage and Tax Statement", "Form W-2 Wage and Tax Statement 2025"]), size + 3)
    y = 80
    page.text(36, y, "a Employee's social security number", size - 1, "SSN", "LABEL")
    page.text(36, y + size * 1.4, v.ssn(), size, "SSN", "VALUE")
    page.text(300, y, "b Employer identification number (EIN)", size - 1, "EIN", "LABEL")
    page.text(300, y + size * 1.4, v.ein(), size, "EIN", "VALUE")
    y += size * 4
    page.text(36, y, "c Employer's name, address, and ZIP code", size - 1)
    page.text(36, y + size * 1.4, r.choice(["Sample Works LLC", "Example Corp."]) + " " + v.digits(5), size)
    page.text(300, y, "d Control number", size - 1)
    page.text(300, y + size * 1.4, v.digits(r.choice([5, 6, 8])), size, "OTHER_ID", "VALUE")
    y += size * 4
    page.text(36, y, "e Employee's name", size - 1)
    page.text(36, y + size * 1.4, v.name(), size)
    y += size * 4
    for i, (label, kind) in enumerate(r.sample(W2_BOXES, r.randint(5, len(W2_BOXES)))):
        x = 36 if i % 2 == 0 else 300
        page.text(x, y, label, size - 1)
        value = (f"{r.randint(100, 250000)}.{r.randint(0, 99):02d}" if kind == "amount"
                 else r.choice("ABCDDEW") + " " + f"{r.randint(10, 9999)}.{r.randint(0, 99):02d}")
        page.text(x, y + size * 1.4, value, size)
        if i % 2:
            y += size * 3.4
    y += size * 3.4
    page.text(36, y, "15 State Employer's state ID number", size - 1)
    page.text(36, y + size * 1.4, r.choice(["CA", "NY", "TX", "IL"]) + " " + v.digits(r.choice([7, 8, 9])), size,
              "OTHER_ID", "VALUE")


def id_card_page(page, v):
    """A licence or ID card: DOB beside issue and expiry dates, the licence number, a document discriminator."""
    r = v.r
    size = r.choice([8, 9, 10])
    page.text(36, 60, r.choice(["DRIVER LICENSE", "IDENTIFICATION CARD", "Driver License (Specimen)"]), size + 3)
    rows = [("4d DLN", v.dl(), "DL"), ("3 DOB", v.dob(), "DOB"), ("4a ISS", v.other_date(), "OTHER_DATE"),
            ("4b EXP", v.other_date(), "OTHER_DATE"), ("5 DD", v.digits(r.choice([10, 12, 14])), "OTHER_ID"),
            ("1", v.name(), None), ("8", f"{r.randint(10, 9999)} Main St", None), ("15 SEX", r.choice("MF"), None),
            ("16 HGT", f"5-{r.randint(0, 11):02d}", None), ("18 EYES", r.choice(["BRN", "BLU", "GRN"]), None)]
    r.shuffle(rows)
    y = 90
    for i, (label, value, cls) in enumerate(rows):
        x = 36 if i % 2 == 0 else 300
        lab_cls = cls if cls in lp.KINDS else None
        end = page.text(x, y, label, size - 1, lab_cls, "LABEL" if lab_cls else None)
        page.text(end + CHAR_EM * size, y, value, size, cls, "VALUE" if cls else None)
        if i % 2:
            y += size * 2.4


def no_value_page(page, v):
    """Contract terms with many short numbers and no sensitive value: sections, pages, terms, rates, units, years."""
    r = v.r
    size = r.choice([8, 9, 10])
    y = 60.0
    page.text(36, y, r.choice(["Terms and Conditions", "Purchase Agreement (continued)", "Disclosures"]), size + 3)
    y += size * 3
    while y < PAGE_H - 80:
        bits = [f"Section {r.randint(1, 20)}.{r.randint(1, 9)}", f"within {r.randint(3, 90)} days",
                f"{r.randint(1, 30)}.{r.randint(0, 99):02d}%", f"{r.choice([12, 24, 36, 48, 60, 120])} months",
                f"Unit {r.randint(100, 4999)}", f"Week {r.randint(1, 52)}", f"Lot {r.randint(1, 400)}",
                f"${r.randint(10, 99999):,}", f"in {r.randint(2019, 2030)}", f"Page {r.randint(1, 9)} of {r.randint(2, 9)}",
                f"Ext. {r.randint(100, 9999)}", f"Code {r.randint(100, 9999)}", f"Suite {r.randint(100, 999)}"]
        words = r.sample(["The buyer agrees to pay", "as stated in", "unless cancelled", "the amount due",
                          "per year", "and the fee is"], 3)
        line = " ".join(x for pair in zip(words, r.sample(bits, 3)) for x in pair)
        page.text(36, y, line, size)
        y += size * 1.8


V4_PAGES = (0.13, 0.23, 0.33, 0.43)  # check, W-2, ID card, no value; the rest are v3 pages with more look-alike labels


def v4_page(code, seed):
    choice = __import__("random").Random(seed * 7 + 4).random()
    if choice >= V4_PAGES[-1]:
        return None
    v = VariedValues(seed)
    page = lp.Page(code, "varied", seed)
    kind = next(i for i, b in enumerate(V4_PAGES) if choice < b)
    (check_page, w2_page, id_card_page, no_value_page)[kind](page, v)
    page.text(36, PAGE_H - 24, lp.FOOTER, 7)
    page.text(PAGE_W - 36 - len(code) * CHAR_EM * 8, PAGE_H - 24, code, 8)
    record = page.label_record()
    for w in record["words"]:
        w["conf"] = 1.0
    return record


# ---------------------------------------------------------------------------------------------------- mix v5

# Training 6 (design chat 8 Dec 08:26; A's training 5 shadow, 04:36): the page kinds training 5 still over-tagged on
# real-style pages: check-like pages (about 3 of the check's other numbers tagged as an account each) and card forms
# (one extra card each), and sentences that give only a value's last four. Built from what such pages generally hold,
# never from the test sets' own generators (the shadow sets stay a fair test). Mix v5 only, by a draw of its own: v5
# pages that are not one of these fall back to v4's draw, then to the v3/v4 varied page.
V5_PAGES = (0.10, 0.18, 0.23)  # check v5, card form, last four in a sentence


def check_page_v5(page, v):
    """A check with every number a check carries: the check number (top right, and as the bottom line's serial, before
    or after the account), the bank's fraction (routing in another form), the date, the amount in figures and in the
    protected form, a memo with an invoice number; the bottom line in the orders banks print. Only the bottom line's
    routing and account are tagged (and their labelled copies on a deposit slip)."""
    r = v.r
    size = r.choice([9, 10, 11])
    serial = v.digits(r.choice([3, 4, 4, 5, 6]))
    page.text(36, 60, v.name(), size + 1)
    page.text(36, 60 + size * 1.5, f"{r.randint(10, 9999)} {r.choice(['Oak', 'Main', 'Elm', 'Pine', 'Cedar'])} "
              f"{r.choice(['St', 'Ave', 'Rd'])}", size)
    page.text(36, 60 + size * 3, f"Phone ({r.randint(201, 989)}) 555-{v.digits(4)}", size)
    page.text(PAGE_W - 140, 60, r.choice(["", "No. ", "Check No. ", "#"]) + (serial.lstrip("0") or "0"), size + 1)
    page.text(PAGE_W - 140, 60 + size * 1.6, f"{r.randint(1, 99)}-{r.randint(100, 9999)}/{r.randint(1000, 9999)}",
              size - 1)
    page.text(PAGE_W - 220, 60 + size * 3.4, r.choice(["Date ", "DATE ", ""]) + v.other_date(), size)
    page.text(36, 60 + size * 6, r.choice(["Pay to the order of", "PAY TO THE ORDER OF", "Pay"]) + " "
              + r.choice(["", v.name(), "Sample Rentals LLC"]), size)
    dollars, cents = r.randint(1, 99999), r.randint(0, 99)
    page.text(PAGE_W - 170, 60 + size * 6, r.choice(["$", "$ ", "$**"]) + f"{dollars:,}.{cents:02d}", size)
    page.text(36, 60 + size * 8, r.choice(["VOID", "V O I D", "VOIDED", "SAMPLE - VOID", "NON-NEGOTIABLE"]), size + 6)
    page.text(36, 60 + size * 10.5, f"{dollars:,} and {cents:02d}/100 " + r.choice(["Dollars", "DOLLARS"]), size)
    page.text(36, 60 + size * 12.5, r.choice(["First Sample Bank", "Example Credit Union", "Test Savings Bank",
                                              "Sample National Bank, N.A."]), size)
    page.text(36, 60 + size * 14, "Memo " + r.choice(["rent", "deposit", "payroll", f"Inv {v.digits(5)}",
                                                      f"Acct ref {v.digits(6)}", f"Order {v.digits(7)}"]), size)
    if r.random() < 0.3:
        page.text(PAGE_W - 220, 60 + size * 14, r.choice(["Authorized Signature", "AUTHORIZED SIGNATURE"]), size - 1)
    t, o = r.choice(MICR_MARKS)
    y = 60 + size * 17.5
    big = size + 2
    routing, account = v.routing(), v.account()
    gap = CHAR_EM * big * 2
    order = r.random()
    if order < 0.35:  # serial first (business checks)
        x = page.text(50, y, o + serial + o, big)
        x = page.text(x + gap, y, t + routing + t, big, "ROUTING", "VALUE")
        page.text(x + gap, y, account + o, big, "ACCOUNT", "VALUE")
    else:
        x = page.text(50, y, t + routing + t, big, "ROUTING", "VALUE")
        x = page.text(x + gap, y, account + o, big, "ACCOUNT", "VALUE")
        if order < 0.85:
            x = page.text(x + gap, y, serial, big)
        if r.random() < 0.3:  # the amount field some banks encode after processing
            page.text(x + gap, y, o + f"{dollars * 100 + cents:010d}" + o, big)
    if r.random() < 0.4:  # a direct deposit slip below: the numbers again under their labels, among other numbers
        yy = y + size * 4
        page.field(36, yy, r.choice(LABELS["ROUTING"]), routing, "ROUTING", size)
        page.field(36, yy + size * 2, r.choice(LABELS["ACCOUNT"]), account, "ACCOUNT", size)
        page.field(36, yy + size * 4, r.choice(["Check No.", "Check Number", "Serial No."]), serial, None, size)
        page.field(36, yy + size * 6, r.choice(["Employee ID", "Payroll No.", "Branch"]), v.digits(r.choice([4, 5, 6])),
                   None, size)


def sentence(page, x, y, text, size):
    """Sets a sentence from ``x``, wrapped to the page's right margin; the baseline of its last line."""
    line, right = [], PAGE_W - 36
    for word in text.split():
        if line and x + len(" ".join(line + [word])) * CHAR_EM * size > right:
            page.text(x, y, " ".join(line), size)
            line, y = [], y + size * 1.4
        line.append(word)
    if line:
        page.text(x, y, " ".join(line), size)
    return y


def card_form_page(page, v):
    """A card payment authorization: the card number, CVV and the cardholder's details tagged; the expiry, the last four
    restated, a masked copy, the authorization code, transaction, merchant, terminal and order numbers, the billing
    ZIP, the amount and the phone never tagged."""
    r = v.r
    size = r.choice([8, 9, 10])
    page.text(36, 54, r.choice(["Credit Card Authorization Form", "Card Payment Authorization",
                                "Recurring Card Payment Authorization"]), size + 4)
    card = v.card()
    last4 = "".join(ch for ch in card if ch.isdigit())[-4:]
    rows = [(r.choice(LABELS["CARD"]), card, "CARD"), (r.choice(LABELS["CVV"]), v.cvv(), "CVV"),
            (r.choice(["Exp. Date", "Expiration (MM/YY)", "Expires", "Exp"]),
             f"{r.randint(1, 12):02d}/{r.choice([str(r.randint(26, 33)), str(r.randint(2026, 2033))])}", "OTHER_DATE"),
            ("Cardholder Name", v.name(), None),
            (r.choice(["Billing ZIP", "Billing Zip Code", "ZIP"]), v.digits(5), None),
            (r.choice(["Authorization Code", "Auth Code", "Approval Code"]),
             r.choice([v.digits(6), r.choice("ABCDEFGH") + v.digits(5)]), "OTHER_ID"),
            (r.choice(["Transaction ID", "Transaction No.", "Reference No."]), v.digits(r.choice([10, 12, 14, 16])),
             "OTHER_ID"),
            (r.choice(["Merchant ID", "MID"]), v.digits(r.choice([12, 15, 16])), "OTHER_ID"),
            (r.choice(["Terminal ID", "TID"]), v.digits(8), "OTHER_ID"),
            (r.choice(["Order Number", "Invoice No.", "Account Ref."]), v.other_id(), "OTHER_ID"),
            ("Amount", f"${r.randint(10, 25000):,}.{r.randint(0, 99):02d}", None),
            ("Phone", f"({r.randint(201, 989)}) 555-{v.digits(4)}", None)]
    r.shuffle(rows)
    y = 90.0
    for i, (label, value, kind) in enumerate(rows):
        x = 36 if i % 2 == 0 or r.random() < 0.3 else 300
        page.field(x, y, label, value, kind, size)
        if x == 300 or r.random() < 0.5:
            y += size * 2.4
    y += size * 2
    masked = r.choice([f"XXXX XXXX XXXX {last4}", f"**** **** **** {last4}", f"************{last4}",
                       f"xxxx-{last4}"])
    y = sentence(page, 36, y, r.choice(["Card on file:", "Receipt card:", "Charged to:"]) + " " + masked, size)
    y += size * 2.2
    y = sentence(page, 36, y, r.choice(["I authorize the charge to my card ending in", "Charges will appear on the card ending in",
                               "Please charge the card ending in"]) + f" {last4} " + r.choice(
        ["for the amount above.", "each month until cancelled.", "on the date shown."]), size)
    y += size * 2.2
    sentence(page, 36, y, r.choice(PROSE), size)


LAST_FOUR = [("Social Security number ending in", 4), ("SSN ending in", 4), ("last four of SSN", 4),
             ("account ending in", 4), ("Account No. ending", 4), ("card ending in", 4), ("routing ending in", 4),
             ("the last 4 digits", 4), ("member number ending in", 4)]


def last_four_page(page, v):
    """Letters and authorizations that restate only a value's last four in a sentence ("Social Security number ending in
    1234"): never a value (the rest is not on the page). Some pages also hold a full value under its own label, tagged,
    so the two are told apart by what they are, not by the page."""
    r = v.r
    size = r.choice([9, 10, 11])
    page.text(36, 54, r.choice(["Authorization to Obtain Consumer Report", "Account Verification Letter",
                                "Notice of Change", "Payment Confirmation"]), size + 4)
    y = 90.0
    while y < PAGE_H - 120:
        if r.random() < 0.55:
            words, n = r.choice(LAST_FOUR)
            lead = r.choice([f"I, {v.name()}, with", "Our records show the", "This letter confirms the", "For the"])
            tail = r.choice(["authorize the lender to obtain my report.", "is unchanged.", "was updated on "
                             + v.other_date() + ".", "remains on file."])
            y = sentence(page, 36, y, f"{lead} {words} {v.digits(n)} {tail}", size)
        elif r.random() < 0.5:
            cls = r.choice(["SSN", "DOB", "ACCOUNT", "CARD"])
            value = v.value(cls)
            while cls == "SSN" and "X" in value:  # only a full value here: a masked one is shown by the sentences
                value = v.value(cls)
            page.field(36, y, r.choice(LABELS[cls]), value, cls, size)
        else:
            y = sentence(page, 36, y, r.choice(PROSE), size)
        y += size * r.uniform(2.0, 2.8)


def v5_page(code, seed):
    choice = __import__("random").Random(seed * 11 + 5).random()
    if choice >= V5_PAGES[-1]:
        return None
    v = VariedValues(seed)
    page = lp.Page(code, "varied", seed)
    kind = next(i for i, b in enumerate(V5_PAGES) if choice < b)
    (check_page_v5, card_form_page, last_four_page)[kind](page, v)
    page.text(36, PAGE_H - 24, lp.FOOTER, 7)
    page.text(PAGE_W - 36 - len(code) * CHAR_EM * 8, PAGE_H - 24, code, 8)
    record = page.label_record()
    for w in record["words"]:
        w["conf"] = 1.0
    return record


# ---------------------------------------------------------------------------------------------------- mess

CONFUSIONS = {"0": "O", "O": "0", "1": "l", "l": "1", "I": "1", "5": "S", "S": "5", "8": "B", "B": "8", "2": "Z",
              "6": "G", "o": "0", "/": "1", "-": "~"}


def mess(record, seed):
    """The record as a reader might give it (section 6.1, step 3, simulated): a skew of up to 4 degrees, small shifts,
    misread characters at a page-level rate, words split or glued, and lower confidence on changed words. Tags follow
    their words; a glued pair keeps the first word's tag and is glued only within one span or two O words."""
    r = random.Random(seed ^ 0x5EED)
    out = dict(record)
    angle = math.radians(r.choice([0, 0, r.uniform(-1.5, 1.5), r.uniform(-4, 4)]))
    rate = r.choice([0.0, 0.005, 0.01, 0.02, 0.04])
    cos, sin = math.cos(angle), math.sin(angle)
    aspect = PAGE_H / PAGE_W
    words = []
    for w in record["words"]:
        left, top, width, height = w["box"]
        cx, cy = left + width / 2 - 0.5, (top + height / 2 - 0.5) * aspect
        nx, ny = cx * cos - cy * sin + 0.5, (cx * sin + cy * cos) / aspect + 0.5
        nx += r.gauss(0, 0.0008)
        ny += r.gauss(0, 0.0008)
        tall = height + abs(sin) * width / aspect
        text, conf = w["text"], r.uniform(0.9, 1.0)
        if rate:
            chars = [CONFUSIONS[c] if c in CONFUSIONS and r.random() < rate * 4 else c for c in text]
            if "".join(chars) != text:
                text, conf = "".join(chars), r.uniform(0.3, 0.85)
        box = [nx - width / 2, ny - tall / 2, width, tall]
        words.append({"text": text, "tag": w["tag"], "box": box, "conf": round(conf, 3)})
    words = _split_and_glue(words, r, rate)
    for w in words:
        left, top, width, height = w["box"]
        # On the page after the skew: kept inside it, rounded down so the rounding never pushes an edge past 1.
        left, top = round(min(max(left, 0.0), 0.99), 5), round(min(max(top, 0.0), 0.99), 5)
        width = math.floor(max(min(width, 1 - left), 0.0002) * 1e5) / 1e5
        height = math.floor(max(min(height, 1 - top), 0.0002) * 1e5) / 1e5
        w["box"] = [left, top, width, height]
    out["words"] = words
    return out


def _split_and_glue(words, r, rate):
    if not rate:
        return words
    out = []
    i = 0
    while i < len(words):
        w = words[i]
        nxt = words[i + 1] if i + 1 < len(words) else None
        same_span = nxt is not None and (
            (w["tag"] == "O" and nxt["tag"] == "O")
            or (w["tag"] != "O" and nxt["tag"] == "I-" + w["tag"][2:]))
        if same_span and r.random() < rate * 3 and abs(nxt["box"][1] - w["box"][1]) < 0.01:
            right = nxt["box"][0] + nxt["box"][2]
            out.append({"text": w["text"] + nxt["text"], "tag": w["tag"],
                        "box": [w["box"][0], min(w["box"][1], nxt["box"][1]), right - w["box"][0],
                                max(w["box"][3], nxt["box"][3])], "conf": min(w["conf"], nxt["conf"], 0.8)})
            i += 2
            continue
        if len(w["text"]) >= 6 and r.random() < rate * 2:
            cut = r.randint(2, len(w["text"]) - 2)
            frac = cut / len(w["text"])
            left, top, width, height = w["box"]
            second = "O" if w["tag"] == "O" else "I-" + w["tag"][2:]
            out.append({"text": w["text"][:cut], "tag": w["tag"], "box": [left, top, width * frac, height],
                        "conf": min(w["conf"], 0.7)})
            out.append({"text": w["text"][cut:], "tag": second,
                        "box": [left + width * frac, top, width * (1 - frac), height], "conf": min(w["conf"], 0.7)})
            i += 1
            continue
        out.append(w)
        i += 1
    return out


# ---------------------------------------------------------------------------------------------------- sets and guard

def page_hash(record):
    """SHA-256 of a page's words and tags, in order: two pages with the same hash are the same page."""
    h = hashlib.sha256()
    for w in record["words"]:
        h.update(w["text"].encode("utf-8") + b"\t" + w["tag"].encode() + b"\n")
    return h.hexdigest()


def make_set(base, count, pack, mix="v1"):
    """``count`` messed varied pages, seeds ``base + 1 ..``, page codes ``LVP<pack + n // 1000>-<n % 1000>``."""
    for n in range(1, count + 1):
        seed = base + n
        code = lp.page_code(pack + (n - 1) // 999, (n - 1) % 999 + 1)
        record = mess(varied_page(code, seed, mix), seed)
        problems = lp.check_record(record)
        if problems:
            raise ValueError(f"{code}: {problems}")
        yield record


def write_set(path, records):
    """Writes records as gzip JSON lines; returns the manifest: each page's seed and hash."""
    manifest = []
    with gzip.open(path, "wt", encoding="utf-8", newline="\n") as f:
        for record in records:
            f.write(json.dumps(record, ensure_ascii=False, separators=(",", ":")) + "\n")
            manifest.append({"seed": record["seed"], "hash": page_hash(record)})
    return manifest


def read_set(path):
    with gzip.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            yield json.loads(line)


class HeldOutMixUp(Exception):
    """A training page shares a seed or a hash with a held-out page: training must not start."""


def guard(train_manifest, held_out_manifest):
    """Refuses (raises ``HeldOutMixUp``) when a training page's seed or hash is a held-out page's, or a training seed
    lies in the held-out range. Returns the number of pages checked."""
    held_seeds = {p["seed"] for p in held_out_manifest}
    held_hashes = {p["hash"] for p in held_out_manifest}
    for p in train_manifest:
        if p["seed"] >= HELD_OUT_SEED_BASE:
            raise HeldOutMixUp(f"training seed {p['seed']} is in the held-out range")
        if p["seed"] in held_seeds or p["hash"] in held_hashes:
            raise HeldOutMixUp(f"training page with seed {p['seed']} is a held-out page")
    return len(train_manifest)
