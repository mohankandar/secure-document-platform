"""Task 0321, financial pack: a credit card statement. Before 2006 the full card number is printed (covered); from
2006 only its last four (stays). The payment due date, a 16-digit rewards number that fails the card check and the
issuer's phone stay."""
from pagekit import page, done, Doc, R, head, kept_date, not_card, card_or_masked, footer, case_ref, money, around


@page('card-statement', kinds=['Credit card number'],
      must_not=['already-masked card (must stay)', 'payment due date', 'statement date', 'rewards number (fails the card check)', 'phone'])
def make(case):
    co = case['cos']['card']
    b = case['b']
    order = case['order']
    num = case['card'][0]
    d = Doc()
    head(d, co, 'Credit Card Statement')
    d.grid([('Cardholder', b.full, 'Account', card_or_masked(d, num)),
            ('Statement date', kept_date(d, 'statement', case['date'], order),
             'Payment due', kept_date(d, 'payment due', around(case['date'], 21, 28), order)),
            ('New balance', money(40, 9000), 'Minimum payment', money(25, 300)),
            ('Rewards member no.', not_card(d), '', '')], cols=(110, 170, 100, 160))
    d.heading('Transactions')
    rows = [('Date', 'Merchant', 'Amount')]
    for _ in range(R.randint(5, 9)):
        rows.append((kept_date(d, 'transaction', around(case['date'], -29, 0), order),
                     R.choice(['GROCERY OUTLET #214', 'SHELL OIL 5741', 'AMAZON MKTPLACE', 'CITY UTILITIES', 'PHARMACY 0832']),
                     money(4, 480)))
    d.grid(rows, cols=(110, 290, 120), size=8.4)
    case_ref(d, case)
    return done(d, footer(co, case), 'card statement')
