"""Task 0321, financial pack: a printed email thread between a customer and a loan officer. Header dates follow the
sender (a foreign sender writes day-first); the body has the customer's SSN and account number in sentences (covered)
and the card's last four, a ticket number and a 9-digit claim number (stay)."""
from pagekit import page, done, Doc, R, kept_date, ref, nine_digit, footer, case_ref, date_order, around


@page('email-printout', kinds=['SSN', 'Bank account number'],
      must_not=['sent date', 'ticket number', 'claim number (9 digits)', 'already-masked card (must stay)', 'email'])
def make(case):
    co = case['cos']['lender']
    b = case['b']
    officer = R.choice(['Dana Whitfield', 'Marco Ruiz', 'Helen Park', 'Sam Okafor'])
    mine = date_order(day_first=bool(case.get('nation')))
    theirs = case['order']
    d = Doc(style=('sans', 'sans-b'))
    when = case['date']
    email = d.K('email', b.email)
    for k, (who, frm, order) in enumerate([(b.full, email, mine), (officer, 'loans@example.com', theirs), (b.full, email, mine)]):
        d.text(f'From: {who} <{frm}>', 9, bold=True)
        d.text(f'Sent: {kept_date(d, "sent", around(when, k, k + 1), order)} {R.randint(8, 18)}:{R.randint(0, 59):02d}', 9)
        d.text(f'Subject: RE: Ticket {ref(d, "ticket", "TKT-######")}', 9, gap=16)
        if k == 0:
            d.para(f'Hi, I still have not received the refund. The claim number you gave me was {nine_digit(d, "claim number")}. '
                   f'My SSN is {d.S("SSN", b.ssn)} if you need it to find me.', size=9.5)
        elif k == 1:
            d.para('Thank you. I found your file. To which account should we send the refund? We have the card ending '
                   f'{d.K("already-masked card (must stay)", case["card"][0].replace(" ", "")[-4:])} on file.', size=9.5)
        else:
            d.para(f'Please send it to my savings account, number {d.S("Bank account number", case["acct"])}. Thanks!', size=9.5)
        d.y -= 10
    case_ref(d, case)
    return done(d, footer(co, case), 'email printout')
