# Report 0182: v6e with varied layouts, not only new values

Session A, 3 Dec 2026. Branch `feature/0182-v6e` (from `next`).

Outcome: **DONE (test set built).** Not run through the app and not shown to the other sessions' benchmarks: it is the owner's final test of round 8.

## Plan check (§12.2)
`test-tools/v6b/v6bgen.py` only; no product code. The change is an option (`VARY=on`), and with it off the generator builds byte-for-byte what it built before. I checked this by rebuilding the v6d seed and comparing.

## What changed
`test-tools/v6b/v6bgen.py`, with `VARY=on`:
- **Label spellings.** `LABELS` and `lab()` pick a real-world spelling for each kind. The spellings used are recorded in `_index.json` as `varied.labels`.
- **Label position.** `grid_varied` places labels beside the value, above it (form captions), in a column-header row, or in free text as "label: value" or "value (label)". The bank statement and URLA asset tables keep their columns.
- **Type size.** Size is scaled 0.88–1.08 per document (`Doc.k`), and `fit()` shrinks text to fit its cell. The font family is still chosen per document.
- **Scan quality.** Skew goes up to 4°. A scanned document can use any scan kind (clean, noisy, fax, phone photo).
- **Document mix and order per case** (`mix`).
- **Unchanged:** the kinds, the must-not kinds and the three field-check traps. A trap case keeps its v6b plan.

Also changed: `test-tools/owner-run/owner-run.mjs` (`--set v6e`), its README, and map 14.

## The set
- **Seed and size:** seed 110907586; 30 cases (10 timeshare, 10 bank, 10 mortgage; 13 mixed, 8 digital, 9 scanned); 105 documents.
- **Built in a throwaway Linux container:** `SETNAME=v6e LAST_FOUR=on VARY=on python v6bgen.py OUT 110907586`, then `kinds_off.py OUT\_index.json EIN ITIN PASSPORT_NUMBER` (33 values moved to must-not), then `sets\check_v6.py OUT --annotate`.
- **Files:**
  - `C:\dev\lexavault\test-pdfs\watched-drops-v6e\` and `watched-drops-v6e.zip` (same layout as v6d).
  - Expected file: `C:\dev\lexavault\queue\test-sets\watched-drops-v6e-expected.json`, kept out of the repository as v6d's is.
- **Counts:** 198 values to cover, 449 must-not.
- **Settings:** labelled last fours are covered; EIN, ITIN and passport are off.

## Proof
- All 105 PDFs open, and their page counts match the index.
- check_v6: 0 typed values missing from the text layer. 34 values are marked `hard_for_ocr`.
- Traps: v6e-02 holds (its last document prints another contract number); v6e-15 and v6e-28 pass, as in v6b.
- `node --check test-tools/owner-run/owner-run.mjs`: OK.
- `node --test test-tools/owner-run/measures.test.mjs`: 9 passed. `node --test test-tools/owner-run/review-cost.test.mjs`: 5 passed.

## Label spellings used (for the design chat to check)
- SSN: SSN No., SSN#, SS#, S.S.N., Soc. Sec. #, Soc. Sec. No., Social Security #, Social Security Number
- Masked SSN: SSN, Social Security No.
- Last four: "Social Security number ending in", "last four of SSN", "SSN on file (last four):", "Social Security No. on file, last 4 digits:", "Owner Social Security Number on file (last four only):"
- DOB: DOB, D.O.B., Date of Birth, Date of Birth (mm/dd/yyyy), Birth Date, Birthdate; in sentences, "born" and "DOB"
- Routing: Routing #, Routing Number, ABA No., ABA Routing, ABA/Routing, RTN, Routing/Transit No.
- Account: Account No., Account Number, Acct #, Bank Account #, Checking Account, Deposit Account No.
- Driver's licence: DL #, DL No., Driver License #, Driver's Lic. #, Driver's License No., Drivers License Number, Operator License No.
- Card: Card No., Credit Card #, Credit Card Number. CVV: CVV, CVV2, CVC, CSC, Security Code, Card Verification Value
- Credit score: Credit Score, FICO Score. ITIN: Individual Taxpayer ID No.
- ID card: 4d DLN, 4d DL, 4d LIC NO, DL, LIC#; 3 DOB, 3 DATE OF BIRTH, BIRTH DATE; 4a ISS, ISS, ISSUED; 4b EXP, EXP, EXPIRES

No other product's name or behaviour in code.
