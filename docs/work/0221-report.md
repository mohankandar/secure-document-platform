# Report 0221: an ID item under another number's own label (v6-05 owner number)

Date: 2026-12-04
Branch: `feature/0220-card-no-hit` (with 0220, one pre-merge, as the design chat asked), from `next` `9afdc301`. Built and tested in worktree `lv-c-base`.
Outcome: **done**. REGISTER LV-293 (with 0220).

## Plan check
QUEUE-C 4 Dec 22:52 (design chat, option (ii) of C's 22:18), task file `queue/0221-task.md`. No schema change, no dependency change, no frozen area.

## Why
In 2 of 6 live v3 runs of v6-05 `732253320587-02` p1 (report 0220), the final check's vision calls the handwritten owner number (11 digits, under "Owner no. (if known):") `GOVERNMENT_ID`. An 11-digit ID is a plausible shape, so 0220's card rule leaves it to a person.

## Change
`SecondCheck.idUnderAnotherNumbersLabel` (in `readItems`, right after 0220's card rule): a `GOVERNMENT_ID` item from the final check's vision is **no hit** when all of these hold:
- the model gave characters with a digit (blank: held, as in 0220);
- its label is another number's label. The label is the model's label words, or, when the model gave none, the page's words left of the box on its row (`OcrLabelBinding.rowLabelLeftOf`: at most 0.30 of the page left, after the last word with a digit). Closed list: contract, member, owner, account/acct, policy, loan, reference/ref, order, invoice, confirmation, directly followed by number, no., num, nbr, nr or #;
- **no ID label word** (driver(s), licence/license, lic, DL, DLN, ID, identification, ident, passport, permit, SSN, ITIN, social, TIN, taxpayer) in the model's label, the page's row label or the page's words in the box;
- no SSN or ITIN shape (9 digits in one run, spaces or dashes allowed) and no card shape (0220) in the model's characters or the page's words in the box.

Anything else is held as before. Other kinds are unchanged. Debug trace: `vision.idNoHit` (the box only).

## Proof
**Live (BEFORE_KEEPING, K9 kinds, 0220 + 0221):**
- v6-05 page, 6 runs: **held 0** each time; the ID rule fired in 5 of 6 (`vision.idNoHit`), the card rule in all 6.
- A's 14 leak traps once (`REPLAY_MISS`, A's runner): **all 14 held**, by the same readers as in 0217 and 0220.

**Unit tests:** `Task0220CardNoHitTest` 7 and `Task0221IdUnderAnotherLabelTest` 7, 14 passed. The 0221 tests cover:
- the owner number read as an ID is no hit;
- every listed label with its number word, glued "Contract#" included;
- the page's row label used where the model gave none, and an ID row label still held;
- **an SSN-shaped value under "Owner no."** (dashed, plain, spaced) and a card shape: held. An SSN-shaped word read in the box: the rule says no;
- an ID label word in the model's label ("Member ID #"), the page's row label or the box: held;
- an unlisted label ("Customer no."), a label without a number word, and blank or digitless characters: held;
- other kinds, a check line and the page's words unknown: not this rule's.

With the rule switched off for one run, the 3 no-hit tests fail; the 4 "held" tests pass both ways, as they should.

**Test changed (named):** `Task0220CardNoHitTest.anIdItemIsNotTouched` became `anIdItemIsNotTouchedByTheCardRule`. It asserted that an ID item under "Owner no." stays held, which 0221 now deliberately changes. It now checks that 0220's card rule says no to an ID item (`cardWithoutACardShape` false). The ID reading is 0221's test. No test removed.

**Pre-merge (0220 + 0221 together):** origin/next `75043970` merged in (`22e5ba91`). `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0220m-pg`, removed): BUILD SUCCESS, domain 176, application 881, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped, 0 failed. No frontend or schema change.

**Maps:** `01-detection/05-redaction.md` (0221 after 0220 in the final check's vision paragraph), REGISTER LV-293 (FIXED 0220, 0221). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
