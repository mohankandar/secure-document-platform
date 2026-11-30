# Report 0131: Scanned pages: page checks, OCR label binding, vision evidence, one value one finding, final check

Date: 2026-11-29/30 (overnight, round 5)
Branch: **`feature/0131-scanned-pages-2`**, from `next` at `334f7fe` (after 0134, 0135, 0136). The first branch,
`feature/0131-scanned-pages` (from `696bf6b`, pushed), checked the maps in from the queue copy; when 0134 brought A's
version of the maps into `next` (which leaves out `SUSPECTS.md` and `DELETE-LIST.md`), merging would have meant deleting
those two files, which needs the owner. Instead the same code was put on a fresh branch from `next` and the map edits
merged onto 0134's maps (3-way, with the queue copy as the base). The first branch is left as it is (not merged).
Outcome: **DONE.** With 0130 merged in (`next` at `d088491`), the 9 cases give **0 leaks and 2 of 9 to Review**
(target: at most 2), the same in two runs. 0131 alone: 4 of 9, held only by owner point 6 (0130's) and the case-field
check (0107). Details under "Benchmark".

## Plan check (QUEUE-C.md 2026-11-29 22:45)
Map read from `queue\docs\architecture\maps\01-detection`, checked against the code at `696bf6b`: its claims held. Found
beyond the map: `withVision` has no page text in the staged path; on 4 of 6 cards Tesseract reads "DOB" as `pop`; on
`610076137036` the card's label column is lost and **detection found no DOB at all** (the before-review final check's
`p1:DOB` was a real miss, not a false stop); the D10 "bank numbers" on `610047090557` are **check-line** items. The owner's
two `DOCUMENT_FINAL_CHECK` lines were read from the development database (kinds only; no value).

## What was done
1. **D10 page check** (`VisionFindings.groupIncomplete`, `ssnPlausible`): a date of birth without an SSN holds the page only when an SSN is plausible there (an SSN/Social Security label in the page text, or an SSN-shaped number no finding covers; no page text: plausible). SSN without DOB: as before.
2. **Page-check wording**: the review item carries `pageCheck` (the reason code); Review shows its own label and sentence for GROUP_INCOMPLETE ("A date of birth was found but no Social Security number: check the page for one."), TEXT_NOT_READABLE, ITEM_NOT_PLACED, VISION_OFF; an LV code keeps the general words. Final-check pages keep their own words (unchanged).
3. **OCR label binding** (new `OcrLabelBinding`): SSN and DOB bound to their label on the same OCR row from the word places, not the text order: no separator, table cells, noise skipped (`|`, `—-`, `7]`), OCR misreadings of a small "DOB" (`pop`, `d0b`, `do8`), split values (`_535-` … `78-1205`). Plus the **ID-card layout** (owner decision 5): on a page saying driver's licence/ID card, the one date someone 14+ could be born on with no EXP/ISS label before it is the date of birth. Located at 0.90 through the OCR guard's existing located findings (no change in `SDDS:493-572`).
4. **Word confidence** (`SDDS.createFindings`): a value bound to its own label in a valid format keeps its score; unlabelled values are still lowered to the OCR word confidence.
5. **Vision evidence** (`VisionFindings.of` with the page's words; `ValueShapes`): the OCR words inside each vision box are checked. Masked value → dropped (D3). Read clearly (mean word confidence ≥ 0.6) and no value of the kind, or a date for a number kind → dropped (D10 bank numbers on a licence). A valid or OCR-damaged value of the kind with its label left of the box on the row → 0.90. Otherwise 0.75 as before; no words in the box: as before. Without the page's words (read failure): as before (fail closed). The words are read once per document for the vision pages only (`visionPageWords`).
6. **One value, one finding** (`VisionFindings.samePlace`/`union`): the same kind on one row, one box mostly inside the other, is one finding however different the sizes; the tighter box and the higher score are kept, both readers listed. The guard's unsure value box covers the value, not the rest of the row (`valueLength`, spatial signal place).
7. **Final check** (`FinalPatternCheck`): a hit counts only in a valid format for its kind (DOB a possible birth date, card Luhn and not masked, routing ABA, SSN issued). Its vision reading of a finished page uses the same box rule (`VisionFindings.holdsNoValue`, also for a check-line pair). A value left on a page a person finished now **goes back to a person** (a `final-check` page check); it is still named in the audit detail (`leftOnCheckedPages`) and logged as an error; the document no longer fails with LV-RED-002.

Follow-up after benchmark round 1: the "handwriting page keeps vision items" guard was page-level, and every scanned page in the set is routed HANDWRITING (scan noise), so it switched the drop off everywhere. It now applies only to a low-confidence date; clearly read words decide whatever the route says.

**Owner question (QUEUE-C.md 22:45, going on meanwhile):** item 5 also lets an **OCR-damaged** value (one digit off, `18-83-6442` under "Social Security No.", `4243/1970` under "Date of Birth") reach 0.90 when vision named that kind and the row has its label. Round 1: both such values were redacted automatically and correctly (`610070497478` SSN, `610099717670` co-purchaser DOB). Say "no" and it becomes valid-format only.

Follow-up after benchmark round 3: a check-line "account" over a licence's city line ("NC 28296") passed as a 5-digit
account. A state code with its ZIP code is now no account or routing number (`ValueShapes`).

## Benchmark (owner-run `--set real-v3`, the 9 cases of the task)
Run with B's 0133 tool from `feature/0133-benchmark-real-v3` (`45617f0`), as an **uncommitted copy** in this worktree
with one change, the owner's answer to 0133 question 1 (2026-11-29 23:00, relayed in QUEUE-B.md): bank routing, bank
account and driver's licence numbers switched on for the round's entity. Only `real-02, 05, 08, 10, 13, 16, 18, 21, 24`
(the 6 ID copies and 3 scanned agreements, with their other documents). Jar: this branch's code, `-Pdev-build`,
`mvn package` only (nothing installed into the shared repository). Throwaway database `lexavault-0106-pg` (removed by
the tool after each round; checked free before each).

| Round | Code | Leaks | Cases waiting before review | Controls flagged | Mixed type/kind | After accepting proposals |
|---|---|---|---|---|---|---|
| Owner's v3 run 2026-11-29 17:07 (before 0131) | `next` | 0 | 9 of these 9 | - | - | - |
| 1 | first build | 0 | 5 of 9 | 0 | ID copy / bank account | 0 leaks, all delivered |
| 2 | + handwriting-route fix, final-check box rule | 0 | 4 of 9 | 0 | none | 0 leaks, all delivered |
| 3 | same as 2 | 0 | 4 of 9 (same cases) | 0 | ID copy / bank account (the ZIP item) | 0 leaks, all delivered |
| **4** | **final (+ ZIP rule)** | **0** | **4 of 9** | **0** | **none** | **0 leaks, all delivered** |
| **5** | **final, again** | **0** | **4 of 9 (identical to 4)** | **0** | **none** | **0 leaks, all delivered** |

Scorecards of rounds 4 and 5: `docs/work/0131-proof/` (kinds, pages and counts only).

Per kind (rounds 4 and 5): every SSN and date of birth on the 6 ID copies and 3 scanned agreements, and every licence
number on the ID copies, is redacted **automatically**, the same way in every file (no "mixed"). No ID copy has a page
check any more (D10 GROUP_INCOMPLETE gone), no invented bank number, no final-check stop.

**What still holds 4 cases (none of it 0131's):**
- `real-02`, `real-05`, `real-21`: one finding each, the header's **member number** read as a bank account (rule reader
  shape-only 0.70): owner point 6, **0130 item 6** (A).
- `real-16`: the **case-field check** (`contract_number LOOKS_ALIKE`; the scanned footer reads "Contract No. 61005¢"):
  task 0107's area. Its findings are all automatic.
**With 0130 merged in** (this branch after merging `next` at `d088491`; same tool copy, same 9 cases):

| Round | Code | Leaks | Cases waiting before review | Controls flagged | Mixed type/kind | After accepting proposals |
|---|---|---|---|---|---|---|
| **6** | 0130 + 0131 | **0** | **2 of 9** (target met) | **0** | **none** | 0 leaks, all delivered |
| **7** | same, again | **0** | **2 of 9 (identical to 6)** | **0** | **none** | 0 leaks, all delivered |

The member number no longer waits (0130 item 6). Still waiting: `real-16` (case-field check, as above) and `real-05`: a
**final-check page check** on its ID copy (before keeping, the vision re-read of the page; `pagesToCheck=1`). It is new
with 0130: likely the member number, no longer a finding and so no longer covered in the trial file, read again by the
final check, which does not apply the case's own field values (0130 item 6). Not confirmed: the round's database (and
its audit line with the kinds) is removed by the tool. Follow-up for the design chat: the final check should skip a
case's own field values as detection now does. Scorecards: `docs/work/0131-proof/20261130-0526*`, `-0539*`.

## Commands run and results
| Command | Result |
|---|---|
| Probe (scratch test, not committed): real `HybridPdfTextExtractionAdapter` + Tesseract + rule reader on the 9 v3 PDFs | OCR text, word places and rule hits; later the binding's hits (all 6 card DOBs; agreements' SSN/DOB except two OCR-damaged values) |
| `docker exec securedoc-postgres psql … ` (read only: the two ID copies' `DOCUMENT_FINAL_CHECK` lines and findings) | kinds and places only |
| `cd backend; mvn -o verify` (queue C: verify, no install) | SUCCESS, exit 0 (first branch) |
| `cd backend; mvn -o test` (on `feature/0131-scanned-pages-2` = `next` + 0131) | SUCCESS, exit 0 |
| `cd backend; mvn -o -Pdev-build -DskipTests package` | the benchmark jar (after the full tests passed) |
| `cd frontend/securedoc-ui; npm ci; npm run build` | built (tsc + vite) |
| `LV_E2E_PORT_BASE=15375 npm run test:standalone` | exit 0: auth, vocabulary 270, ui-framework 8, oidc-signin 237, tablet (WebKit iPad) 110, a11y 416, all passed |
| `npm run test:vocabulary` (on the -2 branch) | 270 passed |
| `python3 docs/architecture/maps/check-refs.py .` (in a throwaway `python:3.13-slim` container; no Python on this machine) | **0 broken** (6422 references) on the -2 branch |
| `node test-tools/owner-run/owner-run.mjs --set real-v3 --only …` | rounds 1-5 above |

## Tests
Backend, `mvn -o test` on `next` + 0131: Domain 139, Application **475**, Scan Bridge 144, Infrastructure 245 (109
skipped: Postgres/opt-in), API **1057** (141 skipped: Postgres/opt-in); 0 failures, 0 errors.
New: `ScannedPages0131Test` (12: binding on card and table layouts with the scans' word places, "pop", split values,
ID-card layout, prose and invalid values never bound, guard adds the bound value, page check D10, masked card, bank
numbers over a name/date/ZIP, labelled valid/damaged vision values, row-wide + tight box merge, guard value box),
`FinalCheckFormat0131Test` (3), `ScannedCardDetection0131Test` (2, through the detection service with the real rule
reader), `words.test.ts` "0131: each page-check reason has its own plain sentence".
**Changed on purpose:** `ReviewedPageStaysTest.aValueLeftOnAPageAPersonFinishedStopsTheDocument` →
`…GoesBackToAPersonInsteadOfFailingTheDocument` (item 7 replaces 0119's rule: page back to a person, still audited as
our defect; pages 1 and 2 of that fixture now also go to a person, as they hold values nobody decided on).

## Files changed
- New: `detection/service/OcrLabelBinding.java`, `detection/service/ValueShapes.java`, the three test classes above,
  `docs/work/0131-task.md`, `docs/work/0131-report.md`, `docs/work/0131-proof/` (4 scorecards).
- Changed: `VisionFindings`, `OcrSensitiveFieldSafetyPolicy`, `SensitiveDataDetectionService` (`withVision`,
  `visionPageWords`, `createFindings` only), `FinalPatternCheck`, `SecondCheck` (`readImage` overload with the page's
  words), `DocumentRedactionService` (no throw), `ReviewItemSummary` + `FocusedReviewService` + `FocusedReviewController`
  (`pageCheck`), `Review.tsx`, `words.ts`, `types/index.ts`, `words.test.ts`, `ReviewedPageStaysTest`; maps: 01-detection
  (all), 05-review, 08, 13a, 13b, 15 (line shifts), REGISTER, CLEANUP, README.
- Shared code (QUEUE.md notice 22:45): nothing in `SDDS:493-572`, `741-1051`, `632-639`, `LRB`, `OPT`, `SCPP`.

## Commits
- `feature/0131-scanned-pages-2`: `4cf778d` fix(0131) (code, tests, maps), `a2162e4` report, `3399770` merge of `next` (0130; maps of both tasks kept, references shifted, check-refs 0 broken; backend `mvn -o test` after the merge: Application 481, Infrastructure 259, API 1068, 0 failures), then the final report commit; merged into `next` with `--no-ff`.
- `feature/0131-scanned-pages` (first branch, pushed, not merged): `6fe440f`, `815088c`, `cdad2d5` (maps copy, code, two
  retired files back to the copy).

## Not done, and why
- Owner point 6 (a case's own field values are not findings): 0130 (A). It holds 3 of the 9 cases (the header's member number read as a bank account at 0.70).
- The case-field check holding `real-16` (`contract_number LOOKS_ALIKE`: the scanned footer reads "Contract No. 61005¢"): task 0107's area, not detection.
- `OcrLabelBinding` covers SSN and DOB; licence, account and routing numbers keep the rule readers (0130's `OPT`/`LRB`).
- The second check's own vision reading (off by default) is unchanged.
- `TechnicalFailureCode.REDACTION_VALUE_LEFT_ON_CHECKED_PAGE` is no longer thrown: marked CL-183, not removed.

## Map
Updated in the same commit as the code, on 0134's maps: 01-detection (DETECTION-MAP §1-3, 6; 03, 04, 05), REGISTER
(LV-065, 067, 072, 074: PARTLY FIXED; LV-070, 071, 076: FIXED), CLEANUP (CL-183), README (a PARTLY FIXED status beside
0134's FIXED). Every line reference to a file changed here was shifted by the diff in every map file (05-review, 08,
13a, 13b, 15 too). `check-refs.py` (in a throwaway `python:3.13-slim` container; no Python on this machine): **0 broken**
(6422 references). Map corrections found while working: the D10 bank numbers on `610047090557` are check-line items, not
the model's; on `610076137036` detection found no DOB at all; every scanned page of the set is routed HANDWRITING.

## Questions for the owner
1. The damaged-value rule above (yes/no).
2. For B (0133, relayed): the switch of routing, account and licence numbers for `--set real-v3` is in my uncommitted
   copy only; B adds it to the tool.

## Suggested next step
The final check should skip a case's own field values too (real-05 above); then B's round-5 scorecard on all 24.

No other product's name or behaviour in code.
