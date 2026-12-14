# Report 0200: a date is never a card number

Date: 2026-12-04
Branch: `feature/0200-date-never-card`, from C's `feature/0197-final-check-holds` `8ad6b05b` (it has the final check's `decideModelBox(..., item)`; 0197 is in `next` as `267aae58`).
Task: design chat 4 Dec 04:24 (LV-280 (3)), no task file. Outcome: **DONE**: (a) as asked, and (b) approved by the design chat (4 Dec 05:10, commit `2ca72519` kept).

## Plan check
From C's replay bundles (`lv-c-base/.run/debug/a197-v6d09b`, `b197-v6d09b`; v6d-09 `733367657253-02` card authorisation; in the benchmark itself this page was an unread page check, not this hold). The held item is the model's CREDIT_CARD_NUMBER with characters MM/YY and label "Exp.", box `[0.63,0.197,0.045,0.013]`. On the finished page OCR reads the box as "~Toaer" (no digit); the page's label left of it is "Discover" (the card type a row above): `BOX_WORDS_NOT_KIND`, a person. The rule as asked (the page's words a date under its own rule-out label) does not catch this run: the page's words are no date there.

## Change
- **(a), as asked:** `VisionFindings.dateNotOfThisKind`, in detection's `decide` (drop `DATE_NOT_OF_THIS_KIND`) and in the final check's `decideModelBox` (no hit). When the page's words in the box are only a date (`onlyADate`: a full date, or a month and year; or a date with field codes, 0194's `dateWithFieldCode`), the item is no finding if it is a card number, or if the date stands under a rule-out label (an expiry or issue word left of it on the page, or EXP, ISS, DD in the model's own label words, `OcrLabelBinding.namesAnotherDate`), whatever the reason code. Dates of birth, check lines and pictures are left to their own rules.
- **(b), approved by the design chat 05:10 (commit `2ca72519`):** also when the model's own characters are a date under its own rule-out label and the page's words in the box hold no digit. A readable digit there, or a model label that is no rule-out: still held (B's MRZ guard, design chat 03:22).
- Maps: 04-ocr-vision (0200 entry). REGISTER LV-280 (3). No other product's name or behaviour in code. No schema, dependency or frontend change.

## Proof
**Unit tests** `Task0200DateNeverACardTest` (application, 9; made-up values): the card's expiry is no card number on the final check and in detection; a date is never a card number whatever its label; a date under the model's ISS is no licence whatever the reason; the card number beside "Exp." is still covered (detection) and held (final check); a date of birth is left to its own rules; `onlyADate`; (b) the expiry the finished page reads as letters is no hit; a readable number under the model's date, or letters under a model label that is no rule-out, is still held.
**Red on C's 0197 commit** (`lv-a-0194-base`, test file removed after; `onlyADate` test left out, it does not compile there): 2 of 6 fail (a date under a card's own label; a date under the model's ISS). The "Exp." tests already passed there: a readable "08/29" beside "Exp." was already dropped. So v6d-09's real hold changes only with (b).
`mvn -o -B -Pdev-build test -pl securedoc-application -am`: BUILD SUCCESS, domain 176, application 783, 0 failed. `check-refs.py`: 0 broken.

**Page replay**, v6d-09 `733367657253-02` (kinds as the v6d round): before live on `next` `267aae58` (0197 in; clean worktree `lv-a-0194-base`): the final check **held 1**, the model's "Exp." item (MM/YY), box words "~Toaer", `BOX_WORDS_NOT_KIND`, as C saw. After, this branch with (b), on the before run's recorded answers: **held 0**; the card number and CVV covered as before. (A live after run got a different answer from the model: one item and the page read in part, so not comparable.) Without (b) the "~Toaer" item is held as before (tests).

## Pre-merge
On `38e60cde` (this branch with origin/next `9cf00d1e`, 0198, merged in; (b) included): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0198m-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 799, scan bridge 149, infrastructure 355 / 2 skipped, API 1245 / 8 skipped, 0 failed. `check-refs.py`: 0 broken. No frontend or schema change.
