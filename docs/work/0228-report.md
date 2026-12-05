# Report 0228: ITEMS_NOT_PLACED holds with the Python reading (covered values read with Find's reading; the final check places on the Python reading too)

Date: 2026-12-05
Branch: `feature/0228-not-placed`, from C's `feature/0225-model-swap` `e211d7fd`.
Asked by: the design chat, QUEUE-A 15:22 (analysis) and 15:45 (build (1')+(2), replay after C's runs).

## What was found
B's Qwen `--quick --reading python` (round `20261205-192632`) held 11 pages (in 11 cases) in the final check before keeping as `ITEMS_NOT_PLACED`. Every one was held by the vision check alone. The scorer finds 0 leaks on all 11.

The analysis used the round's log, its database (read only) and its stored page readings, and printed no values:
- **Class (1) as worded (a cover with no characters): 0 of 11.** All 28 covers on those pages had characters from the reading.
- **The likely main cause is a bug in 0218 (mine).** Find takes each finding's offsets from the Python reading's text. The Redact step is pinned to the standard reading (0218's `readingFor`), and `readFoundValues` read the covered values again with Tesseract at those offsets.
  - So each cover carried another stretch of text as its value's characters.
  - 0225 (c) then saw the model's characters on a cover "of another value" and held the page.
  - This fits the pattern: OCR pages only, Python rounds only, none in Standard rounds.
  - The same wrong values also fed the redaction's own search for a covered value left in the output. The covers themselves are placed by box.
- Some pages also had a number Tesseract never reads (handwriting); fix (2) is for those.

## What changed
- **(0) Covered values read with the reading Find used** (`DocumentRedactionService.withFindReading`, wired from `securedoc.reading.engine`). Only that read moves; the burn and the final check stay on the standard reading.
- **(2) The final check's other reading** (`FinalPatternCheck.withPlatformReading`, wired the same way):
  - Under PYTHON, the vision pages of the finished file are also read with the Python reading.
  - A vision item whose characters the standard words have nowhere, but the Python words have, is placed and decided on the Python words (`SecondCheck.readItems` with `otherWords`). A readable value there is held as itself.
  - On neither reading: `ITEMS_NOT_PLACED`, as before.
  - A failed Python reading (`FINAL_CHECK_OTHER_READING_FAILED`), or its fallback to the standard one, places nothing more.
- **(1') is not built** (the design chat approved it at 15:45). It loosens a gate, and (0) may make it unnecessary. It waits for the replay (QUEUE-A 15:52).
- **Page-replay tool:** a new switch, `REPLAY_0228` (on by default; `off` replays a python round as it ran before this task).
- **Maps:** `01-detection/05-redaction.md`, `01-detection/04-ocr-vision.md`, `01-detection/DETECTION-MAP.md`; REGISTER **LV-297**.

## Tests
- New `Task0228CoveredValuesReadingTest` (API module, 4 tests):
  - Python: each cover carries its own value's characters.
  - **Red side:** the same findings read with the standard reading (as 0218 left it) give the covers other characters.
  - Standard platform: unchanged.
  - The burn still runs with the standard reading.
- New `Task0228FinalCheckOtherReadingTest` (application module, 8 tests):
  - A value only the Python reading reads is held as itself.
  - **Red side:** the same item with the standard reading alone is `ITEMS_NOT_PLACED`.
  - Characters on neither reading: still not placed.
  - An other reading that is the standard one again places nothing more.
  - An item already placed on the standard words is unchanged.
  - Standard platform: one reading only.
  - Python platform: two readings, picture page only, the value held as SSN.
  - Python reading fails: the page is held.
- No existing test changed.

## Commands run (in `C:\dev\lexavault\lv-a-0228\backend`)
- `mvn -o -q -B -Pdev-build -pl securedoc-api -am test -Dtest='Task0228CoveredValuesReadingTest,Task0218ReadingScopeTest' -Dsurefire.failIfNoSpecifiedTests=false`: 4 + 4 run, 0 failed.
- `mvn -o -q -B -Pdev-build -pl securedoc-application -am test -Dtest='Task0228FinalCheckOtherReadingTest,Task0225FinalCheckPlacesByCharactersTest' ...`: 8 + 8 run, 0 failed.
  - The first run had 4 failures, all from my test page: with nothing under the box, the box was "trusted". The page was changed to a misread of the SSN, which is what the round's pages showed.
- `mvn -o -B -Pdev-build -pl securedoc-application -am test`: **923 run, 0 failed** (C's 915 plus 8).
- `mvn -o -q -B -Pdev-build -pl securedoc-api -am test -Dtest='PageReplayTool,PageReplayToolKeepingTest,PageReplayToolSettingsTest,Task0228CoveredValuesReadingTest' ...`: 1 skipped (no file set), 1 + 2 + 4 run, 0 failed.
- `python -I docs/architecture/maps/check-refs.py .`: 7026 references, 0 broken.
- **Full verify** (5 Dec 16:51-17:08, beside C's run at below-normal priority, CPU only): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0228-pg`, removed after): **BUILD SUCCESS** in 16 min 15 s.
  - Domain 176, application 923, scan bridge 149, infrastructure 370 (2 skipped), API 1267 (10 skipped); 0 failed.
- Not run: the replay of the 11 pages. It stepped back for B's `--quick` on this head (QUEUE-A 16:20), and runs after the owner's test only if that `--quick` still shows ITEMS_NOT_PLACED.

## Checks
- No schema change, no new dependency.
- No other product's name or behaviour in code.
