# The final check honours a value detection released (w10, ssn-release-final-check)

Order: the design chat, 14 Dec 16:20 step 3, "exactly within C's 16:15 limits"; carrier approved 16:41, option (a) with one
change: no hash of the digits is stored, and the final check reads them from the original's page text at the box.
Branch from `merge/w10-a12-A` (`5c31d8da`).

## Why

Detection's named-kind step (`ssn-named-kind-quote`) let go of a held SSN-shaped value it had proven to be a business
number, but the final check found the same value again and held it. On round 20261214-204314, 4 of the final check's
remaining SSN/ITIN hits were exactly such releases (all key must-nots: service references).

## Change (same switch: `securedoc.detection.ssn-named-kind-quote.enabled`, default off)

- Detection keeps each release as data: page, kind, box and detector. It never keeps the value or any digit
  (`ReleasedValues`). A release without a box is not kept, and so nothing is let go for it.
  Batches carry the releases in their FINDINGS_BATCH file (an added section, read only when present, so older files
  still read). At detection's end one RELEASED_VALUES working file is saved (a new `artifact_type` value; the column is
  free text, so there is no schema change). It is checksum-verified on reading, erased with the working files, and
  refused for download.
- The final check (before review and before keeping) lets a rules or wide-net SSN/ITIN hit go only when a release is
  on the same page, is of the same kind, its box overlaps the hit's by at least half, and the 9 digits read from the
  original's stored page text at the release's box equal the hit's digits.
- Fail closed: with no file, an unreadable file, or no 9 digits at the box, nothing is let go.
- Logs: `RELEASED_VALUES_KEPT` (count), `FINAL_CHECK_RELEASES kept= readable=`, `FINAL_CHECK_RELEASES_NOT_READ`, and
  `FINAL_CHECK_RELEASE_HONOURED page= kind=`. None of them carries a value or a digit.
- Not changed: the second check (`SecondCheck`) does not read releases. It is outside C's limits; if B's round shows it
  holding a released value, that is a separate ask.

## Proof

- `FinalCheckNamedKindReleaseTest` (API, 5), C's three tests:
  - (1) The released value at its own place is not held, and with the switch off it is held.
  - (2) A true SSN on the same row is held.
  - (3) The same digits on another line are held.
  - Also held: other digits or another place, and releases that are missing or cannot be read.
- `ReleasedValuesTest` (application, 3): the codec round trip and the record's fields (no value field); a batch file with
  and without the section; no release without a box.
- `ReleasedDigitsAtTest` (application, 1): the digits at a box.
- Two expectations of my own were wrong on the first run and were corrected; the code did not change:
  - The first asserted that the file holds no run of digit bytes, but the binary box numbers contain such bytes. It now
    asserts that the record's fields are page, kind, box and detector.
  - The second expected the box's left edge to be exactly 0.30, but the mapper pads the box (0.298). It now uses a
    tolerance of 0.01.
- Targeted run, 0 failures (application 56, infrastructure 5, API 71, 1 skipped):
  `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=FinalCheckNamedKindReleaseTest,ReleasedValuesTest,ReleasedDigitsAtTest,FinalCheck*Test,FinalPatternCheck*Test,SsnNamedKindQuoteTest,PageBatch*Test,Task0313*Test,Task0316OneReviewStopTest,ReviewedPageStaysTest,LockedItemsNeverDeliveredTest,*Erase*Test,*Vault*Test,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`
- Replay bar on round 20261214-204314's traces (the honour rule applied to the before-review final check's hits).
  Counts only:
  - Releases: 20, of which 5 had no detection box and so are not kept.
  - Final-check SSN/ITIN hits already let go by the business filter: 36.
  - Hits left: 4, all must-not look-alikes, all honoured. **True SSNs freed: 0 (bar met).**
- `python docs/architecture/maps/check-refs.py .`: 0 broken. Maps updated: `01-detection/03-orchestration.md` (7b'),
  `01-detection/05-redaction.md`.

## C's look (17:03): good, with one follow-up, done

Nothing discarded the RELEASED_VALUES file when the document was kept; it stayed until the next detection or the
erasure (no value in it, so no privacy issue). Now `DocumentRedactionService.discardReleases` discards it right after
the kept document is saved. A failure there is logged (`RELEASED_VALUES_NOT_DISCARDED`) and never stops the kept
document. A document held for a person keeps the file for the final check after the review.

- `Task0316OneReviewStopTest` +2: a kept document's file is deleted; a held document's file stays available.
- Targeted run, 0 failures (application 56, infrastructure 5, API 92, 1 skipped):
  `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0316OneReviewStopTest,FinalCheckNamedKindReleaseTest,ReleasedValuesTest,ReleasedDigitsAtTest,ReviewedPageStaysTest,LockedItemsNeverDeliveredTest,SecondCheckRedactionTest,DocumentRedactionServiceSafetyCodeTest" -Dsurefire.failIfNoSpecifiedTests=false`
- This commit is after a13 (`5fa122f8`); it goes into the next merge.

No other product's name or behaviour in code.
