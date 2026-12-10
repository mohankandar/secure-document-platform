# Report 0324: a label on a turned line

Date: 2026-12-09
Branch: `feature/0324-turned-label` (from `next` `e44dea55`)
Outcome: DONE (code and tests). Not yet proven in a run on the owner's page; that is for B's proof round.

## What was done

The owner's page TS-611209 (owner-2026-12-09/4) went to Review with STRONG_SHAPE_NO_LABEL:SSN. The owner's app log shows how it was read: `nativePages=0 ocrPages=1 reading=PYTHON`. The page's own text is sparse, so it is read by OCR.

- docTR reads only stray letters where the 90° note is printed (checked: I sent the generator's page at 300 dpi to the reading service on 8765, read-only).
- The note itself reaches Find as one whole line ("ID chk - SSN 536-72-1948 ok / KT"). Task 0300's `TurnedText` reads it on the page's own text, and `HiddenNativeText.with` adds it after the OCR words, each character at its printed place.
- The label search works in the page's rows. On the page, that line's words stand one above the other, so "SSN" was never "before the value on its row".

The fix:

- `TurnedLine.of` (new, application, `detection/ownlabel`). A value's text line is turned when:
  - its words run more down (or up) the page than across it (from the first word's middle to the last word's), and
  - every word of three characters or more is taller than wide (at least one such word).
- Such a line is set upright:
  - each word's box is projected on the line's direction (reading order) and across it;
  - the line becomes a row of its own words alone (`PageWords.placed`).
- `OwnLabelRule.evidence` runs the usual label search on that row: before the value, after it, or in brackets after it. Nothing else of the page labels a turned value: no caption above, no previous page's foot.
- Result: own label plus a valid SSN is covered, as on a straight line.

There is no switch of its own. Turned lines exist only through 0300's switch (`securedoc.reading.turned-text.enabled`, on by default). An upright page has no turned line.

My first version left out the second condition (the words themselves turned). `Task0191CaptionBelowTest` then failed: a test page's text line can hold upright words at different heights. The condition was added, and that test passes.

## Part 2: every turn, every reading path (design chat 9 Dec 22:06)

The design chat asked for 270° and 180° to be read like 90°, in every reading path, as a general rule. Two gaps closed:

1. **270°: a second, unlabelled copy.** PDFBox's ordinary reading also wrote the note into the page's own text, in pieces ("S|S|N| 536-72-1948 ok / K|T"), and that copy went to a person. Now, with turned text on, the ordinary reading leaves turned glyphs out (`PositionCapturingStripper.processTextPosition`, with the same rule as `TurnedText`, now `TurnedText.turned`). They are read once, as the turned line. With the switch off, the page's own text is as before.
2. **180°: a right-to-left line.** An upside-down line reads right to left on the page with wide words, so the first rule (down or up the page, tall words) did not see it. `TurnedLine` now takes any line that does not read left to right (more than 30° off). Each word of three characters or more must be longer along the line than across it. A right-to-left line must also be a single row, so words that wrap onto a row further down and left are not taken.

A test changed its expectation, deliberately: `TurnedTextTest.aTurnedNoteIsReadAsWordsOnOneLineWhenOn` asserted "the page's own text first, unchanged" with the switch on. It now asserts that the upright text comes first and that the turned number is read exactly once. Part 2 changes exactly that behaviour.

Part 2 tests (`Task0324TurnedLabelTest`): the generator's page with the note at 90°, 180° and 270°. Each angle is checked in both reading paths: by OCR (docTR's own reading of that page, read 9 Dec on 8765, plus `HiddenNativeText.with`), and by the page's own text alone. Results:

- With "SSN" before the value: one SSN, covered.
- Without a label: one SSN, STRONG_SHAPE_NO_LABEL (a person), as before.
- At 180°, docTR reads the upside-down number as "8161-22-989", which is no SSN shape.

Red before part 2 (the three changed files taken back to `e500104b`, then restored): 180° and 270° failed, 90° passed.

Part 2 commands, from `backend/`:

- `mvn -o -q -T 2 -Pdev-build -pl securedoc-application,securedoc-infrastructure -am test -Dtest='Task0324TurnedLabelTest,TurnedTextTest,TurnedTextVerificationTest,Task0191CaptionBelowTest'`: green after the `TurnedTextTest` change above.
- `mvn -o -T 2 -Pdev-build -pl securedoc-api -am test`: exit 0. Domain 215, application 1,191, infrastructure 503 (109 skipped), API 1,447 (201 skipped), 0 failed.

No other product's name or behaviour in code.

## Commands run and results

All from `backend/`, offline, Maven at 2 cores:

- My first test built the turned page through PDFBox alone. It passed **without** the fix, and it was run with `-pl securedoc-infrastructure` only, which uses the application jar already installed in the shared Maven repository, not the change. Both mistakes are fixed:
  - the test now uses docTR's actual words for the generator's page, plus `HiddenNativeText.with`, as the OCR path does;
  - every run below goes through the reactor (`-am`).
- Red before: `mvn -o -q -T 2 -Pdev-build -pl securedoc-application,securedoc-infrastructure -am test -Dtest=Task0324TurnedLabelTest`, with the `TurnedLine` call disabled. The test failed with `STRONG_SHAPE_NO_LABEL`, the owner's result. The call was then restored.
- `mvn -o -T 2 -Pdev-build -pl securedoc-domain,securedoc-application,securedoc-infrastructure -am test`: exit 0. Domain 215, application 1,191, infrastructure 498 (109 skipped, the database tests), 0 failed.
- `mvn -o -T 2 -Pdev-build -pl securedoc-api -am test`: exit 0. API 1,447 (201 skipped), 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

Left for the round's merge proof: full backend verify with Postgres, traps, and B's replay of owner-2026-12-09/4. No frontend change.

## Tests

`Task0324TurnedLabelTest` (infrastructure, new, 5). The generator's page (made-up values), with docTR's own reading of it (text and boxes, 2550 x 3301) and the page's own lines OCR did not read, as `HiddenNativeText.with` adds them:

- owner's note: covered (red before: STRONG_SHAPE_NO_LABEL);
- label in brackets after the value: covered;
- no label on the line: a person, as before;
- "Ref" before it: OTHER_LABEL_CLAIMS (an SSN keeps its person);
- the body's words to the right of the note never label it.

## Files changed

- `backend/securedoc-application/.../detection/ownlabel/TurnedLine.java` (new).
- `backend/securedoc-application/.../detection/ownlabel/OwnLabelRule.java`: `evidence` asks `TurnedLine.of`.
- `backend/securedoc-application/.../detection/ownlabel/PageWords.java`: `placed`.
- `backend/securedoc-infrastructure/src/test/.../extraction/Task0324TurnedLabelTest.java` (new).
- `docs/architecture/maps/01-detection/01-rules.md`: the 0324 entry. `docs/work/0324-task.md`, this report.

## Commits

See `git log feature/0324-turned-label` (one commit for the change, its map and this report).
