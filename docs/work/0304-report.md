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
5. **Q2, the column comment, is not changed.** The `format` column (VARCHAR(16), no check) now also holds DELIMITED,
   KEY_VALUE, FIXED_WIDTH and XLSX, but its comment still names 0293's four. Changing a comment is a changeset; I kept
   it out until you say yes (then: one changeset and the dictionary script).
6. **Not built:** Test does not yet say whether a drop with given names would be taken now or would wait (design 2a,
   last line), and the fixed-width columns are picked from the found spans, not moved with the mouse. Both are
   follow-ups if wanted.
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
| `cd backend; mvn -o -B -Pdev-build verify` with `LEXAVAULT_TEST_PG_URL/USER/PASSWORD` set to a throwaway `postgres:16-alpine` (`lexavault-0304-pg`, port 55404, removed after) | BUILD SUCCESS: domain 204, application 1,151, scan bridge 149, infrastructure 464 (3 skipped), API 1,401 (10 skipped); 0 failed. `TriggerMappingPostgresTest` 5 run, 0 skipped (the new layout and readiness round trip); `DataDictionaryPostgresTest` 3 |
| New and changed trigger tests (in the run above) | TriggerFileRuleTest 13, TriggerMappingServiceTest 12, TriggerFileReaderTest 13, TriggerFileReaderFormatsTest 16, TriggerFileDiscovererTest 13, TriggerMappingJsonTest 2, TriggerMappingBodyTest 5, TriggerMappingFolderTest 12, TriggerReadinessFolderTest 10 (including: no log line holds a value or a drop's name) |
| `cd frontend/securedoc-ui; npm ci` (the lock file as it is, no dependency change), then `LV_E2E_PORT_BASE=15375 npm run test:standalone` | auth 19, vocabulary 333 (triggerMappingRules 14), ui-framework 8 (with `tsc --noEmit`), oidc-signin 265 (with the new 0304 picker test and 0293's unchanged), tablet 110, a11y 532; 0 failed |
| `git add -N .; python docs/architecture/maps/check-refs.py .` | 7,337 references, 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |

Data dictionary: not run, no table or column changed.

No other product's name or behaviour in code.

## Next

- The design chat's answers to Q1 to Q7 and to the deviations above.
- Merge after 0293 is in `next`.
