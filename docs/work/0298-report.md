# Report 0298: every other copy of a found value is covered with it (same-value)

Date: 2026-12-09
Branch: `feature/0298-same-value`, from `next` `89c941ce`. Not merged (the owner merges).
Asked by: design chat 9 Dec 03:20 (R1/R3), after B's ts1w starting score (14 of 60 cases stopped with LV-RED-005) and A's check of why (queue A 03:02).

## The stop
- ts1w state-disclosure forms print the SSN or the deposit card a second time in a margin note, written up the left edge and rotated 90° (owner spec, about 40 % of these forms). The answer key lists both copies.
- Find covered the copy in the sentence, not the one in the margin. The searchable layer of a redacted scan is OCR of the redacted image, so the margin copy was read again, and verification stopped the document (`REDACTION_VALUE_IN_OUTPUT_TEXT`, LV-RED-005). Safe (nothing was exported), but a hard stop a person cannot clear in Review (detection map 05, known item 6).
- Foreign passports stopped for the same reason, but their second copy is in the machine-readable lines (MRZ). This step does not cover that case: B's 0291 (MRZ check) does.

## What changed
- **Switch `securedoc.detection.same-value.enabled`** (default **off**). Named on STARTUP_SETTINGS as `sameValue=on|off`. Off: as before 0298.
- **On:** in Find, right after the case's own values are dropped (`SensitiveDataDetectionService.findOnPages`), `SameValueCopies.add` (new, `application/detection/samevalue`) looks at each found value of a kind that is on:
  - its letters and digits, upper case, at least 6 of them;
  - every other place in the document's page texts (the reader's words) with exactly those letters and digits: whole words joined by 1-2 of space, '-', '.', '/', on one line; never part of a longer word, and never joined by '-', '.' or '/' to a further word;
  - a place that touches any value already found is skipped.
- Each copy becomes a finding of **the same kind, score, reason and label words** as its value, detector `same-value`. So the own-label decision (0163) is the same for both: covered when the value is covered, a person when the value goes to a person.
- No schema change, no new dependency, no value in any log.

## Tests
| Test | What it shows |
|---|---|
| `SameValueCopiesTest` (application, 9) | A second copy on the same page and on another page is added with its value's kind, score, reason and label. Not a copy: part of a longer word or number, a value joined by '-' on either side, a copy across a line break or a wide gap, a value under 6 characters, a kind that is off, a place already found. Letters compare without case or punctuation. A value outside its page text is skipped. |
| `SameValueCopiesDetectionTest` (API, 2) | Through the detection service and the real connector against a stub AI: **on**, the margin copy of an SSN is a finding (detector `same-value`, same status as its value, with a box); **off**, only the found place is a finding. |
| `OperationsLogLinesTest.task0298_theSettingsLineNamesTheSameValueSwitch` (API, 1) | `sameValue=off` by default, `on` when set. |

## Checks before the proof round (counts only, saved round files, light python)
- **Does the rotated margin copy reach the reader's words?** (B's question.) On the ts1w originals, on every state-disclosure page where the reader reads an SSN or card number twice, the second copy is a whole-word match on one line, as the step matches it: SSN 2 of 2 in the product's reading, 10 of 10 in the machine's Tesseract; card 4 of 4 and 12 of 12. Passport MRZ copies are not whole words.
- **Must-nots, estimate** (each document's values to cover taken as found; every copy added as the step does):
  - v6, v6d, v6e (313 documents, 583 values of 6+ characters): 0 copies added, 0 must-not values touched.
  - ts1w (161 documents read in round 1, 700 values): 12 values printed twice are read twice, and both copies would be covered. 8 more are printed twice, but only one copy is read (the stop stays; safe). 0 copies beyond the answer key, 0 must-not values touched.
  - Limit: a wrongly found value would be copied too. The real proof is the round below.

## Commands run
- Targeted: `cd backend; mvn -o -q -Pdev-build test -pl securedoc-application,securedoc-api -am -Dtest='SameValueCopiesTest,SameValueCopiesDetectionTest,OperationsLogLinesTest' -Dsurefire.failIfNoSpecifiedTests=false`: 9 + 2 + 13 run, 0 failed. (The first two runs did not compile: a broken string and a missing helper in the new service test, both fixed.)
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0298`: 7333 references, 0 broken. The map line references to the four changed Java files were remapped with a line diff (240 references). Two references that had drifted before this change were corrected by hand (`switches` in 11-operations, step 7a's call in 03-orchestration).
- **Full backend build:** `cd backend; mvn -o -B -Pdev-build clean verify` (`verify`, not `install`; Maven limited to 2 cores). BUILD SUCCESS. Domain 204, application 1135, scan bridge 149, infrastructure 420, API 1368, **0 failed**.

## Limit found later (task 0300)
- On **typed** pages, a turned margin copy is written one or two characters per line by the text extraction, so this step (which needs the copy on one line) cannot match it there. Task 0300 reads turned text as words; with both switches on, typed pages are covered too. The checks above used OCR words (scanned pages: 111 of 135 state-disclosure files in round 1).

## Proof round
On Lambda (B's booking, 9 Dec; 0298 + 0300, `sameValue=on`, python reading, fresh database; counts only; results in `queue/docs/check-0298-lambda/`):
- **v6d, v6, v6e before review:** leaks 0, must-not wrongly covered 0 (of 440, 443 and 449), stopped 0. Review 1, 4 and 5 = 10 of 90, against 5 of 90 for round 11 on the laptop. 5 of the extra cases come from the final check's vision answers on Lambda and 1 (v6e-05) is a rules hold of kind ID, not a leak. None comes from 0298's step. B checks v6e-05 again in round 12's Lambda proof.
- **ts1w before review** (run `20261209-171615`, 60 cases): leaks 0, must-not wrongly covered 0 (of 2,312), **stopped 9 of 60, all LV-RED-005**, against 14 of 60 in B's starting score. Review 51 of 60 (all system review), field-check cases as expected 0 of 3. The as-proposed part was not finished: it waited on one item and was stopped at A's word (14:26) to free the box.

Wanted: 0 leaks, no new over-redaction, fewer LV-RED-005 stops. **Met: 0 leaks, 0 over-redaction, LV-RED-005 stops 14 to 9.** Not met by 0298 and not its aim: ts1w's Review stays high (51 of 60). That is the R3 work of other tasks.
Run without keys and on another machine than the laptop, so these counts compare with round 11 only in kind, not exactly.

## Maps
- `01-detection/03-orchestration.md`: new step 7b.
- `01-detection/05-redaction.md`: known item 6 names what 0298 changes and what stays.
- `11-operations.md`: `sameValue=` on the STARTUP_SETTINGS line.

## Other products
No other product's name or behaviour in code.
