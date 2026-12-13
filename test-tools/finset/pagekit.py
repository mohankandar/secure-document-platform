"""Task 0321: what a page-type plug-in of the general-business test set needs, in one place.

A page type is one file in test-tools/finset/pages/<pack>/. It imports this module, draws its page with the shared parts
(people, companies, dates, look-alikes, the Doc of v6bgen.py) and registers itself with @page. fsgen.py finds every file of
the packs it is asked for and never names a page type itself, so a new pack (for example a Health pack) is a new folder,
with no change here or in fsgen.py.

    from pagekit import page, Doc, G, T, ...

    @page('bank-statement', kinds=['Bank account number'], must_not=['statement date', 'phone'])
    def bank_statement(case, co):
        d = Doc()
        ...
        return d, 'bank statement'

An image page (a card, an ID, a photo) sets image=True and returns (images, cover, keep, type), as tsgen.py's image
builders do. kinds lists the labels the page may cover (each one the scorer knows, test-tools/owner-run/labels.mjs);
must_not lists the kinds of value it keeps (free text, for the counts). identity=True marks a person's ID (a
licence, a passport, a national ID card): every case gets one. eras limits the page to some eras (the names of
tsgen.ERAS); empty means every era. Every value is made up.
"""
import datetime as dt, os, sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'timeshare'))
import tsgen as T  # noqa: E402  (imports v6bgen, which reads OUT and SEED from sys.argv)

G = T.G
R, RV = G.R, G.RV
Doc, Person, digits, uniq, lab = G.Doc, G.Person, G.digits, G.uniq, G.lab
ERA = T.ERA

# The labels the scorer knows (labels.mjs V6_KINDS): a page may cover only these.
LABELS_KNOWN = {
    'SSN', 'Date of birth', 'Bank routing number', 'Bank account number', 'Credit card number', "Driver's license number",
    'Credit score', 'EIN', 'ITIN', 'CVV', 'Passport number', 'Passport number (MRZ line)', 'Date of birth (MRZ, YYMMDD)',
    'National ID number', 'National ID number (MRZ line)',
    'SSN (labelled last four; covered because "Treat labeled last-four SSNs as sensitive" is on)'}

PAGES = []
LAST_LABELS = []  # the labels of the last typed page done() finished (fsgen.py, the key's places)


class Page:
    def __init__(self, name, pack, make, kinds, must_not, eras, image, weight, foreign_only, us_only, identity=False):
        self.name, self.pack, self.make = name, pack, make
        self.kinds, self.must_not, self.eras = list(kinds), list(must_not), list(eras or [])
        self.image, self.weight, self.foreign_only, self.us_only = image, weight, foreign_only, us_only
        self.identity = identity

    def fits(self, era, foreign):
        if self.eras and era not in self.eras:
            return False
        if self.foreign_only and not foreign:
            return False
        return not (self.us_only and foreign)


def page(name, kinds, must_not, eras=None, image=False, weight=1, foreign_only=False, us_only=False, identity=False):
    """Registers a page type. The pack is the folder the file is in (set by fsgen's loader while it imports the file)."""
    unknown = [k for k in kinds if k not in LABELS_KNOWN]
    if unknown:
        raise ValueError(f'page {name}: labels the scorer does not know: {unknown} (add them to labels.mjs first)')
    if not must_not:
        raise ValueError(f'page {name}: every page keeps something visible; list it in must_not')

    def register(make):
        make.__name__ = name.replace('-', '_')
        PAGES.append(Page(name, LOADING['pack'], make, kinds, must_not, eras, image, weight, foreign_only, us_only, identity))
        return make
    return register


LOADING = {'pack': None}

# ---- companies of a general business: one of each role per case -------------------------------------------------
COMPANIES = {
    'bank': [dict(name='Harborline Community Bank', addr='400 Commerce St, Mobile, AL 36602', phone='(251) 555-0142'),
             dict(name='Prairie Trust Bank, N.A.', addr='1200 Farnam St, Omaha, NE 68102', phone='(402) 555-0167'),
             dict(name='Granite Valley Credit Union', addr='77 State St, Albany, NY 12207', phone='(518) 555-0135')],
    'lender': [dict(name='Keystone Home Lending, LLC', addr='5 Penn Center Blvd, Pittsburgh, PA 15235', phone='(412) 555-0181',
                    nmls='NMLS #1180442'),
               dict(name='Bluebonnet Mortgage Company', addr='9800 Research Blvd, Austin, TX 78759', phone='(512) 555-0126',
                    nmls='NMLS #2093317')],
    'card': [dict(name='Meridian Card Services', addr='PO Box 30781, Salt Lake City, UT 84130', phone='1-800-555-0199'),
             dict(name='Copperline Bank Card Center', addr='PO Box 6022, Sioux Falls, SD 57117', phone='1-800-555-0173')],
    'employer': [dict(name=n, addr=a, phone=p) for n, a, p in [
        ('Tri-County Medical Group', '310 Hospital Dr, Madison, WI 53705', '(608) 555-0110'),
        ('Keystone Freight Lines, Inc.', '4500 Industrial Pkwy, Columbus, OH 43228', '(614) 555-0151'),
        ('Summit Electric Co.', '88 Foundry Rd, Denver, CO 80216', '(303) 555-0108')]],
    'collector': [dict(name='Allied Recovery Associates', addr='PO Box 9180, Atlanta, GA 30348', phone='1-877-555-0164')],
}


def companies():
    return {role: R.choice(cos) for role, cos in COMPANIES.items()}


# ---- dates in every order (a birth date is covered; any other date stays) ------------------------------------------
MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November',
          'December']
ORDERS = {
    'us': lambda d: f'{d.month:02d}/{d.day:02d}/{d.year}',
    'us-short': lambda d: f'{d.month}/{d.day}/{d.year % 100:02d}',
    'us-dash': lambda d: f'{d.month:02d}-{d.day:02d}-{d.year}',
    'day-first': lambda d: f'{d.day:02d}/{d.month:02d}/{d.year}',
    'day-first-dots': lambda d: f'{d.day:02d}.{d.month:02d}.{d.year}',
    'day-first-short': lambda d: f'{d.day:02d}/{d.month:02d}/{d.year % 100:02d}',
    'iso': lambda d: d.isoformat(),
    'long': lambda d: f'{MONTHS[d.month - 1]} {d.day}, {d.year}',
    'long-day-first': lambda d: f'{d.day} {MONTHS[d.month - 1]} {d.year}',
    'abbr': lambda d: f'{d.day:02d}-{MONTHS[d.month - 1][:3].upper()}-{d.year}',
}
US_ORDERS = ['us', 'us', 'us-short', 'us-dash', 'long', 'iso', 'abbr']
DAY_FIRST_ORDERS = ['day-first', 'day-first-dots', 'day-first-short', 'long-day-first', 'iso']


def date_order(day_first=False):
    """One order for a whole document: US month-first most of the time, day-first for a foreign sender. Before 2006 a
    two-digit year is more common."""
    pool = DAY_FIRST_ORDERS if day_first else US_ORDERS
    if ERA['old'] and R.random() < .35:
        return 'day-first-short' if day_first else 'us-short'
    return R.choice(pool)


def show(d, order):
    return ORDERS[order](d)


def birth(doc, person, order):
    """The person's birth date, covered (Date of birth), in the document's order."""
    return doc.S('Date of birth', show(person.dob, order))


def kept_date(doc, what, when, order):
    """Any other date (statement, issue, expiry, signing, due): it stays."""
    return doc.K(f'{what} date', show(when, order))


def around(when, lo=-60, hi=60):
    return when + dt.timedelta(days=R.randint(lo, hi))


# ---- numbers that look like a kind and are not one (they stay) ------------------------------------------------------
def ssn_shaped(doc, what):
    """A reference printed NNN-NN-NNNN under its own label."""
    return doc.K(f'look-alike: {what} (SSN-shaped)', T.confirmation_324())


def nine_digit(doc, what):
    """Nine digits that fail the routing check (a batch, order or claim number)."""
    return doc.K(f'look-alike: {what} (9 digits, not a routing number)', T.not_routing())


def not_card(doc, what='rewards number'):
    return doc.K(f'look-alike: {what} (16 digits, fails the card check)', T.not_card())


def ref(doc, what, shape='LL-#######'):
    """A business reference (member, loan, order, invoice, policy, case): letters and digits in its own shape."""
    return doc.K(f'{what} number', uniq(lambda: G.fmt(shape)))


def phone(doc, what='phone'):
    return doc.K(what, G.phone())


def routing_alone(doc):
    """A bank's routing number printed with no account (wire instructions for a payee bank, a bank directory line): the
    bank's own public number, which stays."""
    return doc.K('routing number alone (no account)', G.routing())


def card_or_masked(doc, num):
    """Before 2006 a card is printed in full (covered); from 2006 masked to its last four (stays)."""
    return T.masked_or_full(doc, num)


def money(lo, hi):
    return f'${R.randint(lo, hi):,}.{R.randint(0, 99):02d}'


def footer(co, case):
    return f'{co["name"]} - Ref {case["contract"]}'


def head(d, co, title):
    """The company's letterhead with its phone (which stays)."""
    d.letterhead(co['name'], co['addr'], title, extra=d.K('phone', co['phone']))


def case_ref(d, case):
    """The case's contract number as the sender prints it (a business id: it stays)."""
    return d.K('contract number', G.cn_print(case))


def masked_ssn(d):
    """An SSN shown as its last four without a label that names it (stays)."""
    return d.K('masked SSN (last four, unlabelled)', 'XXX-XX-' + digits(4, False))


def done(d, footer_text, kind):
    """A typed page's end: (PDF bytes, type, values to cover, values that stay, page count)."""
    global LAST_LABELS
    pdf = d.finish(footer_text)
    LAST_LABELS = d.labels  # design chat 13 Dec 10:47: fsgen reads the labels drawn for the key's places
    return pdf, kind, d.cover, d.keep, d.page
