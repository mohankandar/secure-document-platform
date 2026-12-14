"""Task 0321, financial pack: a one-time or recurring card payment authorisation. The customer writes the full card
number and its security code (both covered); the expiry date, the amount and the invoice number stay."""
from pagekit import page, done, Doc, R, head, kept_date, ref, footer, case_ref, money, around, digits
import datetime as dt


@page('card-authorization', kinds=['Credit card number', 'CVV'],
      must_not=['card expiry', 'invoice number', 'authorization date', 'phone'], weight=2)
def make(case):
    co = case['cos']['lender']
    b = case['b']
    order = case['order']
    num, brand, cvv_len = case['card']
    d = Doc()
    head(d, co, R.choice(['Credit Card Payment Authorization', 'Card Authorization Form', 'Recurring Card Payment Form']))
    exp = dt.date(case['date'].year + R.randint(1, 4), R.randint(1, 12), 1)
    d.grid([('Cardholder', b.full, 'Card type', brand),
            (R.choice(['Card number', 'Card No.', 'Account number on card']), d.S('Credit card number', num),
             R.choice(['CVV', 'Security code', 'CVC']), d.S('CVV', digits(cvv_len, False))),
            ('Expiration', d.K('card expiry', exp.strftime('%m/%y')), 'Invoice no.', ref(d, 'invoice', 'INV-######')),
            ('Amount', money(50, 900), 'Date', kept_date(d, 'authorization', around(case['date'], -5, 5), order))],
           cols=(100, 190, 100, 150))
    d.para(f'I authorize {co["name"]} to charge the card above for the amount shown. I understand that this '
           'authorization remains in effect until I cancel it in writing.')
    d.sign([b.full], case['date'])
    case_ref(d, case)
    return done(d, footer(co, case), 'card authorization')

