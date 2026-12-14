# Report 0191: a caption printed below a value's line labels it

Date: 2026-12-03
Branch: `feature/0191-caption-below`, from `feature/0189-review-causes` `bde5f54a` (merge only after 0189 is in `next`).
Outcome: **DONE**, merged into `next` after 0189.

## Plan check (§12.2)
Seen in 0189's v6d-16 replay: the vision model proposed the signing date 10/10/2026 (must-not) as a date of birth, and it went to a person (`LABEL_NOT_RECOGNISED`). Its caption "Date" is printed under the signature line, and no label search read below a value. The design chat (15:50) asked for this: a caption directly below labels the value; a signing date is not covered and not offered to a person; a birth label below does label it. No benchmark.

## Change
`OwnLabelRule.below` (new label place `CAPTION_BELOW`). It is tried last, after the row and the cells above, and only when the value starts its cell:
- the nearest row under the value, at most 1.5 value heights below it;
- the cell over the value must hold a label and nothing else (no digits);
- a kind's label there ("Date of Birth") labels the value as usual;
- a signature block's caption (Date, Date signed, Signature, Signature date, Print name, Printed name, Name, Title) is a label of something else. So a date on a signature line is dropped as `OTHER_LABEL`.

These captions label only from below. They are not added to the kinds' label lists. A value with a label before it, after it or above it is never read from below.

## Tests
`Task0191CaptionBelowTest` (6), word boxes from the replays (synthetic values):
- v6d-16: under "Date" and under "Date signed", the date is dropped;
- v6b-02 (typed rescission): the owner's date "01/21/2026" above its "Date" caption is dropped; without the caption it is not;
- "Date of Birth" below the line covers the date;
- with nothing under the line, the date still goes to a person (`LABEL_NOT_RECOGNISED`);
- a cell that also holds a value, or a caption two lines down, is no caption;
- a value with its own label on its row is not read from below.

Commands and results:
- `mvn -B -o -Pdev-build install -pl securedoc-application -am`: application 703 tests, 0 failed.
- `mvn test -pl securedoc-infrastructure`: 354 tests, 0 failed (107 skipped, no database).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Pre-merge on `921d7f9a` (0191, which contains 0189, + `next` `a75e0ce2`): backend clean verify with my own throwaway PostgreSQL, BUILD SUCCESS: domain 176, application 707, scan bridge 149, infrastructure 354 / 2 skipped, API 1230 / 8 skipped, 0 failed (`lv-b-0191m-pg` removed). check-refs: 0 broken. The first run failed 1 API timing test, `WorkersThatGrowTest.workersRiseToTheHighestAndDropBackWithoutStoppingAJob:137` ("no more than two after the number came down: 3"), the same flake as in 0156's pre-merge; not touched here, unchanged, and the full re-run passed.

## Replays (live AI, the set's kinds)
- **v6d-16** `582446342674-01-bank-application.pdf` p1:
  - before (`b89b-v6d16`, 0189 without this change): the vision model's 10/10/2026 went to a person.
  - after (`b91-v6d16`): the vision model proposed it again, twice, label "Date". The decision is now DROP (`OTHER_LABEL`), so there is no person item.
  - The expected findings are unchanged. The ITIN 998-81-3811 is still `STRONG_SHAPE_NO_LABEL`; that is A's 0188.
- **v6b-02** `730007009849-02-ts-upgrade.pdf` p1 (`b91-v6b02`): no date proposal from the AI or the vision model in this run, and the rules drop the dates. The page's signature block gave the second test above.

Bundles are in `C:\dev\lexavault\lv-b-0183\.run\debug\`.

Maps: `01-detection/01-rules.md` (D4, the caption below).

No other product's name or behaviour in code.
