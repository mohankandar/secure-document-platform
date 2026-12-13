# 0366 report: the final check no longer proposes a passport's zone row as a licence when passport numbers are off (v6e-06)

**Problem.** B's v6e-06 test (13 Dec 16:59): with passport numbers off, round 18 proposed a DRIVERS_LICENSE_NUMBER on `-01-passport` page 1 in 3 of 3 runs; round 17 did so in 0 of 3. Accepted as proposed, it covers a must-not value.

**Cause (debug trace, run 20261213-215616).**
- The vision model's box over the second zone row was 0.28 wide in round 18 (0.19 in round 17). It reached past the number field.
- In the box, the finished page's OCR words were:
  - the row's start "9394269510USA" (confidence 0.995);
  - OCR's reading of the cover over the date of birth, "0USAMBN" (confidence 0.0), left out of the row as a word over one already taken;
  - the start of the row's next word "2F2909107<<<…" (confidence 0.70).
- `VisionFindings.onlyAPassportNumberField` (0199/0206) treated a digit in the box as a value whenever it was not in the row's own word, or lay in the row past place 10. So the "0" of the unread cover word, and the "2" of the date of birth's check digit (place 19), made it hold. With passport off, the stand-in kind was a licence.

**Fix (design chat 17:08 (3)).** In `onlyAPassportNumberField`:
1. A word read below 0.5 that lies, for at least a quarter of its width, over a second row's word (its centre within that word's height) is no reading (`overAZoneRowWord`). OCR's letters over a cover are not a value.
2. A second row's digit at places 19 to 27 (the date of birth's check digit, sex, expiry date and its check digit, ICAO 9303 TD3) is no value of any kind. This applies only when one place was measured on a row read to at least 42 of its 44 places. A row read in part gives too small a place (v6-24 in `Task0199PassportFieldTest`), and then every such digit is still held.

**Still held:**
- the date of birth (places 13 to 18);
- the optional personal number (28 on);
- any readable word in the box that is not the row's;
- an unread word beside the row rather than over it;
- a first row that is not a passport's.

The DOB on the photo ID (`-05-photo-id`) is a different item and is not touched.

**Not a switch:** it narrows a fail-closed guard for one shape, a passport's zone row with its own kind off. Every other digit stays held. It sits under the 0199/0206 rule, which has no switch either.

**Tests.**
- New `V6e06ZoneRowUnreadWordTest` (5), word places from the v6e-06 trace, made-up values:
  - `anUnreadWordOverTheRowIsNoReadingSoTheNumberFieldIsNotHeld` and `aDigitAtThePersonalNumberPlacesIsStillHeld` (its first assertion, places to 27) **fail without the fix** (run on the old `VisionFindings.java`: 2 of 4 red, `expected <true> but was <false>`).
  - `aReadableWordOverTheRowIsStillAReading` (the cover word read at confidence 0.9: held) and `anUnreadWordBesideTheRowNotOverItStillCounts` (held) pass both ways.
- Added after C's second look (17:14): `rowsOfThirtyPlacesKeepEveryDigitAtPlaces19To27Held`. In a TD1 card's second row, places 19-27 are optional data (a national ID). A passport-shaped pair read to 30 places, with digits only at 19-27, is held; a TD1 card ("I<") is held. With the 42-place condition removed, the test fails (`expected <false> but was <true>`), so it pins the condition.
- **Said plainly:** my first build broke `Task0199PassportFieldTest.rowsOcrReadAsSeveralWordsCountAcrossThem`, where the date of birth in a row read in part was let go. I did not change that test. I added the row-read-whole condition (fix 2) so it is held again.
- I also moved one value in my own new test: the beside-the-row word at 0.31 overlapped the row's next word by more than a quarter of its width, so the test did not test what its name says. It is now at 0.276.

**Commands (in `lv-a-zoneguard/backend`).**
- `mvn -o -q -Pdev-build -pl securedoc-application test "-Dtest=V6e06ZoneRowUnreadWordTest,Task0206MrzFieldPositionalTest,Task0199PassportFieldTest" -Dsurefire.failIfNoSpecifiedTests=false`: exit 0, 15 tests, 0 failures (after C's test; 14 before).
- `mvn -o -q -Pdev-build -pl securedoc-application test`: exit 0, **1360 tests, 0 failures, 0 errors**.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=*SecondCheck*,*FinalCheck*,*Vision*,*Passport*,*Mrz*" -Dsurefire.failIfNoSpecifiedTests=false`: exit 0, **44 suites, 295 tests, 0 failures**.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar (design chat 17:08), still to run:**
- v6e-06 clean 3 of 3 on round18 + 0366 (B reruns it);
- v6 sets and traps, 0 new leaks;
- the DOB on the photo ID still proposed.

**Map.** `01-detection/05-redaction.md`, item (b), after 0206. Register: LV-322.

No other product's name or behaviour in code.
