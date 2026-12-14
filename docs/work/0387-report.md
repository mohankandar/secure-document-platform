# 0387 report: another column's label far left of a value yields to the value's own label above (the fs1w-34 CVV)

Task 0387 (design chat 13 Dec 20:40, leak fix, top priority; a branch beyond the limit allowed). Branch `feature/0387-cvv-far-left-label` from `feature/0368-label-near-and-drop-reasons` `0346978d` (it uses 0368's `farRight`; round 19 carries 0368).

**Problem.** B's rerun of fs1w-34 with the manager's vision on (round 20261214-012543, 20:31): the CVV of `619195820553-05-card-authorization` p1 was delivered readable as proposed.
- The vision proposal was dropped: `PROPOSAL_DROPPED path=VISION kind=CVV reason=OTHER_LABEL`.
- The final check does not read a page a person checks (`checkedByAPerson=1 visionPages=0`).
- Never-again case NA-0046 (B).

**Cause (reproduced on the page's OCR word places, `queue/docs/near-before-poc/`).**
- A two-column form. "Security code" stands right above the CVV in the right column. On the CVV's row, about 0.4 page widths left, is the left column's "Expiration".
- `OwnLabelRule.sameRowBefore` takes the first label phrase left of the value on its row, however far. "Expiration" is another kind's label, so `decide` drops the weak-shape CVV (OTHER_LABEL); the own label above is never read.
- Without "Expiration" on the row, the same page gives COVER under "Security code".
- The mirror of 0368, which fixed a label far right.

**Fix, behind `securedoc.detection.near-label-before.enabled` (default off; it changes covers).**
- In `sameRowBefore`, when a label of another kind is found and its last word ends more than 3 of the value's heights left of the value (`farRight`), it yields to the value's own label right above the value (`above`, LINE_ABOVE).
- With no own label above, nothing changes: it still claims the value.
- The value's own label far left ("SSN ........ 123-45-6789") always counts. DET-14's "Card Acct. No." far left of a card number counts as the card's own label and still covers. The PoC's first, wider version broke exactly that case and was narrowed.
- Wired like the other detection switches: `DetectionSettings.NEAR_LABEL_BEFORE`, `AssistantConfig` → `SensitiveDataDetectionService.withNearLabelBefore`, STARTUP_SETTINGS `nearLabelBefore`.
- One rule for every path: the rules' reader, the AI and vision proposals, and the final check all use `OwnLabelRule`.

**Not done (design chat's 20:40 idea, kept for a later look).** A separate fail-closed net (vision's CVV/PIN proposal with the model's own CVV label never dropped) is not built: the cause is the label rule, and this fix reaches every path. The bar's runs tell if a net is still needed.

**Tests.** `Task0387CvvFarLeftLabelTest` (4):
- `theOtherColumnsLabelFarLeftYieldsToTheCvvsOwnLabelAbove`: off DROP OTHER_LABEL, on COVER "Security code". Red without the fix: off and on are the same.
- `withNoOwnLabelAboveTheFarLeftLabelStillClaimsTheValue`.
- `theLeftColumnsDateIsStillNoCvv`.
- `aCardUnderItsAccountLabelFarLeftIsStillCovered` (DET-14).

`TaskC3DetectionSettingsTest`: 16 settings, `nearLabelBefore=off` on the startup line.

**PoC (written bar, before the build).** The app's rule on the 644 own-label cases (b1 192415 + fs1w 175145), candidate switches on, flag off vs on: **0 of 644 changed**; the named case DROP → COVER.

**Commands.**
- `mvn -o -q -Pdev-build -pl securedoc-application -am test "-Dtest=Task0387*,Task0368*,OwnLabelRule*,Task0235*,Task0217*"`: 58 tests, 0 failures.
- `mvn -o -Pdev-build test` (whole backend): BUILD SUCCESS. Domain 238, application 1365, scan bridge 149, infrastructure 573 (132 skipped), API 1681 (229 skipped): 0 failures, 0 errors.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar (design chat 20:40), to run with the switch on:**
- NA-0046 held or covered;
- fs1w-14 and fs1w-34 CVVs covered or held;
- b1 + v6 sets: 0 new wrong covers, and no Review from an isolated short number;
- traps all held;
- existing tests green.

**Map.** `01-detection/01-rules.md` ("Own label by position", the 0387 sentence; 0368's line numbers moved). `REGISTER.md` LV-324.

No other product's name or behaviour in code.
