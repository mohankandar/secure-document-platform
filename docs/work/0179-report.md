# Report 0179: two readers agreeing settle an unsure character

Date: 2026-12-03
Branch: `feature/0179-readers-agree`, from `next` `8076be70`.
Outcome: **DONE.**

## Plan check (QUEUE-B 10:19) and design chat answers (10:30)
- **A vision item has no characters** (`VisionPageResult.Item` is kind, box and check-line flag only), so vision can't "read the same value". 6 of v6d's 11 `CHARACTERS_UNSURE` items are vision-only (v6d-01, 06, 09, 17, 19, 22). They are noted for the design chat's follow-up and are not part of 0179.
- **The text AI and the rule reader read the same OCR words.** Their agreement confirms the label and the shape, not independent characters. Design chat: **A1**, covered behind `READERS_AGREE`; the shared benchmark proves 0 leaks and 0 over-redaction.
- **MRZ:** the MRZ line and the printed date of birth are two printed places, so a truly independent pair. Design chat: **M1**, a box on the date's own characters only, found exactly once; otherwise a person.

## Change
1. **Readers agree** (`SensitiveDataDetectionService.mergeEvidence` → `readersAgree`, `agreedCharacters`). A merged reading that would go to a person only for `CHARACTERS_UNSURE` is covered when all of these hold:
   - the other reading is from a different reader (their detector names share no part);
   - it is of the same kind;
   - both readings have their own label words;
   - both have the same characters: the page text at each span, separators taken out, OCR's O/o/I/l/| read as digits;
   - the shape is valid (`OwnLabelRule.shapeOf`).

   The other reading may be unsure too, never another reason. The decision is logged as `READERS_AGREE kind= page=`, with codes only. The switch is the constant `READERS_AGREE` (on).
2. **MRZ date of birth** (`OwnLabelRuleReader.mrzLine`, `printedDateOfBirth`; `FindingLocationMapper.resolveMrzWordBox`). Until now, on a line not read as 44 characters, the date went to a person. It is now covered when all of these hold:
   - the page's printed date of birth, covered under its own label by the rule reader, is the same date;
   - the MRZ date lies in one OCR word;
   - its characters occur exactly once in that word;
   - that word's printed character count is known.

   How the printed count is known: the reader takes the first 28 characters only as printed, so OCR's extra or missing characters are all in the rest. A word ending within the first 28 has as many printed characters as OCR read. A word holding the line's whole rest has those plus 44 minus the line's length as read. Any other word: a person, as before.

   The box covers two estimates of the date's place, with the usual 0.002 pad: its share of the word's printed characters, and its share of the whole line (the line's spans over 44 characters). Both are needed because OCR's word boxes don't always split where its characters do. On v6d-08, "32361087" was boxed two characters wider than it reads, so the word share alone began inside the date's first digit; the page replay showed it.

   If the box would reach within half a character of the passport number's check digit, or into the expiry, the estimates disagree and the date goes to a person. The detector name is `own-label-rule-mrz-word`. The passport number and its check digit stay readable; they are must-not on v6d-08 and v6d-14 ("Passport number (MRZ line)", passport off). The MRZ passport number itself is not settled by the date.

Maps: `01-detection/01-rules.md` (E7) and `01-detection/03-orchestration.md` (text merge).

## Tests
- `Task0179ReadersAgreeTest` (4):
  - rules unsure + AI under the same label, same characters: covered; both unsure: covered;
  - different characters, no label on one, another reason, the same reader twice, another kind: a person;
  - an invalid shape: a person;
  - O/I read as digits.
- `Task0179MrzAgreementTest` (5):
  - a 46-character line whose printed date agrees: covered, with the box on printed characters 13–18 (+ 0.002) and the passport number clear;
  - a different printed date, or none: a person;
  - a date over several words, a word ending inside the rest, the date's characters twice in the word, or no word places: a person;
  - v6d-08's split line, with the word places the replay recorded: the date's printed characters are covered and the number and check digit are clear;
  - a word share and a line share that disagree: a person.
- `Task0169PrintedCopiesTest.anMrzLineOfTheWrongLengthGoesToAPerson` (API, the real redaction and final check): expectation changed on purpose; the typed passport's MRZ date is now covered, the MRZ number still goes to a person, and the test now also checks that the MRZ's nationality, sex and expiry keep at least 4/5 of each character visible (0169's `assertMrzKeepsItsOtherFields`). The first pre-merge run caught it; with my first box, a character wider each side, that check would have failed, so the box is now the two estimates with the usual pad.
- `Task0169CopiesTest`: 2 expectations changed on purpose. These are Tesseract 5.3.4's real readings of a passport, with lines of 46 and 47 characters, each read as one word; their printed date of birth agrees. The MRZ date was `CHARACTERS_UNSURE` and is now covered; the MRZ passport number is still `CHARACTERS_UNSURE`. With those places the date's box is 0.275–0.353 of the page width, and the number ends at 0.228.
- Domain 176, application 613, infrastructure 341 (107 skipped): 0 failed. check-refs: 0 broken.
- Page replays (0181's tool, `next` `5321c5be` merged in; run through its Maven command, because `Replay-Page.ps1` couldn't be started from this session). Before = the same page on `next` + 0176, without 0179.
  - **v6d-08 passport** (rules): the MRZ date of birth went from `CHARACTERS_UNSURE` (a person) to covered. Box 0.299–0.408 of the width. The printed date sits at 0.302–0.386 by the line's 44 characters; the number and check digit end at 0.259; the expiry starts at 0.414. The first run, with the word share alone, gave 0.3135, inside the first digit; that is what the line share fixed.
  - **v6d-14 passport** (rules): `CHARACTERS_UNSURE` → covered. One 45-character word; box 0.300–0.388, the date alone; the number and check digit end at 0.260.
  - Both passports: the MRZ passport number still goes to a person (passport on in the replay; off in v6d, where it is must-not).
  - **v6d-06 photo ID** (rules): the same on both, no rule findings.
  - **Live AI, first try:** nothing usable. The replay's text model (`qwen3.5:9b`) spent its whole answer on reasoning, so its content was empty (`finish_reason: length`, 163 s a page, `AI_ANSWER_NOT_USABLE`). Told C, who fixed the replay's AI settings (`fix/0181-replay-ai-settings` `29b32f3f`). I applied that fix uncommitted for these two runs and removed it after; it is not in this branch.
  - **v6d-06 ts-purchase, live AI** (with `next` `b3b1bf19`): `READERS_AGREE` on page 1 for the SSN and the date of birth. Each of these went to a person as `CHARACTERS_UNSURE` before (v6d list, 08:30), and is now covered: the AI and the rule reader read the same characters under the same label. Both are on v6d's expected list. A second date of birth on the page still goes to a person as `SHAPE_NOT_VALID`, a reason 0179 doesn't touch.
  - **v6d-16 bank application, live AI:** `READERS_AGREE` for the licence WI258187, which is on the expected list. The rules read it as `CHARACTERS_UNSURE` under "Driver Lic"; it is now covered.
  - This replay used the tool's default kinds, which have EIN and ITIN on. So the page's EIN was covered and its 998-81-3811 went to a person (`STRONG_SHAPE_NO_LABEL`); both are must-not in v6d, where those kinds are off. Neither has anything to do with 0179. The shared benchmark runs with v6d's own settings.
- Pre-merge (on `821b9ae7` = the branch + origin/next `f0b594e7`): backend `mvn -Pdev-build clean verify` with my own throwaway PostgreSQL BUILD SUCCESS: domain 176, application 666, scan bridge 149, infrastructure 354 (2 skipped), API 1215 (8 skipped), 0 failed. Two earlier runs failed and led to fixes: a compile error (0178's test calls `mergeEvidence` with three arguments; that form is kept) and `Task0169PrintedCopiesTest` (the MRZ box, see above). check-refs 0 broken. No frontend or screen-API change, so the frontend was not run (owner 09:31).

No other product's name or behaviour in code.

## Follow-up: PR #79 CI (5 Dec, design chat 03:50)
**What failed.** Round 8's PR #79 CI (Ubuntu 24.04, apt Tesseract 5.3.4): `Task0169PrintedCopiesTest.anMrzLineOfTheWrongLengthGoesToAPerson`, "MRZ character 21 is covered by a box (0.4696666366339306 of its cell)". It passes on Windows (Tesseract 5.4).

**Culprit.** Reproduced in a throwaway Ubuntu 24.04 container with apt Tesseract 5.3.4 and the runner's kind of fonts (Liberation, DejaVu, Noto; without system fonts it passes). Bisected over round 8's 55 merges into `next`: round 7 (`25414d2d`) and 0182 (`f0b594e7`) pass, and the first bad merge is this task's (`49cd837c`).

**Cause: the test's measuring grid, not the product's box.** The product's MRZ date box, printed from the code on both systems (a scratch print, never committed):

| | OCR read the line as | product box (left, right, 0.002 pad included) | the test's grid |
|---|---|---|---|
| Windows | 46 characters, one word | 0.2773, 0.3527 | line width / 46 |
| Linux | 47 characters, one word | 0.2771, 0.3526 | line width / **47** |

The fixture prints line 2 with 46 characters. `assertMrzKeepsItsOtherFields` made each character's cell the line's width over the number of characters **OCR read**. With 47 the cells shrink and character 21 (sex) seems to start at 0.3473, under the box. On the 46 characters actually printed it starts at 0.3522, so the box reaches 0.034 of it on both systems, under the test's 1/5. The product does not reach another MRZ character.

**Test change (named, design chat 03:50 (a)).** The grid is the line's width over the **printed** length: 44 for a passport (the method's own javadoc already said "its 1/44 share"), the fixture's own line length for the 46-character test. The 1/5 limit and the checked characters (11-13, 21-27) are unchanged. No product code changed.

**Proof:**
- `Task0169PrintedCopiesTest` 6 pass on Windows (`mvn -B -o -Pdev-build -pl securedoc-api -am test -Dtest=Task0169PrintedCopiesTest`). In the Linux container (the same command without `-Pdev-build`): `Task0169PrintedCopiesTest` 6 pass, `SearchableRedactedPagesTest` 10 pass.
- Pre-merge on origin/next `93f2adc1` + this fix: `mvn -B -o -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-b-0179g-pg`, removed): BUILD SUCCESS. Domain 176, application 881, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped; 0 failed.

`SearchableRedactedPagesTest` (PR #79's other failure) does not reproduce on Linux (alone or in the whole API module run, with the raw-byte match printed: none). Its re-runs on GitHub failed before any test (Maven Central HTTP 429). If it fails again for real, a never-merged draft PR prints the match (design chat 03:50).

No other product's name or behaviour in code.
