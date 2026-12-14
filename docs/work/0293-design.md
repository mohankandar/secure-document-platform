# 0293 design: the watched folder's trigger file, set up per folder

Requirement: R5 (no customer rule-building: the customer's own file is configured, never coded) and R6 (installable
by us). Asked by: the design chat, 8 Dec 21:05 (owner 20:57). Status: **design, for the owner's OK before any code.**
Checked against map `02-intake.md` (Flow A, watched folder) and `docs/work/watched-folder-trigger-file.md` (owner's
rules, 20 Nov).

## Today
- One trigger file name for every folder (`securedoc.intake.watched-folder.trigger-file-name`, default
  `manifest.json`), read as JSON with our own names only: `businessIdentifiers` (case fields), `metadata`, `priority`,
  `files` (`LocalWatchedFolderSourceAdapter.readCandidate`).
- A drop without its trigger file waits (LV-INT-030). An unreadable file is LV-INT-031, a named file that is missing
  LV-INT-032, no PDF LV-INT-033.
- The folder gives the level (`watched_folder_settings.sensitivity_level`); the folder belongs to one entity.

## What changes
Per watched folder, the entity's IT Administrator (TENANT_INTEGRATION_MANAGE) chooses on the folder's settings:

| Setting | Choices |
|---|---|
| Trigger file | a name or a simple pattern (`manifest.json`, `*.xml`, `*.lck`); exactly one file in the drop may match |
| Format | **LexaVault JSON** (today's form, the default), **JSON** (the customer's own), **XML**, **Marker only** |
| Mapping (JSON, XML) | for each of our fields, where its value is in the customer's file (below) |

Our fields a mapping can fill:
- each **identifier case field** the entity's Business Administrator has defined (contract number, member number,
  first and last name, sale date…): only the fields that exist for that entity are offered;
- the **file list** (and per file, optionally, its document id and the id of the document it replaces, as today);
- **priority** and **level** (case level), each with a small value table: the customer's words to ours
  (for example `RUSH` → URGENT, `Restricted` → CONFIDENTIAL);
- **entity check** (optional): a value that must equal a set text for this folder, so a file meant for another
  entity is refused, never routed elsewhere.

Paths: **XPath 1.0** for XML (the JDK's own), **JSON Pointer** for JSON (`/package/contract/number`, Jackson's
own). No new library. A list path (files) returns every match.

**Marker only:** the file has no content (anything in it is ignored). Every PDF in the drop is taken, as today
without a `files` list. Identifier fields come from the folder name with an optional pattern (for example
`^(?<contract_number>[0-9]{6,12})_`); without one the case has no identifiers from the drop and its field check holds
it as today for a case without its fields.

## Rules
- **Unchanged default.** A folder with no mapping reads `manifest.json` as LexaVault JSON exactly as today.
- **XML read safely:** no DOCTYPE at all (refused, LV-INT-031), no external entities or schemas, secure processing
  on, a 1 MiB limit on the trigger file (larger: LV-INT-031). JSON: the same size limit.
- **The trigger file still comes last** and there is one per drop. Two files matching the pattern: LV-INT-031.
- **A value the mapping finds nowhere** uses the folder's setting, as the owner's rules say (level: the folder's
  level; priority: NORMAL). A missing **file list** means every PDF in the drop. A path that finds the wrong kind of
  value (a list where one value is wanted, an unknown priority word with no table entry): LV-INT-031, never guessed.
- **Files named but missing:** LV-INT-032 as today. **No PDF:** LV-INT-033.
- **Logs and audits** name the drop reference, the code and the field key, never a value.
- **Versioned:** every save makes a new version (who, when, what changed by field key); a version is never changed
  or deleted. **Go back** makes a new version equal to an earlier one. Each drop records the mapping version it was
  read with. Audit `WATCHED_FOLDER_TRIGGER_MAPPING_CHANGED` (folder, version, field keys changed; no paths shown
  beyond the admin screen).
- **Test button:** the admin gives a sample trigger file (same limits); the screen shows, per our field, the value
  it would get or why not (not found → the folder's setting; refused → the code). No case, no drop, nothing stored.
  Values of fields marked sensitive in the entity's case fields are shown masked.

## Where it lives
- **Reading** (pattern match, JSON Pointer, XPath, safe XML, value tables): a small reader in LexaVault's intake
  adapter, behind the same `WatchedFolderCandidate` the service uses today, so the intake rules after it do not
  change. (The owner's 20 Nov split named platform-core's intake module P027 for the reading; it does not exist on
  our platform-core version. **Owner/design chat:** build it in LexaVault now, or wait for P027?)
- **Storage (schema change, needs the owner's OK):** a new LexaVault table `watched_folder_trigger_mappings`
  (`tenant_id`, `folder_key`, `version`, `format`, `trigger_pattern`, `mapping` as JSON text, `created_by`,
  `created_at`; key `tenant_id, folder_key, version`; insert only), and two columns on `watched_folder_settings`:
  `trigger_mapping_version` (the version in use, null = today's default) and on `intake_observations`
  `trigger_mapping_version` (the version a drop was read with). Remarks in the changelog; data dictionary updated.
- **API:** `GET/PUT …/watched-folders/{connectionId}/trigger-mapping`, `GET …/trigger-mapping/versions`,
  `POST …/trigger-mapping/versions/{n}/restore`, `POST …/trigger-mapping/test` (TENANT_INTEGRATION_MANAGE, the
  entity's own folders only, as task 0274's folder settings).
- **Screen:** the folder's settings in Admin (Integrations), a "Trigger file" section: format, pattern, one row per
  our field with its path, the value tables, Test, Versions. The Case File screens are not touched.

## Example: XML (the shape a timeshare sender might use)
```xml
<?xml version="1.0" encoding="UTF-8"?>
<Package>
  <Contract>
    <Number>4471200981</Number>
    <Owner><First>Dana</First><Last>Lee</Last></Owner>
    <SaleDate>2026-11-30</SaleDate>
    <Handling>RUSH</Handling>
  </Contract>
  <Documents>
    <Document><File>purchase-agreement.pdf</File><Id>D-1</Id></Document>
    <Document><File>ach-authorisation.pdf</File><Id>D-2</Id></Document>
  </Documents>
</Package>
```
Mapping: trigger `*.xml`, format XML; contract_number `/Package/Contract/Number`; first_name
`/Package/Contract/Owner/First`; last_name `/Package/Contract/Owner/Last`; sale_date `/Package/Contract/SaleDate`;
priority `/Package/Contract/Handling` with `RUSH` → URGENT; files `/Package/Documents/Document/File`, document id
`Id` (relative to each `Document`).

## Example: the customer's own JSON
```json
{ "deal": { "id": "4471200981", "buyer": { "given": "Dana", "family": "Lee" } },
  "attachments": [ { "name": "purchase-agreement.pdf" }, { "name": "ach-authorisation.pdf" } ],
  "class": "Restricted" }
```
Mapping: trigger `deal.json`, format JSON; contract_number `/deal/id`; first_name `/deal/buyer/given`; last_name
`/deal/buyer/family`; files `/attachments` with each entry's `/name`; level `/class` with `Restricted` →
CONFIDENTIAL.

## Tests (planned)
- Reader: each format, every refusal above (DOCTYPE, entity, size, two triggers, wrong kind, unknown word), missing
  values falling back to the folder, the default JSON exactly as today (today's tests unchanged).
- Versions: save, go back, a drop records its version; audit lines carry no value.
- API: another entity's folder refused; Test makes nothing.
- Screen: the section and Test (a11y suite).
- One end-to-end drop per format through the watched folder (made-up files).

## Questions for the owner / design chat
1. Schema change above: OK?
2. Build the reader in LexaVault now (recommended), or wait for platform-core's P027?
3. Marker only: identifiers from the folder name by a pattern, or none (the field check holds the case)?
4. A PDF in the drop that the file list does not name: ignored (today), or the drop refused?
