"""Task 0321, financial pack: the first page of a recorded deed of trust. Parcel (APN), recording and instrument
numbers and the recording date stay; before 2006 some counties still printed the borrower's SSN on the cover sheet
(covered)."""
from pagekit import page, done, Doc, R, ERA, head, kept_date, ref, footer, case_ref, digits


@page('deed-of-trust', kinds=['SSN'], must_not=['parcel number', 'instrument number', 'recording date', 'book and page', 'loan number'])
def make(case):
    co = case['cos']['lender']
    b = case['b']
    order = case['order']
    d = Doc()
    d.text('RECORDING REQUESTED BY AND WHEN RECORDED MAIL TO:', 8.5, bold=True)
    d.text(co['name'], 8.5)
    d.text(co['addr'], 8.5, gap=16)
    d.grid([('Instrument no.', d.K('instrument number', f'{case["date"].year}-{digits(7, False)}'),
             'Recorded', kept_date(d, 'recording', case['date'], order)),
            ('APN / Parcel', d.K('parcel number', f'{digits(3, False)}-{digits(3, False)}-{digits(3, False)}'),
             'Book / Page', d.K('book and page', f'{R.randint(1000, 9999)} / {R.randint(1, 999)}'))], cols=(100, 170, 80, 190))
    if ERA['old']:
        d.text(f'Grantor SSN: {d.S("SSN", b.ssn)}', 9, gap=16)
    d.text('DEED OF TRUST', 14, bold=True, center=True, gap=22)
    d.para(f'THIS DEED OF TRUST is made on the date above. The grantor is {b.full} ("Borrower"). The trustee is '
           f'{R.choice(["Blue Heron Title & Escrow Co.", "First Line Title Services"])} ("Trustee"). The beneficiary is '
           f'{co["name"]} ("Lender"). Borrower owes Lender the principal sum stated in the Note, with interest.')
    d.para(f'Borrower irrevocably grants and conveys to Trustee, in trust, with power of sale, the property located at '
           f'{case["prop"]}, together with all improvements now or hereafter erected on the property.')
    d.text(f'Loan No. {ref(d, "loan", "##########")}', 9)
    case_ref(d, case)
    return done(d, footer(co, case), 'deed of trust')
