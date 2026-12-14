"""Design chat 13 Dec 10:18 (A 07:51): every date a generator prints beside a card (its expiry, or the date a deposit was
paid by it) must be in the answer key, as a value to cover or a value that must stay (must_not). An unlisted date there
is scored as nothing, so a cover on it is never counted as a wrong cover and the clerk's question about it is never
judged.

Reads a built set (a folder with _index.json in the v6 expected-file form) and prints, per typed document, the dates on
a card's line that the key does not list. Counts and file names only: never a value. Pure part: card_line_dates
(tested by unlisted_dates_test.py). Needs poppler's pdftotext (the build container has it).

    python3 unlisted_dates.py SET_DIR [EXPECTED_JSON]

Exit 1 when any document has an unlisted date on a card's line.
"""
import json, os, re, subprocess, sys

MONTHS = 'Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec'
DATE = re.compile(r'\b(?:\d{1,2}/\d{1,2}/\d{2,4}|\d{1,2}/\d{2}|\d{1,2}-\d{1,2}-\d{2,4}|\d{4}-\d{2}-\d{2}'
                  rf'|(?:{MONTHS})[a-z]*\.? \d{{1,2}}, \d{{4}}|\d{{1,2}} (?:{MONTHS})[a-z]* \d{{4}})\b', re.I)
CARD_WORDS = re.compile(r'\b(exp\.?|expires?|expiry|expiration|valid thru|good thru)\b', re.I)


def digits(s):
    return re.sub(r'\D', '', s)


def card_line_dates(line, card_numbers, listed):
    """The dates on one line of page text that sits on a card's line (a card number of the document, or a card word),
    and that no listed value holds. card_numbers and listed are value strings; compared by their digits."""
    ld = digits(line)
    on_card = any(len(digits(n)) >= 4 and digits(n)[-4:] in ld for n in card_numbers) or CARD_WORDS.search(line)
    if not on_card:
        return []
    listed_digits = [digits(v) for v in listed if digits(v)]
    out = []
    for m in DATE.finditer(line):
        d = digits(m.group(0))
        if not any(d == v or d in v for v in listed_digits):
            out.append(m.group(0))
    return out


def main():
    root = sys.argv[1]
    key = json.load(open(sys.argv[2] if len(sys.argv) > 2 else os.path.join(root, '_index.json')))
    bad = 0
    for x in key['documents']:
        if x.get('rendering') != 'typed':
            continue
        cards = [e[1] for e in x['expected'] if 'card' in e[0].lower()] + [m[1] for m in x['must_not'] if 'card' in m[0].lower()]
        listed = [e[1] for e in x['expected']] + [m[1] for m in x['must_not']]
        path = os.path.join(root, x['folder'], x['file'])
        text = subprocess.run(['pdftotext', '-layout', path, '-'], capture_output=True, text=True).stdout
        found = [d for line in text.splitlines() for d in card_line_dates(line, cards, listed)]
        if found:
            bad += 1
            print(f'{x["file"]}: {len(found)} unlisted date(s) on a card line')
    print(f'documents with an unlisted date on a card line: {bad}')
    sys.exit(1 if bad else 0)


if __name__ == '__main__':
    main()
