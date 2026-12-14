# Report 0291: machine-readable zone check, and the national ID number kind

Date: 2026-12-08
Branch: `feature/0291-mrz-check`, from `next` `89c941ce`. Not merged (the owner merges).
Asked by: design chat 20:40 (owner switch-over, January plan, week 1; R1/R3); answers 21:05 (setting name OK); owner 21:03 (new kind NATIONAL_ID_NUMBER, on by default); owner 21:05 ("start now").

## What changed
1. **New kind `NATIONAL_ID_NUMBER`** ("National ID number"): a foreign national ID card's number. A US state ID stays a driver's licence number, as today.
   - Catalog: the sixteenth kind, **on by default** like SSN, not locked, "keep the last four" allowed. In the GLBA and HIPAA packs.
   - Detection method `PATTERN`: found by its own label and by the card's zone (below). **The AI is not asked for it yet.** Adding it to the AI's prompt and answer form changes the request for every page, so it needs its own proof run; it is listed below as a next step.
   - **Existing entities:** stored switches have no row for the new kind. A missing row for this kind reads as **on** (`RedactionCatalog.onWhenNotStored()`, `JdbcRedactionCatalogStore.load`), as for a new entity; the next save writes the row. **No schema change and no data migration** (`kind_key` has no check constraint, migration 047).
   - Words: `words.ts` and `SensitiveTypeNames` ("National ID number"), `timeSavedRules.ts`, the case-field name rule, the kind lists the case's own numbers are compared with (`ID_LIKE` and `OWN_KINDS`), and the final check's code "ID".
2. **National ID label rule** (always on; the kind is new, so nothing found before changes):
   - Labels: "National ID", "National ID number/no", "National identity number/card", "National identification number", "Identity card (number/no)", "ID card number/no", "DNI", "NIE", "CURP", "BSN", "Personalausweis(nummer)", "Documento nacional de identidad", "Cédula (de identidad)".
   - **Not** labels: "ID number" or "ID card" alone (member, employee and customer IDs), and "State ID" (already a rule-out label).
   - Shape: 6-20 letters and digits (spaces and dashes aside), at least 2 digits, never a date.
   - Then the usual own-label decision: covered, or a person when unsure.
3. **Machine-readable zone check**, switch **`securedoc.detection.mrz-check.enabled`**, default **off**. Named on STARTUP_SETTINGS as `mrzCheck=on|off`.
   - `MrzZone` (application, pure) finds ICAO 9303 zones:
     - TD3 passports: 2 lines of 44. TD2: 2 lines of 36. TD1 ID cards: 3 lines of 30.
     - Each line has its spaces taken out, "«" is read as "<", and it must hold exactly that many letters, digits and fillers.
   - A zone is **confirmed** only when these check digits all pass:
     - the document number's;
     - the date of birth's;
     - the expiry's;
     - the composite;
     - in TD3, also the personal number's.
     - A TD1 number longer than 9 characters continues into the optional data with its own check digit.
   - Kind by the document code: P is a passport number; I, A or C is a national ID number; any other code (a visa, V) is not taken.
   - **On:** for a confirmed zone, the own-label reader covers:
     - the number and the date of birth;
     - any optional data that holds a digit, as a national ID number (many cards and passports print the holder's national number there);
     - the same number printed elsewhere on the page as a whole token (the card's front), whatever its caption;
     - printed dates equal to the zone's date of birth.
   - Detector `own-label-rule-mrz-zone`. Its box is the value's share of its line by that line's own count, 30, 36 or 44 (`FindingLocationMapper.resolveMrzShare`). The zone's lines are not read again by today's line-2 reader.
   - The expiry is not a catalog kind and stays readable.
   - A zone that does not check: today's reading, unchanged (a passport's line 2 as in 0169/0179; a person when unsure).
   - **Off:** exactly as before.

## Tests
| Test | What it shows |
|---|---|
| `MrzZoneTest` (application, 11) | The check digit matches ICAO's published, fictional specimen line. Made-up TD3, TD2 and TD1 zones are confirmed, with kinds and places in the page text. TD3 personal number; TD2 and TD1 optional data; a TD1 long number; codes I, ID, A, C. One character changed in the number, date of birth, expiry or optional data, or the composite digit: not confirmed. A line one character short or long, or a filler read as "c": no zone. OCR spaces and "«" are handled. A visa or other code: no zone. Two zones on one page. |
| `Task0291MrzCheckTest` (infrastructure, 7) | **On:** an ID card's number is covered on the zone and on the card's front; its date of birth is covered on the zone and in print; optional data with digits is covered; the box is the value's share of its 30-character line; a passport's confirmed TD3 is one covered finding. **Off (also the default):** no national ID number from the zone; a passport's line 2 as before. A misread zone gives no zone finding. Label rule: "National ID" covers its value; "Member ID number" and "State ID" do not; a date is never a national ID number. |
| `RedactionCatalogTest` (domain, +1) | The kind is on by default, not locked, `onWhenNotStored`, and not in `defaultsBeforeCatalog`. |
| `OperationsLogLinesTest.task0291_theSettingsLineNamesTheMrzCheckSwitch` (API, 1) | `mrzCheck=off` by default, `on` when set. |

**Tests changed (said here, as the rules ask), all because of the owner's new kind:**
- `RedactionCatalogTest`: now 16 kinds; the AI is not asked for this kind; last-four kinds 8; HIPAA includes it.
- `OptInKindsPolicySaveTest`: 16 kinds; AI kinds as above; `enabledCount=16` with every kind on.
- `RedactionCatalogSaveTest`: 8 last-four kinds.
- `ComplianceReportServiceTest`: the default policy line now names "National ID number".
- `RedactionCatalogMigrationPostgresTest`: an existing entity reads the new kind as on.
- `words.test.ts`: 15 kinds read from the catalog's factories (the vocabulary test does not count the image kinds).
- No test was changed to hide a failure. Each of these lists or counts the catalog's kinds.

## Commands run
- Targeted: `cd backend; mvn -o -B -Pdev-build test -pl securedoc-infrastructure -am -Dtest=MrzZoneTest,Task0291MrzCheckTest,Task0179MrzAgreementTest,Task0224MrzWholeLineWordTest,Task0169CopiesTest,Task0162OwnLabelRulesTest,RedactionCatalogTest`: 39 run, 0 failed. Before the catalog test's lists were updated, it failed 3 times on the new kind's count and lists, as expected.
- **Full backend build:** `cd backend; mvn -o -B -Pdev-build verify` (`verify`, not `install`: the sessions share `~/.m2`).
  - First run: 4 application tests failed, each a list or count of the catalog's kinds (the four named above). They were updated.
  - Then BUILD SUCCESS: domain 205, application 1137, scan bridge 149, infrastructure 427, API 1366, **0 failed**.
- **With the PostgreSQL tests on**, on a throwaway container (`postgres:16-alpine`, `lexavault-0291-pg` on 127.0.0.1:55491, removed after; no shared container touched):
  - The same `verify` with `LEXAVAULT_TEST_PG_URL/_USER/_PASSWORD` set: infrastructure 427 and API 1370, with 1 failure. `SearchableRedactedPagesPolicyPostgresTest` counts one stored row per catalog kind: now 16. It was updated.
  - That test and `OperationsLogLinesTest` rerun: 17 run, 0 failed.
  - `RedactionCatalogMigrationPostgresTest` (the missing-row rule on migrated entities) and `TenantRedactionKindsMigrationPostgresTest` pass.
- Frontend (`frontend/securedoc-ui`, after `npm ci`): `test:vocabulary` 319, `test:auth` 19, `test:ui-framework` 8, `test:oidc-signin` 263, `test:tablet` 110 (WebKit, iPad); **0 failed**.
- Maps: `python -I docs/architecture/maps/check-refs.py <repo>`. Line references that moved in the changed files were remapped with a line diff: 142 references in the maps.

## Not done here (next steps, for the design chat)
- **The AI reading for national ID numbers** (the owner's "usual rules: label, shape, AI"). It needs the kind in the AI's prompt and answer form, and that changes every page's request, so it goes behind its own switch with a proof run (v6d/v6/v6e, traps), as with 0103.
- **Vision:** a vision item of type "government ID" still maps to a driver's licence, then a passport (whichever is on), never to the national ID number. Mapping it there would turn a US licence the model sees into an always-on national ID cover when licences are off. That needs the page's words or a zone to tell them apart: later, with the page-type layer (week 2).
- **Proof on pages:** this report holds unit tests only, as asked ("proof later"). B's 0289 timeshare set adds passports and national ID cards with TD1 zones (MEX, DEU, ESP, NLD shapes), which is the natural proof set; the switch can be turned on for that run.

No other product's name or behaviour in code.
