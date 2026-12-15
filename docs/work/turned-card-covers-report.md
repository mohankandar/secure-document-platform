# T37: turned card covers (behind a switch)

Order: design chat 14 Dec 19:27 (option 1, build behind its switch). Design: `queue/docs/tilted-card-poc/design-c-turned-covers.md`; PoC `result-c.md` (bars 1-3 passed).

## What changed

- **Switch** `securedoc.redaction.turned-card-covers.enabled`, default **off** (`DetectionSettings`, `ManagerConfig`, STARTUP_SETTINGS `turnedCardCovers=`). Replay: `REPLAY_TURNED_CARD_COVERS`.
- **`TurnedCardCovers.shape`** (new): a vision card-number cover keeping no digits becomes a rectangle along the card's slope. This happens only when every one of these holds:
  - Inside the cover, the digit-only words read at 0.90 or better form at least 3 groups.
  - The groups hold 13-19 digits in all and pass Luhn.
  - A least-squares line through the group centres leaves each centre within 0.15 of the text height.
  - The line's angle is 2-20°.

  Otherwise the cover stays as it was.
- **`RedactionTarget`** carries the shape (`Quad turned`). Its upright box is the box around the shape. A cover that keeps digits is never turned (both ways throw).
- **Every "under a cover" test asks the cover's own shape** (`areaWithin`, `area`, `shareOf`). This covers SecondCheck's own cover, looped cover, any cover, on a cover and covered value, and also `TurnedLineCopies.shareUnder` and `SamePageCopies`. `SecondCheck.covers` leaves a turned cover out, so a digit in its corners is never excused. For an upright cover every test gives the same result as before.
- **Burn:** the shape is filled as a polygon plus a 1.5 px edge. **Verification:** the shape is sampled inside, shrunk by the interior margin.
- **Log** `TURNED_CARD_COVERS moment= pagesRead= turned=` (counts only) and `TURNED_CARD_COVERS_NOT_READ`. Trace step `redaction.turnedCover`, and `turned` on each traced target.
- **Maps:** `01-detection/05-redaction.md` 5d, and `14-build-ci-tools.md` (replay switch).

## Proof

From `backend/`:

- `mvn -o -q -Pdev-build -pl securedoc-api -am test-compile`: exit 0.
- `mvn -o -Pdev-build -pl securedoc-api -am test "-Dtest=TurnedCardCoversTest,TurnedCoverSecondCheckTest,TurnedCardCoverBurnTest,TurnedLineCopiesTest,Task0395SamePageCopiesTest,TurnedTextVerificationTest,BurnTurnedWordsTest,OperationsLogLinesTest,TaskC3DetectionSettingsTest,Task0316*,FinalCheck*,Task02*,SecondCheck*" -Dsurefire.failIfNoSpecifiedTests=false`: exit 0.
  - application: 314 run, 0 failed.
  - infrastructure: 72 run, 0 failed, 1 skipped (as before).
  - api: OperationsLogLinesTest 26, TaskC3DetectionSettingsTest 2 (46 settings, `turnedCardCovers=off`, flipped `on`) and Task0316OneReviewStopTest 12, all green.
- New tests:
  - `TurnedCardCoversTest` (12): shape at 10°, its corners free. Each of these leaves the cover upright: an angle of 1° or 25°, a Luhn fail, 2 groups, low confidence, a group off the line, a kept cover. It also tests upright geometry unchanged and turned geometry.
  - `TurnedCoverSecondCheckTest` (1).
  - `TurnedCardCoverBurnTest` (1): the band is black, the upright box's corners stay white, and the verification passes.
- **Said plainly:** the first run failed one of my own new assertions (`anUprightCoverIsAskedAsBefore`, expected 0.5 but got 0.25). The code was right: the box asked has a quarter of its area under the cover. I fixed the expected value, and the second run passed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Not yet proved

- The replay on all earlier cases and the a15 run are B's (owner 19:08: a replay on all earlier cases first). B judges ts1w-25's expiry by eye as well as by the scorer.
- No scorer threshold was changed.

No other product's name or behaviour in code.

## After C's look (14 Dec 19:55): both changes in, the first in another form

- **The must: the groups are the whole value.**
  - C asked to turn a cover only when the groups' digits equal the cover's covered value. I built that, and it **never turned a vision cover**: `VisionFindings` places a vision card by its box with offsets 0,0, so its cover has no covered characters. A replay of ts1w-25 p1 showed `turned=0`.
  - **What is in now:**
    - Where a cover carries its value (a rule's finding), its digits must equal the groups'.
    - For every cover, also: no other word with a digit inside the cover lies on the card's line (a group read below 0.90 or with a letter). This is C's case.
    - The groups run along at least 0.8 of the cover's own length on that line, which catches an end group not read at all. The 0.8 comes from ts1w-25 (0.92), where a missing 4-digit end group gives about 0.69.
  - Each check that fails leaves the cover upright.
- **The should: a floor on the thickness.** The text height must be at least 0.6 × the tallest group box's height × cos(angle). For a tight four-digit group this holds up to about 13°; steeper, the cover stays upright (the cases seen are 3.5° and 11°).
- **Tests:** `TurnedCardCoversTest` 12 → 18 cases:
  - a group read low at an end, with and without a covered value;
  - an end group not read;
  - a covered value that is not the groups';
  - a loose box;
  - a vision cover with no value that turns on the geometric checks.
- **Proof** (from `backend/`): the same targeted command as above, exit 0. application 320 run with 0 failures (TurnedCardCoversTest 18), infrastructure 72 with 0 failures and 1 skipped, api green.
- **Replay** (`queue/docs/tilted-card-poc/t37_replay.sh`): ts1w-25 p1 with recorded answers and the python reading, switch off, then on.
  - **On:** `TURNED_CARD_COVERS moment=FINAL pagesRead=1 turned=1`, `redaction.turnedCover` at 11.0° with 4 groups. The final check held 0, both before review and before keeping.
  - **In `kept.pdf`** (`queue/docs/tilted-card-poc/t37-kept-offon.png`, off above, on below): the band covers every digit of the card number. The expiry line and the name stay readable. With the switch off, the upright box covers the expiry and half the name.
