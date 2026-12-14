"""Task 0321, financial pack: a 1099-INT-like interest statement. The payer's EIN and the recipient's SSN are covered;
from 2006 the recipient's number is often shown as its last four (stays). The recipient's reference and the year stay."""
from pagekit import page, done, Doc, R, ERA, ref, footer, case_ref, money, masked_ssn


@page('1099-like', kinds=['EIN', 'SSN'], must_not=['recipient reference', 'tax year', 'masked SSN (last four, unlabelled)'], weight=2)
def make(case):
    co = case['cos']['bank']
    b = case['b']
    d = Doc()
    year = case['date'].year
    d.text(f'Form 1099-INT (sample layout)   Interest Income   {d.K("tax year", str(year))}', 11.5, bold=True, gap=22)
    shown = masked_ssn(d) if (not ERA['old'] and R.random() < .5) else d.S('SSN', b.ssn)
    d.grid([("PAYER'S name", co['name'], "PAYER'S TIN", d.S('EIN', case['ein'])),
            ("RECIPIENT'S name", b.full, "RECIPIENT'S TIN", shown),
            ('Street address', b.street, 'Recipient ID', ref(d, 'recipient reference', 'R########')),
            ('1 Interest income', money(3, 2400), '4 Federal income tax withheld', '$0.00')], cols=(110, 170, 120, 140))
    d.para('This is important tax information and is being furnished to the IRS. If you are required to file a return, a '
           'negligence penalty or other sanction may be imposed on you if this income is taxable and the IRS determines '
           'that it has not been reported.')
    case_ref(d, case)
    return done(d, footer(co, case), '1099')
