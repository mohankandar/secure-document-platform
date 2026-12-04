# Report 0202: no credit score where neither reader holds one

Date: 2026-12-04
Branch: `feature/0202-no-score-either-reader`, from `next` `78786b3b`.
Task: `queue/0202-task.md` (design chat 4 Dec 08:47, approving A's question of 08:38). Outcome: **DONE**.

## Plan check
B's benchmark of 4 Dec (08:13, v6d round `20261204-111120`) had one vision `CHARACTERS_UNSURE` left in A's area: v6d-23 `463972612519-03` credit authorisation, box `[0.648,0.315,0.063,0.021]`. Offline OCR of the page: the box is on "Model: FICO 8"; OCR reads "FICO" and "8" at confidence 0.00. The real score stands under "Credit Score" (left 0.232, in 300-850) and was covered. Two live replays on `next` `78786b3b` (`lv-a-0194-base`, bundles `.run/debug/v6d23-1`, `v6d23-2`): run 1 had no FICO item; run 2 had it (characters "FICO" plus one digit, label "Model", box `[0.65,0.319,0.057,0.013]`), sent to a person as `CHARACTERS_UNSURE`, with the real score covered.

## Change
- `VisionFindings.noScoreEither`, beside 0195's `noNumberEither`, in detection's `decide` (drop `NO_SCORE_EITHER_READER`) and in the final check's `decideModelBox` (no hit): a CREDIT_SCORE item is no finding when neither the model's own characters nor the page's words in its box hold a three-digit number from 300 to 850 (`holdsAScore`). A score in either reading goes its usual way. No characters from the model, no words read in the box or no page: the usual decision (never on one reader alone). Not on a check line, and no other kind. The final check's wide net on page patterns (0180) is unchanged.
- Maps: 04-ocr-vision (0202 entry; the 0198 and 0200 line references brought up to date). REGISTER LV-283 (new row and entry; the counts table is left as it was, it is already behind the rows, C 06:10).
- No other product's name or behaviour in code. No schema, dependency or frontend change.

## Proof
**Unit tests** `Task0202NoScoreEitherReaderTest` (application, 8; made-up values): "FICO 8" under "Model" with neither reader holding a score is dropped (detection) and no hit (final check); a score in the model's characters, or in the page's words, keeps the usual way; one reader alone (no characters, no words in the box, no page) never drops; only a credit score, never a check line; `holdsAScore` (300 and 850 in, 299, 851, four digits and "FICO 8" out); the final check still sees a readable score.
One assertion was taken out while writing the test and is not a 0202 behaviour: end to end, my made-up page with "742" in the page's words and "FICO 8" from the model was dropped by the older `SHAPE_NOT_VALID` rule, not by 0202. The test keeps the direct check that 0202 leaves that item alone.
`mvn -o -B -Pdev-build -pl securedoc-application -am test`: BUILD SUCCESS, application 808, 0 failed. `check-refs.py`: 0 broken.

**Page replay**, v6d-23 `463972612519-03` (kinds as the v6d round, `lv-a-0194-base`):
- Before (live, `next` `78786b3b`, run 2): 4 findings: DATE_OF_BIRTH, SSN and CREDIT_SCORE covered, and CREDIT_SCORE `CHARACTERS_UNSURE` (the FICO item).
- After, this branch on run 2's recorded answers (`v6d23-0202rec`): 3 findings, all covered; the FICO item dropped with `NO_SCORE_EITHER_READER`.
- After, live (`v6d23-0202live`): the model listed the FICO item again; dropped with `NO_SCORE_EITHER_READER`; the same 3 covered.

## Pre-merge
On `b111a857` (origin/next `78786b3b` had not moved: the tree is the branch tip): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0202-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 808, scan bridge 149, infrastructure 355 / 2 skipped, API 1245 / 8 skipped, 0 failed. `check-refs.py`: 0 broken. No frontend or schema change.
