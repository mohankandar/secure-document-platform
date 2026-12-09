# 0293: the watched folder's trigger file, set up per folder

Date: 2026-12-08. Queue C. Requirement R5 (the customer's own file is configured, never coded) and R6. Design:
`0293-design.md`, approved by the design chat 21:10 (owner 21:05): schema change OK (expand only), reader built in
LexaVault behind a clean seam, marker gives no fields from the folder name, a PDF the list doesn't name refuses the
drop.

Outcome: **built and tested on `feature/0293-trigger-file-mapping`**, not merged.

## What changed

- **Per entity watched folder** (task 0274's own folders), the IT Administrator sets the trigger file's name or pattern
  (`deal.json`, `*.xml`, `*.lck`; one `*` at most, never a PDF or a folder) and its format:
  - **LexaVault JSON**: today's form, the default. A folder with no saved version reads the installed name exactly
    as before.
  - **JSON** (JSON Pointer) and **XML** (XPath 1.0, the JDK's own): each of the entity's case fields, the file list
    (with per file its name, document id and replaces), priority and level with word tables (`RUSH = URGENT`), and an
    optional entity check.
  - **Marker**: the content is not read; every PDF in the drop is taken; no fields from the folder name.
- **Refusals:** two files matching the pattern, a DOCTYPE (so no entity is ever read), more than 1 MiB, unreadable
  content, a list or element where one value is wanted, an unknown word → LV-INT-031. A listed file missing →
  LV-INT-032. **New:** a PDF the file list doesn't name → **LV-INT-038**; the entity check doesn't match →
  **LV-INT-039**. A value found nowhere keeps the folder's setting (level: the folder's; priority: the source default).
- **The trigger's level** wins over the folder's level for that case (`WatchedFolderIntakeService`).
- **Versions:** each save is a new version and becomes the one in use from the next scan; Go back makes a new version
  equal to an earlier one. Nothing is changed or deleted. Audit `WATCHED_FOLDER_TRIGGER_MAPPING_CHANGED` with the
  version, format and the names of the settings and fields changed (no paths, no values). Each drop records the
  version it was read with.
- **Test:** the admin pastes a sample; the screen shows each field's value, or "not found"; a field marked sensitive
  shows only "found (sensitive, not shown)" (the server never returns its value). Nothing is stored or audited.
- **Logs** name the drop reference, the code and the setting or field key, never a value.
- **Screen:** Admin › Integrations, on an entity's own folder: "Trigger file" (format, pattern, one row per case
  field, files, priority and level words, entity check, Save as a new version, Test, Versions with Go back). The
  Case File screens are not touched.
- **Seam:** model and port in `application/intake/watched/trigger` (`TriggerFileRule`, `TriggerFileReading`,
  `TriggerFileReaderPort`); reader `infrastructure/intake/trigger/TriggerFileReader`. Platform-core's intake can take
  the reader over later; nothing after the port changes.

### Schema (migration 108, labelled `expand`)

- New table `watched_folder_trigger_mappings` (tenant, folder key, version, format, pattern, mapping JSON, restored
  from, created by and at; insert only).
- `watched_folder_settings.trigger_mapping_version` (the version in use; empty = as installed).
- `intake_observations.trigger_mapping_version` (the version a drop was read with).
- Every table and column has remarks. Included right after 042 (which makes `watched_folder_settings`), not at the
  end. (First placed after 107, which runs before 042; the PostgreSQL run caught it.)

### API (`EntityWatchedFolderController`, the entity's own folders only)

`GET/PUT …/watched-folders/{id}/trigger-mapping`, `GET …/trigger-mapping/fields`, `GET …/trigger-mapping/versions`,
`POST …/trigger-mapping/versions/{n}/restore`, `POST …/trigger-mapping/test`. Viewing needs TECHNICAL_ADMIN_VIEW;
saving, going back and Test need TENANT_INTEGRATION_MANAGE. Another entity's connection is not found (as 0274).

### Tests changed on purpose

- `AppendixDetailAllowListTest`: 95 → 96 actions (the new audit action is allowed: names only).
- `LvErrorCodeRegistryTest`: INT 43 → 45, total 166 → 168. `lvCodes.test.ts`: 166 → 168.
- `docs/work/lv-error-codes.md`, `docs/api/error-codes.md` (the two codes); `lv-what-to-do.properties`,
  `lv-error-guide.properties` and `lvErrorCodes.generated.ts` written again with `-Dlv.codes.write=true`.

## What was run

- Backend, at below-normal priority, `mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest=…`: 0 failed.
  TriggerFileReaderTest 13, TriggerFileRuleTest 8, TriggerMappingServiceTest 8, TriggerMappingFolderTest 12 (new);
  LocalWatchedFolderSourceAdapterTest 21 (3 skipped as before: links), Task0274EntityWatchedFolderTest 7,
  EveryEndpointHasARuleTest 2, AppendixDetailAllowListTest 3, LvErrorCodeGuideTest 10, LvErrorCodeRegistryTest 7,
  LvErrorCodeFrontendFileTest 1, LvErrorCodesTest 21, LvErrorCodeApiBodyTest 9, LvErrorCodeFollowupsTest 11.
- PostgreSQL 16 on a throwaway container (`lv-t-0293-pg`, removed afterwards): TriggerMappingPostgresTest 4 (new:
  versions read back exactly, the folder's level kept, a new settings row gets Standard, a drop keeps its version),
  SchemaStepPostgresTest 9, AppSchemaCheckPostgresTest 5, DataDictionaryPostgresTest 3 (after the dictionary was
  written again): 0 failed.
- `scripts\Update-LexaVault-DataDictionary.ps1` (owner's permission, 8 Dec): 127 tables, every table and column has a
  comment; `docs/data/DATA-DICTIONARY.md` committed.
- Frontend: type-check (`tsc --noEmit`) clean; `npm run test:standalone` with `LV_E2E_PORT_BASE=15375`: see below.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `scripts/ci/check-product-names.sh`: clean.

- Frontend, `npm run test:standalone` with `LV_E2E_PORT_BASE=15375`, below-normal: 0 failed.

  | Suite | Tests |
  |---|---|
  | auth | 19 |
  | vocabulary | 325 (+6: `triggerMappingRules.test.ts`) |
  | ui-framework | 8 |
  | oidc-signin | 264 (+1: the "Trigger file" section; Test shows a sensitive field only as found; Save sends a new version) |
  | tablet | 110 |
  | a11y | 532 |

## Not done

- The installed folder keeps the installed setting (LexaVault JSON); only entity folders get a mapping (as the design).
- Document types from the trigger file: not in this task.
- One end-to-end drop per format through a running app: for B's proof run (the queue plan), with made-up files.

## Product names

No other product's name or behaviour in code.
