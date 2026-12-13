# Answer keys: the card deposit date is a must-not (design chat 13 Dec 10:18)

## Order

List card expiry dates as must-not wherever the generators print them (ts1w, ts1h, fs1w, fs1h, v6*), with a test. State the key change, because it changes must-not counts.

## What was found

- Every generator that prints a card **expiry** already lists it as must-not (`d.K('card expiry', …)`: tsgen card pages, v6bgen card pages, finset card authorisation and card update form). The sets need no change for expiry dates.
- The gap was a **date beside a card** on the timeshare state disclosure: "Deposit paid by card … on {date}". That date is the sale date. The key listed it twice (sale date, signing date) but it is printed three times, so the scorer (one place per occurrence, in reading order) never judged the third occurrence. A cover on it counted as neither right nor wrong.

## What changed

- `test-tools/timeshare/tsgen.py` (`state_disclosure`): the deposit date is written with `d.K('card deposit date', …)`. `d.K` draws no random numbers, so every document and every other value stays exactly as before.
- `test-tools/timeshare/tsgen_test.py`: new test `test_the_date_a_deposit_was_paid_by_card_is_a_must_not`. It was red on the old generator and is green now.
- New `test-tools/owner-run/sets/unlisted_dates.py` (+ `unlisted_dates_test.py`) checks a made set. It reports any date on a card line (a card's last four digits, or expiry words) that no listed value holds. It covers typed documents only, and prints counts and file names, never values.
- Map 14: the tsgen row now names the new must-not, and a new row covers `unlisted_dates.py`.

## The key change (affects must-not counts)

ts1w and ts1h were rebuilt with the same seeds (20261209, 20261231) in a throwaway container. They were compared with the current keys document by document: cover lists identical, other must-not entries identical. Only the new entries were added:

| Set | Documents changed | Must-not before | Must-not after |
|---|---|---|---|
| ts1w | 63 | 2,312 | 2,375 |
| ts1h (held back) | 36 | 1,188 | 1,224 |

fs1w, fs1h, v6, v6d and v6e: no change (no deposit line; card expiry already listed). `unlisted_dates.py` finds 0 unlisted card-line dates on v6e, ts1w, ts1h, fs1w and fs1h. It does not count a date that equals a listed value, which is why this gap needed the generator test.

The PDFs in the drop folders are not changed. Each key file gets a `changes` line. The old keys are kept beside it as `*.before-1213-keydates.json`.

Effect on scores: a cover on the deposit date now counts as a wrong cover. Rounds scored before this change are not comparable on wrong covers for ts1w/ts1h. Leaks and Review are unaffected.

## Commands and results

- `python -B test-tools/owner-run/sets/unlisted_dates_test.py`: 7 tests OK.
- `tsgen_test.py` in `python:3.13-slim` (fonts as `build-ts1.sh`): 31 tests OK.
- Key compare (scratch script): ts1w and ts1h, 0 differences apart from the added entries.

No product code changed. No other product's name or behaviour in code.
