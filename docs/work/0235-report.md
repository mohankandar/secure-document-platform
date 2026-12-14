# Report 0235: the v6e over-redaction fixes

Date: 2026-12-05
Branch: `feature/0235-v6e-fixes`, from `next` `27dd2e7d`. Not merged (B benchmarks the branch).
Asked by: the design chat, QUEUE-A 23:18 (owner 23:16: OK for the v6e fixes tonight), from A's analysis (QUEUE-A 22:52) of B's overnight benchmark (QUEUE-B 22:21, 23:10, 23:11).

## What changed
1. **A cover stays in its value's row band** (v6e-12: a licence number's cover cut the date in the row above).
   - Cause, from the replay: the text finding (the reader's words, top 0.1915) was merged with the vision model's box of the whole cell (top 0.183). The union reached the date above, whose bottom is at 0.1901.
   - Fix: `VisionFindings.inReaderWordsBand`, called from `union`. Where exactly one of the two places is the reader's own words, the merged box keeps the union's width. Its top and bottom stay within those words' box grown by `MARGIN` (0.004). It is never smaller than the words plus the margin. Without the reader's words it is as before.
2. **0229 (b) narrowed** (v6e-22, and v6d's photo ID: an ID card's document discriminator).
   - The replay's trace shows the vision model labelled the "5 DD" value with "4d DL", the caption of the licence row.
   - Fix: no TWO_LABELS_CLAIM hold when two things are both true:
     - the page's other label stands on the value's own row, directly before it, read as itself (`OwnLabelRule.labelBeforeOnRow`; a glued field code "5DD" counts; a card's misread "DL" does not);
     - the model's label words stand exactly on another row (`OwnLabelRule.labelOnAnotherRow`).
   - The item is then dropped, as before 0229 (b). A caption the page misread (v6e-16) still goes to a person.
3. **Another sensitive kind's caption on the line above** (v6e-30: a passport number that is also a valid routing number, under "Passport No.", passports off).
   - Fix, in `OwnLabelRule.decide(kind, evidence)`: a strong shape with no own label, under a sensitive kind's label on the line above (the value alone on its line), is dropped for this kind. The other label claims a value only when the value fits that kind (0174). When that kind is on, its own rule covers the value; when it is off, the value is left readable.
   - Unchanged:
     - an SSN or ITIN (option B, 30 Nov);
     - a rule-out caption ("Reference"): still OTHER_LABEL_CLAIMS;
     - a label on the value's row;
     - no label at all: still STRONG_SHAPE_NO_LABEL.
   - **Not shown:** the overnight run held this value as STRONG_SHAPE_NO_LABEL, a reading that found no label at all (the trial file's text layer). My replay found the label ("Passport", line above, OTHER_LABEL_CLAIMS) and could not reproduce that reading. If B's run shows STRONG_SHAPE_NO_LABEL there again, that reading needs its own look.
4. **An MRZ row is never a check line** (v6e-30).
   - Cause: the check-line reader's two boxes each covered part of MRZ line 2. OCR reads the line as one long word whose centre is outside both boxes, so `textIn` saw no words and each item went to a person as CHARACTERS_UNSURE.
   - Fix: `VisionFindings.decided` drops a check-line item (not a date of birth or passport number) whose row is an MRZ line (`mrzLine` on the new `OcrLabelBinding.rowThrough`, the whole row the box touches).
   - Confirmed in the replay: both items `vision.dropped MRZ_LINE`.
5. **Reading service connects** (B 23:11: 3 pages CONNECT_FAILED with the service up).
   - `ReadingServiceClient` keeps the exception's class, and its cause's, never the message.
   - The log line is now `READING_FALLBACK page= reason= cause= reading=STANDARD` (debug trace `reading.fallback` gets `cause` too).
   - The service's `ReadingServer` keeps up to **64** connections waiting (Python's default is 5). The reads themselves are still limited by `--max-reads`.

**Scorer** (`test-tools/owner-run/must-not.mjs`, used by `scoreV6Page`):
- A must-not value is read and placed with OCR's look-alikes folded (o/0, i/l/1, s/5). This applies to must-not values only, so no value to cover is read more loosely.
- The k-th must-not value with the same characters on a page is judged at the k-th place of them, in reading order.
- A value that OCR places nowhere on the original page, that only the original's readers read, and that no finding covers is **`reading differs`**. It is counted in its own row of the set table and the v6 line, never as kept or wrongly covered.

**Maps:**
- `01-detection/04-ocr-vision.md`: (1), (2), (4), (5);
- `01-detection/01-rules.md`: (3);
- `14-build-ci-tools.md`: `must-not.mjs`;
- `docs/install/READING-SERVICE.md`;
- the owner-run README's test line;
- REGISTER **LV-300**. 0232's branch uses LV-299, so the number is skipped here.

## Replays (live Qwen, python reading, debug trace; GPU used with B's agreement, MERGE-SLOT 23:24)
| Page | Before the fixes | With the fixes |
|---|---|---|
| v6e-22 p1 | `finalCheck.vision.twoLabels` other "5DD", own "4d DL" (the cause of (2)) | not replayed |
| v6e-30 p1, entity kinds | not replayed | both check-line items `MRZ_LINE`; the final check held the routing finding (OTHER_LABEL_CLAIMS "Passport"), the ID item (CHARACTERS_UNSURE) and ITEMS_NOT_PLACED |
| v6e-12 p1 | the boxes behind (1) | not replayed |

- The v6e-30 run "with the fixes" had only (4) in it. (3) came after it.
- The v6e-30 page holds more Review causes than the ones fixed here. They are for the Review list after 0235.

## Tests
- New, application module:
  - `Task0235MrzNotACheckLineTest` (4);
  - `Task0235OtherLabelAboveTest` (5);
  - `Task0235TwoLabelsOtherRowTest` (4);
  - `Task0235CoverRowBandTest` (3).
- **Red side:** the same tests with the main code as on `next`. The two helper-only tests were left out, since those helpers are new. Result: 14 run, **6 failed**, one or two per fix. Everything was then restored.
- Changed existing tests:
  - `Task0218ReadingServiceTest`: two log-line assertions now include `cause=-`, and one new assertion checks that a refused connect gives cause `ConnectException`.
  - `measures.test.mjs`: the set measures now carry `readingDiffers: 0`.
- Reading service: new `ConnectsTest`, 32 connects at once, all answered, and the queue is 64.
  - Its red side (the old server) did not finish within 5 minutes; I stopped it.
  - The test only proves the new server takes 32 at once; it does not show the old one refusing them.
- Scorer: new `must-not.test.mjs` (4).

## Commands run (in `C:\dev\lexavault\lv-a-0235`, below-normal priority)
- `mvn -o -B -Pdev-build -pl securedoc-application -am test -Dtest=<list> -Dsurefire.failIfNoSpecifiedTests=false`, several lists:
  - `Task0235*,Task0193*,Task0199*`: 29 run, 0 failed.
  - `Task0235*,Task0229*,Task0193*,Task0184*,Task0195*,*VisionFindings*,OwnLabelRule*,Task0177*,Task0178*`: 138 run, 0 failed.
  - `Task0235*,OwnLabelRule*,Task0229*,Task0188*,Task0174*,Task0169*,Task0191*`: 83 run, 0 failed.
  - `Task0235*,*VisionFindings*,Task0131*,Task0163*,Task0178*,Task0198*`: 49 run, 0 failed.
  - Along the way:
    - 1 failure from my own test page: its "5 DD" label was found as `ID_FIELD_CODE`, not `SAME_ROW_BEFORE`. The check now looks at the row itself.
    - 1 failure from a bug in my "unchanged" test in `inReaderWordsBand`.
    - 1 failure from a wrong bottom expectation in my test.
- `python reading-service/test_reading_service.py`: 15 run, 0 failed.
- `node --test` on the scorer's 8 test files: 50 run, 0 failed.
- `python -I docs/architecture/maps/check-refs.py .`: 0 broken.
- Full verify: `mvn -o -B -Pdev-build clean verify`, Postgres tests against a throwaway container (`lv-a-0235-pg`, removed afterwards): **BUILD SUCCESS** in 17:28.
  - domain 176, application 955, scan bridge 149, infrastructure 370 (2 skipped), API 1267 (10 skipped);
  - 0 failures, 0 errors.

## Checks
- No schema change, no new dependency.
- No other product's name or behaviour in code.
