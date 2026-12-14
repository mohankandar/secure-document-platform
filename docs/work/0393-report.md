# 0393 report: a licence's document discriminator under its field code is no licence number (pkg/ID-1, commit 1)

**Task.** Design chat 13 Dec 22:37 (4): licence document discriminators covered as the licence number (3 on b1: "AUDIT", DD numbers; vision / AI+label / final check paths); fix under 0353's field codes; PoC on replay; 0 licence numbers lost. Branch `pkg/ID-1` from `merge/round18` (`b56bd7e7`).

**Causes (from the traces, `queue/docs/0393-poc/result.md`):**
- **ts1w-50 Kansas, vision:** OCR read the code "DD" inside the picture AI's box, so the item went to a person (LABEL_NOT_RECOGNISED). Fixed here.
- **ts1w-25 Michigan "AUDIT", the clerk:** the AI's answer has no proof, so the run goes to a person. Proposal for the design chat.
- **ts1w-39 Oregon, the date of birth's cover:** the cover reaches 0.0037 into the DD row. Proposal for pkg/LAYOUT.

**Fix, behind `securedoc.detection.vision-label-in-box.enabled` (default off).**
- `VisionFindings.ruledOutByOwnWords` (0194) also applies when the page's characters in the box are the model's own label and then exactly its value (`labelThenValue`).
- The characters before the value must be the label's letters (field numbers aside, "5" read as "51"), and the label must have letters.
- **At most 2 digits before the value** (C's review 22:54, design chat 22:57 (4)): a field number is 1-2 digits; a longer run is another number between the code and the value, so no rule-out.
- The rule-out itself is unchanged: the own-label rule must drop the row "label value" as OTHER_LABEL.
- Wiring: `DetectionSettings.VISION_LABEL_IN_BOX`, `AssistantConfig` → `SensitiveDataDetectionService.withVisionLabelInBox`, startup `visionLabelInBox`.

**PoC** (rerun after the 2-digit limit: the same 4 changes). All 510 picture-AI proposals in the 6 traced rounds, decided by the product's `VisionFindings.decide` on each page's OCR words, before and after: 4 change (this item, one per round), PERSON to DROP; 0 true values change.

**Tests.** `Task0393VisionLabelInBoxTest` (3, the page's words as OCR read them):
- off → a person (LABEL_NOT_RECOGNISED); on → dropped;
- the licence number under "4d DLN" is never dropped;
- `labelThenValue`: true for the field number read otherwise; false for more than 2 digits before the value ("DD 99999 …", "515 DD …"; red without the limit), when the value isn't last, when other letters stand before it, when there is no label in the box, or when the label has no letters.
- `TaskC3DetectionSettingsTest`: 15 settings, `visionLabelInBox`.

**Commands** (single classes; the overnight 60 runs):
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0393*,TaskC3DetectionSettingsTest,VisionFindings*,Task0194*,Task0344*" -Dsurefire.failIfNoSpecifiedTests=false`: Task0393 3, TaskC3 2, Task0194ReadByOcrTest 2, Task0194ModelLabelRuleOutTest 6, Task0194OverRedactionTest 9, Task0194FinalCheckReadsByOcrTest 2, Task0344ChecksumRunTest 12, VisionFindingsTest 15: 0 failures.
- Full build: after the overnight.
- `check-refs.py`: 0 broken.

**Bar (B):** b1 with the switch on: ts1w-50's DD neither covered as proposed nor in Review; every licence number covered as before; 0 new leaks or wrong covers.

**Map.** `01-detection/04-ocr-vision.md` (0393 under 0194). REGISTER LV-333. Trial-switches row.

No other product's name or behaviour in code.

## Commit 2: Michigan "AUDIT" as another field's label (design chat 14 Dec 00:00 (3a))

**Cause (trace, corrected).** In 0379 I put this on the clerk; that was wrong. In 5 of 5 rounds the labeller drops the number (NO_LABEL), and the **final check's rules** hold it (`HOLD worker=manager-rules kind=ID reason=LEFT_READABLE`). The finished file's text layer reads the card's small-caps "AUDIT" as "aupiT", which is no label. So the rule took the title "DRIVER LICENSE" on the line above as the number's own label (LINE_ABOVE) and covered it. OCR reads the same word as "auolt", and the python reading as "AUDIT".

**Fix, behind `securedoc.detection.id-discriminator-label.enabled` (default off).**
- The language pack's new `id-discriminator-label` line is: audit, aupit, auolt (the card's readings, seen in 5 of 5 rounds), document discriminator, doc discriminator, discriminator, discrim.
- With the switch on, these phrases join the other-label table (`KindLabels.other`), so the number after them on its row is another field's value. This holds on every path that uses the own-label rule, including the final check's.
- Wiring: `DetectionSettings.ID_DISCRIMINATOR_LABEL` → `AssistantConfig` → `SensitiveDataDetectionService.withIdDiscriminatorLabel` → `OwnLabelRule.idDiscriminatorLabels` → `KindLabels.idDiscriminatorLabels`. The startup line shows `idDiscriminatorLabel`.
- The page-replay tool gets `REPLAY_ID_DISCRIMINATOR_LABEL` (test scope).
- (b) "DD" alone (other states' "5DD") is not added (design chat: no for now).

**PoC on replay** (page-replay tool, AI off, ts1w-25 p8 `-08-us-dl`, page 1):
- off: `FINAL_CHECK_HELD kind=ID reason=LEFT_READABLE` (BEFORE_REVIEW and BEFORE_KEEPING), `REPLAY_KEEPING kept=false held=1`. This is the round's hold.
- on: the rules decide the number as OTHER_LABEL in detection and in both final checks; `kept=true held=0`. The date of birth is still covered, and the licence number's own decision is unchanged.
- The traces: "audit"/"discrim" stand on 5 traced licence pages, always on a must-not discriminator's row and never before a true value. "aupit"/"auolt" occur only on this card.

**Tests.** `Task0393AuditLabelTest` (3, the card's words placed as the text layer places them, a synthetic number):
- off: covered under "DRIVER LICENSE" (today's behaviour);
- on: dropped after "AUDIT", "aupiT", "auolt", "DOCUMENT DISCRIMINATOR" or "Audit";
- on: a licence number under "DL" or "LIC NO" is still covered.
- Red check: with `KindLabels.idDiscriminatorLabels` ignoring the switch, the on test fails (expected DROP, was COVER).
- `TaskC3DetectionSettingsTest`: 17 settings, `idDiscriminatorLabel` off/on.

**Commands** (single classes; the overnight runs):
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0393AuditLabelTest,Task0317LabelTablesTest,Task0168LabelSpellingsTest,Task0247AddressStateNoLicenceLabelTest,OwnLabelRuleEvaluateTest,OwnLabelRuleDecideTest,Task0177IdCardLabelsTest,Task0174OtherLabelFitsKindTest,LicNoFieldCode0237Test,TaskC3DetectionSettingsTest,Task0375IdBarcodeCoverDetectionTest,Task0313LanguagePackDateRoleTest" -Dsurefire.failIfNoSpecifiedTests=false`: 12 classes, 89 tests, 0 failures.
- Replay: `REPLAY_FILE=<ts1w-25 -08-us-dl.pdf> REPLAY_PAGES=1 REPLAY_AI=off REPLAY_ID_DISCRIMINATOR_LABEL=off|on mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest=PageReplayTool`.
- `check-refs.py`: 0 broken. Full build: after the overnight.

**Bar (B):** ts1w-b1 with the switch on: ts1w-25's AUDIT number neither held nor covered; every licence number covered as before; 0 new leaks or wrong covers.

**Map.** `01-detection/01-rules.md` (after 0325). REGISTER LV-333 (Michigan fixed behind the switch). Trial-switches row.

No other product's name or behaviour in code.
