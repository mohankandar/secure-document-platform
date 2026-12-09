# 0304: any customer's trigger file, set up from an example

Date: 2026-12-09. Queue C. Requirements R5 (the customer's own file is configured, never coded) and R9. Design:
`0304-design.md`. Owner 08:23, 08:25, 08:26 and 08:28 (via the design chat): any kind of trigger file, set up from the
customer's example, marker and lock shapes, design and code the same day. Built on 0293 (merged into this branch from
`origin/feature/0293-trigger-file-mapping` `ce363a06`). Questions Q1 to Q7 were not yet answered when the build started;
it follows the recommended answers (below), so each can still be changed.

Outcome: **built and tested on `feature/0304-trigger-from-example`**, not merged.

## What changed

- **Start from an example** (Admin › Integrations › an entity's own folder › Trigger file). The admin chooses one of the
  sender's own trigger files. It is sent once (`POST …/trigger-mapping/discover`, base64 in JSON) and never stored,
  logged or audited. LexaVault answers:
  - the **format found by content**: a zip holding `xl/workbook.xml` → XLSX; `<` → XML; `{`/`[` → JSON; `name=value`
    lines → KEY_VALUE; two or more lines cut the same by `,` `;` tab or `|` → DELIMITED (header guessed); lines whose
    columns line up → FIXED_WIDTH; anything else (free text, empty, binary, an unreadable XML or JSON, a DOCTYPE) →
    MARKER;
  - **every field** with the path the rule needs (XPath, JSON Pointer, header or `column N`, key,
    `characters F-T`), whether it repeats, and a repeated list as a group with its children;
  - a **suggested file list** (a repeated item, or column, whose values are PDF names) and its file name child.
- **The screen** then sets the format and layout and fills each case field whose name clearly matches (ignoring case,
  `_`, `-`, spaces, dots; number/no/num/nbr and id/identifier as one word; a tie suggests nothing). The admin **picks**
  from dropdowns per case field, the file list, the file name, priority, level and the entity check. The typed paths
  fold under **"Advanced: typed paths"** once an example is read (shown as in 0293 when none is).
- **New formats** read by our own small readers (no new dependency): DELIMITED (RFC 4180 quoting), KEY_VALUE (`#`
  comments, a key may repeat, a value runs to its line's end), FIXED_WIDTH (`characters F-T`), XLSX (first sheet, stored
  values only, dates by the cell's style, a formula is never worked out, a workbook with macros is refused).
  - Text: UTF-8, UTF-8 or UTF-16 with its mark; anything else is refused (LV-INT-031).
  - Limits: 1 MiB, 1,000 rows, 200 columns; .xlsx at most 50 parts, each at most 1 MiB unpacked and 4 MiB together (a
    zip bomb is refused).
  - Rows: **one per document** (the rows must agree on each case field, else LV-INT-031 at that field; an empty cell
    agrees) or **one row for the case** (the file list in one cell, split by the separator).
- **When a drop is ready**, per folder:
  - **when the trigger file is there** (0293, the default);
  - **trigger file + completion marker** (for example `batch.xml` with `batch.xml.done`);
  - **lock while writing**: no lock file (for example `*.lck`) left, and nothing changed for the settle time; a marker
    rule then needs no trigger file;
  - an optional **settle time** (10 s to 1 h; 60 s by default for a lock) for every mode, from names, sizes and times
    only. This closes 0299's finding F3 for senders that write the trigger file too early.
  - A waiting drop stays WAITING_FOR_TRIGGER (LV-INT-030); the reason (`waiting=marker|lock|settling`) is in a debug log
    line. A lock older than 24 h is logged once at WARN (`waiting=lock-too-long`); the drop keeps waiting.
  - Marker and lock files are never documents and never the trigger file.
- **Test** takes a pasted sample or a file ("Test with a file", sent as base64, so an .xlsx works).
- **Stored**: the layout and the readiness live in the mapping's JSON (`watched_folder_trigger_mappings.mapping`).
  **No schema change.** A row saved by 0293 reads with the defaults. The audit's `changed=` also names `layout` and
  `readiness`.

## Deviations from the design (please confirm or object)

1. **Sample masking is stricter and simpler than the design.** A found value is shown only when its name has no word
   from the sensitive list and the value has fewer than six digits, no date shape and no `@`. The design said to reuse
   the rule detectors; this rule hides more (for example every contract number of six or more digits shows as
   "10 digits"), and needs no link from intake to detection. The word list (Q4) is in `TriggerFileDiscoverer`
   (`SENSITIVE_WORDS`), with phone, email and address added.
2. **Discover is not audited**, like Test (the design named an audit line `TRIGGER_MAPPING_DISCOVERED`). Nothing of the
   example is kept; saving the mapping is audited as before. Adding it needs a new audit action: say if wanted.
3. **Samples are sent as base64 in JSON**, not multipart (same size limit; one body shape for both endpoints).
4. **Suggestions are made by the screen** (`suggestFields`), not by the server. The server returns the fields; the
   screen has the entity's case fields already.
5. **Q2, the column comment: done (design chat 9 Dec 10:20, yes).** Changeset `111-trigger-format-comment.xml`
   (comment only, label `expand`, a roll-back to the old comment), included right after 108, not at the end. The
   comment names all eight formats; TriggerMappingPostgresTest checks it names every `Format`. Dictionary regenerated.
6. **"Would wait / would be taken now": done (design chat 10:20, yes, small).** Test takes optional names in a drop
   (`dropNames`, at most 1,000, each at most 255 characters; nothing stored, logged or audited) and answers whether
   such a drop would be taken now or would wait, and why: no trigger file, no completion marker, a lock left, or
   refused for two trigger files. From names only (`TriggerFileRule.checkDrop`); with a settle time it says "taken
   once nothing has changed for N seconds", since names carry no times. A test runs the same drops through the real
   folder reader and through `checkDrop` and requires the same answer. Fixed-width columns are still picked from the
   found spans; dragging the edges waits until after January (design chat 10:20).
7. **One-line tables are found as a marker** (one line of text with a comma is more often a sentence); the admin can
   still choose DELIMITED.
8. **A frontend test's expected text changed:** the marker warning now says "Use a format that holds them (start from
   an example)." instead of "Use JSON or XML…", because JSON and XML are no longer the only formats with fields
   (`triggerMappingRules.test.ts`).

## Answers taken (recommended in the design)

- Q1: 0293's Trigger file screen in `studio/admin` is changed as 0293's was (example button, pickers, Advanced). The
  Case File screens are not touched.
- Q3: both row shapes. Q4: the list above. Q5: built now (0293 merged into this branch; it waits for 0293 in `next`).
- Q6: our own .xlsx reader, no Apache POI. Q7: no new LV code; the reason in the log line.

## Files

- Application: `TriggerFileRule` (formats, `Layout`, `Readiness`, `problems()`, `columnIndex`, `characters`,
  `readinessMatches`), new `TriggerFileDiscoveryPort`, `TriggerMappingService` (`test` with bytes, `discover`,
  `changed`).
- Infrastructure: `TriggerFileReader` (rows and key=value), new `TriggerTables`, `XlsxSheet`, `TriggerFileDiscoverer`;
  `LocalWatchedFolderSourceAdapter` (`notReady`, marker and lock files left out); `JpaTriggerMappingRepositoryAdapter`
  (layout and readiness in the JSON).
- API: `TriggerMappingBody` (layout, readiness, `sampleBase64`, `DiscoverRequest`), `EntityWatchedFolderController`
  (`/discover`), `ApplicationServiceConfig`.
- Frontend: `TriggerFileSettings.tsx`, `triggerMappingRules.ts`, `types/index.ts`, `api/client.ts`.
- Docs: `docs/install/INSTALL.md` 5.1, maps `02-intake.md` and `13b-frontend-admin.md`.

## Proof

All from `C:\dev\lexavault\lv-c-0304`, heavy runs at below-normal priority.

| Command | Result |
|---|---|
| After `next` `5839f3bf` was merged in (`2a1d4781`) and deviations 5 and 6 were built: `cd backend; mvn -o -B -Pdev-build verify` with `LEXAVAULT_TEST_PG_URL/USER/PASSWORD` set to a throwaway `postgres:16-alpine` (`lexavault-0307-pg`, removed after) | BUILD SUCCESS: domain 212, application 1,184, scan bridge 149, infrastructure 471 (3 skipped), API 1,441 (10 skipped); 0 failed. Includes `TriggerMappingPostgresTest.task0304TheFormatColumnsCommentNamesTheFormatsSetUpFromAnExample`, `TriggerFileRuleTest.task0304ADropsNamesSayWhetherItWouldBeTakenNowOrWhyItWaits`, `TriggerMappingServiceTest` (+2), `TriggerReadinessFolderTest.testsNamesOnlyAnswerAgreesWithTheFolderReader` |
| `cd frontend/securedoc-ui; LV_E2E_PORT_BASE=15375 npm run test:standalone` | exit 0: auth 19, vocabulary 340 (triggerMappingRules 15), ui-framework 8 (with `tsc --noEmit`), oidc-signin 269 (with the 0304 drop-names test), tablet 110, a11y 532; 0 failed |
| `bash scripts/Update-LexaVault-DataDictionary.sh` (after `mvn -o -B -q -Pdev-build package -DskipTests`) | 128 tables, every column commented; one line changed (`watched_folder_trigger_mappings.format`, changelog 111) |
| `git add -N .; python docs/architecture/maps/check-refs.py .` | 7,374 references, 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean (2,436 files) |

Earlier run, before the merge and deviations 5 and 6: domain 204, application 1,151, scan bridge 149, infrastructure 464 (3 skipped), API 1,401 (10 skipped), 0 failed; frontend auth 19, vocabulary 333, ui-framework 8, oidc-signin 265, tablet 110, a11y 532, 0 failed.

No other product's name or behaviour in code.

## Next

- Answered (design chat 10:20): accepted with deviations 1-4, 7, 8; 5 (the comment changeset) and 6 (the drop-names test) yes and built here; dragging fixed-width edges after January.
- 0293 is in `next` (`5839f3bf`), merged in here: ready for B's next merge.
