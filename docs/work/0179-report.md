# Report 0179: two readers agreeing settle an unsure character

Date: 2026-12-03
Branch: `feature/0179-readers-agree`, from `next` `8076be70`.
Outcome: **DONE**, pending the page replays and the pre-merge test (below).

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

   The box is the date's share of the word's printed characters, one character wider on each side, never past the word. The detector name is `own-label-rule-mrz-word`. The passport number ends four characters before the date, so it stays readable; it is must-not on v6d-08 and v6d-14, with passport off. The MRZ passport number itself is not settled by the date.

Maps: `01-detection/01-rules.md` (E7) and `01-detection/03-orchestration.md` (text merge).

## Tests
- `Task0179ReadersAgreeTest` (4):
  - rules unsure + AI under the same label, same characters: covered; both unsure: covered;
  - different characters, no label on one, another reason, the same reader twice, another kind: a person;
  - an invalid shape: a person;
  - O/I read as digits.
- `Task0179MrzAgreementTest` (4):
  - a 46-character line whose printed date agrees: covered, with the box on printed characters 12–19 and the passport number clear;
  - a different printed date, or none: a person;
  - a date over several words, a word ending inside the rest, the date's characters twice in the word, or no word places: a person;
  - the share never runs past its word.
- `Task0169CopiesTest`: 2 expectations changed on purpose. These are Tesseract 5.3.4's real readings of a passport, with lines of 46 and 47 characters, each read as one word; their printed date of birth agrees. The MRZ date was `CHARACTERS_UNSURE` and is now covered; the MRZ passport number is still `CHARACTERS_UNSURE`. With those places the date's box is 0.265–0.363 of the page width, and the number ends at 0.228.
- Domain 176, application 613, infrastructure 341 (107 skipped): 0 failed. check-refs: 0 broken.
- Page replays (0181's tool): v6d-06 ts-purchase, v6d-16 bank application, v6d-08 and v6d-14 passports, plus one photo-ID page that must not change. To come when 0181 is in `next`.
- Pre-merge full backend verify: to come under the slot.

No other product's name or behaviour in code.
