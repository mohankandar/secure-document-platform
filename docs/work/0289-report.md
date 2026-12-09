# Report 0289: the timeshare test set (ts1w working, ts1h held back), its leak traps, the starting score

Date: 2026-12-08
Branch: `feature/0289-timeshare-test-set`, from `next` `89c941ce`. Test tools, map 14 and this report only. Not merged.
Asked by: the design chat, 8 Dec 21:10 (owner's spec 20:57; passport on and the NATIONAL_ID_NUMBER kind 21:03-21:05; the archive back to the 1970s 21:21).

## What was built
- `test-tools/timeshare/tsgen.py`: made-up timeshare cases. It reuses `v6b/v6bgen.py` and runs in a throwaway Linux container (`build-ts1.sh`, `lexavault-0289-gen`, removed when done). Every name and number is made up.
- Two parts, each built from its own seed:
  - **ts1w (working):** 60 cases. Used for rounds, the fix loop and the starting score.
  - **ts1h (held back):** 30 cases, a third of the set. Never used for tuning. Only its scores are reported.
- What a case holds is described in `test-tools/timeshare/README.md`:
  - deals across three states (home, signed, property), with made-up state and federal disclosures;
  - each state's and DC's licence shape;
  - foreign passports, licences and national ID cards;
  - pictures inside pages, margin notes and handwriting;
  - card imprint slips and old scans;
  - three manifests per case (LexaVault JSON, an XML in the style of a package export, customer JSON).
- **Eras** are a test label only; the product never relies on a document's date. A third of the cases fall in each era:
  - **1975-1989:** typewriter, carbon, imprint slips, microfilm; full numbers, often by hand; SSN-as-licence-number in some states.
  - **1990-2005:** dot-matrix, fax, full numbers.
  - **2006 on:** masked cards appear, kept visible.
- **Held back:** `owner-run --set ts1h` stops without `--held-back` (`held-back.mjs`). Its scorecard has no per-case or per-file lines, its expected file sits in `queue/test-sets/held-back/`, and the trap picker refuses it.
- **Leak traps:** `test-tools/leak-traps/traps-ts1w.json` holds 15 traps, built by `ts_traps.py`. It records pages and places only, never values.
- **Scorer:** `labels.mjs` maps `National ID number` and `National ID number (MRZ line)` to NATIONAL_ID_NUMBER.

## Counts (from `ts_counts.py`; no values)

| | ts1w | ts1h |
|---|---|---|
| Cases | 60 | 30 |
| Documents | 547 | 277 |
| Values to cover | 1,207 | 546 |
| Must-not | 2,312 | 1,188 |
| Cases per era (1975-89 / 1990-2005 / 2006 on) | 20 / 20 / 20 | 10 / 10 / 10 |
| Rendering: scanned / typed / image / image scanned / typed with pictures | 268 / 102 / 72 / 105 / 0 | 122 / 57 / 43 / 51 / 4 |
| US licence copies (states) | 59 (**51 of 51**) | 39 (39 of 51) |
| Property states of the deals | 12 | 12 |
| Foreign cases (passport, licence or ID card) | 23 | 6 |

US owners' and co-owners' licence states go round all 51 before any repeat, so ts1w holds every state's and DC's licence. ts1h starts half way down the list.

A first build left 6 states out of both parts (VA, VT, WA, WI, WV, WY). It is fixed, and a test now checks the round (`test_the_round_holds_every_state_and_dc_before_repeats`).

**Values to cover per kind (ts1w / ts1h):**

| Kind | ts1w | ts1h |
|---|---|---|
| Date of birth | 310 | 153 |
| SSN | 218 | 101 |
| SSN labelled last four | 56 | 23 |
| Driver's licence number | 156 | 83 |
| Credit card number | 146 | 80 |
| Bank account number | 78 | 26 |
| Bank routing number | 78 | 26 |
| CVV | 37 | 10 |
| Date of birth, MRZ | 36 | 13 |
| Passport number, plus its MRZ line | 23 + 23 | 9 + 9 |
| Credit score | 20 | 5 |
| National ID number, plus its MRZ line | 13 + 13 | 4 + 4 |

**Must-not, the largest groups (ts1w):**

| Group | Count |
|---|---|
| Contract numbers | 499 |
| Signing dates | 409 |
| Look-alikes (SSN-shaped confirmations, 9 digits failing the routing check, 16 digits failing the card check) | 220 |
| Sale dates | 175 |
| Phone numbers | 130 |
| Already-masked cards (recent era only) | 23 |

**Generator check** (`check_v6.py --annotate` in the container):

| | ts1w | ts1h |
|---|---|---|
| Typed documents with a value missing from their text | 0 | 0 |
| Values tesseract cannot read on scans and pictures | 288 in 166 documents | 172 in 87 documents |

The unreadable values are the hard pages the set is meant to hold.

## Leak traps (ts1w)
The 15 traps:
- a typewriter-era SSN;
- an imprint-slip card;
- a handwritten licence number;
- a handwritten SSN;
- an old licence copy;
- a foreign passport number;
- a card or licence picture inside a typed page;
- an SSN in a disclosure sentence;
- a microfilm date of birth;
- an ACH routing number;
- a CVV;
- a credit score;
- a fax SSN;
- a voided-check account number;
- a recent contract's SSN.

Not placed: the dot-matrix pages. Tesseract read none of their 7 card values, so the dot-matrix look may be harsher than real dot-matrix print. A later round should check this.

Run: `node test-tools\leak-traps\run-leak-traps.mjs --traps test-tools\leak-traps\traps-ts1w.json --ai-settings <lexavault-ai.properties>`.

## Starting score (ts1w)
Pending: B is next on the GPU after C's 0292 run (MERGE-SLOT 8 Dec 22:01). Two rounds are planned:
1. **`next` as it is.** This is the starting score. National ID values are reported apart, because `next` does not have the kind.
2. **0291 (`feature/0291-mrz-check` `51127edc`) with the zone check switched on.** This is 0291's proof (design chat 22:12): national ID and passport values with TD1 and TD3 zones.

## Tests run
- In the container: `tsgen_test.py` 24 pass.
- `ts_traps_test.py`: 8 pass.
- `node --test test-tools/owner-run/held-back.test.mjs`: 5 pass, 0 fail.
- `node --check owner-run.mjs`: clean.
- `owner-run --set ts1h`: stops, as intended.
- `loadTraps(traps-ts1w.json)`: 15 loaded, and no value found in the file.
- `python docs/architecture/maps/check-refs.py .`: 7332 references, 0 broken.
- A rebuild after the file-handling cleanup gives the same `_index.json` (built time aside).

No other product's name or behaviour in code. The XML manifest follows a generic package-export style and is test data only.
