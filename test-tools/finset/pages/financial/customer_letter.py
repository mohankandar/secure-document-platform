"""Task 0321, financial pack: a customer's own letter, typed or written, with the numbers inside sentences and with no
form labels: "my social is ...", "I was born on ...", "please debit account ... at routing ...". The look-alikes are in
sentences too: an order number, a phone, a confirmation shaped like an SSN, a date that is not a birth date."""
from pagekit import page, done, Doc, R, birth, kept_date, ssn_shaped, ref, phone, footer, case_ref, around


@page('customer-letter', kinds=['SSN', 'Date of birth', 'Bank account number', 'Bank routing number'],
      must_not=['letter date', 'order number', 'phone', 'confirmation (SSN-shaped)', 'payment date'])
def make(case):
    co = case['cos']['bank']
    b = case['b']
    order = case['order']
    d = Doc(style=('serif', 'serif-b') if R.random() < .5 else None)
    d.text(b.full, 10)
    d.text(b.street, 10)
    d.text(f'{b.city}, {b.state} {b.zip}', 10, gap=16)
    d.text(kept_date(d, 'letter', case['date'], order), 10, gap=20)
    d.text(f'{co["name"]}', 10)
    d.text(co['addr'], 10, gap=20)
    d.text('Dear Sir or Madam,', 10, gap=18)
    ssn = b.ssn if R.random() < .6 else b.ssn.replace('-', ' ')
    d.para(f'I am writing about my order {ref(d, "order", "#######")} and the payment I made on '
           f'{kept_date(d, "payment", around(case["date"], -40, -5), order)}. Your agent gave me confirmation '
           f'{ssn_shaped(d, "confirmation")} but the payment still shows as missing.', size=10)
    d.para(f'To identify me, my social is {d.S("SSN", ssn)} and I was born on {birth(d, b, order)}. Please take the '
           f'payment from my checking account {d.S("Bank account number", case["acct"])} at routing number '
           f'{d.S("Bank routing number", case["rt"])} instead of the card.', size=10)
    d.para(f'You can reach me at {phone(d)} any weekday after 5 pm. Thank you for your help.', size=10)
    d.text('Sincerely,', 10, gap=30)
    d.text(b.full, 10)
    case_ref(d, case)
    return done(d, footer(co, case), 'customer letter')
