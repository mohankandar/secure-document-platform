# Check 1: an AI box with no value in it never lifts to a cover (report)

Order: design chat 15 Dec 15:26 ("an empty box value never lifts" is a must: fail closed, no owner's word needed). Branch `fix/check1-empty-box-no-lift`, from `27186cff` (`feature/check1-duplicates`, the restructure's newest step).

## The cause

The picture AI's item is covered without a person ("lifted") when the model's own label words and characters give its own label and a valid shape, and the page's value words inside its box are the same characters. **Before, that last check counted only where the box held a value.** A box with no value words passed on the model's word alone.
- 732654571528-09 (round 20261215-180836): on a tilted ID picture, the model read the document discriminator as the licence and put its box on the card's heading. That box holds no value, so it was covered, and the true licence stayed readable. This breaks the owner's 13:34 rule that an AI only points and a rule confirms at that place.

## What changed

- `VisionFindings.lifted`: the page's value words in the box must be the model's characters (`sameCharacters`, which is already false for an empty side). With no value in the box, the item stays with the page's decision: a person.
- Map: `01-detection/04-ocr-vision.md`, entry 0184.

## Tests (existing tests changed: four assertions, said here)

The lift on an empty box was built on purpose (handwriting that OCR did not read). These assertions expected a cover and now expect a person (`CHARACTERS_UNSURE`):
- `Task0184VisionOwnWordsTest`:
  - `whereOcrReadNothingTheModelsOwnLabelAndShapeDecide` is now `whereOcrReadNoValueInTheBoxTheModelsWordAloneNeverCoversIt` (a date of birth);
  - `anSsnLabelAndAValidSsnCoverAnSsnOcrCouldNotRead` is now `anSsnTheModelReadWhereOcrReadNoValueStaysWithAPerson`;
  - `task0190AnOwnerNumberIsNeverACard`: its last line (a card that fits, but no value in the box).
- `Task0199CoverRowsTest.v6b29TheCoveredSsnNoLongerReachesTheEin`: the W-2 SSN that OCR did not read is now a person. The test's point, that the box stops at the next row's EIN, still holds and is still checked.
- Red first: on the old code the 3 changed `Task0184` assertions fail (`expected: <CHARACTERS_UNSURE> but was: <null>`).
- The cover where the box holds the same characters is unchanged (`itsOwnLabelAndTheSameCharactersCoverIt`).

## Proof

- Targeted: the 9 vision test classes, 69 tests, 0 failures.
- Full backend (`mvn -o -q -Pdev-build clean test`): domain 238, application 1540, scan bridge 149, infrastructure 647, API 1718, 0 failures.
- **Pointer, not proof** (owner 14:52: only the design chat's marks prove a fix):
  - In the recorded traces (2,505 page traces under `trace/`), 95 lifts, of which **13 had no value in the box**, on 4 files: licence 3, date of birth 6, card 2, CVV 2.
  - Against the key, the 3 licences are the must-stay discriminator: wrong covers. The other 10 match no key value. **None is a true value.** So the change is expected to remove wrong covers and add person items, with no true cover lost on these sets.
- The proof is the design chat's marks on 732654571528-09 in a 5-contract run.

No other product's name or behaviour in code.
