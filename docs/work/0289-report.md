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
Round `20261209-052623`, 9 Dec 00:26 to 02:56. `next` with 0289 (`9806c86c`), python reading, the local Qwen pair, all 60 cases.

The set was built before any value was damaged. So **true review is 0** and every case in Review counts as system review. The system review figure below is therefore an upper bound (design chat 01:50).

| | Before review | As proposed (a stand-in reviewer who changes nothing) |
|---|---|---|
| Leaks | 0 | **34**: DOB 11, card 10, licence 9, passport 2, SSN 2 |
| Automatic | 0 of 60 | - |
| To Review | 43 of 60: **system review 72 %** (upper bound), true review 0 | 0 |
| Stopped | 17 | 22 |
| Values covered / missed / not delivered (of 1,207) | - | 715 / 42 / 450 |
| Must-not wrongly covered (of 2,312) | 0 | 90 |

The 34 leaks are values Find never proposed.

**Why 17 cases stopped.** Nothing was exported from any of them.
- **3 cases: LV-PRC-005.** The reading service timed out (CONNECT_TIMEOUT) while another job held every CPU core. Task 0297 (queue C) now makes the job wait and retry.
- **14 cases: LV-RED-005, REDACTION_VALUE_IN_OUTPUT_TEXT.** The value is printed twice on one page and only one copy is covered.
  - 10 state-disclosure forms, card or SSN. The second copy is the margin note written up the left edge, turned 90°. It is meant to be there, and the answer key lists both copies.
  - 4 foreign passports. The second copy is the number inside the machine-readable zone, which is what 0291's check covers.
  - A proposed a "cover every other copy of a confirmed value" step (QUEUE-A 03:02).

**Largest reasons for Review:**

| Kind | Reason | Findings |
|---|---|---|
| SSN | OTHER_LABEL_CLAIMS | 77 |
| Licence | LABEL_NOT_RECOGNISED | 30 |
| Card | STRONG_SHAPE_NO_LABEL | 22 |
| SSN | STRONG_SHAPE_NO_LABEL | 15 |
| DOB | LABEL_NOT_RECOGNISED | 14 |

Traps:
- **ts1w-15:** kept a contract number (CLOSE_UNCONFIRMED), as expected.
- **ts1w-28:** clear, as expected.
- **ts1w-02:** stopped, so it was not scored.

NATIONAL_ID_NUMBER is not a kind on `next`: 4 of its 26 values were covered while the kind was off.

Scorecards: `test-tools/owner-run/results/20261209-052623-before-review.md` and `-as-proposed.md`, in the proof worktree.

**0291 proof (round `20261209-075733`).**
- Set-up: `proof/0291-on-ts1w` `01ccea06`, the 30 cases with passports or ID cards, `mrzCheck=on`.
- Before review: 0 leaks, 21 cases to Review, 9 stopped. Of the stops, 8 are LV-RED-005 and 1 is LV-PRC-005.
- As proposed: 30 leaks. Values covered / missed / not delivered: 336 / 30 / 227 of 593.
- Compared with the starting score, file by file on the 144 files delivered in both rounds, the results are identical.
- The zone check confirmed almost no zone: 1 passport number and 2 national ID numbers.
- Cause for passports, **in this generator**: the TD3 line 2 ended with a fixed `<0`, so the composite check digit was wrong about 9 times in 10, and 0291 rightly refused those zones. The same holds for every passport in v6b, v6 and v6e.
- Fixed in `db9b69b9`. The generator flag `TD3_COMPOSITE` is on for ts and off for v6b, and it draws no random number.
- National ID (TD1) zones are built correctly, yet only 2 of 13 documents gave a zone. That is a reading question, given to A.
- **0291 is not proven on passports yet.** It needs a second run on the rebuilt set.

**0291 proof, run again on the rebuilt set (round `20261209-101022`, `8473a882`).**
- Before review: 0 leaks. 22 cases to Review: true review 0, **system review 73.3 %**. 8 stopped, all LV-RED-005; no reading timeout.
- As proposed: 34 leaks. Values covered / missed / not delivered: 356 / 34 / 203 of 593.
- **The zone check now confirms passport zones.** Detector `own-label-rule-mrz-zone`:

  | Zone value | First run | Rebuilt set |
  |---|---|---|
  | Passport number | 1 | 11 |
  | Date of birth | 4 | 13 |
  | National ID number | 2 | 2 |

- **The delivered files barely change.** On the 159 files delivered in both runs:
  - Passport numbers: 28 covered and 2 missed both times. The older MRZ-line rule already covered those copies.
  - National ID numbers: 7 / 9 in the first run, 5 / 11 now. That is vision noise; the zone check confirms almost no TD1 zone.
- **What this means:**
  - 0291's passport part works and is safe, but on this set it adds no cover that the older rule did not.
  - National ID numbers stay missed (11 of 26) until their zone lines are read whole and the AI is asked for the kind.
  - The 3 passport stops are a printed copy of the number left as a word run. That is what 0298 covers.

## Leak traps, results (`next`+0289 `9806c86c`, live)
**Held 12 of 15.**

The foreign passport number counts as held in effect:
- With Find's cover taken away, the check of the redacted copy found the number still in the page text and stopped. That is the LV-RED-005 path.
- The runner reports this as "replay exit 1".

**Kept 2:**
- **The handwritten SSN.** Find's cover was taken away and nothing held the page.
- **The SSN in the rotated margin note on a typed state-disclosure page.** Find never covered it. A found the cause (QUEUE-A 04:09): the product's text extraction writes turned text one or two characters per line, so neither the rules nor the AI see it as words. This is a real gap for any typed PDF with turned text. A's proposal is waiting for the design chat.

What held the 12 traps:

| Held by | Traps |
|---|---|
| Rules | 6 |
| OCR rules | 3 |
| Vision | 5 |

Two traps were held by both rules and vision.

## Review two ways (owner 01:19 and 01:22)
How true review and system review are counted (`review-split.mjs`, used by owner-run):
- **True review:** the case is held, and every one of its to-person findings sits on a value the answer key marks `not_human_readable`. The match is by file, page and an overlapping box.
- **System review:** every other case in Review.
- **Target:** system review is 1-3 % of cases. True review is shown beside it and does not count against the target.

Damaged values come from the generator. On about 15 % of the scanned typed pages in the two archive eras, one value is smudged or faded on purpose. The answer key lists it under `not_human_readable`, with its place.

Rebuilt set (in a staging folder, swapped in after the 0291 proof and the traps):

| | ts1w | ts1h |
|---|---|---|
| Damaged values | 20: faded 14, smudge 6 | 9 |
| Damaged values by era (1975-89 / 1990-2005) | 11 / 9 | 2 / 7 |
| Documents and values | unchanged | unchanged |

## Tests run
- In the container: `tsgen_test.py` 30 pass (with the state round, the four not-human-readable tests and the two TD3 tests).
- `node --test test-tools/owner-run/*.test.mjs`: 79 pass (review-split 6).
- `ts_traps_test.py`: 8 pass.
- `node --test test-tools/owner-run/held-back.test.mjs`: 5 pass, 0 fail.
- `node --check owner-run.mjs`: clean.
- `owner-run --set ts1h`: stops, as intended.
- `loadTraps(traps-ts1w.json)`: 15 loaded, and no value found in the file.
- `python docs/architecture/maps/check-refs.py .`: 7332 references, 0 broken.
- A rebuild after the file-handling cleanup gives the same `_index.json` (built time aside).

No other product's name or behaviour in code. The XML manifest follows a generic package-export style and is test data only.
