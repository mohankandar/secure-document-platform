# Report 0204: a W-2's box 15 is no licence; money amounts are no SSN shape

Date: 2026-12-04
Branch: `feature/0204-w2-state-id-money-not-ssn`, from `next` `ac98115a`.
Task: `queue/0204-task.md` (design chat 4 Dec 09:36; C's R3 and R5 from 0201). Outcome: **DONE**.

## Plan check
BEFORE_KEEPING replays (C's 0201 tool, live, kinds K9 as the rounds) on `next` `ac98115a`, before any change (`lv-a-0194-base`, bundles `.run/debug/b204-*`):
- **v6d-12 `588153371585-02` W-2:** held 1 / held 1. The final check's model listed box 15 as a GOVERNMENT_ID (text "CO" plus eight digits). One reading had the label "15 State ID" and was already dropped (0195's `OTHER_LABEL_BOTH_READERS`). The other had the label "State ID": the page's words in its box ("CO… ID 16 State") do not start with it, so the item was held (`CHARACTERS_UNSURE`).
- **v6b-26 `465109821653-05` bank statement:** held 1 / held 1. The final check's OCR rules read "380.93 7480" (OCR dropped the comma of "7,480.66") as a 3-2-4 SSN shape with no label (`STRONG_SHAPE_NO_LABEL`). `OwnLabelRuleReader`'s `SSN_SHAPE` takes a dot, a space or a dash between the groups.
- "State ID" was already a label of something else in `KindLabels`; the W-2 hold came from the model's reading, not the rules.

## Change
- **R3:** `VisionFindings.stateIdOnFormW2`, in detection's `decide` and the final check's `decideModelBox` (drop `STATE_ID_ON_FORM_W2`, recorded in the trace). On a page that names itself Form W-2 ("Form W-2" or "Wage and Tax Statement"), a **driver's licence** item is no finding when the model's own label words are "State ID" or "Employer's state ID number" (a box number before them allowed), or the page's words "State ID" stand just left of the box on its row (`OcrLabelBinding.stateIdLabelLeftOf`). Only the licence kind; not on a check line; no other page.
- **R5:** `OwnLabelRuleReader.joinsAMoneyAmount`, in `ssns`: a 3-2-4 match that joins a money amount is skipped. That is a two-digit decimal part made by the dot between the first two groups (only there), a two-digit decimal part or a thousands group right after it, or a thousands comma right before it. A dashed, spaced or dotted-throughout SSN, nine digits together, and a sentence's full stop after an SSN are unchanged.
- Maps: 04-ocr-vision (0204 R3; line references of 0198, 0200, 0202 brought up to date), 01-rules (0204 R5). REGISTER LV-284 (R3), LV-285 (R5); the counts table is left as it was (behind the rows, C 06:10).
- No other product's name or behaviour in code. No schema, dependency or frontend change.

## Proof
**Unit tests** (made-up values):
- `Task0204StateIdOnFormW2Test` (application, 5). Box 15 is no licence: the model's "15 State ID", "Employer's state ID number", or no model label with the page's "State ID". Detection drops it and the final check gives no hit. Only the licence kind: SSN, account and passport items are not touched, and a check line is not. A page that is no W-2 is unchanged. On a W-2, a licence under "Driver's License" is still a hit, and the model label "State ID card number" is no rule-out.
- `Task0204MoneyNotSsnTest` (infrastructure, 3). Two amounts in a row are no SSN (with and without the comma). An amount before or after the shape is no SSN. Still found as before: a dashed or spaced SSN with no label (a person), and labelled dashed, dotted, nine-digit and full-stop SSNs (covered).
- **Red on `next`** (the reader file swapped back to `origin/next`, then restored): `Task0204MoneyNotSsnTest` 2 of 3 fail ("380.93 7480" `STRONG_SHAPE_NO_LABEL`; "1,412 55 7531" `OTHER_LABEL_CLAIMS`); the real-SSN test passes on both. R3's test calls the new method and does not compile on `next`; the replays are its red/green.
- `mvn -o -B -Pdev-build -pl securedoc-application,securedoc-infrastructure -am test`: BUILD SUCCESS, 0 failed (infrastructure 358, its 107 database tests skipped without a database; they run in the pre-merge).

**Replays at BEFORE_KEEPING** (live, kinds K9), after, this branch:

| page | before (`next` `ac98115a`) | after |
|---|---|---|
| v6d-12 `-02` W-2 | held 1 / held 1 | held 0 / held 0 / held 0 (kept); the model's GOVERNMENT_ID listed in each run; run 3 traces `STATE_ID_ON_FORM_W2` for both final-check readings; the SSN covered |
| v6b-26 `-05` bank statement | held 1 / held 1 | held 0 / held 0 (kept); no SSN rule decision on the finished page; account and routing numbers covered |

Run 3 of the W-2 was added after I made the rule record its drop in the trace (runs 1 and 2 had no drop line for it, the rule then returned silently on the final check's path).

## Pre-merge
On `b01fd3f8` (this branch with origin/next `aa7ab465`, B's 0203, merged in; no conflict): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0204-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 816, scan bridge 149, infrastructure 358 / 2 skipped, API 1246 / 8 skipped, 0 failed. `check-refs.py`: 0 broken. No frontend or schema change.
