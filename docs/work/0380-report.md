# 0380 report: a card's copy read with one digit wrong is that card (ts1w-13's margin copy)

**Task.** Design chat 13 Dec 21:36: after 0389 found that ts1w-13 STOPS (LV-RED-005) in every round, 0380 is batch 1's blocker, built next. Package `pkg/CARD-1` (owner 21:36: one branch per data type, each fix its own commit and switch), from `merge/round18` `b56bd7e7`; 0380 is its first commit. Plan: `queue/docs/0348-poc/0380-plan.md`; PoC: `queue/docs/0348-poc/nearcard-result.md`.

**Case.** ts1w-13 `738956048532-04-state-disclosure-nv-signed` p1. The card (15 digits) is printed upright under its label and covered, and again sideways in the margin. The detection reading read the margin copy as three stacked words with the first digit wrong and a colon after the middle group. The exact-copy rule (0298) never matched it. The output check's own reading reads it right and stops the case (REGISTER LV-327).

**Fix, behind `securedoc.detection.near-card-copy.enabled` (default off; it changes covers).**
- `NearCardCopies.add` (`application/detection/samevalue`), called right after 0298's copies in `SensitiveDataDetectionService`, only when CREDIT_CARD_NUMBER is on.
- Only from a **proven** card: no reason for a person and its own label words, or a value of a confirmed MRZ zone. A near copy never makes another.
- A copy is 1-5 all-digit words on the **same page**, joined by 1-2 of space, '-', ':' or a line break (a turned line comes as stacked words). It has the card's digit count (13+) and **exactly one digit different**. It is not joined by '-', '.' or '/' to a further letter or digit, and does not touch a value already found.
- It becomes a card finding with the card's score and label words and no reason, so it is decided as the card is (covered). Detector `near-card-copy`.
- The exact copy stays 0298's (0 digits different is not a near copy).
- Wired like the other detection switches: `DetectionSettings.NEAR_CARD_COPY`, `AssistantConfig` → `withNearCardCopies`, STARTUP_SETTINGS `nearCardCopy`.

**Known limit (C's second look 22:01).** Only a changed digit is caught. A dropped or doubled digit (OCR merging "11" or splitting "8") gives a run one digit shorter or longer, which is not taken (same digit count needed). If a round shows such a copy, an edit distance of 1 is the next step.

**Not in this task.** 0358 (sideways margin text) is not needed for ts1w-13: the reading already gives the margin words, only misread. With 0358 on, a turned line Tesseract reads right is added as text and 0298's exact copy covers it; the two work together.

**Tests.**
- `NearCardCopiesTest` (9): the margin copy stacked with a colon → one card copy with the card's label words; a copy on one line with dashes; two digits different → none; another digit count → none; a card for a person, or with no label → none; another kind (account) one digit off → none; the exact copy, and a run joined to a longer number → none; touching a found value → none; another page → none.
- `NearCardCopiesDetectionTest` (2, through the detection service and the real connector against a stub AI server): switch on, the margin copy is a CREDIT_CARD_NUMBER finding, CONFIRMED like the card, with its box. Red without the call (the copy not found). Switch off, only the card.
- `TaskC3DetectionSettingsTest`: 15 settings on round 18 (16 with 0382), `nearCardCopy=off` on the startup line.

**Commands.**
- `mvn -o -q -Pdev-build -pl securedoc-application -am test "-Dtest=NearCardCopiesTest,SameValueCopiesTest"`: 18 tests, 0 failures.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=NearCardCopiesDetectionTest,SameValueCopiesDetectionTest,TaskC3DetectionSettingsTest"`: 6 tests, 0 failures. With the call turned off by hand (`false &&`), `switchOn_theMarginCopyIsACardDecidedAsTheCardIs` fails; then restored.
- `mvn -o -Pdev-build test` on `pkg/CARD-1` (0380 + 0382, whole backend): **BUILD SUCCESS**. Domain 238, application 1368, scan bridge 149, infrastructure 578 (132 skipped), API 1683 (229 skipped): 0 failures, 0 errors.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar (design chat 19:55 + 21:36, plan):**
- ts1w-13 no longer stops (LV-RED-005), and the margin copy is covered;
- b1 + fs1w + the overnight 60: 0 new wrong covers;
- the PoC on the b1 traces: one hit per round, the margin copy; 0 elsewhere, 0 on a must-not (met before the build).

**Map.** `01-detection/03-orchestration.md` item 7c'. `REGISTER.md` LV-327. `queue/docs/trial-switches.md` one row.

No other product's name or behaviour in code.
