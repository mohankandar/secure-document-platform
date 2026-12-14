"""Task 0321, financial pack: a promissory note for a home loan. Nothing on it is covered: the loan number, the MIN
(18 digits), the property address, the dates and the money all stay (a page that only tests 'covered nothing')."""
from pagekit import page, done, Doc, R, head, kept_date, ref, footer, case_ref, money, digits
import datetime as dt


@page('mortgage-note', kinds=[], must_not=['loan number', 'MIN (18 digits)', 'note date', 'first payment date', 'NMLS id'])
def make(case):
    co = case['cos']['lender']
    b, j = case['b'], case['co']
    order = case['order']
    d = Doc()
    head(d, co, 'NOTE')
    first = (case['date'].replace(day=1) + dt.timedelta(days=62)).replace(day=1)
    d.grid([('Loan number', ref(d, 'loan', '##########'), 'MIN', d.K('MIN (18 digits)', '1' + digits(17, False))),
            ('Date', kept_date(d, 'note', case['date'], order), 'Lender NMLS', d.K('NMLS id', co['nmls']))],
           cols=(90, 170, 90, 190))
    d.text(f'Property address: {case["prop"]}', 9.5, gap=18)
    principal = money(90000, 640000)
    d.para(f'1. BORROWER\'S PROMISE TO PAY. In return for a loan that I have received, I promise to pay U.S. {principal} '
           f'(this amount is called "Principal"), plus interest, to the order of the Lender. The Lender is {co["name"]}.')
    d.para(f'2. INTEREST. Interest will be charged on unpaid principal until the full amount of Principal has been paid. '
           f'I will pay interest at a yearly rate of {R.randint(3, 8)}.{R.randint(0, 9)}{R.choice("05")}%.')
    d.para(f'3. PAYMENTS. I will make my monthly payment on the first day of each month beginning on '
           f'{kept_date(d, "first payment", first, order)}. My monthly payment will be in the amount of U.S. {money(600, 4200)}.')
    d.para('4. BORROWER\'S RIGHT TO PREPAY. I have the right to make payments of Principal at any time before they are due.')
    d.sign([b.full] + ([j.full] if j else []), case['date'])
    case_ref(d, case)
    return done(d, footer(co, case), 'mortgage note')
