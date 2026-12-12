"""Task 0321, financial pack: the customer's own wire instructions for a loan disbursement (their routing and account
numbers, covered). An intermediary bank is named by its routing number alone (stays), and the Fed reference stays."""
from pagekit import page, done, Doc, R, head, kept_date, footer, case_ref, money, routing_alone, digits


@page('wire-instructions', kinds=['Bank routing number', 'Bank account number'],
      must_not=['routing number alone (no account)', 'wire date', 'Fed reference (IMAD)', 'phone'])
def make(case):
    co = case['cos']['lender']
    b = case['b']
    order = case['order']
    d = Doc()
    head(d, co, R.choice(['Disbursement Wire Instructions', 'Borrower Wire Instructions']))
    d.grid([('Beneficiary', b.full, 'Wire date', kept_date(d, 'wire', case['date'], order)),
            ('Receiving bank ABA', d.S('Bank routing number', case['rt']),
             'Beneficiary account', d.S('Bank account number', case['acct'])),
            ('Intermediary bank ABA', routing_alone(d), 'Amount', money(5000, 90000)),
            ('Fed reference (IMAD)', d.K('Fed reference (IMAD)', f'{case["date"]:%Y%m%d}' + 'QMGFT' + digits(3, False) + digits(6, False)),
             '', '')], cols=(130, 150, 120, 140))
    d.para('Verify these instructions by phone with your loan officer before any wire is sent. We will never change wire '
           'instructions by email.')
    case_ref(d, case)
    return done(d, footer(co, case), 'wire instructions')
