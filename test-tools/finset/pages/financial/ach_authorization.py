"""Task 0321, financial pack: an ACH debit authorisation. The customer's routing and account numbers are covered; the
company ID, the first debit date, a 9-digit batch number and the amount stay."""
from pagekit import page, done, Doc, R, head, kept_date, nine_digit, footer, case_ref, money, around, digits


@page('ach-authorization', kinds=['Bank routing number', 'Bank account number'],
      must_not=['company ID', 'first debit date', 'batch number (9 digits)', 'phone'])
def make(case):
    co = case['cos']['lender']
    b = case['b']
    order = case['order']
    d = Doc()
    head(d, co, R.choice(['Authorization Agreement for Automatic Payments (ACH Debits)', 'ACH Debit Authorization',
                          'Automatic Payment Enrollment']))
    d.grid([('Account holder', b.full, 'Account type', R.choice(['Checking', 'Savings'])),
            (R.choice(['Routing number', 'ABA routing no.', 'Bank routing #']), d.S('Bank routing number', case['rt']),
             R.choice(['Account number', 'Acct. no.']), d.S('Bank account number', case['acct'])),
            ('Company ID', d.K('company ID', '1' + digits(9, False)), 'Batch no.', nine_digit(d, 'batch number')),
            ('First debit', kept_date(d, 'first debit', around(case['date'], 10, 40), order), 'Amount', money(80, 1500))],
           cols=(100, 170, 90, 180))
    d.para(f'I authorize {co["name"]} and its bank to debit my account above each month, and if necessary to credit it '
           'to correct an erroneous debit. This authority remains in force until I notify the company in writing at '
           'least three business days before the next debit.')
    d.sign([b.full], case['date'])
    case_ref(d, case)
    return done(d, footer(co, case), 'ach authorization')
