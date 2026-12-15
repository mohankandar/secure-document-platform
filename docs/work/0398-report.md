# 0398 report: foreign ID zone numbers left whole (lone leak fix)

**Task.** Design chat 14 Dec 02:00 (1): 0395 group B (a TD1 card's number copy inside its zone line, INSIDE_WORD: 3 stops and 1 as proposed in 030002, 4 more in 051656) and B's fs1w-10 (a foreign passport's zone left whole as proposed). Give the cause per case, then a general fix behind its own switch, a PoC on replay, and 0 wrong covers on control pages.

**Causes** (traces of round 20261214-051656 and of fs1w round 20261214-041043; shapes and check results only, no values):

| Case | What OCR did to the zone | Why no zone |
|---|---|---|
| ts1w-08 | the number's check digit 0 read as the letter O | a check digit must be a digit |
| ts1w-21, -36, -46 | one filler of the run before line 2's last check digit dropped (29 of 30) | the line is short and ends in a digit, not a filler (0302 pads only a line ending in a filler) |
| ts1w-58 | one digit of the number misread | the number's check digit fails: a true misreading |
| fs1w-10 | the zone's fillers read as capital C and E, and the number's filler dropped (the reading detection uses; the python service's clean words are not used on that page) | nothing of the zone can be read back safely |

The zone check (0291, OCR-tolerant 0302) confirms a zone only when every check digit passes. Without a zone, the card's number copy stays inside a zone word. The rules drop it (NO_LABEL), and the check of the redacted copy finds it (LV-RED-005, INSIDE_WORD) and stops the case.

**Fix, behind `securedoc.detection.mrz-zone-repair.enabled` (default off; STARTUP_SETTINGS `mrzZoneRepair`).** In `MrzZone.tolerant` (the OCR-tolerant reading), three more repairs. Every check digit must still pass:
- a letter at a check digit's place is read as the digit it looks like (O, Q, D as 0; I, L as 1; Z as 2; S as 5; G as 6; B as 8);
- a line one or two short that ends in a filler and a digit gets its fillers back before that digit;
- a TD2/TD3 first line (no check digit there) that ends in a filler and is at least 10 long is padded with fillers, however many OCR dropped.

The setting lives in `MrzZone` (`repair`), set once at startup by `MrzZoneRepairConfig`, so detection, the final check and the check of the redacted copy read a zone alike (the 0327b lesson).

**Found on the replays, fixed in the same commit.** Two pages were delivered with their printed date of birth readable once the zone was confirmed. The rules drop that date (its caption is one they don't know, e.g. "Fecha de nacimiento / Geburtsdatum / ..."), and the final check drops it too:
- ts1w-21 prints it "dd mm yyyy" with spaces;
- a control card (732304493054-07) prints it "dd/mm/yyyy" with the day 12 or less, which the date reader reads month first, so it never equalled the zone's date.

Before, the stop (or the zone items held for a person) hid this. With the repair on, a printed date that is exactly the zone's checked date of birth, read day first or month first, with "/", ".", "-" or a space, is covered too (`OwnLabelRuleReader.printedDates`, `EITHER_ORDER_DATE`).

**Tests.**
- `Task0398ZoneRepairTest` (7, application): each repair off vs on; a misread digit of the number stays no zone; a letter at a check place that reads as the wrong digit stays no zone; a short first line is never padded for an ID card or below 10 characters; a right zone reads the same with the repair on and off. Red check (the repair forced off in the code): the 3 repair tests fail, the 4 safety tests pass.
- `Task0398ZoneRepairDetectionTest` (3, infrastructure): through detection, a card with the check digit read O and a spaced printed DOB. Off: nothing from the zone. On: the number in the zone and on the front, the zone's DOB and the spaced printed DOB are covered, and the expiry stays. A "dd/mm/yyyy" DOB with the day 12 or less is covered on, not off. Red check (the printed-date link disabled): the 2 "on" tests fail.
- Neighbours: `MrzZoneTest` 18, `Task0291MrzCheckTest` 7, `Task0302NationalIdTest` 3, `Task0236*` 16, `Task0179*` 9: all pass (63 tests in 11 classes with the two 0398 classes).

**PoC on replay** (page-replay tool, python reading as in the round, AI off; the tool now sets the zone check as the app, `REPLAY_MRZ_CHECK` and `REPLAY_MRZ_ZONE_REPAIR`):

| Case | Repair off | Repair on (final code) |
|---|---|---|
| ts1w-08, -21, -36, -46 (national ID) | stops, LV-RED-005 INSIDE_WORD | delivered; the number and DOB covered in the zone and where printed (every key value covered) |
| ts1w-58 (national ID) | stops | stops (a misread digit: no zone) |
| fs1w-10 (passport) | kept, the zone uncovered | the same (no zone in this reading) |

**Controls** (14 ID-card and passport pages of ts1w and fs1w whose zones read; off vs on):
- 11 identical;
- 732304493054-07 (ID card): off, the zone's number and DOB are held for a person; on, they're covered, and so is the printed "dd/mm/yyyy" DOB;
- 739188367826-05 (passport): off, it stops (WORD_RUN); on, it's delivered with its 4 values covered;
- 733723517523-07 (passport): on adds one cover, the zone's DOB.

Every cover in the "on" runs lies on a true value of the key. None is on a must-not, and none away from the key.

**Seen, not 0398's:** control 733862513683-06 (ts1w-02's ID card) finds nothing on the card both off and on (0 findings), so its 4 key values are left readable in this replay (rules only, AI off). It's for the next ID item.

**Not fixed:** ts1w-58 (a misread digit; still a stop, which is the safe side) and fs1w-10 (NA-0049).

**Map.** `01-detection/01-rules.md` (0398 after 0302; 0302's line references brought up to date). REGISTER LV-337. Trial-switches row.

No other product's name or behaviour in code.
