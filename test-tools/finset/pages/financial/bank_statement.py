"""Task 0321, financial pack: a monthly checking statement. The account number is printed in full (covered); the
statement dates, check numbers, a 9-digit transaction reference and the bank's phone stay."""
from pagekit import page, done, Doc, R, head, kept_date, nine_digit, ref, around, date_order, money, footer, case_ref
import datetime as dt


@page('bank-statement', kinds=['Bank account number'],
      must_not=['statement date', 'phone', 'check number', 'transaction reference (9 digits)', 'member number'])
def make(case):
    co = case['cos']['bank']
    b = case['b']
    order = case['order']
    d = Doc()
    head(d, co, R.choice(['Statement of Account', 'Checking Account Statement', 'Monthly Statement']))
    end = case['date']
    start = end - dt.timedelta(days=30)
    d.grid([('Account holder', b.full, 'Statement period',
             f'{kept_date(d, "statement start", start, order)} - {kept_date(d, "statement end", end, order)}'),
            (R.choice(['Account number', 'Account No.', 'Acct #']), d.S('Bank account number', case['acct']),
             'Member number', ref(d, 'member', '#########'))], cols=(110, 170, 100, 160))
    d.text(b.street, 9)
    d.text(f'{b.city}, {b.state} {b.zip}', 9, gap=20)
    d.heading('Account activity')
    rows = [('Date', 'Description', 'Amount', 'Reference')]
    for _ in range(R.randint(6, 10)):
        when = around(end, -29, 0)
        kind = R.choice(['check', 'deposit', 'card', 'transfer'])
        if kind == 'check':
            desc = f'Check {d.K("check number", str(R.randint(1001, 4999)))}'
        else:
            desc = {'deposit': 'Payroll deposit ' + case['employer'][:22], 'card': 'Card purchase', 'transfer': 'Online transfer'}[kind]
        rows.append((kept_date(d, 'transaction', when, order), desc, money(12, 2400), nine_digit(d, 'transaction reference')))
    d.grid(rows, cols=(90, 230, 90, 130), size=8.4)
    d.para('Questions about your statement? Call us at the number above. Please examine your statement promptly and '
           'report any error within 60 days.')
    case_ref(d, case)
    return done(d, footer(co, case), 'bank statement')
