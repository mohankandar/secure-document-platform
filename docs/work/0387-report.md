# 0387 report: labels across layout. (1) Another column's label far left yields to the value's own label above (the fs1w-34 CVV); (2) a value starting its line takes its own label wrapped at the end of the line above (fs1w's bank accounts)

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
- In `sameRowBefore`, when a label of another kind is found and its last word ends more than 3 of the value's heights left of the value (`farRight`), it yields to the value's own label on the line right above the value (`above`, LINE_ABOVE only).
- A column header further up (`COLUMN_HEADER`) does not count: it would beat the row's own label on its left (C's second look 21:03, design chat 21:12).
- With no own label above, nothing changes: it still claims the value.
- The value's own label far left ("SSN ........ 123-45-6789") always counts. DET-14's "Card Acct. No." far left of a card number counts as the card's own label and still covers. The PoC's first, wider version broke exactly that case and was narrowed.
- Wired like the other detection switches: `DetectionSettings.NEAR_LABEL_BEFORE`, `AssistantConfig` → `SensitiveDataDetectionService.withNearLabelBefore`, STARTUP_SETTINGS `nearLabelBefore`.
- One rule for every path: the rules' reader, the AI and vision proposals, and the final check all use `OwnLabelRule`.

**Not done (design chat's 20:40 idea, kept for a later look).** A separate fail-closed net (vision's CVV/PIN proposal with the model's own CVV label never dropped) is not built: the cause is the label rule, and this fix reaches every path. The bar's runs tell if a net is still needed.

**Tests.** `Task0387CvvFarLeftLabelTest` (5):
- `theOtherColumnsLabelFarLeftYieldsToTheCvvsOwnLabelAbove`: off DROP OTHER_LABEL, on COVER "Security code". Red without the fix: off and on are the same.
- `withNoOwnLabelAboveTheFarLeftLabelStillClaimsTheValue`.
- `theLeftColumnsDateIsStillNoCvv`.
- `aCardUnderItsAccountLabelFarLeftIsStillCovered` (DET-14).
- `aColumnHeaderFurtherUpDoesNotBeatTheRowsLabelOnItsLeft` (C's point): a "CVV" column header two rows up, "Phone" far left on the row; off and on the same. Red without the LINE_ABOVE narrowing (COVER, labelWords CVV).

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


## Part 2: a label wrapped at the end of the line above (design chat 20:58: 0387 is one leak-fix task, two switches)

**Problem.** fs1w round 175145 delivered 4 bank account numbers readable as proposed. 3 of them are one layout:
- "...unless you tell us otherwise: account" ends a line and the number starts the next (613729401602-04 payoff letter, typed; also before review);
- "...take the payment from my checking account" / "<number> at routing number <rtn>" (613765214591-01 and 618315204785-04).

Never-again NA-0047 (B). The 4th, a statement's "Acct #" with "Member number" far right on its row (NA-0048), is 0368's case: covered with 0368's switch on (`queue/docs/near-before-poc/stmt/`).

**Cause.** `OwnLabelRule.evidence` reads the value's row (before, after), then straight above and below. A label ending the line above, far right of a value that starts its line, is never read → DROP NO_LABEL.

**Fix, behind `securedoc.detection.wrapped-label.enabled` (default off).** A value that starts its line, with no label found on its row, above or below, takes a label phrase **of its own kind** that ends the line right above it:
- filler after it is allowed;
- at most 1.5 of the value's heights up;
- the label starts right of the value (a label over the value is `above`'s).

A label of another kind there claims nothing. Wiring as part 1: `DetectionSettings.WRAPPED_LABEL`, `withWrappedLabel`, STARTUP_SETTINGS `wrappedLabel`.

**Tests.** `Task0387WrappedLabelTest` (5):
- `anAccountWrappedAfterItsLabelWordIsCovered`: off DROP NO_LABEL, on COVER "account". Red without the fix.
- `theCustomerLettersCheckingAccountWrappedIsCovered`.
- `anotherKindsLabelEndingTheLineAboveLabelsNothing`.
- `aParagraphFurtherUpIsNoWrappedLabel`.
- `aValueThatDoesNotStartItsLineIsUnchanged`.

`TaskC3DetectionSettingsTest`: 17 settings, `wrappedLabel=off`.

**Replay on the built classes** (both switches on vs off, the 644 own-label cases, candidate switches on; `RuleBuilt`): **0 of 644 changed.**
- Named cases: fs1w34-cvv DROP → COVER; fs1w34-exp unchanged; payoff and letter DROP NO_LABEL → COVER; the statement COVER (0368).
- Caveat: payoff and letter are rebuilt from the page text and the key's boxes (175145's traces are gone). The real round (B's Lambda step 3) is part of the bar.

**Bar (design chat 20:58), both switches on:**
- NA-0046, NA-0047 and NA-0048 covered or held;
- in a real round (fs1w on round 19 + 0387): the fs1w-34 CVV and the 3 wrapped accounts covered;
- 0 of 644 changed in replay (met);
- b1 + v6: 0 new wrong covers, Review not up;
- traps held; tests green.

**Commands (part 2).**
- `mvn -o -q -Pdev-build -pl securedoc-application -am test "-Dtest=Task0387*,Task0368*,OwnLabelRule*,Task0167*,Task0235*"`: 70 tests, 0 failures.
- `mvn -o -Pdev-build test` (whole backend): BUILD SUCCESS. Domain 238, application 1370, scan bridge 149, infrastructure 573 (132 skipped), API 1681 (229 skipped): 0 failures, 0 errors.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Commands (C's LINE_ABOVE point, 13 Dec 21:29).**
- `mvn -o -q -Pdev-build -pl securedoc-application -am test "-Dtest=Task0387*,Task0368*,OwnLabelRule*,Task0167*,Task0235*"`: 71 tests, 0 failures.
- `mvn -o -Pdev-build test` (whole backend): domain 238, application 1371, scan bridge 149, infrastructure 573 (132 skipped), API 1681 (229 skipped), **1 failure**: `WindowsServiceTest.anAppThatEndsByItselfEndsTheProcessWithAFailureSoWindowsRestartsIt` (`start.join(10_000)` ran out under the machine's load, `WindowsServiceTest.java:99`; it does not touch the label rule). Rerun alone, `mvn -o -q -Pdev-build -pl securedoc-api test "-Dtest=WindowsServiceTest"`: 7 tests, 0 failures.
- Replay of the built classes (`RuleBuilt`, both switches off vs on, 0325 (a) and 0368 on) on the 644 own-label cases: 0 changed, identical to c8a32cfe; the named CVV and the wrapped accounts DROP → COVER as before.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Map.** `01-detection/01-rules.md` ("Own label by position", the 0387 and 0387 part 2 sentences; 0368's line numbers moved). `REGISTER.md` LV-324, LV-325.

No other product's name or behaviour in code.
