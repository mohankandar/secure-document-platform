"""Design chat 13 Dec 20:04 (0382, the owner's card spec LV-ARCH-003 v1.1, A 20:05): made-up card pages with their
key, as the set card1 (owner-run --set card1):
  - a labelled card number with one wrong digit (fails the Luhn check): still a card, covered;
  - a labelled card number with an unknown prefix (passes Luhn): covered;
  - a labelled card number split by a stray mark ("dddd dddddd: ddddd", as OCR read ts1w-13's margin): covered;
  - a "Ref" number that passes Luhn, with an unknown prefix: kept (an unlabelled known-prefix number stays covered, so
    the reference uses a prefix no card network has).
Every value is made up and seeded; pages and key go into the test pages folder, never into the repository. Runs in the
same throwaway container as dob_pages.py:  python3 -B /tools/never-again/pages/card_pages.py /out/watched-drops-card1
"""
import json, os, random, sys
from dob_pages import BOLD, DPI, F, Page

UNKNOWN = ['80', '81', '83', '87', '88', '89', '90', '91', '93', '96', '98', '99']  # no card network uses these


def luhn_digit(body):
    total = 0
    for i, ch in enumerate(reversed(body)):
        d = int(ch) * 2 if i % 2 == 0 else int(ch)
        total += d - 9 if d > 9 else d
    return str((10 - total % 10) % 10)


def card(r, prefix, length):
    body = prefix + ''.join(str(r.randrange(10)) for _ in range(length - len(prefix) - 1))
    return body + luhn_digit(body)


def group(n, sizes=(4, 4, 4, 4)):
    out, at = [], 0
    for s in sizes:
        out.append(n[at:at + s])
        at += s
    return ' '.join(x for x in out if x)


def main(out):
    os.makedirs(out, exist_ok=True)
    r = random.Random(20261214)
    documents, contracts = [], []
    specs = [
        ('Linnea', 'Okafor-Brandt', [
            ('01-card-authorization', 'CREDIT CARD AUTHORIZATION', 'wrong-digit'),
            ('02-payment-form', 'PAYMENT FORM', 'unknown-prefix')]),
        ('Bartholomew', 'Iwasaki', [
            ('01-down-payment', 'DOWN PAYMENT RECEIPT', 'split'),
            ('02-reservation-receipt', 'RESERVATION RECEIPT', 'ref')]),
    ]
    for n, (first, last, pages) in enumerate(specs, 1):
        contract = f'{r.randrange(700, 800)}{r.randrange(100000000, 999999999)}'
        folder = f'card1-{n:02d}-timeshare-{last.lower()}'
        os.makedirs(os.path.join(out, folder), exist_ok=True)
        files = []
        for name, title, what in pages:
            p = Page()
            p.line(title, F(BOLD, 44), 110)
            p.field('Cardholder', f'{first} {last}', 'name', keep=True)
            if what == 'wrong-digit':
                good = card(r, r.choice(['4', '51', '55']), 16)
                bad = good[:-1] + str((int(good[-1]) + r.randrange(1, 10)) % 10)  # one digit off: Luhn fails
                p.field('Card number', group(bad), 'Credit card number')
            elif what == 'unknown-prefix':
                p.field('Card number', group(card(r, r.choice(UNKNOWN), 16)), 'Credit card number')
            elif what == 'split':
                amex = card(r, r.choice(['34', '37']), 15)
                value = group(amex, (4, 6, 5))
                p.field('Card number', value, 'Credit card number', shown=f'{amex[:4]} {amex[4:10]}: {amex[10:]}')
            else:
                p.field('Amount', f'${r.randrange(100, 999)}.00', 'amount', keep=True)
                p.field('Ref', card(r, r.choice(UNKNOWN), 16), 'reference number (passes Luhn, unknown prefix)', keep=True)
            file = f'{contract}-{name}.pdf'
            p.im.convert('RGB').save(os.path.join(out, folder, file), resolution=DPI)
            files.append(file)
            documents.append(dict(folder=folder, contract=contract, file=file, type=name.split('-', 1)[1].replace('-', ' '),
                                  rendering='scanned (clean)', pages=1, expected=p.cover, must_not=p.keep,
                                  not_human_readable=[], hard_for_ocr=[], places=p.places))
        with open(os.path.join(out, folder, 'manifest.json'), 'w') as f:
            json.dump({'businessIdentifiers': {'contract_number': contract, 'member_number': str(r.randrange(10 ** 10, 10 ** 11)),
                                               'service_entity': '000'}, 'metadata': {}, 'files': files}, f, indent=2)
        contracts.append(dict(n=n, folder=folder, contract=contract, field_check_expected='pass'))
    with open(os.path.join(out, '_index.json'), 'w') as f:
        json.dump(dict(set='watched-drops-card1', built='13 Dec 2026', seed=20261214, generator='test-tools/never-again/pages/card_pages.py',
                       settings={'mask_ssn_last_four': True}, contracts=contracts, documents=documents), f, indent=1)
    print(f'{len(documents)} pages in {len(contracts)} cases written to {out}')


if __name__ == '__main__':
    main(sys.argv[1])
