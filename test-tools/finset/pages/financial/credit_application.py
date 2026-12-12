"""Task 0321, financial pack: a store or card credit application, often filled in by hand at the counter. SSN, birth
date and income go on it; the member and order numbers, phones and an SSN-shaped reference stay."""
from pagekit import page, done, Doc, R, head, birth, kept_date, ssn_shaped, ref, phone, footer, case_ref, money, not_card


@page('credit-application', kinds=['SSN', 'Date of birth', 'Credit score'],
      must_not=['application date', 'phone', 'order number', 'promotion code', 'reference (SSN-shaped)',
                'rewards number (fails the card check)'])
def make(case):
    co = case['cos']['card']
    b = case['b']
    order = case['order']
    d = Doc()
    head(d, co, R.choice(['Credit Card Application', 'Instant Credit Application', 'Account Application']))
    d.grid([('Promotion code', ref(d, 'promotion code', 'LLL-####'), 'Store order no.', ref(d, 'order', '#######-##')),
            ('Reference', ssn_shaped(d, 'reference'), 'Date', kept_date(d, 'application', case['date'], order))],
           cols=(100, 160, 100, 180))
    d.heading('About you')
    d.grid([('First name', b.first, 'Last name', b.last),
            (R.choice(['Social Security Number', 'SSN']), d.S('SSN', b.ssn), 'Birth date', birth(d, b, order)),
            ('Mobile', phone(d), 'Email', d.K('email', b.email)),
            ('Annual income', money(24000, 160000), 'Housing', R.choice(['Own', 'Rent', 'Other'])),
            ('Store rewards no.', not_card(d), 'Pre-screen score', d.S('Credit score', str(b.score)))],
           cols=(120, 150, 90, 180))
    d.para('Rates and terms: the Annual Percentage Rate for purchases is a variable rate between 19.99% and 29.99%, based '
           'on your creditworthiness. Minimum interest charge $2.00. See the enclosed card agreement.')
    d.sign([b.full], case['date'])
    case_ref(d, case)
    return done(d, footer(co, case), 'credit application')
