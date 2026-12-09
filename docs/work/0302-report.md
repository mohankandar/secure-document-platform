# 0302 report: national ID numbers on ID-card photos (part 1, the zone and the captions)

Branch: `feature/0302-national-id`, from `feature/0291-mrz-check` `51127edc` (0291 is not merged yet). Not merged (the owner merges).

## Why national IDs were missed

B's ts1w proof round `20261209-101022` (0291 on): national ID missed on the German and Mexican cards, zone and front.
I read B's ID-card page pictures with the product's reader (docTR, the pinned models, CPU, one thread). Only kinds, lengths and pass/fail were printed, never values. Results for the 8 cards:

- **First TD1 line read one filler short** (29 characters, not 30) on 6 of 7 cards whose zone was read at all. 0291 asks for exactly 30, so no zone was confirmed.
- **The filler after the nationality read as "S"** on all 4 Mexican cards ("MEXS"), so the composite check fails.
- One German card has a misread inside the number. Nothing safe can confirm it.
- One Spanish card: no zone line read at all.
- With no confirmed zone, nothing covers the front copy either: 0291 covers the front copy only from a confirmed zone. Vision's items on zone lines are dropped as `MRZ_LINE` by design (the zone is the zone reader's).
- The scorer's OCR (Tesseract) reads the same lines differently: fillers as lower-case letters, 1–2 extra fillers.

## What changed

1. **The zone check reads OCR's filler misreadings back as fillers** (`MrzZone.find(text, true)`). New switch `securedoc.detection.mrz-check.ocr-tolerant.enabled`, default **off**; it acts only with the 0291 zone check on. STARTUP_SETTINGS shows `mrzOcrTolerant=on|off`. Before the check digits are asked:
   - a character no zone holds (lower case, a mark) is a filler, up to half a line;
   - a line 1–2 characters short that ends in a filler gets fillers at its end;
   - a line 1–2 characters long whose extra end is fillers loses them;
   - when only the composite fails, one lone letter in an optional-data field is tried as a filler, one at a time.

   Every check digit must still pass, so the number, birth date and expiry are proven exactly as in 0291.
2. **Captions** added to the national ID labels (`KindLabels`, no switch, like earlier label additions): `Ausweisnummer`, `Ausweis Nr`, `Documentnummer`, `CIC`.

Offline check on B's 8 card pictures (docTR's reading, check digits only, the same rules in a short Python copy):
- **Off:** 0 zones confirmed.
- **On: 6 of 8 confirmed.** Padding alone confirms the 2 German cards whose only fault is the short line. Padding plus the lone-letter step confirms the 4 Mexican cards.
- Not confirmed: the German card with a misread number, and the Spanish card with no zone line read.

## Not done in this part: the AI kinds (design chat 06:40, item 1)

The text AI's prompt and parser and the vision mapping (GOVERNMENT_ID to NATIONAL_ID by label) are not changed. On these cards vision already covers the front number, as a licence-kind item; the scorer counts it covered. The prompts are per profile and need their own GPU proof. Proposal: measure what is still missed after this part's proof, then change the AI kinds only if a miss remains.

## Tests

| Test | What |
|---|---|
| `MrzZoneTest` (17; 6 new) | first line one short: off no zone, on confirmed; lower case, marks, a line two long; the lone "S" in optional data; every check-digit misread still no zone when on; three short or a short line ending in a digit is no zone; ordinary text is no zone; TD3 one filler long |
| `Task0302NationalIdTest` (3) | through the rules adapter: on, the misread zone covers the number in the zone and on the front, and the date of birth; off (and zone check off) nothing from the zone; the captions label a national ID |
| `OperationsLogLinesTest.task0302_*` (1) | `mrzOcrTolerant=off` by default, `on` when set |

## Commands run

From `backend`, `MAVEN_OPTS=-XX:ActiveProcessorCount=2`, while 0300's round ran:
- `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-infrastructure -am test -Dtest='MrzZoneTest,Task0302NationalIdTest,Task0291MrzCheckTest,Task0189RowLabelsTest' -Dsurefire.failIfNoSpecifiedTests=false`: MrzZoneTest 17, Task0302NationalIdTest 3, Task0291MrzCheckTest 7, Task0189RowLabelsTest 8; 0 failed.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest='OperationsLogLinesTest' -Dsurefire.failIfNoSpecifiedTests=false`: 14, 0 failed.
- Full verify after merging `next` `5839f3bf` (`86797042`, at `4dc0707e`): `mvn -o -q -Pdev-build verify`: **BUILD SUCCESS, 0 failed** (domain 212, application 1179, scan bridge 149, infrastructure 443, API 1420).

## Proof

Laptop GPU, 9 Dec from 10:14, `proof/0302-on-ts1w` `1c84d93c` (0302 + 0289's rebuilt ts1w), `mrzCheck=on`, `mrzOcrTolerant=on`, python reading. Script `queue/docs/check-0302.sh`; scorecards `test-tools/owner-run/results/20261209-151423-*-part.md` in the proof worktree. Compared with B's 0291 proof on the same 30 cases (`proof/0291-on-ts1w`, round `20261209-101022`, zone check on, tolerant reading off).

**The 30 ts1w ID and passport cases**

| | 0291 alone | 0291 + 0302 |
|---|---|---|
| Before review: leaks / must-not | 0 / 0 | 0 / 0 |
| Before review: Review / stopped | 22 / 8 | 22 / 8 (LV-RED-005, a value printed twice: 0298's case) |
| As proposed: leaks | 34 | **20** |
| Values covered / missed | 356 / 34 | 388 / 20 |
| National ID covered / missed | 5 / 10 | **9 / 2** |
| Passport covered / missed | 28 / 2 | 30 / 2 |
| Date of birth covered / missed | 93 / 14 | 103 / 7 |
| Driving licence covered / missed | 28 / 2 | 28 / 3 |
| Must-not wrongly covered | 48 | 55 |
| Files not delivered (yet) | 373 | 327 |

**Over-redaction by rule (design chat 11:45, R2).** Row by row against 0291's scorecard: 12 must-not rows are new and 6 are gone. **None of the 55 is covered by the zone rule (`own-label-rule-mrz-zone`)**, which is all 0302 changes besides three label words.
- **8 of the new rows are on files 0291's run did not deliver** (its held or stopped cases; this run delivered 46 more files). They are the same rules on more files, not new behaviour:
  - SSN-shaped look-alikes covered by the own-label rule as SSN: 3 "service reference" and 3 "reservation confirmation" on federal disclosures and points contracts, 1 11-digit "account reference" as a bank account on a maintenance-fee statement (21 + 17 + 4 of these in this run, 20 + 16 + 3 in 0291's);
  - 1 card expiry covered with the card number by the own-label card rule (an ACH down-payment form).
- **2 on a foreign driving licence delivered in both runs:** its issue and expiry dates covered as DATE_OF_BIRTH by the AI. The AI is not changed by 0302; 0291's run did not propose them (answers differ between runs).
- **1 on a national ID card delivered in both runs:** its expiry date covered as DRIVERS_LICENSE_NUMBER by the final check (it reads the finished page again). On the same card the date of birth is missed in both runs: the zone is not confirmed there, so a leak stays (one of the 2 national-ID/DOB misses above).
- **6 rows are gone:** 5 SSN-shaped look-alikes on files this run did not deliver, and 1 national ID number vision had covered as a driving licence (now covered as its own kind).

**Which are fixable where:**
- **Not in 0302:** none comes from the zone or its tolerant reading. Changing the own-label SSN rule, the card rule, the AI or the final check is outside 0302's scope.
- **Not in 0295 either:** the context layer only decides held values and never removes a cover.
- **Where they belong:**
  - The SSN-shaped look-alikes ("service reference", "reservation confirmation", "account reference" labels next to an SSN-shaped value) are a known own-label rule class. They need an other-label rule that wins over the shape. That is a separate task, because the labels are not catalog kinds.
  - The expiry and issue dates covered as date of birth or licence (AI, final check) need a date-role check: a date next to "expiry", "issue" or "valid" is not a date of birth. This is also a separate task.
  - I propose both as one task for the design chat.

**v6d, v6, v6e (must-nots).** The same proof, round `20261209-161404`, `--fresh-db`, ended 12:11. Scorecards `test-tools/owner-run/results/20261209-161404-{v6d,v6,v6e}-{before-review,as-proposed}.md` in the proof worktree. Compared with round 11's merge proof on `next` `24ed53bc`.

| | v6d | v6 | v6e | round 11 (all three) |
|---|---|---|---|---|
| Before review: leaks / must-not wrongly covered | 0 / 0 of 440 | 0 / 0 of 443 | 0 / 0 of 449 | 0 / 0 |
| Before review: values missed / stopped | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| Before review: Review (system) | 2 | 1 | 2 | 1 / 2 / 2 = 5 |
| As proposed: covered / missed / wrongly covered | 207 / 0 / 0 | 211 / 0 / 0 | 198 / 0 / 0 | |
| Traps | as expected | as expected | as expected | as expected |

Review is 5 of 90 in both runs. 0302 adds no must-not row and no leak on the three regular sets.

The script's last step (`summary exit 1`) looked for ts1w's scorecard JSON in the round's set folder, where the part-scored ts1w run keeps none; the ts1w counts above come from its part scorecards. Nothing else failed.

## Maps

- `01-detection/01-rules.md`: new 0302 entry after 0291's.
- `11-operations.md`: the settings line names `mrzCheck` and `mrzOcrTolerant`.
- 24 line references remapped for the changed files.

No other product's name or behaviour in code.
