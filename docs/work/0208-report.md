# Report 0208: the final check reads a finished page once

Date: 2026-12-04
Branch: `feature/0208-final-check-reads-once`, from `next` `93de3ec7`.
Task: `queue/0208-task.md` (design chat 4 Dec 13:24; A's 0207 audit, F1 and F2). Outcome: **DONE**.

## Plan check
A's 0207 audit (QUEUE-A 12:54): in 156 of 158 final-check OCR readings in the replay bundles, the burn step's searchable layer had been added on top of the OCR words (1541 rows, task 0099's `HiddenNativeText`). Detection's readings had none (0 of 297). On those rows, labels of several words are not found and 0202's score test can lose a score: the check holds less (L1, L2).

## Change
- **F1:** `HybridPdfTextExtractionAdapter.java:181`. The final check's second reading by OCR (`extractByOcr`) has the OCR words only: no `HiddenNativeText`, no form fields. Detection and `extractReadable` are unchanged (F3 is 0209, B).
- **Step (a) still covers the file's own text, at both moments.** `FinalPatternCheck.checked` reads `extractTextLayer` (stored text plus form fields) at `:234` and searches it at `:248` for every moment, before any moment-dependent step. `search` runs the same `patterns.detect` for the stored text (`Reader.RULES`) and the OCR reading (`Reader.OCR_RULES`, `:268`). The reader value only labels where a hold came from, so every rule the OCR reading has also runs on the stored text.
- **F2:** `VisionFindings.noScoreEither` (`:467`) also tests each word in the box alone (`:475`), not only the words joined. Words lying on top of each other join without a space ("742" with "7", "4", "2" over it). This only adds ways to find a score, so nothing that held a score before stops holding one.
- Maps: 05-redaction (final check (b), 0208); 04-ocr-vision (task 0099 note; 0208 F2 next to 0202). REGISTER LV-288.
- No other product's name or behaviour in code. No schema, dependency or frontend change.

## Proof
**Unit tests** (made-up values):
- `Task0208FinalCheckReadsOnceTest` (infrastructure, 2):
  - Setup: a typed page stands for a finished file's layer. It has four lines: "Date of Birth" + date, "Social Security Number" + 9 digits, "Driver License Number", "Credit Score" + 3 digits, each followed by a word OCR does not read. A fake OCR reads the other words a hair off the layer's places.
  - Through `extractByOcr` and the rules: each row is read once, and one each of DOB, SSN, licence and credit score is found (held).
- `Task0208ScoreWordByWordTest` (application, 3):
  - A score read twice on top of itself is still a score: the model's "7421" is not dropped.
  - The same with the score read once.
  - "FICO 8" is still dropped (0202 unchanged).
- **Red on `next`** (the changed main file swapped back to `next`'s, then restored):
  - F1: each row was read twice, and the rules found nothing (`{}`): all four labelled values were lost.
  - F2: 1 of 3 fails (the doubled score).
  - Green with the change.
- `mvn -o -B -Pdev-build -pl securedoc-application,securedoc-infrastructure -am test`: BUILD SUCCESS, 0 failed.

**Recorded replays at BEFORE_KEEPING.** Both runs replay the same recorded AI answers; the only difference is the code (`next` against this branch).

| page | `next` | 0208 |
|---|---|---|
| v6d-12 `588153371585-02` W-2 | held 0 | held 0 |
| v6b-26 `465109821653-05` bank statement | held 0 | held 0 |
| v6d-23 `-02` | held 1 | held 1 (the page check `UNREAD_PAGE`; its bundle predates the keeping tool, so it has no recorded final-check answer) |
| v6d-08 a, b, c (B's bundles `o12-v6d08-*`) | held 0 | held 0 |

B saw held 1 on v6d-08 with these bundles. My run of `next` did not reproduce it, so this replay does not show 0208 changing v6d-08. B's 0206, now in `next`, covers v6d-08's hold.

**Live replays at BEFORE_KEEPING** (this branch, kinds K9, once each), of the six final-check holds of B's 13:18 benchmark:

| page | result | held by |
|---|---|---|
| v6b-04 `736519420825-02` | held 1 (file not kept) | vision 1; rules 0, OCR rules 0 |
| v6b-27 `466906496876-03` | held 1 (file not kept) | vision 1; rules 0, OCR rules 0 |
| v6b-30 `462404939072-05` | held 1 (file not kept) | vision 1; rules 0, OCR rules 0 |
| v6d-19 `583332677453-03` | held 1 (file not kept) | vision 1; rules 0, OCR rules 0 |
| v6b-19 `584947863492-02` | held 1 (file not kept) | vision 1; rules 0, OCR rules 0 |
| v6b-06 `734688162053-03` | held 1 (file not kept) | vision 1; rules 0, OCR rules 0 |

What held each of these six is the final check's **vision** reading, not the rules. 0208 removes the doubled OCR reading and does not touch vision. These holds are C's 0210 (the rules to propose there).

## Pre-merge
On `3bbb1cd2` (this branch with origin/next `7ac1bae4`, B's 0206, merged in; two doc conflicts, REGISTER and 05-redaction, kept both sides): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0208m-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 838, scan bridge 149, infrastructure 360 / 2 skipped, API 1246 / 8 skipped, 0 failed. `python -I docs/architecture/maps/check-refs.py .`: 0 broken.

## Next
- A: the two vision `SHAPE_NOT_VALID` causes (v6-13 `580038649820-02`, v6b-01 `739744724706-04`): live replays to see the model's items, then a QUESTION if a rule is needed.
- C (0210): replays at BEFORE_KEEPING after 0208.
