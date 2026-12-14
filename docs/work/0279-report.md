# Report 0279: a driver's licence printed in digit groups, under its own label (v6e-20 leak)

Date: 2026-12-07
Branch: `feature/0279-label-column-span`, from `next` `1a03eca6`. Not merged (the owner merges).
Asked by: design chat 06:58 (owner): build the v6e-20 fix now, top priority, generic, behind an internal switch (default on if the proof holds); proof v6e × 3 + v6d/v6 + 14 traps, and no new over-cover on tables.

## The leak
- v6e-20, labeller per-kind rerun (0259, 7 Dec 05:50): the driver's licence was not covered. The AI returned nothing for that document. In an earlier run the AI alone had found the value, so the cover depended on the AI.
- The page is a table: "Buyer | DL No." over the buyer's name and the licence, printed in three digit groups with single spaces.
- **Cause:** the own-label rule's licence candidates (`LICENCE`) allow no spaces inside a value. A licence in groups was never a candidate, so the rule could not see it, under its label or not. (My first guess, column pairing, was wrong; corrected in the queue at the time.)

## What changed
- **Switch `securedoc.detection.own-label.spaced-licence`** (internal, default **on**). Named on STARTUP_SETTINGS as `spacedLicence=on|off`. Off: as before 0279.
- **On:** `OwnLabelRuleReader` also takes spaced licence candidates:
  - up to 3 letters, then digit groups of 1-4, 2-4, … separated by single spaces (2 to 5 groups);
  - never part of a longer run of groups, and never right after a digit group;
  - the joined value must pass the same licence plausibility check as an unbroken one (`OptInPatternDetector.plausibleLicense`). That check refuses the shapes of a phone, an SSN and a date.
  - It is then decided exactly like an unbroken licence: only under a licence label (its own row, or its column's label above), by the existing own-label rules.
- **No new over-cover on tables:** when the next column's number runs into the licence's groups in the page text, the run is longer than a licence and nothing is taken. That layout stays with the AI, as before 0279.
- No schema change, no new dependency.

## Tests
| Test | What it shows |
|---|---|
| `Task0279SpacedLicenceTest` (infrastructure, 6) | **On:** the v6e-20 table, read with word boxes, is covered (the licence only, not the name); a spaced licence on its label's row, with or without letters first. **Off:** neither found, as before. An unbroken licence is found in both positions. Never a licence: no licence label, another label, a phone's, an SSN's or a date's shape. In a table, the next column's spaced phone is never taken or joined. Never part of a longer run of groups. |
| `OperationsLogLinesTest.task0279_theSettingsLineNamesTheSpacedLicenceSwitch` (API, 1) | `spacedLicence=on` by default, `off` when set. |

## Commands run
- Targeted (`lowtest.cmd`, `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=…`): `Task0279*,OwnLabel*,LocalRuleBased*,OperationsLogLinesTest`: 0 failed.
- **Full backend build:** `cd backend; mvn -o -B -Pdev-build clean verify` (`verify`, not `install`: the sessions share `~/.m2`). BUILD SUCCESS. Domain 193, application 1088, scan bridge 149, infrastructure 405, API 1287, **0 failed**.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0279`: 7167 references, 0 broken. The line references that moved in `OwnLabelRuleReader.java`, `LocalRuleBasedDetectionAdapter.java` and `OperationsLogLines.java` were remapped with a line diff (108 references in the maps).

## Proof round (python reading, A's reading service on the CPU, GPU slot 07:17-09:09)
Script `queue/docs/check-0279.sh`: v6d + v6 + v6e with `--fresh-db`, then v6e twice more (the AI varies), then the 14 leak traps, then the summary.

Results (07:17-09:09, run folders `20261207-121711` (v6d, v6, v6e), `20261207-131537` and `20261207-133809` (v6e); `spacedLicence=on` on STARTUP_SETTINGS in each):

| Set | Leaks (before review / as proposed) | Over-redaction | To Review |
|---|---|---|---|
| v6d | 0 / 0 | 0 / 0 | 0 of 30 |
| v6 | 0 / 0 | 0 / 0 | 1 of 30 |
| v6e run 1 | 0 / 0 | 0 / 0 | 2 of 30 |
| v6e run 2 | 0 / 0 | 0 / 0 | 2 of 30 |
| v6e run 3 | 0 / 0 | 0 / 0 | 2 of 30 |
| **Total** | **0** | **0** | **7 of 150** |

- **v6e-20:** the contract's licence is covered in all three v6e runs. It was missed in the labeller rerun (`20261207-105124`), where the AI returned nothing.
- **No new over-cover on tables:** v6e's extra words are 74 in each run, the same as earlier v6e runs on `next` without 0279 (52 to 74; 74 in four of the seven). The one extra word on the v6e-20 contract is in every earlier run too. Values that must stay: 412 kept, 0 wrongly covered (37 not delivered, the same 37 as before).
- **Leak traps:** 14 of 14 held, 0 kept, 0 failed (python reading, 9.2 min).
- Review: v6e-16's shape check (3, one per v6e run) and v6-23's unsure characters (1); neither is from this change.
- Summary: `test-tools/owner-run/results/benchmark-20261207-140911.md`; logs in `queue/docs/check-0279-20261207-0717`.

**Maps:** `01-detection/01-rules.md` (the spaced licence bullet before "Date of birth"); line references remapped in the detection maps, 11, CLEANUP and REGISTER.

No other product's name or behaviour in code.
