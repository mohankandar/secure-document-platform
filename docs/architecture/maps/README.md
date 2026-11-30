# LexaVault code maps

This folder describes what the LexaVault code does, area by area, with file and line references. It is the first thing to read before fixing a defect or building an enhancement.

Maps made from integration branch commit `336cdc2` (29 Nov 2026).

## The rule

1. **Before you change code:** read this README, then the map for the area you are changing. Check the map's claims against the code before relying on them, and say "checked at commit X" in the task or report.
2. **When you change code:** update the map in the same commit. That means the flow, the rule, the file:line, the test and the label. A change that leaves the map wrong is not finished.
3. **When you find something the map got wrong:** fix the map in the same commit as your work, and say so in your report.
4. **Clean-up candidates are only marked.** Nothing in CLEANUP.md is removed without the owner's OK.
5. **Check the references.** After editing a map, run `python docs/architecture/maps/check-refs.py .` from the repo root (`python3` on Linux or macOS). It must report 0 broken references. "0 broken" only means every line number is inside its file, not that it is the right line, so check the place you cite.
6. **Decisions beat descriptions.** Where code and an owner decision differ, the map says "TO BUILD: … (owner Qn)". Fix toward the decision, never toward the old behaviour.

## Labels

| Label | Meaning |
|---|---|
| IN USE | Called and doing its job |
| NOT CALLED | Nothing in main code calls it (the map gives the search used) |
| DOES NOTHING | Called or stored, but changes no behaviour |
| DUPLICATE | The same logic or data exists in another place |
| OUT OF DATE | A comment, doc or setting that no longer matches the code or an owner decision |
| SUSPECT | A possible bug, gap or risk; it needs a confirming test before any fix |

## Areas

| # | Map | What it covers |
|---|---|---|
| 01 | [detection](01-detection/DETECTION-MAP.md) | Finding sensitive values: rule readers, AI reader, merge, OCR and vision checks, the redact decision, burn and final check |
| 02 | [intake](02-intake.md) | Watched folder, New case upload, push API, polling, scanner; intake limits; batches and versions (being removed: every arrival is its own case, owner Q3) |
| 03 | [pipeline](03-pipeline.md) | Staged jobs (TEXT, FIND, VISION, REDACT, EXPORT, SPLIT_EXPORT), claims, retries, AI outage wait, restart recovery |
| 04 | [cases](04-cases.md) | Case statuses, approval, reject, cancel, reprocess, empty-case expiry, Cases list backend |
| 05 | [review](05-review.md) | Review queue, page pictures, redact or keep, page check, one review stop per case, manual fallback |
| 06 | [export](06-export.md) | Integrations, destinations, split by barcode, export retries, pause, Send again, export keep times (no 7-day stop since task 0141: an undelivered case waits for IT, owner Q2) |
| 07 | [retention](07-retention.md) | Keep times, holds, retention sweep, erase log, file storage, stuck-case e-mails |
| 08 | [casefields-admin](08-casefields-admin.md) | Case fields, the contract-number check (0107), Business Admin settings, branding |
| 09 | [platform-setup](09-platform-setup.md) | Entities, licence, page metering, setup and install, health and capacity |
| 10 | [security](10-security.md) | Sign-in, roles and permissions, entity separation, local mode, CI security checks; rule table for all 183 endpoints |
| 11 | [operations](11-operations.md) | Error codes, Support incidents, audit trail, compliance report, Reports, notifications, telemetry |
| 12 | [database](12-database.md) | All 122 tables: owner area, writers, readers; changelogs |
| 13a | [frontend-cases](13a-frontend-cases.md) | Daily screens: Cases, case panel, New case, Review, Find, routing |
| 13b | [frontend-admin](13b-frontend-admin.md) | Sign-in and entity choice, app shell, Admin, Reports, Support screens; every API client function |
| 14 | [build-ci-tools](14-build-ci-tools.md) | Maven and frontend build, CI workflows, scripts, test tools, docs |
| 15 | [leftovers](15-leftovers.md) | Files no other area named: the vision benchmark tool, small DTOs and IDs, the old `integration-reference` copy (removed in 0143) |
| 16 | [cross-cutting](16-cross-cutting.md) | Problems that span areas: temp files, fixed caps, transactions and locking, security defaults, AI input trust, unbounded growth |

Every map has the same sections: what the area does; flows; features and rules; screens, endpoints and jobs; settings; tables; borders with other areas; clean-up candidates; suspects; tests; files read.

## Lists across all areas

- [REGISTER.md](REGISTER.md): every bug, gap and risk, once each (LV-001 …), with a severity and a status:
  - OPEN: a real bug to fix
  - TO BUILD: an owner decision the code doesn't follow yet
  - MOOT: settled by an owner decision
  - RELEASE GATE: must be proven before real customer data is processed
  - IDEA: a design suggestion
  - UNVERIFIED: claimed but not confirmed in the code
  - FIXED: done in the task named (the entry stays, with what changed)
  - PARTLY FIXED: done in part in the task named; what is left is in the entry (added by task 0131)
- [CLEANUP.md](CLEANUP.md): every clean-up candidate (CL-001 …), labelled:
  - DEAD: no caller anywhere, no registration, no stored value, no contract
  - DOES_NOTHING: called but has no effect; removing it is a code change
  - STORED_VALUE: stored in the database; removing it needs a migration
  - CONTRACT: part of a REST, config or script interface
  - TEST_ONLY, CONFIG_DEPENDENT, SUPERSEDED, OUT_OF_DATE, UNKNOWN

  Marked only.
- [OWNER-QUESTIONS.md](OWNER-QUESTIONS.md): the owner's decisions, with dates.
- [check-refs.py](check-refs.py): checks every file:line reference in the maps against the code.

Suspect ids inside the area maps (S1, #3 …) are local to that map. Use the LV- id when you refer to a problem anywhere else.

## How the maps were made

Each area was read line by line by a separate reader against one shared brief. A coverage check then matched every main file in the repo (1,492 files, tests excluded) against the maps. Files no area named went to map 15. The design chat spot-checked a sample of claims against the code, including the main NOT CALLED claims.

Corrections, 29 Nov:
- Two independent reviews (one by ChatGPT, one by a separate Claude chat) checked the maps.
- Their findings, plus a cross-cutting pass (map 16), are merged into REGISTER.md.
- All broken line references were fixed; check-refs.py reports 0 broken.
- The maps were updated to the owner's answers of 29 Nov.
