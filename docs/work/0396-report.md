# 0396 report: signing dates covered as a date of birth (pkg/DOB-1)

**Task.** Design chat 14 Dec 00:42 (2): signing dates covered as a DOB (ts1w-23, -52, -56 p2 in the overnight 60; they swap in and out between runs). Cause from a traced run, then check on the replay whether date-role (0313 (b)) already drops them; own switch only if it doesn't.

**Causes.** Round 030002 (as proposed) has 6 signing-date wrong covers, all as a date of birth:
- **4 rescission notices** (ts1w-09, -12, -17, -52): 3 by the own-label rule, 1 by the final check. Each notice prints "THIS IS A CONTROL DOCUMENT: no Social Security number, date of birth or bank information appears on this page" right above the purchaser's signing date. The rule took "date of birth" in that sentence as a column header (COLUMN_HEADER).
- **2 Arizona state disclosures** (ts1w-23, ts1w-56 p2): by vision. In the candidate run (051656, date-of-birth-place on), ts1w-56 p2's date-of-birth items are dropped. ts1w-23 had not finished at writing.

**Replay** (page-replay tool, python reading as in the round, AI off, the 4 notices):
- off: the signing date covered (3) or held (1);
- date-role (0313 (b)) on: **no change on any of the 4**;
- date-of-birth-place (0325 (a), the 0363 trial; on in the candidate profile) on: **3 of 4 let go**;
- the 4th (ts1w-12, a scan) still goes to a person. OCR read "datc of birth", a near miss (0229) that skips 0325 (a)'s running-text test, and as proposed it is confirmed. So it gets its own switch.

**Fix, behind `securedoc.detection.near-miss-prose.enabled` (default off).**
- A near-miss or one-letter-off label in the row above a value labels nothing when its words stand in running text (`inRunningText`, 0325 (a)).
- This applies only to a value that another label claims (here its own "Date" caption below). A value with no other label keeps its person ("please write your date of birth below").
- `OwnLabelRule.nearMiss` → `nearMissOwnLabel` / `ownLabelOneLetterOff` with `skipProse`; `foundWords` finds the matched words.
- Wiring: `DetectionSettings.NEAR_MISS_PROSE` → `AssistantConfig` → `SensitiveDataDetectionService.withNearMissProse`; startup `nearMissProse`; replay tool `REPLAY_NEAR_MISS_PROSE`.

**PoC on replay:**
- With date-of-birth-place + near-miss-prose on, the 4 notices are kept, and none of the signing dates is covered or held.
- 0 true lost: 14 random non-typed documents with true dates of birth (seed 396; licences, IDs, credit apps, disclosures, contracts), near-miss-prose off vs on (date-of-birth-place on in both): every date-of-birth decision identical.
- 4 of those 14 stop on LV-RED-005 both ways (0395's groups A and B, unrelated).

**Tests.** `Task0396NearMissProseTest` (5, word boxes from ts1w-12's python reading, a synthetic date):
- off: a person (LABEL_NOT_RECOGNISED);
- on: dropped;
- on: a misread label standing alone, and a value with no other label, still go to a person;
- `foundWords`.
- Red checks: without the prose test, on → PERSON (fails); without the other-label condition, the no-caption value → DROP (fails).
- `TaskC3DetectionSettingsTest`: 18 settings, `nearMissProse` off/on.

**Commands** (single classes until the overnight ends):
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0396NearMissProseTest,Task0325DateOfBirthPlaceTest,OwnLabelRuleEvaluateTest,OwnLabelRuleDecideTest,Task0236SsnCaptionNearMissTest,Task0251SsnCaptionNearMissTest,OneLetterOffLabel0244Test,LabelAfterInBrackets0244Test,Task0168LabelSpellingsTest,Task0193OneDigitOffTest,TaskC3DetectionSettingsTest,Task0313LanguagePackDateRoleTest" -Dsurefire.failIfNoSpecifiedTests=false`: 12 classes, 113 tests, 0 failures.
- Replays: `REPLAY_FILE=<pdf> REPLAY_AI=off REPLAY_READING=python REPLAY_DOB_PLACE=on REPLAY_NEAR_MISS_PROSE=off|on mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest=PageReplayTool`.
- `check-refs.py`: 0 broken. Full build: after the overnight.

**Bar (B, with pkg/DOB-1, not before Wednesday):** ts1w with date-of-birth-place + near-miss-prose on: 0 signing dates covered or held as a DOB on the rescission notices; every true DOB covered as before; 0 new leaks or wrong covers.

**Map.** `01-detection/01-rules.md` (after 0325). REGISTER LV-336. Trial-switches row.

No other product's name or behaviour in code.
