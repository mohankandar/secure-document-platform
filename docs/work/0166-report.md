# Report 0166: benchmark measures and test sets for the new rule

Date: 2026-12-01 / 02
Branch: `feature/0166-benchmark-measures`, from `next` `45643e66` (worktree `lv-b-0166`). Test tools only.
Outcome: **DONE** (merged into `next` under the merge slot). The first round's Measures work on v6, real-v4 and v7. The v7x round ran after the scorer's vision-read fix (point 7).

## Plan check (QUEUE-B, 22:20)
- owner-run already scored the following:
  - leaks before review and as proposed;
  - v6 values covered or missed per kind;
  - must-not values wrongly covered;
  - cases to Review, findings to a person (count, and Review's reason), unread pages;
  - field-check traps;
  - time per stage.
- **Missing:** a measures table in the strategy's shape, over-redaction of kinds turned off, false page checks, box accuracy, the finding's own reason code, v6b in `sets/`, and the v7 additions.
- **Design chat's answers:**
  - **20:12:** put v6b's corrected file in `sets/` and have the generator write the setting into it;
  - **20:45:** follow the setting.

## What changed
1. **Measures** (`test-tools/owner-run/measures.mjs`): pure functions, tested by `measures.test.mjs`. Every scorecard gets a **Measures** section, one table per kind, ready to paste.
   - **Per kind:**
     - leaks before review and as proposed (the as-proposed scorecard takes the first two columns from the before-review one of the same round);
     - covered automatically;
     - sent to a person, by reason: the finding's `person_reason` where the build stores it (A's 0163), else Review's reason. The table names which one it used.
     - values of a kind turned off that were covered anyway;
     - box on or off its value.
   - **Per set:**
     - must-not values wrongly covered;
     - false page checks: a page check on a page with no value of a kind that is on, and none expected;
     - values expected to reach a person (by reason) and pages expected to be checked (v7x);
     - field-check traps;
     - pages read by the vision model;
     - time: the whole round, and the median case.
2. **Box accuracy:**
   - An expected value may carry its box as a 4th element, `[left, top, width, height]` in page shares from the top left.
   - Findings now carry their `bbox_*`.
   - A covered value is "on its value" when a redaction box on the same file and page covers the expected box's centre and half its area.
   - Sets without boxes show "-".
3. **v7 additions (`v7x`)**, built by `test-tools/v7-additions/v7add.mjs` with `values.mjs` and `MakeDetectionPdf.java`, from a recorded seed: 14 one-document cases.
   - **The cases:**
     - written-out dates of birth, typed, scanned, skewed and photographed;
     - the labelled last four in three forms;
     - MRZ, valid and with a wrong date-of-birth check digit;
     - account numbers under a URLA column header;
     - an e-signed contract with signatures, initials and one SSN without a label;
     - unreadable marks after "SSN", and a truly blank SSN field;
     - prompt injection in the page text and in a picture;
     - a routing number split over two lines;
     - Ref, DD, ISS and Loan # beside SSN- and account-shaped numbers.
   - **Boxes:** the renderer records where each marked value lands, after the picture's turn or the photo's shrink. They were checked by eye on the typed, photo and MRZ pages.
   - **Two expected files**, one per last-four setting:
     - `v7x`: 28 to cover, 13 must-not, 5 to a person, 1 page check;
     - `v7x-off`: 21 to cover, 20 must-not.
   - Each file names its setting, and owner-run sets the entity to it.
4. **v6b in owner-run:**
   - C's `--set v6b` lines (`0e8dc59a`) are cherry-picked with the same text, so the merges agree.
   - The expected file is the design chat's corrected copy (227 / 418), now in `sets/` with `settings.mask_ssn_last_four: true`. v6's file gets the same setting.
   - Before any drop, owner-run sets that setting on the entity with the kinds, and stops if it does not hold.
   - The generator is committed as `test-tools/v6b/v6bgen.py`:
     - `LAST_FOUR=on|off`: on (the default) makes the labelled last fours values to cover;
     - the setting and the seed are written into `_index.json`.
   - **Not run here:** the generator needs Pillow, reportlab and Linux font paths. The committed expected file is the design chat's corrected copy. The 13 entries the design chat moved are exactly the three call sites the patch changes.
5. **README** (v6b, v7x, the Measures line, the tool tests) and **map 14** (owner-run row, two new rows). `check-refs` 0 broken.

6. **Found in the first round, fixed:** the Measures table named its reason source from whether the `findings.person_reason` column exists. It has existed since 0105 but was empty in this build, so every reason was Review's while the table said "the finding's reason code". Each finding now records where its reason came from (`reasonFrom`), and `reasonSourceOf` (in `measures.mjs`, tested) counts both sources. The first round's scorecards still carry the old wording.

7. **The scorer's vision read after a server error** (`fix/0166-vision-retry`, `87a086a6`, `6de6516d`). v7x stopped twice on one page, the redacted scan of v7x-02.
   - **The cause** (the server's error text, read once by hand, not kept): "token repeat limit reached". The model repeats itself on that page and the server stops it, the same way every time at temperature 0. A plain retry gave the same answer three times.
   - **The fix:**
     - `retrying` (`test-tools/lib/ai-settings.mjs`) tries again after HTTP 5xx, three tries in all, and tells each try its number.
     - The vision read adds `frequency_penalty: 0.3` from the second try on; the first read is unchanged, so every other page reads as before. The penalty was checked by hand on that page: it reads with 0.3, not with a presence penalty or another seed.
     - The scorecard's Time section says how many pages were read again. The server's error text is never kept (it may quote the page).
   - Tested by `ai-settings.test.mjs` (4).

## Found, not changed
- **v7x: three cases refused by the final check** (`REDACTION_VALUE_IN_OUTPUT_TEXT`): the last-four paystub and both MRZ passports. The redaction left the value in the text layer. Fail-closed, but undelivered. For a task.
- **The data dictionary's comment on `tenant_redaction_policies.mask_ssn_last_four` is the wrong way round.** It says "the last four digits … stay visible". The Admin toggle "Treat labeled last-four SSNs as sensitive" sets the column **true to redact** them, and 0162's detection and this tool follow the toggle. Fixing it is a schema-comment change (changelog `remarks`), so it is left for a task.

## Tests
- `node --test test-tools/owner-run/measures.test.mjs test-tools/v7-additions/v7add.test.mjs`: **14 pass, 0 fail** (13, plus the reason source added after the first round). With `test-tools/lib/ai-settings.test.mjs` (point 7): **18 pass, 0 fail**.
  - **Measures (8):** box on or off its value; box accuracy by kind; false page checks; person reasons; per-kind measures; no "as proposed" column without a first scorecard; Markdown with no value; v7x's expected person and page checks.
  - **Generator (5):** issuable SSN; ABA range and check digit; ICAO check digits against the specimen passport (L898902C3 → 6, 690806 → 1); each case marks each expected value once; the expected entry for both settings.
- `node --check test-tools/owner-run/owner-run.mjs`: clean.

## Proof
- **First round with the measures** (0166's owner-run against 0167's jar at `f91937e1`, `--backend`). Scorecards in `test-tools/owner-run/results/` (git-ignored).
  - **v6 `20261202-052828`, real-v4 `-055514`, v7 `-062307`:** every scorecard has its Measures section. The per-kind table, must-not, false page checks (v6: 0 of 8), traps, vision pages and times are filled in. Box columns show "-", because these expected files have no boxes. The numbers are in 0167's report.
  - **v7x, first try:** the round stopped at scoring, "the vision model: AI server answered HTTP 500" (all 14 cases taken). Point 7 below covers the cause and the fix.
  - **v7x `20261202-102129`** (with point 7; the same 0167 jar). The scorer read 1 page again.
    - **Before review:** 0 leaks; to Review 6 of 14; 10 findings to a person; 0 of 13 must-not covered; box on its value for every covered value (3 account, 2 date of birth, 4 SSN; none off).
    - **As proposed:** 3 leaks, 2 dates of birth (the skewed and the photographed written-out dates) and 1 SSN (the photo). 1 of 13 must-not covered (a loan number). Box on its value for every covered value (7 SSN, 2 routing, 3 account, 2 date of birth).
    - **Expected to reach a person:** 4 of 5 did. **Expected page checks:** 0 of 1 (the truly blank SSN field gave no page check). **False page checks:** 0.
    - **Not delivered: 3 cases** (the last-four paystub and both MRZ passports). The app's final check refused them, `REDACTION_VALUE_IN_OUTPUT_TEXT`: a redacted value was still in the redacted copy's text layer. This fails closed (no leak), but these files never reach their destination. It is an app finding for a task, not for this one.
    - v7x-off was not run.
- **Pre-merge (merge slot):** `a0c25fe9` = origin/next `454e8bbf` + 0166; no conflict. Only `test-tools/` and map 14 change, so there was no backend or frontend run. `node --check test-tools/owner-run/owner-run.mjs`: clean. Tool tests: 14 pass, 0 fail. `check-refs`: 0 broken.

No other product's name or behaviour in code.
