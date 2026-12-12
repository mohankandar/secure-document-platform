"""Task 0321, financial pack: the first page of a tri-merge credit report a lender pulls. The applicant's SSN, birth
date and the three bureau scores are covered; the report number, the order date, the creditors' account numbers shown
masked and the bureau phone numbers stay."""
from pagekit import page, done, Doc, R, birth, kept_date, ref, footer, case_ref, digits


@page('credit-report-summary', kinds=['SSN', 'Date of birth', 'Credit score'],
      must_not=['report number', 'order date', 'masked account', 'phone'])
def make(case):
    co = case['cos']['lender']
    b = case['b']
    order = case['order']
    d = Doc(style=('mono', 'mono-b') if R.random() < .5 else None)
    d.text('MERGED INFILE CREDIT REPORT', 13, bold=True, center=True, gap=20)
    d.grid([('Report no.', ref(d, 'report', 'CR########'), 'Ordered', kept_date(d, 'order', case['date'], order)),
            ('Requested by', co['name'], 'Loan officer', R.choice(['D. Whitfield', 'M. Ruiz', 'H. Park']))], cols=(90, 180, 90, 180))
    d.grid([('Applicant', b.full, 'SSN', d.S('SSN', b.ssn)),
            ('Date of birth', birth(d, b, order), 'Address', b.street)], cols=(90, 180, 70, 200))
    d.heading('Scores')
    rows = [('Bureau', 'Model', 'Score', 'Phone')]
    for bureau in ('Bureau A', 'Bureau B', 'Bureau C'):
        score = str(max(300, min(850, b.score + R.randint(-25, 25))))
        rows.append((bureau, R.choice(['FICO 2', 'FICO 4', 'FICO 5']), d.S('Credit score', score), d.K('phone', '1-800-555-0' + digits(3, False))))
    d.grid(rows, cols=(120, 120, 90, 160))
    d.heading('Tradelines (summary)')
    rows = [('Creditor', 'Account', 'Balance')]
    for cr in R.sample(['AUTO FINANCE CO', 'STORE CARD', 'STUDENT LOAN SVC', 'BANK CARD'], 3):
        rows.append((cr, d.K('masked account', 'XXXXXX' + digits(4, False)), f'${R.randint(100, 30000):,}'))
    d.grid(rows, cols=(200, 160, 120))
    case_ref(d, case)
    return done(d, footer(co, case), 'credit report summary')
