# Report 0300: turned text is read as words (a margin note at 90° on a typed page)

Date: 2026-12-09
Branch: `feature/0300-turned-text`, from `next` `89c941ce`. Not merged (the owner merges).
Asked by: design chat 9 Dec 04:35 (R1, top priority after A's quiet run), from B's trap 9 Dec 04:06 and A's check of it (queue A 04:09).

## The leak path
- B's trap (b) on ts1w: an SSN kept on a typed state-disclosure page. It is a margin note ("ID chk - SSN … ok / KT"), a text object turned 90° at the left edge.
- **Cause:** the product's text extraction (`PdfBoxTextExtractionAdapter`, PDFBox's text stripper with default settings) writes turned text one or two characters per line. Checked by running the adapter itself on the file: "SSN" is on no line, and 17 lines hold one or two characters. So the label and the number are never words: the rules and the AI cannot see the SSN, and nothing held it in the trap.
- **Any typed PDF with turned text** has this path, not only the test generator. On scanned pages OCR reads such a note whole (A's check, queue A 03:26).

## What changed
- **Switch `securedoc.reading.turned-text.enabled`**, named on STARTUP_SETTINGS as `turnedText=on|off`. **Default off until the proof round; on once proven** (design chat 04:35: a path proven to leak is not left as the default).
- **Reading (on):** `TurnedText` (new, `infrastructure/extraction`) reads every glyph at least 5° from upright again:
  - grouped by angle (to the nearest degree);
  - each group set upright, sorted into lines (baselines within half the glyph size) and words (a gap over a quarter of the size is a space);
  - written as lines after the page's own text, each character with its box where it is printed (the glyph's four corners turned with it).
  - The page's own text and boxes are unchanged. Text under 5° (skewed typing) stays with the ordinary reading, which keeps its words together (tested at 3°).
  - The angle is the glyph's own on the page, as PDFBox splits by it, so a page with /Rotate is handled the same way (tested at 90°, 180° and 270°).
- **Verification of the redacted copy (on):** each output page's turned lines are added to the text searched for covered values, so a turned copy of a covered value left on an untouched page stops the document (LV-RED-005), as a scanned page's copy already does.
- **Page replay (test tool):** `REPLAY_TURNED_TEXT=on|off` (default off) sets the same switch for the replay's reading and its verification, so the leak traps can be run with it.
- No schema change, no new dependency, no text in any log.

## Tests
| Test | What it shows |
|---|---|
| `TurnedTextTest` (infrastructure, 15) | On: a note turned 90°, 270°, 180°, 45°, 10° or -30° is read with "SSN" and the number on one line, after the page's own text, unchanged. Off: the 90° number is no word (the leak path). The number's 11 character boxes lie where it is printed, in reading order, with the turned glyph's size. **The rules find the turned SSN under its label only when on.** An upright page is the same in both positions. 3° is left to the ordinary reading. Pages turned 90°, 180°, 270°: the body and the note are words. |
| `TurnedTextVerificationTest` (infrastructure, 2) | On: a turned copy of a covered value, its characters written between other lines, stops the document. Off: it is not found (the leak path). |
| `OperationsLogLinesTest.theSettingsLineNamesTheTechniqueSwitches` (API, changed) | `turnedText=off` by default, `on` when set. |

- Also run by hand on B's trap file through the product's reader (digits masked): off as before; on, the note is one line, "ID chk - SSN 999-99-9999 ok / KT".

## Commands run
- Targeted: `cd backend; mvn -o -q -Pdev-build test -pl securedoc-infrastructure,securedoc-api -am -Dtest='TurnedTextTest,TurnedTextVerificationTest,OperationsLogLinesTest' -Dsurefire.failIfNoSpecifiedTests=false`: 15 + 2 + 12 run, 0 failed. Earlier runs failed:
  - two Java strings broken by my edit script (fixed);
  - two expectations in my new test that were wrong: the number has 11 printed characters, not 9; a digit turned 90° is wider than tall. Both corrected.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0300`: 7332 references, 0 broken. References to the three changed files remapped with a line diff (23).
- **Full backend build:** `cd backend; mvn -o -B -Pdev-build clean verify` (`verify`, not `install`: the sessions share `~/.m2`; Maven limited to 2 cores beside B's GPU work). BUILD SUCCESS. Domain 204, application 1126, scan bridge 149, infrastructure 437, API 1365, **0 failed**.
- The page-replay tool's switch (below) was added while that build ran; `mvn -o -q -Pdev-build test-compile -pl securedoc-api -am` compiles it (the tool runs only from `Replay-Page.ps1`; in a build it is skipped).

## Proof round
**Pending**, on the GPU (design chat: before 0298's round): v6d + v6 + v6e (must-nots, with `turnedText=on`), ts1w (rebuilt), and B's trap that kept the SSN. Wanted: 0 leaks, no new over-redaction, the trap held.

## Maps
- `01-detection/04-ocr-vision.md`: step 2a' (turned text), file list.
- `01-detection/05-redaction.md`: verification searches the turned lines too.
- `11-operations.md`: `turnedText=` on STARTUP_SETTINGS.

## Other products
No other product's name or behaviour in code.
