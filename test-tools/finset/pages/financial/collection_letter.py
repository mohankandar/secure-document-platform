"""Task 0321, financial pack: a debt collector's letter. The account is a card account shown by its last four (stays);
the collector's file number is SSN-shaped (stays); the amounts, dates and phone stay. Nothing is covered unless the
letter quotes the debtor's full SSN for identification (older letters did; covered)."""
from pagekit import page, done, Doc, R, ERA, head, kept_date, ssn_shaped, footer, case_ref, money, around, routing_alone


@page('collection-letter', kinds=['SSN'],
      must_not=['file number (SSN-shaped)', 'letter date', 'dispute deadline date', 'already-masked card (must stay)', 'phone',
                'routing number alone (no account)'])
def make(case):
    co = case['cos']['collector']
    b = case['b']
    order = case['order']
    d = Doc()
    head(d, co, R.choice(['Notice of Debt', 'Validation Notice', 'Collection Notice']))
    d.text(kept_date(d, 'letter', case['date'], order), 9.5, gap=16)
    d.text(b.full, 9.5)
    d.text(b.street, 9.5)
    d.text(f'{b.city}, {b.state} {b.zip}', 9.5, gap=18)
    last4 = case['card'][0].replace(' ', '')[-4:]
    d.grid([('Our file number', ssn_shaped(d, 'file number'), 'Original creditor', case['cos']['card']['name']),
            ('Account', d.K('already-masked card (must stay)', f'ending in {last4}'), 'Balance due', money(300, 12000))],
           cols=(110, 150, 110, 170))
    if ERA['old'] and R.random() < .6:
        d.para(f'Our records identify you by Social Security number {d.S("SSN", b.ssn)}. If this is not you, call us.')
    d.para(f'Unless you dispute the validity of this debt, or any portion of it, by '
           f'{kept_date(d, "dispute deadline", around(case["date"], 30, 35), order)}, we will assume it is valid. This '
           'communication is from a debt collector. This is an attempt to collect a debt and any information obtained '
           'will be used for that purpose.')
    d.para(f'To pay by wire, ask your bank to send funds to our bank, ABA {routing_alone(d)}, quoting our file number; '
           'call us first for the account to use.')
    case_ref(d, case)
    return done(d, footer(co, case), 'collection letter')
