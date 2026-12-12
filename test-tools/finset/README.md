# General-business test set (task 0321)

Made-up documents of a general business, with every value invented. The first pack is **financial**: bank and card
statements, loan, mortgage and credit papers, tax forms, payment authorisations, wire instructions, letters and printed
emails with the numbers inside sentences, and the customer's IDs.

## Parts

| Part | Cases | Seed | Use |
|---|---|---|---|
| `fs1w` | 60 | 20261210 | the working part: scored per kind, may be looked at and traced |
| `fs1h` | 30 | 20261224 | **held back**: owner-run runs it only with `--held-back`, alone, and prints scores only. Never tuned or calibrated on |

Eras as ts1 (1975-1989, 1990-2005, 2006 on), a third each, with ts1's archive scans and damaged values. Date orders:
US month-first, day-first (most foreign customers), ISO, written out, two-digit years. A birth date is covered; any other
date stays.

## Page types are plug-ins

`pagekit.py` holds what a page needs (people, companies, dates, look-alikes, `Doc`) and the `@page` registry.
`fsgen.py` is the core: it imports every file in `pages/<pack>/` for the packs asked for (`--packs financial`) and never
names a page type. A file registers one or more page types:

```python
from pagekit import page, done, Doc, head, kept_date, footer, case_ref

@page('clinic-letter', kinds=['Date of birth'], must_not=['visit date'])
def make(case):
    d = Doc()
    ...
    return done(d, footer(case['cos']['bank'], case), 'clinic letter')
```

`kinds` may hold only labels the scorer knows (`test-tools/owner-run/labels.mjs`); `must_not` may not be empty. A new
pack (Health, for example) is a new folder under `pages/`, with no change to the core (`fsgen_test.py` proves it with a
made-up pack).

## Build

In a throwaway container (Linux fonts and poppler, as ts1):

```
MSYS_NO_PATHCONV=1 docker run --rm -v "C:/dev/lexavault/lv-b-0321/test-tools:/tools:ro" -v "C:/dev/lexavault/test-pdfs:/out" \
  python:3.13-slim sh /tools/finset/build-fs1.sh
```

It runs `fsgen_test.py` first, then builds both parts and checks each typed value is on its page. It prints counts
only, including the set's own bar: at least 30 values of each kind covered, and 30 of each class of value that stays.
The check logs hold values: never paste them into a queue or a chat.
