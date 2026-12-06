# Report 0232: the final check reads with both readers when PYTHON is on

Date: 2026-12-05
Branch: `feature/0232-final-check-both-readers`, from `next` `27dd2e7d`. Not merged.
Asked by: the design chat, QUEUE-A 22:33 (code-and-keep tonight).

## What changed
- `FinalPatternCheck` (application module): with `securedoc.reading.engine=PYTHON`, every page the final check reads again (before review and before keeping) is read with the Python reading too, and the check's rules run on those words as well.
  - A value is held when **either** reading finds it left readable; where both do, it is held once (the existing one-per-place rule).
  - The standard reading's holds stand whatever the Python reading says: never fewer holds than the standard reading alone.
  - A failed Python reading (`FINAL_CHECK_OTHER_READING_FAILED`) leaves the standard holds as they are.
  - The vision items still use the same Python words for placing (0228 (2)); those pages are now read once for both.
  - Debug trace: `otherReading.held` per hold from the Python words.
- Standard platform: unchanged, one reading.
- Cost: under PYTHON, one more reading of each page the final check reads again (before 0232: only its vision pages).
- **Maps:** `01-detection/04-ocr-vision.md` (0232 note; the re-read's line moved from `:310` to `:304`); REGISTER **LV-299**.

## Tests
- New `Task0232FinalCheckBothReadersTest` (application module, 6 tests):
  - A value only Tesseract reads: held, both readings asked.
  - A value only docTR reads: held, before review and before keeping.
  - A value both readings read: held once.
  - Covered on both readings: the page is kept.
  - Standard platform: one reading, the Python words never asked.
  - Python reading fails: the Tesseract hold stands.
- **Red side:** the same tests with `FinalPatternCheck.java` as on `next`: 3 fail (only-docTR not held before review; the Python reading not asked in the other two).
- No existing test changed.

## Commands run (in `C:\dev\lexavault\lv-a-0232\backend`, below-normal priority, CPU only)
- `mvn -o -B -Pdev-build -pl securedoc-application -am test -Dtest=Task0232FinalCheckBothReadersTest,Task0228FinalCheckOtherReadingTest,Task0225FinalCheckPlacesByCharactersTest -Dsurefire.failIfNoSpecifiedTests=false`: 6 + 8 + 11 run, 0 failed.
  - First try did not compile (a wrong enum name in my test: `PDF_TEXT` for `NATIVE_PDF_TEXT`).
- Same, `-Dtest=Task0232FinalCheckBothReadersTest` with the main change taken out: 6 run, 3 failed (the red side); the change put back.
- Same, `-Dtest=*FinalCheck*,*FinalPattern*,*SecondCheck*,Task0218*,Task0230*`: 74 run, 0 failed.
- `mvn -o -B -Pdev-build -pl securedoc-application -am test`: **945 run, 0 failed**.
- `python -I docs/architecture/maps/check-refs.py .`: 0 broken.
- Not run (tonight's rules): the full verify, any replay.

## Checks
- No schema change, no new dependency.
- No other product's name or behaviour in code.
