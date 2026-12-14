"""Task 0321, financial pack: a W-2-like wage statement. The employee's SSN and the employer's EIN are covered; the
control number, the employee id and the state employer number stay."""
from pagekit import page, done, Doc, R, ref, footer, case_ref, money, digits


@page('w2-like', kinds=['SSN', 'EIN'], must_not=['control number', 'employee id', 'state employer number', 'tax year'])
def make(case):
    co = case['cos']['employer']
    b = case['b']
    d = Doc()
    d.text(f'Form W-2 (sample layout)   Wage and Tax Statement   {d.K("tax year", str(case["date"].year))}', 11.5, bold=True, gap=22)
    d.grid([("a Employee's SSN", d.S('SSN', b.ssn), 'b Employer ID number (EIN)', d.S('EIN', case['ein'])),
            ('c Employer', co['name'], 'd Control number', d.K('control number', digits(R.choice([5, 6, 7]), False))),
            ('e Employee', b.full, 'Employee ID', ref(d, 'employee id', 'E#####')),
            ('1 Wages, tips', money(21000, 150000), '2 Federal tax withheld', money(1500, 26000)),
            ('15 State', b.state, "Employer's state ID", d.K('state employer number', digits(8, False)))],
           cols=(120, 150, 150, 120))
    case_ref(d, case)
    return done(d, footer(co, case), 'w2')
