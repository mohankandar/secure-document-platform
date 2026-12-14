# Report 0197: final-check holds from this round's changes

Date: 2026-12-04
Branch: `feature/0197-final-check-holds`, from `next` `d4b8b509`. Built and tested in worktree `lv-c-base`.
Outcome: **done** for items 1 to 3, plus LV-280 (1) (design chat 04:24); item 4 not needed (v2 kept). Left: LV-280 (2) to B (0199), (3) to A (0200), and all-zero boxes (below).

## Plan check
QUEUE-C 4 Dec 02:30. No schema change, no dependency change, no frozen area. MRZ part reviewed by B (QUEUE-C 03:10); design chat answer 03:22.

## Cause (item 1)
All 17 holds (v6d 13, real-v3 4) are the final check's own vision reading (`second-check-vision-v2`, 0196), not 0194's OCR re-read nor the wide net. v2 asks for label words, so the model boxes the label or the whole row with a covered value: the black share stays under 0.35 (the "under a cover" test) and the box holds no words, so it was held `CHARACTERS_UNSURE`. A passport's MRZ line was typed a licence: 0193's drop needs the whole line, which the finished copy no longer reads. The real-v3 ID-card rows: 0195's drops where both readers agree were on detection's path only.

## Change
1. **A box over a covered value** (`SecondCheck.onACoveredValue`): a box holding at least half of a full, not-kept cover of the checked file, with no readable digit in the finished page's words inside, is that covered value: no hold. Never for signatures or faces.
2. **MRZ line** (item 2, with B): an item of another kind (not date of birth, not passport) whose own characters are an MRZ line (`VisionFindings.mrzLine`) is skipped, **only where the finished page's words in the box hold no digit**; page's words unknown or a readable number: held (B's review, design chat 03:22).
3. **0195's drops in the final check** (`VisionFindings.decideModelBox` with the item): no number in the page's words nor in the model's characters, or both naming another kind's label: no hold (real-v3 ID-card rows).
4. **Log:** an item the answer parser can't use is logged `VISION_ITEMS_NOT_USED page= types=` with its kind and what was wrong with its box (`empty`, `zeros`, ...), never the model's words or numbers. v6d-06's page check had left no line.
5. **Types listed as not found** (LV-280 (1), design chat 04:24): an item whose box is an empty list and that has no characters is no item, and the page is not incomplete (`VisionModelAdapter.nothingFound`, logged `VISION_TYPES_NOT_FOUND`). An empty box with characters, an all-zero box, or no box still makes the page incomplete.
6. Item 4 (back to v1): not needed.

## Proof

**Unit tests:** `cd backend; mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='com.securedoc.platform.application.**.*Test,VisionModelAdapterTest,*Vision*Test,FinalCheck*Test,FinalPattern*Test,SecondCheck*Test,Task019*Test,Task018*Test,ReviewedPage*Test' -Dsurefire.failIfNoSpecifiedTests=false`: application 774, API 325 (33 skipped), 0 failed. New: `Task0197FinalCheckHoldsTest` (5), `VisionModelAdapterTest.task0197AnUnusableItemIsLoggedByItsKindOrOtherNeverByTheModelsWords`. B's test (a readable number in the MRZ box is still held) fails without the guard (checked by removing it). No test removed or weakened. Two set-up corrections in my own new tests: a wide box with the label inside gives `LABEL_NOT_RECOGNISED`, which the final check drops (since 0165), so the readable-value controls put the label beside the box.

**Live page replays** (PageReplayTool's Maven command, `AI=live`, branch `8e00485e`; "before" = B's benchmark rounds on `d4b8b509`; kinds as the rounds: v6d and real-v3 K9):

| page | round (before) | after |
|---|---|---|
| v6d-08 passport `737737097174-02` | MRZ as licence, held | no hold |
| v6d-09 ts-purchase `733367657253-01` | SSN held | no hold |
| v6d-12 W-2 `588153371585-02` | held | no hold |
| v6d-15 photo ID `584241880308-02` | DOB held | no hold |
| v6d-19 credit auth `-04`, W-2 `-02` | 2 held | no hold |
| v6d-23 URLA `463972612519-02` | DOB held | no hold |
| v6d-26 W-2, v6d-29 W-2 | SSN `BOX_WORDS_NOT_KIND` | no hold |
| real-05, real-10, real-13 ID copies | licence `BOX_WORDS_NOT_KIND` | no hold |
| v6d-14, v6d-24 passports | MRZ as licence | held: MRZ line 2's start (readable number, passport off) typed a licence (LV-280 (2)) |
| v6d-09 card auth `-02` | page check (answer looped) | held: "Exp." date typed a card number (LV-280 (3)) |
| v6d-06 ts-purchase `-01`, real-24 | page check | page check: types listed with an empty box (LV-280 (1)) |

v6d: 13 holds to 4; real-v3: 4 to 1. With LV-280 (1) (replayed again on the final code): **v6d-06 no hold** (`VISION_TYPES_NOT_FOUND items=6`), so v6d 13 to 3. **real-24 still a page check**: there the model gave the same list with all-zero boxes `[0,0,0,0]`, not empty ones; not in the approved rule, so it holds (asked of the design chat).

**A real readable value is still held:** the same passports replayed with passport on (K12): v6d-08 and v6d-14 still show the passport number in MRZ line 2 on the finished copy (detection's MRZ reader sent it to a person, `CHARACTERS_UNSURE`); the final check holds it as well.

**Pre-merge** (merge slot, 4 Dec 04:29), on `8ad6b05b` (the branch with `next` `e45a8f1b` merged in): `cd backend; mvn -o -B -Pdev-build clean verify` in `lv-c-base`, with my own throwaway PostgreSQL (`lv-c-0197m-pg`, `LEXAVAULT_TEST_PG_*`, removed afterwards): **BUILD SUCCESS**. Domain 176, application 774, scan bridge 149, infrastructure 355 / 2 skipped, API 1245 / 8 skipped, 0 failed. check-refs 0 broken. No frontend or schema change. (An earlier run, stopped to add LV-280 (1) first, finished anyway on the code before it, also passing; it does not count.)

## Left open (REGISTER LV-280)
1. Done for empty boxes (above). Open: the same "not found" list with all-zero boxes (real-24); asked of the design chat.
2. To B (task 0199). With passport off, MRZ line 2's start (number, check digit, country) typed a licence, with readable digits: B's guard holds it. Nearest rule: B's 0193 MRZ rule.
3. To A (task 0200). A card form's "Exp." date typed a card number: nearest rule A's 0194 own-label rule-out, which runs only for `LABEL_NOT_RECOGNISED`.

## Maps and register
`01-detection/05-redaction.md` (the final check's (b) paragraph), `01-detection/04-ocr-vision.md` (the log). REGISTER LV-279 (FIXED), LV-280 (OPEN). check-refs 0 broken.

No other product's name or behaviour in code.

## Follow-up: all-zero boxes (design chat 4 Dec 05:10)
Branch `feature/0197b-zero-box`, from `next` `22a60768`. `VisionModelAdapter.nothingFound` also takes a box of four zeros with no characters as "none of this type" (real-24's model gave its "not found" list that way). Characters with such a box, any other unusable box, or no box still make the page incomplete.

- Unit tests: `cd backend; mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='VisionModelAdapterTest,*Vision*Test,FinalPattern*Test,Task019*Test' -Dsurefire.failIfNoSpecifiedTests=false`: 105, 8 (2 skipped), 46, 0 failed. `VisionModelAdapterTest.task0197ATypeListedWithAnEmptyBoxAndNoCharactersIsNoItem` extended (four zeros: no item; with characters, three zeros, or another unusable box: incomplete). No test removed or weakened.
- Live replay of real-24 `610099717670` page 1: before (round `20261204-070759` and C's 0197 replays) a page check; after **no hold** (`VISION_TYPES_NOT_FOUND items=6`). real-v3: 4 final-check holds to 0 on the replayed pages.
- Pre-merge (merge slot, 4 Dec 05:56), on `c2c8d526` (the branch with `next` `bc7bea26` merged in; REGISTER conflict on LV-280 with A's 0200 line, both kept; LV-280 now FIXED): `cd backend; mvn -o -B -Pdev-build clean verify` in `lv-c-base`, own throwaway PostgreSQL (`lv-c-0197m-pg`, removed): **BUILD SUCCESS**. Domain 176, application 799, scan bridge 149, infrastructure 355 / 2 skipped, API 1245 / 8 skipped, 0 failed. check-refs 0 broken. No frontend or schema change.
- REGISTER counts table: adjusted only for LV-280 (medium OPEN to FIXED). It is behind the rows (264 rows, table 259; LV-077 and LV-270 rows carry statuses outside its columns); not recounted here.

No other product's name or behaviour in code.
