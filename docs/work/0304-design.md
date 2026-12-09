# 0304 design: set up any customer's trigger file from an example (R5, R9)

Owner 9 Dec 08:23, design chat 08:26. Builds on 0293, which is being merged into `next` on `merge/round11`. This work starts from `next` once that merge lands.

## What 0293 has today

- **The rule.** Per watched folder, a versioned rule (`TriggerFileRule`, table `watched_folder_trigger_mappings`). It holds:
  - the format: LEXAVAULT_JSON, JSON, XML or MARKER;
  - the file name pattern;
  - for JSON and XML, a **typed path** per case field (JSON Pointer or XPath 1.0), the file list path and the per-file paths, the priority and level paths with their word tables, and the entity check.
- **Reading.** `TriggerFileReader` reads JSON, and XML with no DOCTYPE, no external entities and secure processing on, under a size limit.
- **The screen.** Admin › watched folder › Trigger file (`TriggerFileSettings.tsx`). The admin types each path; **Test** posts a sample (`POST …/trigger-mapping/test`), which is never stored. A case field marked sensitive comes back masked.

**The problem:** a customer's IT person has to know XPath or JSON Pointer.

## Design

### 1. "Start from an example"

**On the screen:** a button **Start from an example** opens a file picker for one sample trigger file (the size limit as today). It is sent to a new endpoint and **nothing is stored**: the sample is held in memory for that request only, as Test does.

**`POST …/trigger-mapping/discover`** (TENANT_INTEGRATION_MANAGE). Body: the sample as text. It answers:

- **The format it found**, by content:
  - `<` → XML;
  - `{` or `[` → JSON;
  - lines of `name=value` or `name: value` → KEY_VALUE;
  - a header line with a delimiter (`,` `;` tab or `|`) and rows → CSV.

  When it cannot tell, it says so and the admin picks the format.
- **Every field it found:**
  - its **name** (the element, attribute, key or column);
  - its **path**, filled in by us: XPath for XML, JSON Pointer for JSON, the column name for CSV, the key for KEY_VALUE;
  - **how often it occurs** (once, or repeated: a repeated group is a candidate file list);
  - **a sample**, shown only when it does not look sensitive (section 3).

  At most 200 fields, in file order.
- **Suggestions**, never saved by themselves. For each of the entity's case fields (from `…/trigger-mapping/fields`), the field whose name matches best:
  - the comparison ignores case, `_`, `-` and spaces, so `ContractNumber`, `contract_no` and `Contract No.` all match `contract_number`;
  - words come from the case field's label and key, and only a clear best match is suggested;
  - for the file list, a repeated group whose values end in `.pdf` is suggested, with the child holding the file name.

**What the admin does:** **picks** from a dropdown, per case field, which found field fills it (or none). The paths are filled in from the pick. The typed-path editor stays, under "Advanced", for experts and for anything the picker cannot express. **Save** makes a new version as today; it is audited and can be gone back to.

### 2. Two more formats: CSV and KEY_VALUE

Both read without any code per customer, like JSON and XML.

**CSV** (RFC 4180: quoted fields, a quote doubled inside quotes):

- Delimiter auto-detected (`,` `;` tab `|`) or set. The first line is the header.
- **The path is the column name.**
- Two shapes, chosen in the rule:
  - **one row per document**: a column for the file name, and the case's fields read from the rows. The rows must agree on every mapped case field, else the drop is refused, LV-INT-031 "the trigger file disagrees with itself";
  - **one row for the case**: the file list in one column, separated by `;`, or no file list.
- Limits: the size limit as today; at most 1,000 rows and 200 columns.

**KEY_VALUE** (`name=value` or `name: value`, one per line; `#` starts a comment):

- **The path is the key.**
- A key that repeats (for example `file=`) is a list: it can be the file list.
- A value runs to the end of its line; it is trimmed, and nothing is unescaped.

**Both:**

- read as UTF-8, or UTF-8 with a byte-order mark; any other encoding is refused as unreadable (LV-INT-031);
- the priority and level word tables and the entity check work as for JSON and XML;
- a missing mapped field behaves as today ("not found", then the case field rules apply).

### 3. What is never shown, stored or logged

The same rules as 0293, plus the sample shown in "Start from an example":

- **A found field's sample is shown only when both:**
  1. its name gives no hint of a sensitive kind (a word list: ssn, social, tax, tin, itin, dob, birth, card, pan, cvv, account, routing, iban, passport, licence, license, id number, national id…);
  2. the product's own rule detectors (the same patterns Find uses for SSN, card with its check, date, account and routing numbers) find nothing in the value.

  Otherwise the screen shows only its **shape**: "9 digits", "a date", "text, 14 characters". A shown sample is cut at 40 characters.
- **When a case field is picked:** if the case field is marked sensitive, its sample is masked whatever the checks above say.
- **The sample is held in memory only.** It is never stored as a document, a file or a setting. Nothing of its values goes to a log, an audit row or an error message: errors name the line or path, never the value. The audit line for **discover** (`TRIGGER_MAPPING_DISCOVERED`) holds the format found and the count of fields, nothing else.
- **XML is read as today:** no DOCTYPE, no external entities, secure processing on. CSV and KEY_VALUE parsers are our own small readers, with no expression language and nothing executed.

### 4. Test, as today

**Test** runs a sample through the mapping on screen (saved or not), as today. CSV and KEY_VALUE join it.

### 5. What changes where

- **Application.**
  - `TriggerFileRule.Format` gains CSV and KEY_VALUE, plus the CSV options: delimiter, shape, the file-name column, the list separator. These live in the stored mapping's JSON, so **no new column**.
  - `problems()` checks the new options.
  - New `TriggerFileDiscovery` (a port, and the result record): the field list, the suggestions and which samples may be shown.
- **Infrastructure.**
  - `TriggerFileReader` reads CSV and KEY_VALUE, and lists fields for discovery: XML elements and attributes with their XPath, JSON keys with their pointer.
  - The sensitive-looking check reuses the rule detectors Find already uses (`LocalRuleBasedDetectionAdapter`, infrastructure; no new detector). The discovery itself runs in infrastructure beside the reader, so no layer has to reach across.
- **API:** `POST …/trigger-mapping/discover`, which uses the same folder check as the other mapping endpoints.
- **Screen** (`TriggerFileSettings.tsx` in Admin; 0293's screen, which the design chat approved changing then): the example button, the field list, the dropdowns and the "Advanced" fold. Question Q1.
- **Schema:** none. The `format` column is free text with room for 16 characters (`KEY_VALUE` is 9), and has no check constraint. **Only its column comment changes**, to name the two new formats: one changeset that sets the remark, then the data dictionary. Question Q2.
- **Docs and maps:** `docs/install/` trigger file section, maps 02-intake and 13b, and the LV codes guide if a new code is added. No new code is planned: CSV disagreement uses LV-INT-031.
- **Tests:**
  - discovery on made-up samples of each format (XML with attributes and repeated elements, nested JSON, CSV with quotes and each delimiter, KEY_VALUE with repeats and comments);
  - the sample rule: a made-up SSN-shaped value under a harmless name is masked, and a harmless value under a sensitive name is masked;
  - the reader for both new formats, with the disagreeing CSV refused and a too-large file refused;
  - no value in any log or audit line (the 0293 test pattern);
  - a browser test of the picker on the screen with a made-up sample.

## Questions

- **Q1. The screen.** 0293's Trigger file screen is in `studio/admin` (the frozen Case File area's admin screens). The design chat approved 0293's changes there. May 0304 change it the same way: the example button, the field list with dropdowns, "Advanced" for typed paths?
- **Q2. The column comment.** One changeset to update the `format` column's remarks (a comment, no data or type change), then the data dictionary script. OK, or keep the old comment and name the formats only in the docs?
- **Q3. CSV shapes.** Both "one row per document" and "one row for the case"? Recommended: both.
- **Q4. The sensitive-looking word list.** The one in section 3, kept in one place and shared with the screen's masking. Add others?
- **Q5. Order.** 0303 is design only and waiting. Start 0304's build as soon as 0293 is in `next` (recommended), before the 2,000-document night tonight?
