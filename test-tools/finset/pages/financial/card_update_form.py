"""Task 0321, financial pack: a form to update the card on file for a recurring payment. The new card's full number and
security code are covered; its expiry, the old card's last four, a rewards number that fails the card check and the
customer number stay."""
from pagekit import page, done, Doc, R, head, kept_date, ref, not_card, footer, case_ref, digits
import datetime as dt


@page('card-update-form', kinds=['Credit card number', 'CVV'],
      must_not=['card expiry', 'already-masked card (must stay)', 'rewards number (fails the card check)', 'customer number',
                'form date'])
def make(case):
    co = case['cos']['card']
    b = case['b']
    num, brand, cvv_len = case['card']
    d = Doc()
    head(d, co, R.choice(['Update Your Card on File', 'Payment Card Change Form']))
    exp = dt.date(case['date'].year + R.randint(1, 5), R.randint(1, 12), 1)
    d.grid([('Customer no.', ref(d, 'customer', '########'), 'Date', kept_date(d, 'form', case['date'], case['order'])),
            ('Old card', d.K('already-masked card (must stay)', 'ending ' + digits(4, False)), 'Rewards no.', not_card(d)),
            ('New card number', d.S('Credit card number', num), 'Card type', brand),
            ('Expires', d.K('card expiry', exp.strftime('%m/%Y')), 'Security code', d.S('CVV', digits(cvv_len, False)))],
           cols=(100, 190, 90, 160))
    d.para('Your new card will be used for every payment due after we receive this form. Keep a copy for your records.')
    d.sign([b.full], case['date'])
    case_ref(d, case)
    return done(d, footer(co, case), 'card update form')
