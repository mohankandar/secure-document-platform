# Check 1, §8.5: the card rule (report)

Orders: owner decision 11:30 (the card rule); C's should 11:41 (the lengths named); design chat 12:02 (17 and 18 digits are not damage). Map: queue `docs/check1-map.md` §8.5 and §1's row `labelled-card-fails-luhn` ("merge into one card reader, narrowed by the owner's card rule"). Branch `feature/check1-card-rule`, from the leak fix `0c69f2b8` (both change `OwnLabelRuleReader.cards`).

## What changed

- **The switch `securedoc.detection.labelled-card-fails-luhn.enabled` is gone.** Its behaviour is built in, narrowed by the owner's rule:
  - The rules' reader always reads a run that fails the card check, with no known issuer, when a card label is on the page. Its own label decides it.
  - `OwnLabelRule.cardUnderItsLabel`: under its own card label, on a page read with word places, a run that fails the check is **covered as read only with damage**. Damage means a character inside the run that is no digit: a letter OCR read for a digit, or a stray mark between groups (`damagedCardRun`: 13-19 digits or look-alike letters, at most one stray mark).
  - **A clean all-digit run of 13-19 digits that fails the check goes to a person** (`SHAPE_NOT_VALID`). This holds for 17 and 18 digits too.
- **This is the opposite of the old switch for both kinds of run.** The switch covered a clean failing run and sent a run with a letter to a person.
- Removed with the switch:
  - `DetectionSettings.LABELLED_CARD_FAILS_LUHN*`;
  - `SensitiveDataDetectionService.withLabelledCardFailsLuhn`;
  - its wiring in `AssistantConfig`;
  - its entry on the startup line (`OperationsLogLines`).
  - Profiles that still set the name are harmless: no setting reads it any more. Removing it from the profiles is B's, as in box 2.
- Map: `01-detection/01-rules.md` (the card rule entry) and `REGISTER.md` (the 0382 item). check-refs: 7552 references, 0 broken.

## Tests (renamed by behaviour; every changed outcome stated)

- `Task0382CardUnderItsLabelTest` → **`CardUnderItsLabelThatFailsItsCheckTest`** (application):
  - `aCleanRunThatFailsTheCheckGoesToAPerson`. **Changed:** the switch covered it.
  - `aRunWithALetterReadForADigitIsDamageAndCoveredAsRead`. **Changed:** the switch left it with a person.
  - `tooFewDigitsStaysWithAPerson`. Unchanged.
  - `damageMeansACharacterThatIsNoDigit`. New. A clean 18-digit run is not damage.
  - `anotherKindUnderItsOwnLabelIsUntouched`. Unchanged.
- `Task0382LabelledCardFailsLuhnTest` → **`LabelledCardThatFailsItsCheckTest`** (infrastructure, the live reader):
  - a clean run with one wrong digit → a person @0.7. **Changed:** the switch covered it @0.95.
  - an unknown issuer that fails → read, to a person @0.7. **Changed:** the switch covered it @0.95; switch off, it was not read.
  - a run with a letter → covered as read @0.95. **Changed:** the switch left it @0.7.
  - an unknown issuer that passes → covered (unchanged).
  - numbers with no card label → not read as a failing card (unchanged).
- `CheckOneLabelCausesTest`: the switch calls are gone (three lines: the reset and two switch-on lines). No expectation changed: those tests are about the month after the card, which the cut before the next column handles without the switch. **One stated change**, in the second leak's guard test `aGluedDotJoinsOnlyAStrongCardBetweenTwoFourDigitGroups`: for "Card number 4111 1111 1111 111.1" and "…11.11" the dot is still not joined, but the run before it, under its card label, fails the card check and now goes to a person @0.7 (was: not read). That is this rule's behaviour, not the dot's.
- `CardUnderColumnHeaderTest.aLeadingPartThatPassesTheCheckButFitsNoIssuerIsNoCard`: unchanged. The run there stands under "card Security code", read as the code's label, so no card is read there with or without the rule; the test never turned the old switch on.

## Proof

- Full backend tests: on GitHub's CI, since the GPU was busy. First run 49633037017 failed one test, `TaskC3DetectionSettingsTest.noSourceWritesItsOwnDefaultForTheseSettings`: it counts the settings `DetectionSettings` names, and this step removes one. **Stated change:** the count goes from 40 to 39. That test class passes locally (2, 0 failures). CI again on `ba9bb34e`: 49644133635 **success**.
- The replay only shows where the rule acts; the proof is the design chat's marks on a run of this branch.
- Rules replay against the second leak's fix `d78565aa` (this branch now sits on it), find step and outside: 5512 readings, 0 errors, **13 changes in each, all cover → a person**: 4 rewards look-alikes (must-not values), 7 numbers that are no key value (among them the "Old card" wrong cover on 617374118052-07), 2 true cards. H1 (true values freed) 0, H2 (new covers not true) 0. The map's expected line: the rewards look-alikes are no longer covered and go to a person, the 2 true cards go to a person, and nothing else changes. The replay only shows where the rule acts; the proof is the design chat's marks (by eye) on a run of this branch.

No other product's name or behaviour in code.
