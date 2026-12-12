"""Task 0321, financial pack: the identity documents a loan file holds, drawn by tsgen.py and v6bgen.py (reused, not
copied): a US driver's licence, a US passport and a voided check for a US customer; a foreign passport, licence or
national ID card for a foreign one; a card imprint slip before 2006."""
from pagekit import page, G, T

US = dict(us_only=True)


@page('drivers-license', kinds=["Driver's license number", 'Date of birth'], must_not=['issue date', 'expiry date'],
      image=True, identity=True, weight=2, **US)
def drivers_license(case):
    return T.us_dl(case, case['cos']['bank'])


@page('us-passport', kinds=['Passport number', 'Passport number (MRZ line)', 'Date of birth', 'Date of birth (MRZ, YYMMDD)'],
      must_not=['issue date', 'expiry date'], image=True, identity=True, weight=2, **US)
def us_passport(case):
    return G.passport(case, case['cos']['bank'])


@page('voided-check', kinds=['Bank routing number', 'Bank account number'], must_not=['check number'], image=True, **US)
def voided_check(case):
    return G.voided_check(case, case['cos']['bank'])


@page('foreign-passport', kinds=['Passport number', 'Passport number (MRZ line)', 'Date of birth', 'Date of birth (MRZ, YYMMDD)'],
      must_not=['issue date', 'expiry date'], image=True, identity=True, foreign_only=True, weight=2)
def foreign_passport(case):
    return T.foreign_passport(case, case['cos']['bank'])


@page('foreign-license', kinds=["Driver's license number", 'Date of birth'], must_not=['issue date', 'expiry date'],
      image=True, identity=True, foreign_only=True)
def foreign_license(case):
    return T.foreign_dl(case, case['cos']['bank'])


@page('national-id', kinds=['National ID number', 'National ID number (MRZ line)', 'Date of birth', 'Date of birth (MRZ, YYMMDD)'],
      must_not=['issue date', 'expiry date'], image=True, identity=True, foreign_only=True)
def national_id(case):
    return T.national_id(case, case['cos']['bank'])


@page('card-imprint-slip', kinds=['Credit card number'], must_not=['card expiry', 'sale date'], image=True,
      eras=['1975-1989', '1990-2005'])
def card_imprint_slip(case):
    return T.card_imprint_slip(case, case['cos']['card'])
