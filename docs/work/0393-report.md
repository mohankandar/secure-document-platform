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
