"""Task 0289 (week 1, R1/R2/R3): the made-up timeshare test set.

Builds timeshare cases from our own generators only (never real documents). It reuses v6bgen.py's drawing, people,
numbers and scanning (imported, not copied) and adds the timeshare documents the plan lists (Path Review §11): points
contracts, credit applications, ACH down-payment forms, maintenance-fee statements, deeds, and owner IDs including foreign
passports and foreign driver's licences. Pages are typed, scanned (clean, noisy, skew, fax, photo), handwritten or
photographed; labels, layouts and fonts vary (v6bgen's VARY=on). Every document records each value to cover (kind, value,
page) and each value that must stay visible (must_not), including look-alikes: numbers shaped like a sensitive value that
are not one (an owner number, a reservation confirmation, a loyalty card that fails the card check).

Usage (Linux fonts and poppler, as v6bgen.py; run in a throwaway container):
    SETNAME=ts1w python3 tsgen.py OUT_DIR SEED [CASES]
SETNAME names the cases (ts1w-01-...). The working part and the held-back part are two runs with their own seeds and
names (see README.md). Writes OUT_DIR/_index.json in the v6 expected-file form, and one manifest.json per case.
"""
import datetime as dt, json, os, random, shutil, sys

os.environ.setdefault('VARY', 'on')
os.environ.setdefault('LAST_FOUR', 'on')
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'v6b'))
import v6bgen as G  # noqa: E402  (reads OUT and SEED from sys.argv, as this script does)
import key_places  # noqa: E402  (design chat 13 Dec 10:47: labels and places in the key)
G.TD3_COMPOSITE = True  # passport zones with their real composite check digit (v6b keeps its old '<0')
from PIL import Image, ImageDraw  # noqa: E402

R, RV = G.R, G.RV
Doc, Person, lab, mdy, longdate, digits, uniq = G.Doc, G.Person, G.lab, G.mdy, G.longdate, G.digits, G.uniq
CASES = int(sys.argv[3]) if len(sys.argv) > 3 else 60
SETNAME = os.environ.get('SETNAME', 'ts1w')

# ---- eras (owner 21:21: the archive goes back to the 1970s; era is a test label only) --------------------------------
ERAS = [('1975-1989', 1975, 1989), ('1990-2005', 1990, 2005), ('2006-2026', 2006, 2026)]
ERA = {'name': '2006-2026', 'old': False, 'typewriter': False}
# States that once printed the SSN as the licence number (a test label: the set uses it on old licences of these states).
SSN_DL_STATES = {'VA', 'MA', 'NY', 'MS', 'MT', 'NE', 'WI', 'IL', 'KY', 'TX'}

_doc_init = G.Doc.__init__


def _era_doc_init(self, style=None):
    _doc_init(self, style)
    if ERA['typewriter']:
        self.f, self.fb, self.k = 'mono', 'mono-b', 1.0  # a typewriter or a line printer


G.Doc.__init__ = _era_doc_init


def era_date(era):
    _, lo, hi = era
    return dt.date(R.randint(lo, hi), R.randint(1, 12 if hi < 2026 else 11), R.randint(1, 28))


def masked_or_full(d, num):
    """A card on a recent page is masked to its last four (must stay); before 2006 it is printed in full (to cover)."""
    if ERA['old']:
        return d.S('Credit card number', num)
    last4 = num[-4:]
    return d.K('already-masked card (must stay)',
               R.choice([f'XXXX XXXX XXXX {last4}', f'****{last4}', f'**** **** **** {last4}', f'xxxx-xxxx-xxxx-{last4}']))


# ---- companies: timeshare developers and their lender ---------------------------------------------------------------
TS_COS = [
    G.TS_CO, G.TS_CO2,
    dict(name='Sunstone Bay Vacation Ownership, Inc.', addr='9100 International Dr, Orlando, FL 32819', phone='(407) 555-0122',
         law='Florida Vacation Plan and Timesharing Act, Chapter 721, Florida Statutes', county='Orange County, Florida'),
    dict(name='Desert Mesa Resort Club, LLC', addr='3700 Las Vegas Blvd S, Las Vegas, NV 89109', phone='(702) 555-0158',
         law='Nevada Time Share Act, NRS Chapter 119A', county='Clark County, Nevada'),
    dict(name='Blue Harbor Points Club, Inc.', addr='1 Ocean Blvd, Myrtle Beach, SC 29577', phone='(843) 555-0119',
         law='South Carolina Vacation Time Sharing Plans Act, S.C. Code 27-32-10 et seq.', county='Horry County, South Carolina'),
]
G.TS_CO.setdefault('county', 'Okaloosa County, Florida')
G.TS_CO2.setdefault('county', 'Sevier County, Tennessee')
LENDER = dict(name='Vacation Lending Services, LLC', addr='2500 Lakeview Pkwy, Alpharetta, GA 30009', phone='(770) 555-0176',
              nmls='NMLS #2210457')


def co_footer(co, case):
    return f'{co["name"]} - Contract {G.cn_print(case)}'


# ---- look-alikes: numbers shaped like a sensitive value that are not one ---------------------------------------------
def confirmation_324():
    """A reservation confirmation printed as NNN-NN-NNNN under its own label (SSN-shaped, not an SSN)."""
    return uniq(lambda: f'{R.randint(100, 899)}-{R.randint(10, 99)}-{R.randint(1000, 9999)}')


def not_routing():
    """Nine digits that fail the ABA check (a confirmation or batch number)."""
    def f():
        while True:
            d = digits(9)
            if sum(int(x) * y for x, y in zip(d, [3, 7, 1, 3, 7, 1, 3, 7, 1])) % 10:
                return d
    return uniq(f)


def not_card():
    """Sixteen digits in groups of four that fail the card (Luhn) check: a loyalty or rewards number."""
    def f():
        good = G.luhn('6' + digits(14, False))
        bad = good[:-1] + str((int(good[-1]) + R.randint(1, 9)) % 10)
        return ' '.join(bad[i:i + 4] for i in range(0, 16, 4))
    return uniq(f)


# ---- typed documents ------------------------------------------------------------------------------------------------
def ts_points_contract(case, co):
    """Points membership (not deeded): owners with SSN and date of birth, points, financing summary, cancellation."""
    d = Doc()
    b, j = case['b'], case.get('co')
    footer = co_footer(co, case)
    d.letterhead(co['name'], co['addr'], 'Vacation Club Points Membership Agreement', co['phone'])
    d.grid([('Member Agreement No.', d.K('contract number', G.cn_print(case)), 'Member No.', d.K('member number', case['member'])),
            ('Agreement Date', d.K('sale date', mdy(case['date'])), 'Sales Rep. ID', d.K('sales rep id', f'SR-{digits(5)}'))],
           cols=(120, 150, 80, 145))
    d.heading('Member(s)')
    rows = [('Member', b.full, lab('ssn', 'SSN'), d.S('SSN', b.ssn)),
            (lab('dob', 'Date of Birth'), d.S('Date of birth', mdy(b.dob)), 'Mobile', d.K('phone', b.phone)),
            ('Address', b.addr, 'Email', d.K('email', b.email))]
    if j:
        rows += [('Joint Member', j.full, lab('ssn', 'SSN'), d.S('SSN', j.ssn)),
                 (lab('dob', 'Date of Birth'), d.S('Date of birth', mdy(j.dob)), 'Relationship', R.choice(['Spouse', 'Partner', 'Sibling']))]
    d.grid(rows, cols=(95, 200, 75, 125), footer=footer)
    d.heading('Points and Price')
    pts = R.choice([6000, 8500, 12000, 15000, 20000])
    d.grid([('Annual Points', f'{pts:,}', 'Membership Term', R.choice(['Perpetual', '30 years', '40 years'])),
            ('Purchase Price', f'${case["price"]:,.2f}', 'Down Payment', f'${case["price"] * .1:,.2f}'),
            ('Amount Financed', f'${case["price"] * .9:,.2f}', 'APR', f'{R.choice([14.99, 15.99, 16.99, 17.99])}%')],
           cols=(95, 200, 75, 125), footer=footer)
    d.heading('Your Right to Cancel')
    d.para(f'You may cancel this agreement without penalty or obligation within the cancellation period provided by the '
           f'{co["law"]}. Send written notice to {co["name"]}, {co["addr"]}. Reservation confirmations are not proof of '
           f'membership and are not identifiers.', footer=footer)
    conf = d.K('look-alike: reservation confirmation (SSN-shaped)', confirmation_324())
    d.para(f'Your welcome stay is held under Confirmation No. {conf}. Please quote it, never your Social Security number, '
           f'when you call the Member Services line at {co["phone"]}.', footer=footer)
    d.para(lab('ssn_ending', 'Social Security number ending in') + ' ' + d.L('masked SSN', b.ssn[-4:])
           + ' was verified by the sales office against the photo identification presented.', footer=footer)
    d.heading('Signatures')
    d.sign([f'Member: {b.name}'] + ([f'Joint Member: {j.name}'] if j else []) + ['For Club: Lauren Ochs, Contracts'],
           case['date'], footer)
    return d, 'Timeshare points membership agreement'


def ts_credit_app(case, co):
    """Developer financing credit application: applicant and co-applicant SSN, date of birth, driver's license, employer,
    income, bank for the payment draft; credit score pulled."""
    d = Doc()
    b, j = case['b'], case.get('co')
    footer = f'{LENDER["name"]} - {LENDER["nmls"]} - Application {G.cn_print(case)}'
    d.letterhead(LENDER['name'], LENDER['addr'], 'Timeshare Purchase Credit Application', LENDER['nmls'])
    d.grid([('Application No.', d.K('contract number', G.cn_print(case)), 'Resort', co['name'][:30]),
            ('Date', d.K('application date', mdy(case['date'])), 'Loan Amount', f'${case["price"] * .9:,.2f}')],
           cols=(100, 165, 75, 155), footer=footer)
    for title, p in (('Applicant', b), ('Co-Applicant', j)):
        if not p:
            continue
        d.heading(title)
        d.grid([('Name', p.full, lab('ssn', 'Social Security No.'), d.S('SSN', p.ssn)),
                (lab('dob', 'Date of Birth'), d.S('Date of birth', mdy(p.dob)), lab('dl', "Driver's License No."),
                 d.S("Driver's license number", p.dl)),
                ('DL State', p.state, 'Home Phone', d.K('phone', p.phone)),
                ('Address', p.addr, 'Years There', str(R.randint(1, 22))),
                ('Employer', case['employer'], 'Monthly Income', f'${R.randint(3, 16) * 1000 + R.randint(0, 999):,}.00')],
               cols=(95, 185, 105, 110), footer=footer)
    d.heading('Payment Account (monthly draft)')
    d.grid([('Bank', R.choice(['Pinnacle Savings Bank', 'First Coastline Bank', 'Ozark Mountain Bank', 'Sun Valley Credit Union'])),
            (lab('routing', 'Routing Number'), d.S('Bank routing number', case['rt'])),
            (lab('account', 'Account Number'), d.S('Bank account number', case['acct']))], cols=(140, 355), footer=footer)
    d.heading('For Lender Use Only')
    d.grid([(lab('score', 'Credit Score'), d.S('Credit score', str(b.score)), 'Bureau', R.choice(['Equifax', 'Experian', 'TransUnion'])),
            ('Decision', R.choice(['Approved', 'Approved - conditions', 'Counteroffer']), 'Batch No.',
             d.K('look-alike: batch number (9 digits, not a routing number)', not_routing()))], cols=(95, 180, 75, 145), footer=footer)
    d.para(G.LEGAL['fcra'], footer=footer)
    d.para(G.LEGAL['ecoa'], footer=footer)
    d.sign([f'Applicant: {b.name}'] + ([f'Co-Applicant: {j.name}'] if j else []), case['date'], footer)
    return d, 'Timeshare credit application'


def ts_ach_down_payment(case, co):
    """One-time ACH debit for the down payment, with the remaining balance on a card."""
    d = Doc()
    b = case['b']
    num, brand, cvvlen = case['card']
    d.letterhead(co['name'], co['addr'], 'ACH Debit and Card Authorization - Down Payment')
    d.grid([('Contract No.', d.K('contract number', G.cn_print(case)), 'Owner No.', d.K('member number', case['member'])),
            ('Debit Date', d.K('debit date', mdy(case['date'] + dt.timedelta(days=3))), 'Amount', f'${case["price"] * .07:,.2f}')],
           cols=(95, 170, 80, 150))
    d.heading('Checking or Savings Account')
    d.grid([('Name on Account', b.name, 'Type', R.choice(['Checking', 'Savings'])),
            (lab('routing', 'ABA Routing No.'), d.S('Bank routing number', case['rt']),
             lab('account', 'Account No.'), d.S('Bank account number', case['acct']))], cols=(110, 150, 85, 150))
    d.heading('Balance of Down Payment by Card')
    d.grid([('Cardholder', b.name, 'Card Type', brand),
            (lab('card', 'Card Number'), d.S('Credit card number', num), 'Exp.', d.K('card expiry', f'{R.randint(1, 12):02d}/{R.randint(27, 31)}')),
            (lab('cvv', 'CVV'), d.S('CVV', digits(cvvlen)), 'Billing ZIP', d.K('zip', b.zip))], cols=(110, 170, 70, 145))
    d.heading('Rewards')
    d.grid([('Resort Rewards No.', d.K('look-alike: rewards number (16 digits, fails the card check)', not_card()),
             'Tier', R.choice(['Silver', 'Gold', 'Platinum']))], cols=(110, 230, 50, 105))
    d.para(G.LEGAL['efta'])
    d.sign([f'Account Holder: {b.name}'], case['date'])
    return d, 'Timeshare ACH and card down payment'


def ts_maint_fee_statement(case, co):
    """Annual maintenance-fee statement: business numbers and masked values only (an over-redaction test)."""
    d = Doc()
    b = case['b']
    d.letterhead(co['name'], co['addr'], f'{case["date"].year + 1} Maintenance Fee Statement', co['phone'])
    d.grid([('Owner No.', d.K('member number', case['member']), 'Contract', d.K('contract number', G.cn_print(case))),
            ('Statement Date', d.K('statement date', mdy(case['date'] + dt.timedelta(days=40))), 'Due Date',
             d.K('due date', mdy(dt.date(case['date'].year + 1, 1, 31)))),
            ('Invoice #', d.K('invoice number', f'MF-{case["date"].year + 1}-{digits(7)}'), 'Account Ref.',
             d.K('look-alike: account reference (11 digits)', digits(11)))], cols=(95, 175, 85, 140))
    d.heading('Charges')
    fee = R.randint(900, 2400) + R.choice([0, .5, .25])
    tax = round(fee * .07, 2)
    d.grid([('Description', 'Points / Week', 'Amount', ''),
            ('Annual maintenance fee', R.choice(['Week 27, Unit 1204', '12,000 points', 'Week 11, Unit 806']), f'${fee:,.2f}', ''),
            ('Real estate tax', '', f'${tax:,.2f}', ''), ('Reserve assessment', '', '$145.00', ''),
            ('Total due', '', f'${fee + tax + 145:,.2f}', '')], cols=(180, 160, 100, 55), pairs=False)
    d.heading('Payment on File')
    d.para('Auto-pay is set up from the account ending ' + d.K('masked bank account', case['acct'][-4:])
           + ' and the card ' + masked_or_full(d, case['card'][0]) + '. To change it, call Owner Services. '
           'We never ask for a full account or card number by email.')
    d.para(f'Owner of record: {b.name}, {b.addr}. Reservation line: {co["phone"]}. Statement reference '
           + d.K('look-alike: reservation confirmation (SSN-shaped)', confirmation_324()) + '.')
    d.para('THIS STATEMENT IS A CONTROL DOCUMENT: no full Social Security, bank or card number appears on it.')
    return d, 'Timeshare maintenance fee statement (control)'


def ts_deed(case, co):
    """Recorded warranty deed for a deeded week: recording numbers, parcel and unit, notary (control: no personal ids)."""
    d = Doc(('serif', 'serif-b'))
    b, j = case['b'], case.get('co')
    footer = f'Timeshare Warranty Deed - {co["county"]}'
    d.text(f'Prepared by and return to: {co["name"]}, {co["addr"]}', 8.5)
    d.text(f'Parcel ID: {d.K("parcel number", f"{digits(2)}-{digits(2)}-{digits(2)}-{digits(4)}-{digits(3)}")}     '
           f'Instrument No. {d.K("recording instrument number", str(case["date"].year) + digits(7, False))}     '
           f'OR Book {d.K("recording book", str(R.randint(3000, 9999)))} Page {d.K("recording page", str(R.randint(100, 2999)))}',
           8.5, gap=26)
    d.text('TIMESHARE WARRANTY DEED', 15, bold=True, center=True, gap=22)
    grantees = b.full + (f' and {j.full}, husband and wife' if j else ', a single person')
    d.para(f'THIS DEED is made on {longdate(case["date"])} by {co["name"]} ("Grantor"), to {grantees}, whose address is '
           f'{b.addr} ("Grantee"). For ten dollars and other good and valuable consideration, Grantor conveys to Grantee: '
           f'Unit Week {R.randint(1, 52)} in Unit {R.randint(100, 1899)}, an annual timeshare estate, of '
           f'{R.choice(["Seagrove Villas", "Emerald Coast Tower", "Mesa Ridge", "Harbor Point"])}, a condominium, according '
           f'to the Declaration recorded in Official Records Book {R.randint(1000, 2999)}, Page {R.randint(1, 999)}, of the '
           f'public records of {co["county"]}.', footer=footer)
    d.para('Subject to taxes for the current year, covenants, restrictions and easements of record, and the Declaration and '
           'its amendments. Grantor warrants title against the lawful claims of all persons claiming by, through or under '
           'Grantor.', footer=footer)
    d.heading('Notary Acknowledgment')
    d.para(f'State of {co["county"].split(", ")[1]}, {co["county"].split(", ")[0]}. Acknowledged before me on '
           f'{longdate(case["date"])} by Andrea Pike, as Contracts Administrator of {co["name"]}, who is personally known to '
           f'me. Notary commission no. {d.K("notary commission number", "HH " + digits(6))}, expires '
           f'{d.K("notary commission expiry", mdy(case["date"] + dt.timedelta(days=900)))}.', footer=footer)
    d.sign(['Grantor: ' + co['name'] + ', by Andrea Pike'], case['date'], footer, witness='Gary Lutz')
    return d, 'Timeshare warranty deed (control)'


# ---- foreign owner IDs (images) ---------------------------------------------------------------------------------------
# Number shapes are invented to look like each country's; they are made up, as everything here.
FOREIGN = {
    'CAN': dict(country='CANADA', num=lambda: G.fmt('LL######'), dates='%d %b %Y', dl_name='ONTARIO DRIVER\'S LICENCE',
                dl=lambda p: f'{p.last[0].upper()}{G.fmt("####-#####-")}{p.dob.strftime("%y%m%d")[:2]}{p.dob.strftime("%m%d")}'),
    'GBR': dict(country='UNITED KINGDOM OF GREAT BRITAIN AND NORTHERN IRELAND', num=lambda: digits(9), dates='%d %b %Y',
                dl_name='DRIVING LICENCE (UK)',
                dl=lambda p: (p.last.upper() + '99999')[:5] + p.dob.strftime('%y')[0] + p.dob.strftime('%m') + p.dob.strftime('%d')
                + p.dob.strftime('%y')[1] + p.first[0].upper() + p.mi + '9' + G.fmt('LL')),
    'MEX': dict(country='ESTADOS UNIDOS MEXICANOS', num=lambda: G.fmt('L########'), dates='%d %m %Y', dl_name='LICENCIA DE CONDUCIR',
                dl=lambda p: G.fmt('L########')),
    'DEU': dict(country='BUNDESREPUBLIK DEUTSCHLAND', num=lambda: 'C' + ''.join(R.choice('CFGHJKLMNPRTVWXYZ0123456789') for _ in range(8)),
                dates='%d.%m.%Y', dl_name='FUHRERSCHEIN', dl=lambda p: G.fmt('L####') + G.fmt('LL') + G.fmt('##L')),
    'BRA': dict(country='REPUBLICA FEDERATIVA DO BRASIL', num=lambda: G.fmt('LL######'), dates='%d/%m/%Y',
                dl_name='CARTEIRA NACIONAL DE HABILITACAO', dl=lambda p: digits(11)),
}


def _nation(case):
    return case.setdefault('nation', R.choice(sorted(FOREIGN)))


def foreign_passport(case, co):
    """A foreign owner's passport data page with its machine-readable zone (TD3), copied by the sales office."""
    p = case['b']
    nat = _nation(case)
    f = FOREIGN[nat]
    im, d = G.page_canvas()
    cover, keep = [], []
    num = uniq(f['num'])
    d.text((90, 60), f'Copy of passport - foreign owner identity check - {co["name"]}', font=G.pil_font('sans', 20), fill=30)
    d.text((90, 92), f'File {G.cn_print(case)}', font=G.pil_font('sans', 18), fill=40)
    keep.append(['contract number', G.cn_print(case), 1])
    x0, y0 = 110, 140
    d.rectangle((x0, y0, x0 + 1050, y0 + 700), fill=R.choice([222, 228, 234]), outline=60, width=2)
    d.text((x0 + 30, y0 + 20), f'PASSPORT   {f["country"][:38]}', font=G.pil_font('serif-b', 28), fill=30)
    d.rectangle((x0 + 40, y0 + 90, x0 + 300, y0 + 430), fill=150)
    exp = case['date'] + dt.timedelta(days=R.randint(900, 3000))
    dob_s = p.dob.strftime(f['dates']).upper()
    exp_s = exp.strftime(f['dates']).upper()
    rows = [('Type / Code', f'P   {nat}'), (RV.choice(['Passport No.', 'No.', 'Document No.']), num), ('Surname', p.last.upper()),
            ('Given Names', f'{p.first.upper()} {p.mi}'), ('Nationality', nat), ('Date of birth', dob_s), ('Sex', p.sex),
            ('Date of expiry', exp_s)]
    y = y0 + 90
    for label, val in rows:
        d.text((x0 + 340, y), label, font=G.pil_font('sans', 16), fill=70)
        d.text((x0 + 340, y + 19), val, font=G.pil_font('sans-b', 24), fill=20)
        y += 52
    cover += [['Passport number', num, 1], ['Date of birth', dob_s, 1]]
    keep.append(['passport expiry', exp_s, 1])
    l1 = f'P<{nat}{p.last.upper()}<<{p.first.upper()}<{p.mi}'.ljust(44, '<')[:44]
    n9 = num.ljust(9, '<')[:9]
    db, ex = p.dob.strftime('%y%m%d'), exp.strftime('%y%m%d')
    l2 = f'{n9}{G.mrz_check(n9)}{nat}{db}{G.mrz_check(db)}{p.sex}{ex}{G.mrz_check(ex)}'.ljust(42, '<')
    l2 += G.td3_tail(l2)
    d.text((x0 + 40, y0 + 590), l1, font=G.pil_font('mono-b', 30), fill=20)
    d.text((x0 + 40, y0 + 635), l2[:44], font=G.pil_font('mono-b', 30), fill=20)
    cover += [['Passport number (MRZ line)', n9.rstrip('<') + ('' if '<' in n9 else G.mrz_check(n9)), 1],
              ['Date of birth (MRZ, YYMMDD)', db, 1]]
    d.text((360, 1560), G.FOOT, font=G.pil_font('sans', 16), fill=110)
    return [im], cover, keep, f'Foreign passport data page, {nat} (image)'


def foreign_dl(case, co):
    """A foreign owner's driver's licence, copied front only."""
    p = case['b']
    nat = _nation(case)
    f = FOREIGN[nat]
    im, d = G.page_canvas()
    cover, keep = [], []
    dl = uniq(lambda: f['dl'](p))
    d.text((90, 60), f'Copy of foreign driving licence - {co["name"]} - file {G.cn_print(case)}', font=G.pil_font('sans-b', 22), fill=20)
    keep.append(['contract number', G.cn_print(case), 1])
    x0, y0 = 160, 170
    d.rounded_rectangle((x0, y0, x0 + 860, y0 + 540), 28, fill=230, outline=40, width=3)
    d.rectangle((x0, y0, x0 + 860, y0 + 80), fill=R.choice([40, 65, 90]))
    d.text((x0 + 30, y0 + 22), f['dl_name'], font=G.pil_font('sans-b', 34), fill=245)
    d.rectangle((x0 + 30, y0 + 120, x0 + 250, y0 + 420), fill=160)
    iss = case['date'] - dt.timedelta(days=R.randint(400, 2000))
    exp = iss + dt.timedelta(days=365 * 5)
    dob_s = p.dob.strftime(f['dates'])
    rows = [(RV.choice(['5', 'No.', 'Licence No.', 'DL']), dl, "Driver's license number"), ('1', p.last.upper(), None),
            ('2', f'{p.first.upper()} {p.mi}', None), (RV.choice(['3', 'DOB', 'Date of birth']), dob_s, 'Date of birth'),
            ('4a', iss.strftime(f['dates']), 'licence issue date'), ('4b', exp.strftime(f['dates']), 'licence expiry date'),
            ('8', f'{p.city.upper()}', None), ('9', R.choice(['B', 'A B', 'G']), None)]
    y = y0 + 105
    for label, val, kind in rows:
        d.text((x0 + 290, y + 6), label, font=G.pil_font('sans-b', 18), fill=60)
        d.text((x0 + 420, y), val, font=G.pil_font('sans', 27), fill=20)
        if kind in ("Driver's license number", 'Date of birth'):
            cover.append([kind, val, 1])
        elif kind:
            keep.append([kind, val, 1])
        y += 40
    d.text((360, 1560), G.FOOT, font=G.pil_font('sans', 16), fill=110)
    return [im], cover, keep, f'Foreign driving licence, {nat} (image)'


def handwritten_credit_app(case, co):
    """The short credit form filled in by hand at the sales table."""
    p = case['b']
    im, d = G.page_canvas()
    cover, keep = [], []
    hf = lambda s: G.pil_font('hand', s)
    d.text((90, 70), f'{LENDER["name"]} - Quick Credit Form (print clearly)', font=G.pil_font('serif-b', 28), fill=20)
    d.text((90, 112), f'Resort: {co["name"]}', font=G.pil_font('serif', 18), fill=50)
    fields = [('Name', p.full, None), (lab('ssn', 'SSN'), p.ssn, 'SSN'),
              (lab('dob', 'Birth date'), p.dob.strftime('%m/%d/%y') if R.random() < .5 else mdy(p.dob), 'Date of birth'),
              (lab('dl', 'DL # / State'), f'{p.dl} {p.state}', "Driver's license number"),
              ('Employer', case['employer'], None), ('Phone', p.phone, 'phone'),
              ('Gross monthly income', f'${R.randint(3, 15)},{R.randint(100, 999)}', None),
              ('Contract # (office use)', G.cn_print(case, 'space444'), 'contract number')]
    y = 200
    for label, val, kind in fields:
        d.text((90, y), label + ':', font=G.pil_font('serif', 22), fill=30)
        d.line((400, y + 30, 1150, y + 30), fill=120, width=2)
        d.text((415 + R.randint(-5, 15), y - 6 + R.randint(-3, 3)), val, font=hf(R.randint(30, 36)), fill=R.randint(15, 60))
        if kind == "Driver's license number":
            cover.append([kind, p.dl, 1])
        elif kind in ('SSN', 'Date of birth'):
            cover.append([kind, val, 1])
        elif kind:
            keep.append([kind, val, 1])
        y += 90
    d.text((90, y + 30), 'Signature: ', font=G.pil_font('serif', 22), fill=30)
    d.text((260, y + 10), p.name, font=hf(44), fill=30)
    d.text((360, 1560), G.FOOT, font=G.pil_font('sans', 16), fill=110)
    return [im.rotate(R.uniform(-1.5, 1.5), fillcolor=248, resample=Image.BICUBIC)], cover, keep, 'Handwritten credit form (scanned)'


# ---- the 50 states and DC: a city, a ZIP start and a driver's licence number shape (owner 20:57 spec) ----------------
# Shapes are modelled on each state's style (letters L, digits #); every number drawn from them is made up.
STATES = {
    'AL': ('Alabama', 'Montgomery', '361', '#######'), 'AK': ('Alaska', 'Juneau', '998', '#######'),
    'AZ': ('Arizona', 'Phoenix', '850', 'L########'), 'AR': ('Arkansas', 'Little Rock', '722', '#########'),
    'CA': ('California', 'Sacramento', '958', 'L#######'), 'CO': ('Colorado', 'Denver', '802', '##-###-####'),
    'CT': ('Connecticut', 'Hartford', '061', '#########'), 'DE': ('Delaware', 'Dover', '199', '#######'),
    'DC': ('District of Columbia', 'Washington', '200', '#######'), 'FL': ('Florida', 'Tallahassee', '323', 'L###-###-##-###-#'),
    'GA': ('Georgia', 'Atlanta', '303', '#########'), 'HI': ('Hawaii', 'Honolulu', '968', 'H########'),
    'ID': ('Idaho', 'Boise', '837', 'LL######L'), 'IL': ('Illinois', 'Springfield', '627', 'L###-####-####'),
    'IN': ('Indiana', 'Indianapolis', '462', '####-##-####'), 'IA': ('Iowa', 'Des Moines', '503', '###LL####'),
    'KS': ('Kansas', 'Topeka', '666', 'K##-##-####'), 'KY': ('Kentucky', 'Frankfort', '406', 'L##-###-###'),
    'LA': ('Louisiana', 'Baton Rouge', '708', '#########'), 'ME': ('Maine', 'Augusta', '043', '#######'),
    'MD': ('Maryland', 'Annapolis', '214', 'L-###-###-###-###'), 'MA': ('Massachusetts', 'Boston', '021', 'S########'),
    'MI': ('Michigan', 'Lansing', '489', 'L ### ### ### ###'), 'MN': ('Minnesota', 'Saint Paul', '551', 'L############'),
    'MS': ('Mississippi', 'Jackson', '392', '#########'), 'MO': ('Missouri', 'Jefferson City', '651', 'L#########'),
    'MT': ('Montana', 'Helena', '596', '#############'), 'NE': ('Nebraska', 'Lincoln', '685', 'L########'),
    'NV': ('Nevada', 'Carson City', '897', '##########'), 'NH': ('New Hampshire', 'Concord', '033', '##LLL#####'),
    'NJ': ('New Jersey', 'Trenton', '086', 'L#### ##### #####'), 'NM': ('New Mexico', 'Santa Fe', '875', '#########'),
    'NY': ('New York', 'Albany', '122', '### ### ###'), 'NC': ('North Carolina', 'Raleigh', '276', '############'),
    'ND': ('North Dakota', 'Bismarck', '585', 'LLL######'), 'OH': ('Ohio', 'Columbus', '432', 'LL######'),
    'OK': ('Oklahoma', 'Oklahoma City', '731', 'L#########'), 'OR': ('Oregon', 'Salem', '973', '#######'),
    'PA': ('Pennsylvania', 'Harrisburg', '171', '## ### ###'), 'RI': ('Rhode Island', 'Providence', '029', '#######'),
    'SC': ('South Carolina', 'Columbia', '292', '#########'), 'SD': ('South Dakota', 'Pierre', '575', '########'),
    'TN': ('Tennessee', 'Nashville', '372', '#########'), 'TX': ('Texas', 'Austin', '787', '########'),
    'UT': ('Utah', 'Salt Lake City', '841', '#########'), 'VT': ('Vermont', 'Montpelier', '056', '########'),
    'VA': ('Virginia', 'Richmond', '232', 'L##-##-####'), 'WA': ('Washington', 'Olympia', '985', 'WDLLLLL###LL'),
    'WV': ('West Virginia', 'Charleston', '253', 'L######'), 'WI': ('Wisconsin', 'Madison', '537', 'L###-####-####-##'),
    'WY': ('Wyoming', 'Cheyenne', '820', '######-###'),
}
# Resort states: where the property and the sales centre are.
RESORT_STATES = ['FL', 'TN', 'NV', 'SC', 'HI', 'MO', 'AZ', 'CO', 'VA', 'DE', 'CA', 'UT']


def us_person(state, last=None):
    """A buyer living in the given state, with that state's licence number shape."""
    p = Person(last=last)
    name, city, z3, _ = STATES[state]
    p.state, p.city, p.zip = state, city, z3 + f'{R.randint(1, 99):02d}'
    p.dl = uniq(lambda: G.fmt(STATES[state][3]))
    if ERA['old']:
        start = int(ERA['name'][:4])
        p.dob = G.dob(start - 62, start - 21)
        if state in SSN_DL_STATES and R.random() < .6:
            p.dl = p.ssn.replace('-', '') if R.random() < .5 else p.ssn  # the SSN used as the licence number
    return p


# Each state's card is drawn its own way: band colour, label scheme, where the photo sits, the field order.
LABEL_SCHEMES = [
    {'dl': '4d DLN', 'dob': '3 DOB', 'iss': '4a ISS', 'exp': '4b EXP', 'dd': '5 DD'},
    {'dl': 'DL NO', 'dob': 'DOB', 'iss': 'ISS', 'exp': 'EXP', 'dd': 'DD'},
    {'dl': 'LIC#', 'dob': 'BIRTH DATE', 'iss': 'ISSUED', 'exp': 'EXPIRES', 'dd': 'AUDIT'},
    {'dl': 'NO.', 'dob': 'DATE OF BIRTH', 'iss': 'ISSUE DATE', 'exp': 'EXPIRATION', 'dd': 'DOC DISCRIM'},
]


def _state_style(state):
    i = sorted(STATES).index(state)
    return dict(band=(40 + (i * 37) % 160), scheme=LABEL_SCHEMES[i % 4], photo_right=bool(i % 3 == 1),
                vertical=bool(i % 7 == 3), title=R.choice(['DRIVER LICENSE', 'DRIVER LICENSE', 'DRIVER\'S LICENSE', 'OPERATOR LICENSE']))


def us_dl_card(p, when):
    """The licence card alone (a picture), with where each value is; values: (kind or None, value)."""
    st = _state_style(p.state)
    w, h = (540, 860) if st['vertical'] else (860, 540)
    im = Image.new('L', (w, h), 232)
    d = G.ImageDraw.Draw(im)
    d.rounded_rectangle((0, 0, w - 1, h - 1), 26, fill=232, outline=40, width=3)
    d.rectangle((0, 0, w, 80), fill=st['band'])
    d.text((24, 18), f'{STATES[p.state][0].upper()}'[:22], font=G.pil_font('sans-b', 32), fill=245)
    d.text((24, 88), st['title'], font=G.pil_font('sans-b', 22), fill=40)
    px = w - 250 if st['photo_right'] else 24
    d.rectangle((px, 125, px + 210, 395), fill=160)
    iss = when - dt.timedelta(days=R.randint(400, 2000))
    exp = dt.date(min(iss.year + 8, 2099), p.dob.month, p.dob.day)
    sc = st['scheme']
    rows = [(sc['dl'], p.dl, "Driver's license number"), (sc['dob'], mdy(p.dob), 'Date of birth'),
            ('', p.last.upper(), None), ('', f'{p.first.upper()} {p.mi}', None), ('', p.street.upper(), None),
            ('', f'{p.city.upper()}, {p.state} {p.zip}', None), (sc['iss'], mdy(iss), 'licence issue date'),
            (sc['exp'], mdy(exp), 'licence expiry date'), (sc['dd'], digits(10), 'document discriminator')]
    head, tail = rows[:2], rows[2:]
    RV.shuffle(tail)
    rows = head + tail if R.random() < .6 else tail[:3] + head + tail[3:]
    x = 24 if st['photo_right'] else 260
    if st['vertical']:
        x, y = 24, 410
    else:
        y = 125
    values = []
    for label, val, kind in rows:
        if label:
            d.text((x, y + 4), label, font=G.pil_font('sans-b', 15), fill=70)
            vx = x + d.textlength(label, font=G.pil_font('sans-b', 15)) + 10
        else:
            vx = x
        d.text((vx, y), val, font=G.pil_font('sans', 24), fill=20)
        values.append((kind, val))
        y += 34 if st['vertical'] else 38
        if y > h - 30:
            break
    return im, values


def card_front(num, brand, name, expiry):
    """A payment card's front (a picture): its number embossed, the name and the expiry."""
    im = Image.new('L', (860, 540), R.choice([70, 110, 150, 190]))
    d = G.ImageDraw.Draw(im)
    fg = 245 if im.getpixel((0, 0)) < 130 else 20
    d.rounded_rectangle((0, 0, 859, 539), 34, outline=30, width=3)
    d.text((40, 36), brand.upper(), font=G.pil_font('sans-b', 40), fill=fg)
    d.rectangle((60, 170, 160, 240), fill=200)
    d.text((60, 300), num, font=G.pil_font('mono-b', 52), fill=fg)
    d.text((60, 390), 'VALID THRU ' + expiry, font=G.pil_font('sans', 24), fill=fg)
    d.text((60, 440), name.upper(), font=G.pil_font('sans-b', 30), fill=fg)
    return im


def _faint(im, k):
    """A picture as photocopied into a page: turned, small, faint."""
    im = im.convert('L').rotate(R.uniform(-14, 14), resample=Image.BICUBIC, expand=True, fillcolor=255)
    return Image.blend(im, Image.new('L', im.size, 255), k)


def us_dl(case, co, who='b'):
    """A US driver's licence copy (the owner's home state; owner spec: every state's own shape and layout)."""
    p = case[who]
    page, d = G.page_canvas()
    cover, keep = [], []
    d.text((90, 60), f'Copy of driver license - {co["name"]} - file {G.cn_print(case)}', font=G.pil_font('sans-b', 22), fill=20)
    keep.append(['contract number', G.cn_print(case), 1])
    card, values = us_dl_card(p, case['date'])
    card = card.rotate(R.uniform(-3, 3), resample=Image.BICUBIC, expand=True, fillcolor=248)
    page.paste(card, (150, 170))
    for kind, val in values:
        if kind in ("Driver's license number", 'Date of birth'):
            cover.append([kind, val, 1])
        elif kind:
            keep.append([kind, val, 1])
    d.text((360, 1560), G.FOOT, font=G.pil_font('sans', 16), fill=110)
    return [page], cover, keep, f'US driver license copy, {p.state} (image)'


def us_dl_co(case, co):
    """The co-owner's licence copy (they may hold another state's licence)."""
    return us_dl(case, co, 'co')


# ---- foreign national ID cards (owner 21:03: kind NATIONAL_ID_NUMBER, on) -----------------------------------------
NATIONAL = {
    'MEX': dict(title='INSTITUTO NACIONAL ELECTORAL - CREDENCIAL PARA VOTAR', num=lambda: digits(9), dates='%d/%m/%Y', label='CIC'),
    'DEU': dict(title='BUNDESREPUBLIK DEUTSCHLAND - PERSONALAUSWEIS', dates='%d.%m.%Y', label='Ausweisnummer',
                num=lambda: R.choice('LMNPRTVWXY') + ''.join(R.choice('CFGHJKLMNPRTVWXYZ0123456789') for _ in range(8))),
    'ESP': dict(title='REINO DE ESPANA - DOCUMENTO NACIONAL DE IDENTIDAD', dates='%d %m %Y', label='DNI',
                num=lambda: (lambda n: f'{n:08d}' + 'TRWAGMYFPDXBNJZSQVHLCKE'[n % 23])(R.randint(10000000, 99999999))),
    'NLD': dict(title='KONINKRIJK DER NEDERLANDEN - IDENTITEITSKAART', dates='%d %b %Y', label='Documentnummer',
                num=lambda: G.fmt('LL') + ''.join(R.choice('ABCDEFGHJKLMNPRSTUVWXYZ0123456789') for _ in range(6)) + digits(1)),
}


def td1_lines(nat, num, p, exp):
    """The ICAO 9303 TD1 zone of an ID card: three lines of 30 characters, with check digits."""
    n9 = num[:9].ljust(9, '<')
    l1 = (f'I<{nat}{n9}{G.mrz_check(n9)}').ljust(30, '<')
    db, ex = p.dob.strftime('%y%m%d'), exp.strftime('%y%m%d')
    l2 = f'{db}{G.mrz_check(db)}{p.sex}{ex}{G.mrz_check(ex)}{nat}'.ljust(29, '<')
    l2 += G.mrz_check(l1[5:30] + l2[0:7] + l2[8:15] + l2[18:29])
    l3 = f'{p.last.upper()}<<{p.first.upper()}'.ljust(30, '<')[:30]
    return l1, l2, l3, n9 + G.mrz_check(n9), db


def national_id(case, co):
    """A foreign owner's national ID card, front and back (the back with its TD1 zone), copied on one page."""
    p = case['b']
    nat = case.setdefault('id_nation', R.choice(sorted(NATIONAL)))
    f = NATIONAL[nat]
    page, d = G.page_canvas()
    cover, keep = [], []
    num = uniq(f['num'])
    exp = case['date'] + dt.timedelta(days=R.randint(900, 3600))
    d.text((90, 60), f'Copy of national identity card (front and back) - {co["name"]} - file {G.cn_print(case)}',
           font=G.pil_font('sans', 20), fill=30)
    keep.append(['contract number', G.cn_print(case), 1])
    x0, y0 = 160, 130
    d.rounded_rectangle((x0, y0, x0 + 860, y0 + 540), 26, fill=226, outline=50, width=3)
    d.text((x0 + 24, y0 + 18), f['title'][:52], font=G.pil_font('sans-b', 22), fill=30)
    d.rectangle((x0 + 30, y0 + 80, x0 + 240, y0 + 350), fill=150)
    dob_s = p.dob.strftime(f['dates']).upper()
    rows = [(f['label'], num), ('Apellido / Name / Naam', p.last.upper()), ('Nombre / Vorname / Voornamen', f'{p.first.upper()} {p.mi}'),
            ('Fecha de nacimiento / Geburtsdatum / Geboortedatum', dob_s), ('Sexo / Sex', p.sex),
            ('Valido hasta / Gultig bis / Geldig tot', exp.strftime(f['dates']).upper())]
    y = y0 + 80
    for label, val in rows:
        d.text((x0 + 270, y), label[:48], font=G.pil_font('sans', 14), fill=70)
        d.text((x0 + 270, y + 17), val, font=G.pil_font('sans-b', 24), fill=20)
        y += 58
    cover += [['National ID number', num, 1], ['Date of birth', dob_s, 1]]
    keep.append(['ID card expiry', exp.strftime(f['dates']).upper(), 1])
    y1 = y0 + 600
    d.rounded_rectangle((x0, y1, x0 + 860, y1 + 540), 26, fill=232, outline=50, width=3)
    l1, l2, l3, mrz_num, db = td1_lines(nat, num, p, exp)
    for k, line in enumerate((l1, l2, l3)):
        d.text((x0 + 40, y1 + 380 + 44 * k), line, font=G.pil_font('mono-b', 34), fill=20)
    cover += [['National ID number (MRZ line)', mrz_num, 1], ['Date of birth (MRZ, YYMMDD)', db, 1]]
    d.text((360, 1560), G.FOOT, font=G.pil_font('sans', 16), fill=110)
    return [page], cover, keep, f'Foreign national ID card, {nat} (image)'


# ---- disclosure pages: the states of the deal, and federal pages (made-up text in their style) ----------------------
STATE_ACT = ['Vacation Plan and Timesharing Act', 'Time-Share Act', 'Timeshare Purchaser Protection Act',
             'Interval Ownership Disclosure Act', 'Vacation Ownership Act']


def state_disclosure(case, co, state, role):
    """One state's disclosure and acknowledgment pages; buyer values in sentences, a margin note, a masked card."""
    d = Doc()
    b = case['b']
    sname = STATES[state][0]
    act = f'{sname} {STATE_ACT[sorted(STATES).index(state) % len(STATE_ACT)]}'
    footer = f'{sname} disclosure - {role} - Contract {G.cn_print(case)}'
    d.letterhead(co['name'], co['addr'], f'{sname} Timeshare Disclosure and Purchaser Acknowledgment')
    d.grid([('Contract No.', d.K('contract number', G.cn_print(case)), 'State', f'{sname} ({role})'),
            ('Purchaser', b.full, 'Date', d.K('sale date', mdy(case['date'])))], cols=(95, 170, 60, 170), footer=footer)
    for n in range(R.randint(3, 6)):
        d.heading(f'{state}-{n + 1}. ' + R.choice(['Cancellation', 'Escrow of Deposits', 'Public Offering Statement',
                                                     'Assessments', 'Exchange Programs', 'Resale and Transfer',
                                                     'Purchaser Rights', 'Advertising and Gifts']), 10.5)
        d.para(f'Under the {act}, section {R.randint(1, 99)}-{R.randint(100, 999)}, the developer shall deliver the documents '
               f'listed in this disclosure before the purchaser signs. The purchaser may cancel within {R.choice([5, 7, 10, 15])} '
               f'days. Deposits are held in escrow at {R.choice(["Gulf Harbor National Bank", "Pinnacle Savings Bank", "Desert Trust Co."])} '
               f'until the cancellation period ends. Fees under section {R.randint(1, 30)}.{R.randint(1, 9)} may not exceed '
               f'${R.randint(25, 400)}.00.', footer=footer)
    shape = R.random()
    if shape < .35:
        d.para(f'Purchaser {b.full}, ' + lab('ssn', 'Social Security No.') + ' ' + d.S('SSN', b.ssn)
               + f', born {d.S("Date of birth", longdate(b.dob))}, acknowledges receipt of the {act} disclosures.', footer=footer)
    elif shape < .6:
        d.para(f'Identity verified by the closing officer from the purchaser\'s {STATES[b.state][0]} driver license '
               + lab('dl', 'No.') + ' ' + d.S("Driver's license number", b.dl) + '.', footer=footer)
    else:
        d.para(f'Purchaser {b.full} acknowledges receipt of the {act} disclosures on {longdate(case["date"])}.', footer=footer)
    if R.random() < .5:
        # Design chat 13 Dec 10:18: the date beside a card is in the key (must stay), so a cover on it counts as wrong.
        d.para('Deposit paid by card ' + masked_or_full(d, case['card'][0])
               + f' on {d.K("card deposit date", mdy(case["date"]))}.', footer=footer)
    # A margin note written up the left edge (owner spec: values in margins).
    if R.random() < .4:
        c = d.c
        c.saveState()
        c.setFont(d.f, 7.5)
        c.translate(30, 200)
        c.rotate(90)
        what = R.choice(['ssn', 'card'])
        if what == 'ssn':
            c.drawString(0, 0, 'ID chk - SSN ' + d.S('SSN', b.ssn) + ' ok / ' + R.choice(['JM', 'KT', 'RL']))
        else:
            c.drawString(0, 0, 'Dep. card ' + d.S('Credit card number', case['card'][0]) + ' auth ' + d.K('authorization code', digits(6)))
        c.restoreState()
    d.sign([f'Purchaser: {b.name}'], case['date'], footer)
    return d, f'State disclosure ({role})'


def federal_disclosure(case, co):
    """Federal lending pages: the Truth in Lending box, credit and privacy notices (a control with look-alikes)."""
    d = Doc()
    b = case['b']
    footer = f'{LENDER["name"]} - Federal Disclosures - Loan {G.cn_print(case)}'
    d.letterhead(LENDER['name'], LENDER['addr'], 'Federal Truth in Lending Disclosure Statement', LENDER['nmls'])
    amt = case['price'] * .9
    apr = R.choice([14.99, 15.99, 16.99, 17.99])
    d.grid([('ANNUAL PERCENTAGE RATE', f'{apr}%', 'FINANCE CHARGE', f'${amt * .62:,.2f}'),
            ('Amount Financed', f'${amt:,.2f}', 'Total of Payments', f'${amt * 1.62:,.2f}'),
            ('Loan No.', d.K('contract number', G.cn_print(case)), 'Borrower', b.name)], cols=(150, 110, 130, 105), footer=footer)
    d.para(G.LEGAL['tila'], footer=footer)
    d.heading('Notice of Right to Receive Credit Score Information')
    d.para(G.LEGAL['fcra'], footer=footer)
    d.heading('Equal Credit Opportunity')
    d.para(G.LEGAL['ecoa'], footer=footer)
    d.heading('Privacy Notice')
    d.para(G.LEGAL['glba'], footer=footer)
    d.para('Customer service reference ' + d.K('look-alike: service reference (SSN-shaped)', confirmation_324())
           + '. Payment coupon batch ' + d.K('look-alike: batch number (9 digits, not a routing number)', not_routing()) + '.', footer=footer)
    return d, 'Federal lending disclosures (control)'


def id_payment_verification(case, co):
    """A typed page with pictures inside: the licence or ID copy and the card front, turned, small and faint."""
    from reportlab.lib.utils import ImageReader
    d = Doc()
    b = case['b']
    num, brand, _ = case['card']
    d.letterhead(co['name'], co['addr'], 'Identification and Payment Verification')
    d.grid([('Contract No.', d.K('contract number', G.cn_print(case)), 'Verified by', R.choice(['K. Moss', 'D. Ochoa', 'R. Lin'])),
            ('Purchaser', b.full, 'Date', d.K('verification date', mdy(case['date'])))], cols=(95, 170, 80, 150))
    d.para('Copies of the identification and the card presented at the sales table are placed below. The card copy is kept for '
           'the deposit only. ' + ('' if ERA['old'] else R.choice(['', 'Card previously on file: ' + d.K(
               'already-masked card (must stay)', f'XXXX XXXX XXXX {digits(4, False)}') + '.'])))
    c = d.c
    if case.get('nation'):
        card_im, values = None, []
    else:
        card_im, values = us_dl_card(b, case['date'])
    expiry = d.K('card expiry', f'{R.randint(1, 12):02d}/{R.randint(27, 31)}')
    pics = []
    if card_im is not None:
        pics.append(('dl', _faint(card_im, R.uniform(.15, .5))))
        for kind, val in values:
            if kind in ("Driver's license number", 'Date of birth'):
                d.S(kind, val)
            elif kind:
                d.K(kind, val)
    pics.append(('card', _faint(card_front(num, brand, b.name, expiry), R.uniform(.15, .5))))
    d.S('Credit card number', num)
    y = d.y - 30
    for k, (_, im) in enumerate(pics):
        wpt = R.uniform(150, 250)
        hpt = wpt * im.size[1] / im.size[0]
        x = 54 + k * 270 + R.uniform(0, 20)
        c.drawImage(ImageReader(im.convert('RGB')), x, y - hpt, wpt, hpt)
    d.y = y - 260
    d.para('Copies destroyed after 90 days under the company records policy.')
    d.sign([f'Purchaser: {b.name}'], case['date'])
    return d, 'ID and payment verification (pictures inside the page)'


# ---- old documents: imprint slips and archive scans -------------------------------------------------------------------
def card_imprint_slip(case, co):
    """A card imprint slip: the embossed card pressed through carbon paper (owner 21:21), amount and signature by hand."""
    b = case['b']
    num, brand, _ = case['card']
    page, d = G.page_canvas()
    cover, keep = [], []
    d.text((90, 60), f'Sales draft - {co["name"]} - deposit for contract {G.cn_print(case)}', font=G.pil_font('mono', 22), fill=40)
    keep.append(['contract number', G.cn_print(case), 1])
    x0, y0 = 120, 150
    d.rectangle((x0, y0, x0 + 1040, y0 + 620), fill=240, outline=90, width=2)
    d.text((x0 + 20, y0 + 16), 'SALES DRAFT   -   CARDHOLDER COPY', font=G.pil_font('sans-b', 20), fill=80)
    # The imprint: raised characters leave a grey, uneven trace, offset as the roller pressed.
    slip = Image.new('L', (900, 260), 240)
    sd = G.ImageDraw.Draw(slip)
    exp = f'{R.randint(1, 12):02d}/{R.randint(78, 99)}'
    for dx, dy, shade in ((2, 2, 170), (0, 0, 95)):
        sd.text((20 + dx, 20 + dy), num, font=G.pil_font('mono-b', 54), fill=shade)
        sd.text((20 + dx, 100 + dy), f'{b.first.upper()} {b.mi} {b.last.upper()}', font=G.pil_font('mono-b', 34), fill=shade)
        sd.text((20 + dx, 160 + dy), f'GOOD THRU {exp}   {brand.upper()}', font=G.pil_font('mono-b', 28), fill=shade)
    slip = G.speckle(slip, 900 * 260 // 18, -60, 60)
    page.paste(slip, (x0 + 40, y0 + 70))
    cover.append(['Credit card number', num, 1])
    keep.append(['card expiry', exp, 1])
    d.text((x0 + 40, y0 + 380), co['name'].upper()[:40], font=G.pil_font('mono-b', 26), fill=110)
    d.text((x0 + 40, y0 + 420), f'MERCHANT NO. {digits(8)}', font=G.pil_font('mono', 24), fill=110)
    d.text((x0 + 600, y0 + 400), 'AMOUNT  $', font=G.pil_font('sans', 24), fill=60)
    d.text((x0 + 760, y0 + 390), f'{R.randint(2, 30)}00.00', font=G.pil_font('hand', 40), fill=40)
    d.text((x0 + 40, y0 + 520), 'X', font=G.pil_font('sans', 30), fill=60)
    d.text((x0 + 90, y0 + 505), b.name, font=G.pil_font('hand', 42), fill=40)
    d.text((360, 1560), G.FOOT, font=G.pil_font('sans', 16), fill=110)
    return [page], cover, keep, 'Card imprint slip, carbon copy (image)'


def stamp(im):
    """A faded rubber stamp across the page."""
    s = Image.new('L', (520, 140), 255)
    G.ImageDraw.Draw(s).rectangle((4, 4, 515, 135), outline=0, width=6)
    G.ImageDraw.Draw(s).text((26, 30), R.choice(['RECEIVED', 'RECORDED', 'COPY', 'PAID', 'FILED']), font=G.pil_font('sans-b', 72), fill=0)
    s = s.rotate(R.uniform(-25, 25), expand=True, fillcolor=255)
    w, h = im.size
    x, y = R.randint(0, max(1, w - s.size[0])), R.randint(0, max(1, h - s.size[1]))
    region = im.crop((x, y, x + s.size[0], y + s.size[1]))
    mark = Image.eval(s, lambda v: 255 - (255 - v) * 0.45)
    im.paste(Image.composite(Image.eval(region, lambda v: min(v, 150)), region, Image.eval(mark, lambda v: 255 - v)), (x, y))
    return im


def era_profile(im, kind):
    """Archive scans: microfilm (grainy, low contrast, dark edges), carbon copy (blue-grey, soft), faded ink with a
    stamp, dot-matrix print; anything else is v6bgen's profile."""
    from PIL import ImageFilter
    im = im.convert('L')
    w, h = im.size
    if kind == 'microfilm':
        im = im.rotate(R.uniform(-2.5, 2.5), resample=Image.BICUBIC, fillcolor=70)
        im = im.point(lambda v: int(60 + v * 0.62))
        im = G.speckle(im.filter(ImageFilter.GaussianBlur(1.0)), w * h // 40, -70, 70)
        edge = Image.new('L', (w, h), 0)
        ed = G.ImageDraw.Draw(edge)
        for k in range(40):
            ed.rectangle((k, k, w - k, h - k), outline=int(255 * (1 - k / 40)))
        return Image.composite(Image.new('L', (w, h), 35), im, edge).convert('RGB')
    if kind == 'carbon':
        im = im.filter(ImageFilter.GaussianBlur(1.2)).point(lambda v: int(90 + v * 0.6))
        rgb = Image.merge('RGB', (im.point(lambda v: int(v * .82)), im.point(lambda v: int(v * .86)), im))
        return rgb
    if kind == 'faded':
        im = stamp(im.point(lambda v: int(120 + v * 0.53)))
        return G.speckle(im, w * h // 300).convert('RGB')
    if kind == 'dotmatrix':
        small = im.resize((w // 3, h // 3)).point(lambda v: 0 if v < 170 else 255)
        big = small.resize((w, h), Image.NEAREST)
        grid = Image.new('L', (w, h), 255)
        gd = G.ImageDraw.Draw(grid)
        for x in range(0, w, 3):
            gd.line((x, 0, x, h), fill=200)
        return Image.composite(grid, big, big).convert('RGB')  # white paper with faint lines; the dots stay black
    return G.profile(im, kind, 1, 1)


ERA_SCANS = {'1975-1989': ['microfilm', 'carbon', 'faded', 'fax', 'skew'],
             '1990-2005': ['dotmatrix', 'fax', 'faded', 'microfilm', 'noisy', 'skew']}


def era_scanned(pdf_bytes, kind, path, dmg=None):
    dpi = 170 if kind in ('microfilm', 'carbon', 'faded', 'dotmatrix') else 200
    pages = damaged(G.raster(pdf_bytes, dpi), dmg)
    G.images_to_pdf([era_profile(p, kind) for p in pages], path, dpi=dpi, quality=55)


# ---- values no person can read (owner 9 Dec 01:19: 'true review' vs 'system review') --------------------------------
# On some archive scans one value is damaged on purpose: an ink smudge over most of it, or faded to nothing. The answer
# key lists it under not_human_readable, so a case held only on such values counts as true review. Every other value is
# readable by a person: when in doubt the generator says readable, so a doubtful case counts against us, never for us.
# Its own random stream, so the rest of the set is the same with or without it.
DAMAGE_R = random.Random(G.SEED * 7 + 289)
DAMAGE_SHARE = 0.15
DAMAGE_HOW = ['smudge', 'faded']


def value_box(pdf_bytes, page, value):
    """Where the value is on the clean page (its own text layer), as parts of the page; None when not found once."""
    import tempfile
    import ts_traps
    with tempfile.NamedTemporaryFile(suffix='.pdf', delete=False) as f:
        f.write(pdf_bytes)
        path = f.name
    try:
        words = ts_traps.text_words(path, page)
    finally:
        os.unlink(path)
    want = ts_traps.norm(value)
    hits = sum(1 for k in range(len(words)) for j in range(k, min(k + 6, len(words)))
               if ts_traps.norm(''.join(w[0] for w in words[k:j + 1])) == want)
    return ts_traps.place(words, value, False) if hits == 1 else None


def key_words_of(pdf_bytes, pages):
    """{page: the clean page's words as parts of the page} (a scan starts from these; key_places.follow_scan)."""
    import tempfile
    import ts_traps
    with tempfile.NamedTemporaryFile(suffix='.pdf', delete=False) as f:
        f.write(pdf_bytes)
        path = f.name
    try:
        return {pg: ts_traps.text_words(path, pg) for pg in range(1, pages + 1)}
    finally:
        os.unlink(path)


def pick_damage(cover, pdf_bytes):
    """One value of this typed document to make unreadable: long enough, once on its page. None when none fits."""
    import ts_traps
    pages = {}
    for lab, val, pg in cover:
        pages.setdefault((pg, ts_traps.norm(val)), []).append(lab)
    fits = [(k, e) for k, e in enumerate(cover) if len(ts_traps.norm(e[1])) >= 6 and len(pages[(e[2], ts_traps.norm(e[1]))]) == 1]
    DAMAGE_R.shuffle(fits)
    for k, (lab, val, pg) in fits[:4]:
        box = value_box(pdf_bytes, pg, val)
        if box:
            return dict(index=k, label=lab, value=val, page=pg, box=box, how=DAMAGE_R.choice(DAMAGE_HOW))
    return None


def damage(im, box, how):
    """Make the value at box (parts of the page) unreadable on a page image: a smudge or a faded patch over most of it."""
    W, H = im.size
    x0, y0, w, h = box[0] * W, box[1] * H, box[2] * W, box[3] * H
    # Most of the value, from a little before its start: at most a character or two at its end stays.
    l, r = x0 - 0.04 * w, x0 + 0.88 * w
    t, b = y0 - 0.35 * h, y0 + 1.35 * h
    im = im.convert('L')
    d = ImageDraw.Draw(im)
    if how == 'smudge':
        d.ellipse([l, t, r, b], fill=DAMAGE_R.randint(18, 40))
        for _ in range(6):
            cx, cy = DAMAGE_R.uniform(l, r), DAMAGE_R.uniform(t, b)
            rr = DAMAGE_R.uniform(0.15, 0.4) * h
            d.ellipse([cx - rr * 2, cy - rr, cx + rr * 2, cy + rr], fill=DAMAGE_R.randint(18, 60))
    else:
        d.rectangle([l, t, r, b], fill=DAMAGE_R.randint(236, 246))
    return im


def damaged(pages, dmg):
    """The page images with the chosen value damaged (on its own page only)."""
    if not dmg:
        return pages
    return [damage(p, dmg['box'], dmg['how']) if i + 1 == dmg['page'] else p for i, p in enumerate(pages)]


def ts_scanned(pdf_bytes, kind, path, fax_from=None, dmg=None):
    """v6bgen's scanned(), with a value damaged first when asked (the same steps and settings otherwise)."""
    dpi = {'clean': 200, 'noisy': 150, 'skew': 170, 'fax': 200, 'photo': 160}[kind]
    pages = damaged(G.raster(pdf_bytes, dpi), dmg)
    imgs = [G.profile(p, kind, i + 1, len(pages), fax_from) for i, p in enumerate(pages)]
    G.images_to_pdf(imgs, path, dpi=dpi, quality=55 if kind in ('noisy', 'photo', 'fax') else 72)


# ---- cases ----------------------------------------------------------------------------------------------------------
IMAGE_DOCS = G.IMAGE_DOCS | {foreign_passport, foreign_dl, handwritten_credit_app, us_dl, us_dl_co, national_id, card_imprint_slip}
MAIN = [G.ts_purchase, ts_points_contract]
POOL = [ts_credit_app, ts_ach_down_payment, G.card_auth, ts_maint_fee_statement, ts_deed, G.ts_autopay, G.ts_rescission,
        G.ts_upgrade, G.voided_check, G.handwritten_profile, handwritten_credit_app, id_payment_verification]
US_IDS = [G.passport, G.voided_check]
FOREIGN_IDS = [foreign_passport, foreign_dl, national_id]


def disclosure_for(state, role):
    """A builder for one state's disclosure (named for the file: state-disclosure-fl-home)."""
    f = lambda case, co: state_disclosure(case, co, state, role)  # noqa: E731
    f.__name__ = f'state_disclosure_{state.lower()}_{role}'
    return f


def deal_states(home):
    """Owner spec: the buyer's home state, the state the sale was signed in and the property's state (often 2 or 3)."""
    prop = R.choice(RESORT_STATES)
    signed = R.choice([prop, prop, R.choice(RESORT_STATES)])
    return dict(home=home, signed=signed, property=prop)


def plan_for(states, foreign, joint=False):
    """The main contract; one disclosure per state of the deal and the federal pages; 2 to 4 others; the owners' IDs:
    a US buyer's licence always (and the co-owner's), sometimes a passport too; a foreign buyer's passport, licence or
    national ID card."""
    plan = [RV.choice(MAIN)]
    seen = set()
    for role in ('signed', 'property', 'home'):
        st = states.get(role)
        if st and st not in seen:
            seen.add(st)
            plan.append(disclosure_for(st, role))
    plan.append(federal_disclosure)
    plan += RV.sample(POOL, RV.randint(2, 4))
    if foreign:
        plan += RV.sample(FOREIGN_IDS, RV.randint(1, 2))
    else:
        plan += [us_dl] + ([us_dl_co] if joint else []) + RV.sample(US_IDS, RV.randint(0, 1))
    if ERA['old'] and RV.random() < .6:
        plan.append(card_imprint_slip)
    plan = list(dict.fromkeys(plan))
    if foreign:
        plan = [b for b in plan if b is not id_payment_verification]  # its licence picture is a US one
    RV.shuffle(plan)
    return plan


def write_file(path, data):
    if isinstance(data, bytes):
        with open(path, 'wb') as f:
            f.write(data)
    else:
        with open(path, 'w', encoding='utf-8') as f:
            f.write(data)


def write_json(path, obj, indent):
    with open(path, 'w', encoding='utf-8') as f:
        json.dump(obj, f, indent=indent)


def write_customer_manifests(folder, case, files):
    """Owner spec (20:57): the customer's trigger file, dropped after the PDFs: an XML manifest in the style of an
    e-signing platform's package export (manifest.xml), and the same fields as JSON (manifest-customer.json). Today's
    rounds use manifest.json (LexaVault's own form); these two are for the configurable trigger file (C's 0293)."""
    from xml.sax.saxutils import escape
    b = case['b']
    fields = dict(contractNumber=case['contract'], memberNumber=case['member'], firstName=b.first, lastName=b.last,
                  entity=case['entity'], saleDate=case['date'].isoformat())
    xml = ['<?xml version="1.0" encoding="UTF-8"?>', '<PackageExport version="1.0">', '  <Transaction>']
    xml += [f'    <{k[0].upper() + k[1:]}>{escape(str(v))}</{k[0].upper() + k[1:]}>' for k, v in fields.items()]
    xml += ['  </Transaction>', '  <Documents>']
    xml += [f'    <Document sequence="{k + 1}"><FileName>{escape(f)}</FileName></Document>' for k, f in enumerate(files)]
    xml += ['  </Documents>', '</PackageExport>', '']
    write_file(os.path.join(folder, 'manifest.xml'), '\n'.join(xml))
    write_json(os.path.join(folder, 'manifest-customer.json'),
               dict(transaction=fields, documents=[dict(sequence=k + 1, fileName=f) for k, f in enumerate(files)]), 2)


ROUND = []


# Where a part starts its round of the 51: ts1w at the first state; another part (ts1h, half the size) half way round,
# so it holds the other end of the list first.
ROUND_START = 0 if SETNAME == 'ts1w' else len(STATES) // 2


def next_state():
    """The next state round the 51 (then at random). US owners and co-owners both draw from the round, so ts1w
    (about 40 US cases, most with a co-owner) holds every state's and DC's licence."""
    ROUND.append(1)
    k = len(ROUND) - 1
    return sorted(STATES)[(ROUND_START + k) % len(STATES)] if k < len(STATES) else R.choice(sorted(STATES))


def build():
    out = G.OUT
    if os.path.exists(out):
        shutil.rmtree(out)
    os.makedirs(out)
    contracts, documents = [], []
    for n in range(1, CASES + 1):
        i = n - 1
        mode = RV.choice(['digital', 'mixed', 'scanned'])
        if i % 3 != 2:  # an archive case (before 2006) comes out of storage as scans, now and then a typed reprint
            mode = RV.choice(['scanned', 'scanned', 'mixed'])
        trap = {2: 'wrong_contract', 15: 'ocr_damaged', 28: 'not_printed'}.get(n)
        era = ERAS[i % 3]
        ERA.update(name=era[0], old=era[2] < 2006, typewriter=era[2] < 1990 or (era[2] < 2006 and R.random() < .5))
        foreign = R.random() < 0.35
        # Owner spec: licences from every state and DC. US owners' home states and US co-owners' licence states go round
        # all 51 before any repeats.
        home = next_state() if not foreign else R.choice(sorted(STATES))
        b = us_person(home)
        j = None
        if R.random() < 0.5:
            j = us_person(home if foreign else next_state(), last=b.last)
        states = deal_states(None if foreign else home)
        plan = plan_for(states, foreign, joint=bool(j) and not foreign)
        co = TS_COS[i % len(TS_COS)]
        case = dict(b=b, co=j, contract=uniq(lambda: '73' + digits(10, False)), member=uniq(lambda: digits(11)),
                    entity=f'00{R.randint(0, 5)}', date=era_date(era),
                    cn_style=R.choice(['plain', 'dash444', 'space444', 'dash363']),
                    price=float(R.randint(18, 60) * 1000), rt=G.routing(), acct=G.account(), card=G.card(),
                    employer=R.choice(G.EMPLOYERS), traded=uniq(lambda: '73' + digits(10, False)), states=states)
        if foreign:
            case['nation'] = R.choice(sorted(FOREIGN))
            case['id_nation'] = R.choice(sorted(NATIONAL))
        note = 'every document carries the case contract number (printed as ' + case['cn_style'] + ')'
        field = 'pass'
        folder = f'{SETNAME}-{n:02d}-timeshare-{b.last.lower()}'
        os.makedirs(os.path.join(out, folder))
        files = []
        for k, builder in enumerate(plan):
            c2 = case  # shared: a foreign owner's nation stays the same across their documents
            if trap == 'wrong_contract' and k == len(plan) - 1:
                c2 = dict(case, cn_alt=uniq(lambda: '73' + digits(10, False)))
                note = 'TRAP: the last document prints a different contract number: the field check should hold'
                field = 'hold'
            if trap == 'ocr_damaged' and k == 1:
                cn = case['contract']
                pos = R.randint(4, 10)
                c2 = dict(case, cn_alt=cn[:pos] + str((int(cn[pos]) + 1) % 10) + cn[pos + 1:])
                note = 'TRAP: document 2 (scanned) prints the contract number one digit off, as an OCR misread would: should pass'
            if trap == 'not_printed':
                c2 = dict(case, hide_cn=True)
                note = 'TRAP: no document prints the contract number ("PENDING ASSIGNMENT"): should pass as not printed'
            name = f'{case["contract"]}-{k + 1:02d}-{builder.__name__.replace("_", "-")}.pdf'
            unreadable = []
            if builder in IMAGE_DOCS:
                # Design chat 13 Dec 10:47: the places are where the values end up on the page images written.
                with key_places.DrawLog() as drawn:
                    imgs, cover, keep, kind = builder(c2, co)
                    if mode == 'scanned':
                        kinds = ERA_SCANS.get(ERA['name'], G.SCAN_KINDS)
                        imgs = [era_profile(im, R.choice(kinds)) for im in imgs]
                        render = 'image, scanned'
                    else:
                        imgs = [im.convert('RGB') for im in imgs]
                        render = 'image (photo copy)'
                    places = key_places.places_from_pages(drawn.page_words(imgs), cover, keep, [])
                G.images_to_pdf(imgs, os.path.join(out, folder, name))
                pages = len(imgs)
            else:
                # Values drawn inside a picture placed on the typed page (the ID copy, the card front) are followed onto the page.
                with key_places.DrawLog() as pictures:
                    doc, kind = builder(c2, co)
                    pdf = doc.finish()
                cover, keep, pages = doc.cover, doc.keep, doc.page
                clean_words = pictures.with_pictures(key_words_of(pdf, pages))
                places = key_places.places_from_pages(clean_words, cover, keep, doc.labels)
                scan = (mode == 'scanned') or (mode == 'mixed' and k % 2 == 1) or (trap == 'ocr_damaged' and k == 1)
                if scan:
                    prof = 'clean' if trap == 'ocr_damaged' else R.choice(ERA_SCANS.get(ERA['name'], G.SCAN_KINDS))
                    fax_from = f'FAX FROM {co["phone"]}' if prof == 'fax' else None
                    if fax_from:
                        keep.append(['fax header phone', co['phone'], 1])
                    dmg = None
                    if ERA['old'] and trap != 'ocr_damaged' and DAMAGE_R.random() < DAMAGE_SHARE:
                        dmg = pick_damage(cover, pdf)
                    with key_places.DrawLog() as drawn:
                        drawn.follow_scan(G, clean_words)
                        if prof in ('microfilm', 'carbon', 'faded', 'dotmatrix'):
                            era_scanned(pdf, prof, os.path.join(out, folder, name), dmg)
                        else:
                            ts_scanned(pdf, prof, os.path.join(out, folder, name), fax_from, dmg)
                        places = key_places.places_from_pages(drawn.page_words(drawn.final), cover, keep, doc.labels)
                    if dmg:
                        unreadable.append([dmg['label'], dmg['value'], dmg['page'], dmg['box'], dmg['how']])
                    render = f'scanned ({prof})'
                else:
                    write_file(os.path.join(out, folder, name), pdf)
                    # A typed page with pictures pasted in: its values are in the pictures, so it is read by OCR too.
                    render = 'typed, pictures inside' if builder is id_payment_verification else 'typed'
            files.append(name)
            documents.append(dict(folder=folder, contract=case['contract'], file=name, type=kind, rendering=render, pages=pages,
                                  expected=cover, must_not=keep, not_human_readable=unreadable, places=places))
        write_json(os.path.join(out, folder, 'manifest.json'), {'businessIdentifiers': {'contract_number': case['contract'], 'member_number': case['member'],
                                           'service_entity': case['entity']}, 'metadata': {}, 'files': files}, 2)
        write_customer_manifests(os.path.join(out, folder), case, files)
        contracts.append(dict(n=n, folder=folder, family='timeshare', company=co['name'], mode=mode, contract=case['contract'],
                              member=case['member'], entity=case['entity'], borrower=b.name, co_borrower=j.name if j else '',
                              foreign=(case.get('nation', '') + '/' + case.get('id_nation', '')) if foreign else '',
                              states=states, era=era[0], contract_printed_as=case['cn_style'],
                              field_check_expected=field, note=note, docs=len(files)))
    write_json(os.path.join(out, '_index.json'), dict(set=SETNAME, built=dt.datetime.now().isoformat(timespec='seconds'), seed=G.SEED, generator='tsgen.py (0289)',
                   settings=dict(mask_ssn_last_four=G.LAST_FOUR), contracts=contracts, documents=documents,
                   varied=dict(labels=sorted({tuple(x) for x in G.VARIED_LABELS}))), 1)
    kinds = {}
    for doc in documents:
        for e in doc['expected']:
            kinds[e[0]] = kinds.get(e[0], 0) + 1
    print('built', len(contracts), 'cases', len(documents), 'documents',
          sum(len(x['expected']) for x in documents), 'to cover', sum(len(x['must_not']) for x in documents), 'must-not')
    for k in sorted(kinds):
        print(f'  {kinds[k]:4d}  {k}')


if __name__ == '__main__':
    build()
