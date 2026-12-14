"""Task 0321, financial pack: a W-9-like request for a taxpayer number. A person gives an SSN, a business an EIN (both
covered); the account numbers box holds a business reference, and the date stays."""
from pagekit import page, done, Doc, R, kept_date, ref, footer, case_ref, G


@page('w9-like', kinds=['SSN', 'EIN'], must_not=['signature date', 'vendor number', 'requester address'])
def make(case):
    co = case['cos']['bank']
    b = case['b']
    order = case['order']
    d = Doc()
    d.text('Form W-9 (sample layout)   Request for Taxpayer Identification Number and Certification', 11, bold=True, gap=20)
    business = R.random() < .35
    d.grid([('1 Name', b.full, '2 Business name', f'{b.last} Consulting LLC' if business else ''),
            ('3 Tax classification', 'LLC' if business else 'Individual/sole proprietor', '5 Address', b.street),
            ('6 City, state, ZIP', f'{b.city}, {b.state} {b.zip}', '7 Account number(s)', ref(d, 'vendor', 'V-######'))],
           cols=(110, 170, 110, 150))
    d.heading('Part I  Taxpayer Identification Number (TIN)')
    if business:
        d.text(f'Employer identification number:  {d.S("EIN", case["ein"])}', 10, gap=18)
    else:
        d.text(f'Social security number:  {d.S("SSN", b.ssn)}', 10, gap=18)
    d.heading('Part II  Certification')
    d.para('Under penalties of perjury, I certify that the number shown on this form is my correct taxpayer identification '
           'number and that I am not subject to backup withholding.')
    d.text(f'Requester: {d.K("requester address", co["name"] + ", " + co["addr"])}', 8.5)
    d.sign([b.full], case['date'])
    case_ref(d, case)
    return done(d, footer(co, case), 'w9')
