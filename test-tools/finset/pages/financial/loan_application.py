"""Task 0321, financial pack: a personal or auto loan application. SSN, birth date, licence number and the stated
credit score are covered; the loan number, the application date, phones and an SSN-shaped application reference stay."""
from pagekit import page, done, Doc, R, head, birth, kept_date, ssn_shaped, ref, phone, footer, case_ref, money


@page('loan-application', kinds=['SSN', 'Date of birth', "Driver's license number", 'Credit score'],
      must_not=['loan number', 'application date', 'phone', 'application reference (SSN-shaped)'])
def make(case):
    co = case['cos']['bank']
    b, j = case['b'], case['co']
    order = case['order']
    d = Doc()
    head(d, co, R.choice(['Consumer Loan Application', 'Application for Credit', 'Personal Loan Application']))
    d.grid([('Loan number', ref(d, 'loan', 'L-########'), 'Application date', kept_date(d, 'application', case['date'], order)),
            ('Application ref.', ssn_shaped(d, 'application reference'), 'Amount requested', money(3000, 40000))],
           cols=(110, 150, 110, 170))
    for who, p in (('Applicant', b), ('Co-applicant', j)):
        if not p:
            continue
        d.heading(who)
        d.grid([('Name', p.full, R.choice(['SSN', 'Social Security No.', 'Soc. Sec. #']), d.S('SSN', p.ssn)),
                ('Date of birth', birth(d, p, order), "Driver's license", d.S("Driver's license number", p.dl)),
                ('Home phone', phone(d), 'Address', p.street)], cols=(90, 170, 100, 180))
    d.heading('Employment and credit')
    d.grid([('Employer', case['employer'], 'Employer phone', phone(d, 'employer phone')),
            ('Monthly income', money(2500, 11000), 'Credit score (bureau)', d.S('Credit score', str(b.score)))],
           cols=(90, 200, 120, 130))
    d.para('By signing below you certify that the information on this application is true and complete and you authorize '
           f'{co["name"]} to obtain a consumer credit report and to verify your employment and income.')
    d.sign([b.full] + ([j.full] if j else []), case['date'])
    case_ref(d, case)
    return done(d, footer(co, case), 'loan application')
