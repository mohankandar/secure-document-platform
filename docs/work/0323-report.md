# Report 0323: a confirmed machine-readable zone explains its own positions

Date: 2026-12-09
Branch: `feature/0323-mrz-zone-explains` (from `next` `e44dea55`)
Outcome: DONE (code and tests). Not yet proven on the card's own page in a run; that is for B's proof round.

## What was done

The owner's case TS-530781 (owner-2026-12-09/3, MRZ switches on) went to Review with `FINAL_CHECK_HELD kind=ID reason=CHARACTERS_UNSURE reader=VISION place=BOX` (the owner's app log). Detection had found and covered the number and the date of birth in the zone and on the front. The final check's vision model then read line 2's tail, `72UTO<<<<<<<<<2` (expiry check digit, nationality, fillers, composite check digit), as a driver's licence number.

The fix applies only when the zone check is on (`securedoc.detection.mrz-check.enabled`, and its OCR-tolerant reading when that is on too). There is no new switch.

1. `MrzZone.knownLines(text, zone)`: a confirmed zone's lines, with every position as read. The characters of the values the zone covers (number, date of birth, optional data with a digit) are replaced by `MrzZone.COVERED`. OCR's filler misreadings are read as fillers, as in 0302.
2. `DocumentRedactionService.readFoundValues` already reads the original page text to get the covered values. With `withMrzZone(check, ocrTolerant)` on, it also runs `MrzZone.find` on that text. A covered value inside a confirmed zone's line passes the zone's known lines to its cover (`PdfRedactionPort.CoveredCharacters.zoneLines`). They stay in memory only and are never saved or logged. Wired in `ApplicationServiceConfig.redactDocumentUseCase` from both MRZ settings.
3. `SecondCheck.explainedByZone` runs in `readItems`, right after 0261's rule. A vision item has no value and is not held when both of these are true:
   - Its box's middle lies within the rows of the page's zone covers, or one row's height above or below them.
   - Its characters are a run of one of the zone's known lines. Before comparing: spaces are removed, "«" is read as "<", runs of fillers count as one, and only A-Z, 0-9 and "<" are allowed, with at least 5 characters.
   
   The item is held as before when it differs from the zone, reaches a covered value, stands away from the zone, or when there is no zone (zone check off). The trace event is `vision.mrzZoneExplains`.

Not done: detection's own vision proposals on a zone (`VisionFindings`). None was seen in the owner's run; the Review came from the final check only. If B's proof shows one, it is a small follow-up using the same known lines.

No other product's name or behaviour in code.

## Commands run and results

All from `backend/`, offline, Maven at 2 cores:

- `mvn -o -q -T 2 -Pdev-build -pl securedoc-application -am test -Dtest='Task0323ZoneExplainsTest,MrzZoneTest,...'`: first two runs red. My synthetic page did not reproduce today's hold, and two of my "held" cases are in fact decided by their own cover (0225/0242), not held. The test was changed to model the finished page as 0261's does (short, unsure OCR pieces), and those two cases were moved to the rule-alone test. After that: green.
- `mvn -o -T 2 -Pdev-build -pl securedoc-domain,securedoc-application test`: exit 0. Domain 215, application 1,196, 0 failed.
- `mvn -o -T 2 -Pdev-build -pl securedoc-api -am test -Dtest='SecondCheckRedactionTest,ReviewedPageStaysTest,LockedItemsNeverDeliveredTest,*Redaction*Test,OperationsLogLinesTest'`: exit 0, 0 failed (API selection 72 run, 5 skipped).
- `python docs/architecture/maps/check-refs.py .`: 7,394 references, 0 broken.

Left for the round's merge proof: full backend verify, Postgres tests, traps, and B's replay of owner-2026-12-09/3 with the switches on. No frontend change.

## Tests

- `Task0323ZoneExplainsTest` (application, new): the generator's card (made-up values). It is red before the fix: with the zone check off, the same item on the same page is held. With the zone check on it is explained, including spaces and "«" as the model gives them, and with the expiry date included. Still held: a different check digit, lower-case characters, the zone's characters away from the zone. Rule alone: the covered number, a reach into the covered date of birth, another page, too short, no zone and no characters are not explained.
- `MrzZoneTest.knownLines` (application, new case): the number, the date of birth and the optional national number are replaced by COVERED. The check digits, sex, expiry, nationality, names and fillers are kept as read.

## Files changed

- `backend/securedoc-application/.../detection/ownlabel/MrzZone.java`: `COVERED`, `knownLines`.
- `backend/securedoc-application/.../port/out/PdfRedactionPort.java`: `CoveredCharacters.zoneLines`.
- `backend/securedoc-application/.../redaction/service/DocumentRedactionService.java`: `withMrzZone`, and zone lines on covers.
- `backend/securedoc-application/.../secondcheck/SecondCheck.java`: `explainedByZone`, called in `readItems`.
- `backend/securedoc-api/.../config/ApplicationServiceConfig.java`: wiring from the two MRZ settings.
- Tests: `Task0323ZoneExplainsTest` (new), `MrzZoneTest`.
- `docs/architecture/maps/01-detection/05-redaction.md`: the 0323 entry. `docs/work/0323-task.md`, this report.

## Commits

See `git log feature/0323-mrz-zone-explains` (one commit for the change, its map and this report).
