# 0382 report: a card number under its own card label whose check digit fails is covered

**Task.** Design chat 13 Dec 20:04 (0382, spec PAN-ADR-002; unknown prefix under a card label, ADR-005), 21:20 and 21:25: build with own unit-test page words, in package `pkg/CARD-1` (owner 21:36), its second commit after 0380, from `merge/round18` `b56bd7e7`. B's made-up pages come later for the real-run bar.

**Before.** From the PAN-0 audit (`queue/docs/0381-pan-audit.md`, row (c)):
- Labelled, Luhn fails, known issuer: the rules' reader proposes it and the own-label rule sends it to a person (`SHAPE_NOT_VALID`).
- Labelled, Luhn fails, unknown issuer: the reader skips it; only an AI proposal reaches a person.
- Labelled, unknown issuer, Luhn passes: already covered (VALID shape under its own label). No change.

**Fix, behind `securedoc.detection.labelled-card-fails-luhn.enabled` (default off; it changes covers).**
- `OwnLabelRule.cardUnderItsLabel`, called from `oneDigitOff` (the step that already covers an SSN read one digit long or short under its own label, 0193 A1). Under its own card label, on a page read with word places, a run of 13-19 digits written with digits, spaces and dashes only whose check digit fails is covered as read.
- A letter in it (a misread character) still goes to a person, as does a run of the wrong length.
- One rule for every path: `evaluate` (rules, vision) and `evaluateProposal` (the AI's proposal, which the plausibility policy already passes on in card context when Luhn fails).
- The rules' reader (`OwnLabelRuleReader.cards`) also reads a failing run with no known issuer when a card label is on the page, and applies the same check after its decision.
- Not in this task: a labelled run broken by a stray mark ("749561:", ts1w-13's margin copy). That is 0380's near copy of a proven card.
- Wired like the other detection switches: `DetectionSettings.LABELLED_CARD_FAILS_LUHN`, `AssistantConfig` → `withLabelledCardFailsLuhn`, STARTUP_SETTINGS `labelledCardFailsLuhn`.

**Tests.**
- `Task0382LabelledCardFailsLuhnTest` (5, through the rules' reader on a page with word places):
  - a labelled card with one misread digit: off a person (0.7), on covered (0.95);
  - a labelled card with an unknown issuer that fails: off not read, on covered;
  - an unknown issuer that passes: off and on the same;
  - a Luhn-valid "Ref" number, a contract number, a failing run on a page with card words but no label of its own, an account, a labelled run too short: off and on the same;
  - a letter in it: still a person.
- `Task0382CardUnderItsLabelTest` (3, the own-label rule's `evaluate` and `evaluateProposal`): off `SHAPE_NOT_VALID`, on covered with the label words; too few digits or a letter stays with a person; another kind under its own label untouched.
- `TaskC3DetectionSettingsTest`: 16 settings (round 18 + 0380 + 0382), `labelledCardFailsLuhn=off` on the startup line.

**Commands.**
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=NearCardCopies*,Task0382*,SameValueCopies*,TaskC3DetectionSettingsTest,LockedCardDetectionTest,Task0162OwnLabelRulesTest,OwnLabelRule*,SensitiveCandidatePlausibilityPolicyTest"` on the package: 113 tests, 0 failures. With `cardUnderItsLabel` turned off by hand (`true ||`): `Task0382CardUnderItsLabelTest` 1 failure and `Task0382LabelledCardFailsLuhnTest` 2 failures (the misread digit and the unknown issuer); then restored.
- `mvn -o -Pdev-build test` on `pkg/CARD-1` (0380 + 0382, whole backend): **BUILD SUCCESS**. Domain 238, application 1368, scan bridge 149, infrastructure 578 (132 skipped), API 1683 (229 skipped): 0 failures, 0 errors.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar (design chat 20:04, written before the run):** B's 2-3 made-up pages (labelled card with one wrong digit, labelled card with unknown prefix, a "Ref" number that passes Luhn): the first two covered, the third untouched; b1: 0 new wrong covers, Review not up; leak traps all held.

**Map.** `01-detection/01-rules.md` (the 0193 item: 0382's sentence; `oneDigitOff` and `ssnOneDigitOff` line numbers brought up to date). `REGISTER.md` LV-328. `queue/docs/trial-switches.md` one row.

No other product's name or behaviour in code.
