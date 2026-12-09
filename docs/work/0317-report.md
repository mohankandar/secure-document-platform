# 0317 report: the kinds list as data, with presets

Design: `docs/work/0317-design.md`. Assigned by the design chat on 9 Dec at 16:15, after the owner's go at 16:11 for the new detection foundation.

Owner decisions (16:14):
- On at install: SSN, ITIN, date of birth, card number, card security code, bank account, driver's licence/state ID, passport and foreign national ID.
- Off at install: card expiry, routing number, phone, email, address and reference numbers.
- Nothing is locked.

Design chat answers (16:36):
- PIN is suggested on.
- GLBA and PCI DSS keep today's contents.
- The list version is stored per case (expand only).

Branch `feature/0317-kinds-list`, from `feature/0313-other-label-date-role` `87d1d527`.

## What changed

Everything new is behind the switch `securedoc.detection.kinds-list.enabled`. It is off by default. STARTUP_SETTINGS shows it as `kindsList=on|off/<version>`, and the startup log line is `KINDS_LIST`. The list is loaded and checked at start in both positions.

1. **The kinds list is data.** `securedoc-domain/src/main/resources/detection/kinds/kinds.properties` is versioned (2026.12.1) and read strictly by `KindsList`: a typo, an unknown field, a stray key or a bad shape refuses the whole list.
   - Each kind has: name, group, finders, proofs, shapes, whose, the setting today, the suggested setting, locked, styles, presets and date orders.
   - Shapes are written in a small closed notation (`ShapeNotation`), so a list change can never add a slow or broken regular expression.
   - The presets are today's regulation packs, with the same keys and contents.
   - `RedactionCatalog` and `RegulationPack` read from the list. Tests pin every answer as it was.
2. **Proof checks and finders are plug-ins by name** (`ProofChecks`: luhn, aba, ssn-rules, itin-rules, valid-date, id-shape, ein-prefix, mrz-zone, label-only, none). If the list names one this release does not hold, `KindsListCheck` refuses to start (fail closed).
3. **The label tables are data in the language packs** (`kind.<KEY>.words-for` and `other-label`, in en, es, pt, de and nl). They were checked equal to the tables before the move (`kindlabels-before-0317.txt`). The rule that an SSN label also labels an ITIN stays in code.
4. **New read-only endpoint `GET /api/v1/business-admin/kinds`** for C's settings screen (0322). It returns the list version, the kinds (key, name, what it finds, group, suggested, locked, whose, styles, presets), the groups and the presets.
   - Names come from the language pack for `?language=`, with English as the fallback and then the list's own name.
   - With the switch off, a kind that has no code constant is not shown.
5. **Saving a kind by its key.** A kind of the list with no code constant is saved through today's policy endpoint into the same table, and the change is audited with `listKinds=`, `previous=` and `kindsListVersion=`. This works only with the switch on.
6. **Nothing is locked with the switch on.**
   - Card number, CVV and PIN become ordinary switches. Every change is audited, as today.
   - A new entity starts from the suggested settings.
   - Off: today's locks and defaults.
7. **The list version is stored per case.**
   - Changelog 119 adds `document_packages.kinds_list_version` (expand only, with a remark).
   - It is written when a document is queued for FIND.
   - The redaction record names it as `kindsListVersion`.
8. **Kinds that exist only in the list are found** (`ListKindFinder`). Such a kind's value is found only where its shape follows its own label: on the same line, or alone on the line directly above a value that starts its line. A shape alone is never enough.
   - **Proof:** passed or nothing to prove, the value is covered. Failed, a person decides (`KIND_UNSURE`). Masked or not of the form, no finding.
   - **Page conditions:** a kind may name page words (`page-words`) and lists that must not appear on the page (`not-on-page`).
   - **The finding:** CUSTOM carrying the kind's key (`Finding.kind()`). The key is stored in `findings.entity_type` (no schema change), kept in page-batch files, named in the redaction record and sent to the review screen.
9. **Card expiry (`CARD_EXPIRY`)** is the first kind that exists only in the list. It is off at install and in no preset.
   - It is found after its own label in five languages.
   - It is found only on a page that names a card number and holds no ID card title, so an ID's expiry date is never taken for a card's.
   - The frontend names it in `words.ts` but does not offer it on today's policy card. C's 0322 screen draws it from the endpoint.
10. **Plug-ins as data only.**
   - `KindsList.withPlugIn` adds a fragment's kinds. Changing a listed kind, a code kind, a preset or another kind's key is refused. The version becomes `<version>+<plug-in>`.
   - `LanguagePacks.with` adds a language.
   - This is not loaded at product start: no plug-in ships.

## The plug-in acceptance test (design chat 16:15)

`Task0317ListKindDetectionTest.aPlugInKindAndLanguageWorkAsDataOnly` uses two data files, with no code change: a made-up "Medical record number" kind and a made-up language `qx`, both in `securedoc-api/src/test/resources/plugin-0317/`.
- The kind passes the start check like the shipped kinds.
- The endpoint names it in `qx`.
- It is found under the test language's label and covered, with a box and a score at the covering line.
- Its small set of 6 pages has **0 leaks and 0 values covered wrongly**.

"Scored" means the list's confidence (0.90) until 0319 brings the score.

## Tests

| Test | Tests | What it covers |
|---|---|---|
| `Task0317KindsListTest` | 8 | The list's reading and refusals |
| `Task0317NothingLockedTest` | 3 | Locks with the switch on and off |
| `Task0317ProofChecksTest` | 6 | The proof checks |
| `Task0317LabelTablesTest` | 1 | The label tables are unchanged by the move |
| `Task0317ListKindsTest` | 3 | Saving by key |
| `Task0317KindsListControllerTest` | 3 | The endpoint |
| `Task0317KindsListPostgresTest` | 2 | Throwaway database: changelog 119, the list-kind store |
| `Task0317FindingKindKeyTest` | 3 | The kind key on a finding |
| `Task0317PageBatchKindKeyTest` | 2 | The kind key in page-batch files |
| `Task0317ListKindDetectionTest` | 13 | Both switch positions, card expiry, the plug-in test, plug-in refusals |
| `RedactionRecordServiceTest` | 10 | The record names the list version |
| `FocusedReviewControllerSerializationTest` | 3 | The review screen gets the kind's key |

Also `OperationsLogLinesTest`, and frontend `words.test.ts` (28).

Tests changed, and why:
- `Task0317KindsListTest` and `Task0317KindsListControllerTest` counted the list's kinds as a fixed number. They now count from the shipped list, because card expiry joined it. With the switch off, the endpoint test expects the kinds that have a code constant.
- `Task0317KindsListControllerTest` looked up `kinds()` by reflection. It now names its new language parameter.
- `words.test.ts` expects card expiry in the list's off-at-install kinds and names it.

## Commands run

All from `backend`, with Maven at 2 cores (`MAVEN_OPTS=-XX:ActiveProcessorCount=2`). Each run was posted in MERGE-SLOT.
- `mvn -o -q -pl securedoc-api -am test -Dsurefire.failIfNoSpecifiedTests=false -Dtest='Task0317*,…'` was run after each step, with these results:
  - **Version per case:** 40 tests, 0 failed. This run used the throwaway container `lexavault-0317-pg` (postgres:16, port 55417, removed afterwards) through `LEXAVAULT_TEST_PG_URL/USER/PASSWORD`.
  - **Finder:** 16 classes, 0 failed. The first run failed to compile because of a missing import in a new test.
  - **Plug-in:** 0 failed, after the reflection fix above.
  - **Card expiry:** 69 tests in 15 classes, 0 failed, after the two count fixes above.
- Full verify at `02d25c09`: domain 220, application 1,208, scan bridge 149, infrastructure 445 (108 skipped), API 1,438 (202 skipped), 0 failed.
- `python docs/architecture/maps/check-refs.py .` was run after every commit: 0 broken.
- Full verify at `94c0731c` (`mvn -o -q -Pdev-build verify`, exit 0): domain 226, application 1,215, scan bridge 149, infrastructure 445, API 1,455, 0 failed.
- Frontend (`frontend/securedoc-ui`, after `npm ci` from the lockfile in this worktree, no new dependency), `npm run test:standalone` at `94c0731c`, exit 0:
  - auth 19, vocabulary 332, ui-framework 8, oidc-signin 268, tablet 110 and a11y 532 passed; 0 failed.
- **Still to run:**
  - **The data dictionary for changelog 119:** queue C runs it after 19:45 (owner 17:35); until then CI's `DataDictionaryPostgresTest` fails on the new column.

## Not done yet, and next

- **The switch's default** is chosen by measurement on ts1h (B, with 0321).
- **Names per language on C's screen:** the endpoint already takes `language`; the packs hold English names, plus the test language.
- **Loading a plug-in at product start** (a setting naming a fragment and a language file): not asked for yet. Kept to the test.
- **Evidence record, score and the case as one unit:** these are 0318, 0319 and 0320.

## Maps

- `01-detection/01-rules.md`: the kinds list, the label tables, the catalog and packs, the data-only finder, plug-ins and card expiry.
- `08-casefields-admin.md`: the endpoint, saving by key and the catalog store.
- `05-review.md`: a data-only kind's key on the review screen.
- `03-pipeline.md`: FIND records the list version.
- `06-export.md`: the record's `kindsListVersion`.
- `12-database.md`: changelog 119.
- `11-operations.md`, `13b-frontend-admin.md`, CLEANUP CL-025 and REGISTER.

No other product's name or behaviour in code.

One schema change, expand only: `document_packages.kinds_list_version` (changelog 119, approved by the design chat on 9 Dec at 16:36).

No new dependency.
