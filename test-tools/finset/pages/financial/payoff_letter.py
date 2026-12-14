"""Task 0321, financial pack: a loan payoff statement. The borrower's own account (for the refund of any overpayment)
is covered; the loan number, the good-through date, the per-diem and the lender's bank routing number printed alone
(where wires go; no account on that line) stay."""
from pagekit import page, done, Doc, R, head, kept_date, ref, footer, case_ref, money, around, routing_alone


@page('payoff-letter', kinds=['Bank account number'],
      must_not=['loan number', 'good-through date', 'routing number alone (no account)', 'phone'])
def make(case):
    co = case['cos']['lender']
    b = case['b']
    order = case['order']
    d = Doc()
    head(d, co, R.choice(['Payoff Statement', 'Loan Payoff Quote']))
    d.text(f'{b.full}', 9.5)
    d.text(b.street, 9.5)
    d.text(f'{b.city}, {b.state} {b.zip}', 9.5, gap=20)
    d.grid([('Loan number', ref(d, 'loan', '##########'), 'Good through', kept_date(d, 'good-through', around(case['date'], 10, 30), order)),
            ('Unpaid principal', money(20000, 300000), 'Per diem', money(4, 60))], cols=(110, 150, 100, 180))
    d.para(f'Funds must be received by wire or certified check. Wires: our bank\'s ABA number is '
           f'{routing_alone(d)}; call us at the number above for the account and reference to use.')
    d.para('Any overpayment will be refunded by direct deposit to the account on file ending as shown below unless you '
           f'tell us otherwise: account {d.S("Bank account number", case["acct"])}.')
    case_ref(d, case)
    return done(d, footer(co, case), 'payoff letter')
