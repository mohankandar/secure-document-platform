# 0368 report: a label after the value counts only when it is near; every labeller drop names its reason

Task 0368 (design chat 13 Dec 17:45; plan accepted 18:45, with a third open branch allowed). Branch `feature/0368-label-near-and-drop-reasons` from `origin/merge/round18` `b56bd7e7`.

**Problem.** In the b1 rerun (round 215952), ts1w-02's points contract delivered a date of birth readable (as proposed).
- The date stands directly under "Date of Birth", at the same left edge.
- The labeller dropped it with no reason (`DROP, reason=null, labelWords=null`). It did the same in 192415, where the file was not delivered (the case stopped), so it was not scored then.

**Cause (reproduced offline on the page's real words, `queue/docs/gap-poc/`).**
- `OwnLabelRule.afterOnRow` takes the first label word right of the value on its row, however far away.
- "Mobile", the header of the next column (0.39 page widths right, the phone below it), sits on the date's row. It became the value's other label, nearer than "Date of Birth" above, and `decide` dropped the weak-shape date.

**Fix 1, behind `securedoc.detection.near-label-after.enabled` (default off; it changes covers).**
- In `afterOnRow`, when the first word right of the value starts more than 3 of the value's heights past its right edge, there is no label after the value (`OwnLabelRule.farRight`).
- A label one space after the value ("07/14/1961 DOB") still counts.
- Wired like the other detection switches: `DetectionSettings.NEAR_LABEL_AFTER`, `AssistantConfig` → `SensitiveDataDetectionService.withNearLabelAfter`, STARTUP_SETTINGS `nearLabelAfter`.

**Fix 2, safety net, no switch: every drop names its reason.**
- New `DropReason`: MASKED, OTHER_LABEL, NO_LABEL, ITIN_UNDER_OTHER_LABEL, OTHER_KINDS_CAPTION, NOT_THIS_KIND, LAST_FOUR_FINAL_CHECK, DATE_ROLE.
- It is the fourth component of `Outcome`. `Outcome.drop()` is now `drop(DropReason)`, and a drop without a reason is refused (`IllegalArgumentException`).
- All 9 drop sites name theirs (8 in `OwnLabelRule`, 1 in `OwnLabelRuleReader` for 0313 (b)'s date role). The trace's DECIDE line prints it (`dropReason=OTHER_LABEL`).
- It is not a `ReasonCode`: those say why a person decides, and the Review screen and `VisionFindings` read a null reason as "covered".

**PoC (owner rule, before building).** 643 own-label cases of b1 + fs1w, plus this page, through the app's own rule (`queue/docs/gap-poc/result.md`).
- Exactly 2 decisions change, the same at a limit of 2, 3 and 5 heights:
  - this date of birth, DROP → COVER;
  - fs1w-10 #229, a routing number proposed as an account number and covered only through the next column's "Account number". It is now no longer covered by luck; the picture AI holds it.
- 0 must-not changes.

**Tests.**
- New `Task0368NearLabelAfterTest` (4, then 5 after C's look):
  - `theNextColumnsHeaderFarRightIsNoLabelOfTheValueSoItsOwnLabelAboveCovers` (the points contract's word places, a made-up date): off → DROP `OTHER_LABEL`, on → COVER "Date of Birth". **It fails without the fix**: with the `farRight` line removed, `switch on: Outcome[decision=DROP, …, dropReason=OTHER_LABEL]`.
  - `aLabelRightAfterTheValueStillCounts` (both switch states cover).
  - `farRightIsMeasuredInTheValuesHeights`.
  - `everyDropNamesItsReason`.
- **Changed tests, said plainly:**
  - `OwnLabelRuleDecideTest.outcomesCarryReasonsOnlyForAPerson` now calls `Outcome.drop(DropReason.NO_LABEL)`, and asserts that a drop with no reason is refused.
  - `Task0235OtherLabelAboveTest.aRoutingShapeUnderAPassportCaptionIsThePassportsNumber` now expects `Outcome.drop(OTHER_KINDS_CAPTION)`. That is the same decision with its reason named (stricter).
  - `TaskC3DetectionSettingsTest`: 14 → 15 settings, and `nearLabelAfter=off` in STARTUP_SETTINGS.

**Commands (in `lv-a-0368/backend`).**
- `mvn -o -q -Pdev-build -pl securedoc-application test "-Dtest=Task0368NearLabelAfterTest,OwnLabelRuleDecideTest,Task0235OtherLabelAboveTest" -Dsurefire.failIfNoSpecifiedTests=false`: exit 0, 20 tests, 0 failures.
- `mvn -o -q -Pdev-build -pl securedoc-application test`: exit 0, **1360 tests, 0 failures, 0 errors**.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=*OwnLabel*,TaskC3*,*Detection*,*WorkerTrace*,*DateRole*,Task0313*,Task0325*,*SecondCheck*,*FinalCheck*,*Vision*" -Dsurefire.failIfNoSpecifiedTests=false`: exit 0, **57 suites, 433 tests, 0 failures**.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**C's second look (18:57), fixed.** With the first word far right, `afterOnRow` threw away the value's **own** label too, so a weak value labelled only by a right-aligned own label ("447100982231 ...... Account Number") dropped (`NO_LABEL`) where it was covered before. Now only another kind's label far right is ignored (`afterOnRow(kind, …)`: `if (far && !phrase.kinds().contains(kind))`). New test `theValuesOwnLabelFarRightStillCovers` (5 heights away; covered with the switch off and on). **It fails without this fix**: `switch true: Outcome[decision=DROP, reason=null, labelWords=null, dropReason=NO_LABEL]`. The PoC's 2 changes are unaffected (both far labels are another kind's).
- `mvn -o -q -Pdev-build -pl securedoc-application -am test "-Dtest=Task0368NearLabelAfterTest,OwnLabelRule*Test,Task0235*Test,Task0167*Test,Task0169*Test" -Dsurefire.failIfNoSpecifiedTests=false`: exit 0 (Task0368 5/5, OwnLabelRuleEvaluate 28/28, OwnLabelRuleDecide 11/11, Task0235 suites 16/16).
- `mvn -o -q -Pdev-build -pl securedoc-application -am test`: exit 0, **domain 238, application 1361, 0 failures, 0 errors**.

**Bar (plan), still to run.**
- The ts1w-02 date of birth covered (b1 rerun with the switch on: b1 fixes + 0368 + 0363, traced).
- On the harness: 0 must-not newly covered; the only lost cover (#229) held, not leaked.
- b1 with the switch on: 0 new leaks, 0 new wrong covers.
- trial-switches.md row: C.

**Map.** `01-detection/01-rules.md` ("One evaluator for every path", "Own label by position"). Register: LV-323.

No other product's name or behaviour in code.
