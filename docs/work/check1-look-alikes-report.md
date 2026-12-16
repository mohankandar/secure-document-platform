# Check 1: one look-alike table per role, step 1 (§8.3 (b), pure)

## What changed
- New `LookAlikes` in the domain module (`com.securedoc.platform.domain.text`): the letters a reader prints where a digit stands, one table per role.
  - `narrow`: O o→0, I l |→1 (running text).
  - `wide`: narrow plus S→5, B→8 (a run known to be a number).
  - `upperCased`: upper-cased, then O→0, I L→1 (two readings compared without case).
  - `loose`: O D Q→0, I L |→1, Z→2, S→5, G→6, B→8 (the case-field compare).
- The 10 identical copies now call it, with no outcome change:
  - narrow: `ValuePlaces.normal`, `SensitiveDataDetectionService.agreedCharacters`, `OwnLabelRuleReader`'s numeric dates of birth and `lookAlikeDigits`;
  - wide: `OwnLabelRuleReader.digitsOf` and `mapped`;
  - upperCased: `VisionFindings.characters` and `runCharacters`;
  - loose: the `CONFUSABLE` maps of `CaseFieldTextCheck` and `LooseValues` (removed).
- Not touched (each differs from its role's table; step 2 decides each as its own commit with a replay line): `OptInPatternDetector.mapMisreads`, `ValueShapes`' year, `OcrLabelBinding`, `MrzZone.lookAlikeDigit`, `MrzDates.digits`.
- Map: `01-detection/01-rules.md` ("OCR misread maps", rewritten for the four tables and the five left) and `08-casefields-admin.md`. References moved through the diff; `check-refs.py`: 0 broken.

## Tests
- New `LookAlikesTest` (5): each table on the same letters, digits and other characters unchanged, upper-casing may lengthen a word.
- Command (GPU busy, so no full build; CI runs the full one): `mvn -o -q -Pdev-build test -pl securedoc-infrastructure -am -Dmaven.install.skip=true '-Dtest=LookAlikesTest,CaseField*Test,LooseValues*Test,*VisionFindings*Test,*ValuePlaces*Test,SensitiveDataDetectionService*Test,*Agree*Test,CheckOne*Test,*OwnLabel*Test,*Card*Test,*Dob*Test,*Licen*Test,Task0*Test' -Dsurefire.failIfNoSpecifiedTests=false`: domain 101, application 830, infrastructure 234, 0 failures, 0 errors.

## Pointers (not proof)
- Replay (rules reader, all recorded pages, 5,838 readings; old: next 749a8f2a; new: this branch): 0 changes, H1 0, H2 0.

## Step 2 (a): `ValueShapes`' damaged birth year takes `narrow`
- The year inside a damaged date of birth now also reads "|" as 1 ("42/43/|970" is a damaged birth date). Before, the table was narrow without "|".
- Test: `ScannedPages0131Test.aDamagedBirthDateReadsABarInItsYearAsAOne`. Command: the small Maven run with `-Dtest=ScannedPages0131Test,TwoDigitBirthYearTest,Task0317ProofChecksTest,*Dob*Test,OwnLabelRuleEvaluateTest`, 0 failures.
- Replay: 0 changes (the rules reader does not use `ValueShapes`). Trace census (every recorded reading): no date with a "|" in its year, so no recorded page changes.

## Step 2 (b): `MrzZone`'s check digits take `loose`
- `MrzZone.lookAlikeDigit` is gone; `checkDigitsRead` calls `LookAlikes.loose`. The only difference, "|", never reaches it: `fillers` refuses a line that is not `[A-Z0-9<]` first. A test written to show a "|" check digit read back failed for that reason (0 zones), so it was not kept; no outcome change.
- Command: the small Maven run with `-Dtest=*Mrz*Test,Task0398ZoneRepairTest,LookAlikesTest`, 0 failures. Replay: 0 changes.

## Step 2 (c): the final check's zone dates take `loose`
- `MrzDates` reads a zone date's look-alikes with `LookAlikes.loose`, and its digit class lets in D, Q (for 0) and G (for 6) as well. Leak side only: a zone row whose date reads as a date is held for a person, so more rows can be held, never fewer.
- Test: `Task0379BarcodeMrzStopgapTest.theZonesOtherLookAlikesForZeroAndSixAlsoReadAsADate`. Command: the small Maven run with `-Dtest=Task0379BarcodeMrzStopgapTest,*SecondCheck*Test,*FinalPattern*Test`, 0 failures.
- The replay does not run the final check. Instead, a trace census ran both tables over every recorded reading with a "<": 627 readings, 173 readable either way, 454 neither, 0 changed.

## Step 2 (d): the cheque MICR line is its own role, `micr`
- `OptInPatternDetector.mapMisreads` calls `LookAlikes.micr` (O o→0, I l→1, S→5, b→6, B→8). Its differences from `wide` belong to the MICR font: "b" is E-13B's 6, and "|" is one of `MICR_DELIMITERS` (a transit or on-us symbol's bar), never a 1. Same table as before, no outcome change.
- Tests: `LookAlikesTest` (6), `OptInPatternDetectorTest`, `Task0178MicrLineTest`, 0 failures.

## Left for the design chat
- `OcrLabelBinding.folded` (upper-cased; O→0, I L→1, S→5, B→8, Z→2) decides whether a word in a vision item's box is part of the value. It is nearest to `loose`, which would add D, Q→0 and G→6, so more words would count as the value's. The rules replay does not run this path, and a measure needs the word boxes of vision items. It stays as it is until the design chat decides.

No other product's name or behaviour in code.
