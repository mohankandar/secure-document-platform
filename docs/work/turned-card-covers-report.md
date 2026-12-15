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
