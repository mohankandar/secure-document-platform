# Report 0194: final-benchmark follow-ups, over-redaction

Date: 2026-12-03
Branch: `feature/0194-over-redaction`, from `next` `1dba4202`.
Outcome: **DONE for items 1 and 3 and for item 2's dates; item 2's document discriminator (DD) waits for the design chat** (the only fix drops on the model's own words, against 0184's "lift only"). It goes into `next` under the slot; the slot line gives the pre-merge test.

## Plan check
In QUEUE-A at 23:04, with the traces at 23:22. Every page was replayed live before any change, by the Maven route (owner, 3 Dec 15:07), on `next` (v6d-16 again in a clean worktree, `lv-a-0194-base`, after a build clash), with the set's kinds (v6: the tool's default; v6d: EIN, ITIN and passport off). The models answer differently from run to run, so a live replay does not always show the benchmark's item.

| Item | Page | What the replay showed |
|---|---|---|
| 1 | v6d-16 `582446342674-02` | Not reproduced live (the final check held 0), but the cause was there: the final check reads a picture page "again" through `extractReadable`, which took the **finished page's searchable layer**, the burn step's own OCR of the redacted image. That layer had lost the whole row "Bureau Equifax Report Ref. 9489-686669-36" (detection's OCR read it). A final-check vision item on the reference then finds no words in its box: `CHARACTERS_UNSURE`, a person; accepted, it covers the reference. Not the rules (they dropped it under "Loan"/no label) and not 0180's wide net (SSN, ITIN and card only). |
| 2, dates | v6-19 `589262241288-03`, v6-22 `469266340407-04` | v6-19 reproduced: detection's OCR missed "ISS" ("4a 11/20/2024"), the box's words read "11/20/20244a" (field code glued after the year), so the date test (`ValueShapes.date`) did not see a date and the licence item went to a person (`LABEL_NOT_RECOGNISED`). v6-22: dropped this run. |
| 2, DD | v6-19 `589262241288-03` | OCR missed "5DD" altogether (the row is the bare number); only the model's own label words ("5 DD") show the rule-out. |
| 2, final check | v6-12 `587162608935-04` | Not reproduced (held 0). The benchmark had **one** final-check licence item (`SHAPE_NOT_VALID`) that covered the issue date, expiry date and DD: a tall box over three card rows. |
| 3 | v6-19 `589262241288-04` | Not a loan number read as an SSN: the model's SSN item is the "ending in 6571" last four (already covered by the rules), **boxed one row low**, on the loan number right of "Loan"; no OCR word lies in the box, so `CHARACTERS_UNSURE`, a person, who covered the loan number. |

## Change
- **Item 1: the final check reads by OCR.** `TextExtractionPort.extractByOcr` (new; the default reads as `extractReadable`); `HybridPdfTextExtractionAdapter.extractByOcr` reads every asked page by OCR, the text-layer shortcut skipped. `FinalPatternCheck` uses it for its re-read of picture pages nobody looked at, which is what its comment always said ("OCR again"). This also closes a leak-side blind spot: the rules' re-read of those pages used the same layer. `PageReplayTool` passes it through. The second check (`SecondCheck.run`) still uses `extractReadable` (DETECTION-MAP §6 item 15).
- **Item 2, dates:** `VisionFindings.dateWithFieldCode`: the box's words are one date and otherwise only ID-card field codes ("4a", "5DD", "4aISs") or words without digits. A vision item of any kind but date of birth on such words, with no own label (unlabelled or `OTHER_LABEL_CLAIMS`), is dropped (`DATE_OF_OTHER_KIND`), in detection and in the final check (both go through `decided`). The drop rests on the page's own words, so 0184's "lift only" is untouched.
- **Item 3:** `VisionFindings.placedOnOwnCharacters`, first in `VisionFindings.of`: a box that holds no word is moved onto the model's own characters (at least 4) when they are those of exactly one word or run of up to 4 words on one row, overlapping the box across and at most one box height above or below. Otherwise unchanged. The item is then decided where its value is: on v6-19 it merges with the rules' covered last four. Nothing is dropped. C's 0195 (C2) moves a box on the **same** row when it holds words but not the model's characters; the two do not meet (QUEUE-A 00:06).
- **Item 2, DD: not in this branch.** Built and tested as a narrow drop (page shows no label, the page's characters in the box are exactly the model's, and the model's own label words make the own-label rule drop the value; a strong shape still goes to a person), kept as a patch. It drops on the model's words, which the design chat ruled out for 0184 (12:05, "lift only"), so it waits: QUESTION in QUEUE-A 23:32.
- Leak guards: unchanged. Option B and D3 (a strong shape under a rule-out label goes to a person) have a test here; own-labelled values are never dropped by the date rule.
- Maps: 04-ocr-vision (0194 entry), 05-redaction ((b) re-read by OCR), DETECTION-MAP §6 item 15 (open points). REGISTER LV-275.
- No other product's name or behaviour in code. No schema or dependency change. No frontend change.

## Proof
**Unit tests** (made-up values):
- `Task0194OverRedactionTest` (application, 9): `aDateWithItsFieldCodeIsADate`, `theIssueDateReadWithItsFieldCodeGluedIsNoLicence`, `theFinalCheckNeverHoldsADateAsALicence`, `theFinalCheckNeverHoldsTheCardsDatesAndDiscriminatorAsALicence` (v6-12's tall box, and each row), `aStrongShapeUnderTheModelsRuleOutLabelStillGoesToAPerson` (option B, D3), `theLastFourBoxedOnTheLoanNumberIsDecidedWhereItIs`, `theBoxStaysWhereTheModelsCharactersAreNotFoundOnce`, `aBoxThatHoldsWordsIsNeverMoved`, `theFinalCheckHoldsNoAccountUnderAReportReference`.
- `Task0194FinalCheckReadsByOcrTest` (application, 2): the final check asks `extractByOcr`, never `extractReadable`, and holds nothing on the reference with the row read; the control holds it when the row is missing.
- `Task0194ReadByOcrTest` (API, 2): `extractByOcr` reads a page with a meaningful text layer by OCR; `extractReadable` still takes the layer.
- **Red on `next`:** the tests that compile there were run on `1dba4202` (lv-a-0194-base, file removed after): `theIssueDateReadWithItsFieldCodeGluedIsNoLicence` and `theLastFourBoxedOnTheLoanNumberIsDecidedWhereItIs` fail; the v6-12 tall box, the date-only final check and the report-reference decision already pass there (guards, not reproductions; v6-12's benchmark item was not reproduced).

**Module tests:** `mvn -o -B -Pdev-build test -pl securedoc-application,securedoc-infrastructure -am`: BUILD SUCCESS, domain 176, application 734, infrastructure 353 / 107 skipped (no PostgreSQL), 0 failed. API: `Task0194*`, `FinalCheck0165Test`, `SearchableRedactionServiceTest`, `LockedItemsNeverDeliveredTest`, `ReviewedPageStaysTest`, `SecondCheckSamplesTest`, `VisionDetectionTest`: 0 failed. `check-refs.py`: 6926 references, 0 broken.

**Page replays.** Before: `next`, live. After: this branch, on the AI and vision answers recorded in the before run (no model asked).
- v6-19 `-03` photo ID: the issue-date licence item dropped (`DATE_OF_OTHER_KIND`); the DD still a person (item 2 DD open); licence and DOB covered as before.
- v6-19 `-04` credit auth: the SSN item moved onto "6571," and merged into the rules' covered SSN; no item on the loan number. Findings: DOB, SSN, credit score, all covered.
- v6d-16 `-02`: the final check now reads the page by OCR (`finalCheck.reading.ocr`, the row "Equifax Report Ref. 9489-686669-36" present; before: `finalCheck.reading.textLayer` without it); held 0. Findings unchanged.
- v6-12 `-04`, v6-22 `-04`: unchanged (licence and DOB covered, nothing held).
- No value to cover lost on any page.

## Pre-merge
On `39e9f831` (this branch; origin/next `1dba4202` had not moved, so the pre-merge tree is the branch tip): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0194m-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 734, scan bridge 149, infrastructure 353 / 2 skipped, API 1238 / 8 skipped, 0 failed. `check-refs.py`: 0 broken. No frontend or schema change.
