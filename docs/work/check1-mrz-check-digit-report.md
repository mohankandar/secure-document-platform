# Check 1: an MRZ number's cover runs through its check digit (report)

Orders: design chat 15 Dec 15:01 ("the MRZ check digit: cover it with the number: measure first, then a find-step change with its own replay line"), from C's box-5 note (measure 1). Branch `feature/check1-mrz-check-digit`, from 04a2b562 (the card-dot fix).

## The measurement

`partial_cover_measure.py` (queue `docs/check1-map/`) reads every recorded trace (5381 traces, 5365 page groups). A value is covered in part when the original's reading holds it whole, a cover sits on part of it, and no cover holds all of it.
- 60 pages. On 57 of them the value is a passport or national ID number on its MRZ line, and in every case the uncovered rest is its last character, the check digit: passport 132 readings (41 pages), national ID 51 (16 pages). Covered whole already: passport 32, national ID 8.
- On box 2's five sets: 22 of the 23 cases are such check digits.
- C's box-5 option B (a value covered in part is held for a person) would have sent each of these to a person.

## What changed

- `MrzZone` (`throughCheckDigit`): the document number's place runs on through its check digit, fillers between included: TD2 and TD3 line 2 to position 9, TD1 line 1 to position 14, and for a TD1 number longer than 9 characters to the check digit before the first filler. The value stays the number, so the number printed elsewhere on the page still matches it.
- That one place feeds both the reader's cover (`OwnLabelRuleReader.mrzZone`) and the final check's picture of the zone (`MrzZone.knownLines`): with the number covered, its filler and check digit are now marked covered too, as the reread of the redacted copy sees them.
- Maps: `01-detection/01-rules.md` (the zone check) and `01-detection/05-redaction.md` (the number field in `knownLines`). check-refs: 7556 references, 0 broken.

## Tests

- New `MrzZoneTest.theNumbersPlaceRunsThroughItsCheckDigit`: TD3, TD2 (a filler before the check digit) and TD1. It failed first (`expected: <ZX12345672> but was: <ZX1234567>`).
- Changed expectations (the number's place now ends after its check digit; stated):
  - `MrzZoneTest`: `td3Passport`, `td2IdCard`, `td1IdCard`, `td1LongNumber`, `spacesAndGuillemets`, `td1OneFillerShort`, `fillersReadAsLetters`, `loneLetterInOptionalData`, `td3OneFillerLong`, and `knownLines` (the number, its filler and its check digit are covered).
  - `Task0398ZoneRepairTest.aCheckDigitReadAsTheLetterOIsReadBackOnlyWithTheRepair`: the place ends with the check digit as read ("O").
  - `Task0291MrzCheckTest`: `idCardOn` and `passportOn` (the zone's cover holds the check digit; the printed copy is the number), `boxIsTheShare` (the box is 10 characters of the line, not 8).
  - `Task0302NationalIdTest.tolerantOn` and `Task0398ZoneRepairDetectionTest.onTheZoneIsConfirmedAndItsNumberAndBirthDateAreCoveredWhereverPrinted`: as `idCardOn`.

## Proof

- Full backend (`mvn -o -q -Pdev-build clean test`): domain 238, application 1535, scan bridge 149, infrastructure 654, API 1718, 0 failures, 0 errors.
- Replay against 04a2b562 (`replay_compare.sh`): 0 changes in its scored outcomes (a wider span changes no outcome).
- The replay tool made its reader by hand with the zone check off, so no replay had run the zone reader. Its profile now turns the zone check and its OCR-tolerant reading on, as the product's default does (`ReplayCompare.java`, queue). With it, the two builds' findings on all 5559 readings: **264 readings change, each only by the zone's number growing by its check digit** (1 character) or its filler and check digit (2): passport 184, national ID 80. Nothing else changes.
- These are pointers to where the change acts. The proof is the design chat's marks on a run of this branch.

No other product's name or behaviour in code.
