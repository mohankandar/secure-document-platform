# Report 0189: Review causes from the shared benchmark, and the scorer's vision read-back

Date: 2026-12-03
Branch: `feature/0189-review-causes`, from `next` `c9b1c791`.
Outcome: **DONE**, merged into `next` with 0191.

## Plan check (§12.2)
Each case was replayed with 0181's tool and live AI, using the set's own kinds (`next` + this branch; Maven command, owner 15:07). Overlap with A's 0188 (QUEUE-A 15:13):
- v6d-19's AI `LABEL_NOT_RECOGNISED` is the photo ID's document discriminator taken as a licence.
- real-10's `OTHER_LABEL_CLAIMS` is the Reference Number taken as routing.

Both are 0188's over-redaction items, so I left them to A. Their Review item goes when 0188 stops them.

## 1. Scorer option (b) (approved)
`fix/0183-scorer-vision-must-not` is merged into this branch (commits `fae6c48b`, `b68410d7`; its own report section is in 0183-report). On a typed page, a must-not value about to be scored as wrongly covered is also looked for by the scorer's vision model on the delivered page. It applies to must-not values only.

## 2. Cases sent to Review by one cause alone

| Case | Before | Cause in the trace | Fix | After (replay) |
|---|---|---|---|---|
| v6d-25 `468509943997-02` p1, routing | `STRONG_SHAPE_NO_LABEL` (rules) | Row "Bank ABA / Routing \| 047917143". OCR boxed the border "\|" thin and low (top 0.2946 against the row's 0.286). Walking left from the value, the "\|" joined the row and then became the word the next one is held against; "Routing" overlaps it by only 0.18 (threshold 0.35), so the label was never reached. | A word with no letter or digit joins the row but never becomes that word (`walkRow`). | Covered under "ABA / Routing" |
| v6d-23 `463972612519-02` p1, URLA SSN | `STRONG_SHAPE_NO_LABEL` (AI + rules) | OCR read "SSN (or ITIN)" as one word, "SSN(orITIN)" (confidence 0). The phrase is in the list as three words. | A word whose letters and digits, marks taken out, spell a whole phrase of two or more words is that phrase, with its own kinds (`gluedPhrase`). Part of a phrase, or one letter more, is not. | Covered under "SSN(orITIN" |
| real-16 `610094896455` p1, SSN (same cause as v6d-23 in the task list) | `STRONG_SHAPE_NO_LABEL` | "Social Security No. \| 257-20-6916". The border is 0.0008 high, at the value's top. Same cause as v6d-25. | As v6d-25 | Covered under "Social Security No" |
| real-16, date of birth (in the same case) | `LABEL_NOT_RECOGNISED` | The value's box is tall (0.0215). A border of the row below met the centre rule against it and joined; "Birth" then failed against that border. | As v6d-25 | Covered under "Date of Birth" |
| real-21 `610076137036` id-copy p1, date of birth | `LEFT_READABLE` (final check) | OCR's first reading lost the card's small "DOB" field label. The date has no label on its row, so the rule looked up its column. It passed the licence row "DL V661-160-28-721-3" (a value cell) and took the card's title "DRIVER LICENSE" two rows up as the column header. Another label, so the AI's and vision's proposals were dropped (`OTHER_LABEL`), and only the final check, reading the finished page, saw "DOB" and held it. | Past a value cell with its own label on its row, a label of something else further up claims nothing; one of the value's own kind still counts (`above`, `labelledOnItsRow`). The page's reason is now `LABEL_NOT_RECOGNISED`, which 0184's vision lift settles on the model's own "DOB" and the same characters. | Covered; the final check holds nothing (0 held) |

Not touched: v6d-16's `STRONG_SHAPE_NO_LABEL` is the ITIN 998-81-3811 (kind off, must-not), which is 0188's. After this change it still goes to a person, as before (replay `b89b-v6d16`), so the glued-label rule adds no SSN cover there.

Seen on the way, not a 0189 cause: in the v6d-16 replay the vision model proposed the signing date 10/10/2026 (must-not) as a date of birth, and it went to a person as `LABEL_NOT_RECOGNISED`. Its caption "Date" is printed under the signature line, which no label search reads. The benchmark run didn't propose it (vision variance). Noted for the design chat.

## 3. Vision-only causes
These went to C's 0190 as the task says: v6d-06 `SHAPE_NOT_VALID`, real-24 `CHARACTERS_UNSURE`, and the v6d-09 cut-short (replay result in QUEUE-C 15:11). v6d-19's AI `LABEL_NOT_RECOGNISED` is the 0188 overlap above.

## 4. Option B
Of the benchmark's Review causes, no full issuable SSN in dashed form is left that goes to Review only for want of a recognised label:
- v6d-23 and real-16 are now covered under their own label;
- v6d-16's 998-81-3811 is an ITIN (9xx), not an issuable SSN.

So option B has no case to act on now. The final benchmark will show whether any appears.

## Tests
- `Task0189RowLabelsTest` (8), with the word boxes the replays recorded:
  - v6d-25's routing, real-16's SSN and real-16's date of birth are covered;
  - a border never carries the row to a label on another row;
  - v6d-23's glued label covers;
  - real-21: the card's title no longer claims the date (`LABEL_NOT_RECOGNISED`), and the licence keeps its label;
  - a header of the value's own kind still counts past a labelled row;
  - a glued word must spell a whole phrase.
- Application module 697 tests, 0 failed. Infrastructure 354, 0 failed (107 skipped, no database). check-refs: 0 broken.
- Replays: before `b89-*`, after `b89a-*` (v6d-25, v6d-23, real-16) and `b89b-*` (v6d-16, real-21), in `C:\dev\lexavault\lv-b-0183\.run\debug\`. The table above has the outcomes.
- Pre-merge on `921d7f9a` (0191, which contains 0189, + `next` `a75e0ce2`): backend clean verify with my own throwaway PostgreSQL, BUILD SUCCESS: domain 176, application 707, scan bridge 149, infrastructure 354 / 2 skipped, API 1230 / 8 skipped, 0 failed (`lv-b-0191m-pg` removed). check-refs: 0 broken. The first run failed 1 API timing test, `WorkersThatGrowTest.workersRiseToTheHighestAndDropBackWithoutStoppingAJob:137` ("no more than two after the number came down: 3"), the same flake as in 0156's pre-merge; not touched here, unchanged, and the full re-run passed.

Maps: `01-detection/01-rules.md` (D4: the row walk and the glued label; the column header past a labelled row). `14-build-ci-tools.md` comes with the merged scorer branch.

No other product's name or behaviour in code.
