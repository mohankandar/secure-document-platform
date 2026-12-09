# 0304 design: set up any customer's trigger file from an example (R5, R9)

Owner 9 Dec 08:23 and 08:25 (any kind of trigger file is accepted), design chat 08:26, 08:28 and 08:30 (owner 08:26: marker and lock files). Builds on 0293, which is being merged into `next` on `merge/round11`. This work starts from `next` once that merge lands.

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

**`POST …/trigger-mapping/discover`** (TENANT_INTEGRATION_MANAGE). Body: the sample file (multipart, so an .xlsx can be sent as it is). It answers:

- **The format it found**, by content, never by file name alone:
  - a zip holding `xl/workbook.xml` → XLSX;
  - `<` → XML;
  - `{` or `[` → JSON;
  - lines of `name=value` or `name: value` → KEY_VALUE;
  - lines split by one delimiter that is the same on every line (`,` `;` tab `|` or another single character) → DELIMITED;
  - lines of the same length with columns lined up by position → FIXED_WIDTH;
  - anything else (free text without structure, an empty file, a binary file) → MARKER: its arrival is the trigger and its content is not read.

  The admin can always change the format the discovery chose.
- **Every field it found:**
  - its **name** (the element, attribute, key or column);
  - its **path**, filled in by us, never typed:
    - XML: XPath;
    - JSON: JSON Pointer;
    - DELIMITED: the column name, or "column 3" without a header;
    - KEY_VALUE: the key;
    - FIXED_WIDTH: "characters 11 to 22";
    - XLSX: the column's header in the first sheet, or "column C";
  - **how often it occurs** (once, or repeated: a repeated group is a candidate file list);
  - **a sample**, shown only when it does not look sensitive (section 3).

  At most 200 fields, in file order.
- **Suggestions**, never saved by themselves. For each of the entity's case fields (from `…/trigger-mapping/fields`), the field whose name matches best:
  - the comparison ignores case, `_`, `-` and spaces, so `ContractNumber`, `contract_no` and `Contract No.` all match `contract_number`;
  - words come from the case field's label and key, and only a clear best match is suggested;
  - for the file list, a repeated group whose values end in `.pdf` is suggested, with the child holding the file name.

**What the admin does:** **picks** from a dropdown, per case field, which found field fills it (or none). The paths are filled in from the pick; nobody types a path. For FIXED_WIDTH the screen shows the example's lines (values masked as in section 3) with the columns the discovery found; the admin can move a column's edges with the mouse or arrow keys. The typed-path view of 0293 stays, folded under "Advanced", read-only by default (question Q1). **Save** makes a new version as today; it is audited and can be gone back to.

### 2. The formats (owner 08:25: any kind of trigger file)

| Format | Read as | Path (filled in from the pick) | Repeats (file list) |
|---|---|---|---|
| JSON | as 0293 | JSON Pointer | an array |
| XML | as 0293 (no DOCTYPE, no external entities) | XPath | a repeated element |
| **DELIMITED** (CSV, TSV, any one-character delimiter) | RFC 4180 quoting; a header line or not (set by the discovery, changeable) | the header's name, or "column N" | the rows (below) |
| **KEY_VALUE** | `name=value` or `name: value`, one per line; `#` starts a comment; a value runs to the end of its line, trimmed, nothing unescaped | the key | a key that repeats (for example `file=`) |
| **FIXED_WIDTH** | lines cut into columns by position, values trimmed; columns found from the example (the same character places blank on every line), set by the admin | characters from–to | the lines (below) |
| **XLSX** | the first sheet only; the cells' stored values; formulas are never worked out and macros never run (a .xlsm is refused); shared strings and inline strings | the header in row 1, or "column C" | the rows (below) |
| MARKER | not read | none | none |

**Rows (DELIMITED, FIXED_WIDTH, XLSX):** two shapes, set in the rule.

- **One row per document:** a column holds the file name, and the case's fields are read from the rows. The rows must agree on every mapped case field, else the drop is refused, LV-INT-031 "the trigger file disagrees with itself". An empty value on some rows counts as agreeing.
- **One row for the case:** the file list in one column, separated by `;`, or no file list (every PDF in the drop, as today).

**All formats:**

- **Text** must be UTF-8, UTF-8 with a byte-order mark, or UTF-16 with its byte-order mark; anything else is refused as unreadable (LV-INT-031).
- **Limits:** the size limit as today; at most 1,000 rows or lines, 200 columns or fields, and 50 parts inside an .xlsx (each part at most the same size limit once unpacked, so a zip bomb is refused).
- **Word tables and the entity check:** the priority and level word tables and the entity check work for every structured format.
- **Missing fields:** a missing mapped field behaves as today ("not found", then the case field rules apply).
- **Free text** with no structure is a MARKER (owner 08:25).
- **XLSX is read by our own small reader, not a new library:** the JDK's zip reader plus the same safe XML reader as above. Only the parts named in the workbook's own relations are read, and the dates stored as numbers are turned into dates by the cell's style. No new dependency (question Q6).

### 2a. When a drop is ready (owner 08:26), set per folder

| Readiness | The drop is taken when | Fields from |
|---|---|---|
| **Trigger file** (0293, the default) | the file matching the trigger pattern is there | that file (any format in section 2), or none for a MARKER |
| **Manifest + completion marker** | **both** the manifest (for example `batch.xml`) and a separate completion marker (for example `batch.xml.done`, `batch.ok`, `ready.txt`) are there | the manifest |
| **Lock while writing** | **no** lock file (for example `*.lck`) is left in the drop, and nothing in it has changed (names, sizes, times) for the settle time | a manifest when one is set, else none |

**Patterns and settings:**

- Marker and lock patterns are names or one `*`, **any extension** (`*.lck`, `*.log`, `*.done`, `*.ok`, `*.ready`, `ready.txt`…), never `*.pdf`. The content is never read.
- The folder's setting says which meaning a pattern has: a `.lck` is either a completion marker or a lock, never both.
- **Settle time:** 60 s by default, 10 s to 1 h. The same settle time can also be switched on for the other two modes. That closes 0299's finding F3 (a PDF still being copied) for senders that write the trigger file too early.

**While a drop waits:**

- Its observation is WAITING_FOR_TRIGGER (LV-INT-030), as today, with the reason in the log line: `waiting=lock`, `waiting=marker` or `waiting=settling`. Nothing new in the schema.
- A lock still there after the folder's longest wait (24 h by default) is reported once: LV-INT-030 with `waiting=lock-too-long`, so IT sees a sender that died while copying. The drop keeps waiting; nothing is taken half-copied.

**Marker, lock and manifest files are never documents.** They are left out of the drop's file list. They move with the folder to `_archive` or `_problem` as the folder does today. They never become part of a case and are never delivered to the destination.

**In discovery and on the screen:** "Start from an example" also asks which shape the sender uses, with the three choices and an example name for each pattern. Test shows whether a drop with those names would be taken now, or would wait, and why.

### 3. What is never shown, stored or logged

The same rules as 0293, plus the sample shown in "Start from an example":

- **A found field's sample is shown only when both:**
  1. its name gives no hint of a sensitive kind (a word list: ssn, social, tax, tin, itin, dob, birth, card, pan, cvv, account, routing, iban, passport, licence, license, id number, national id…);
  2. the product's own rule detectors (the same patterns Find uses for SSN, card with its check, date, account and routing numbers) find nothing in the value.

  Otherwise the screen shows only its **shape**: "9 digits", "a date", "text, 14 characters". A shown sample is cut at 40 characters.
- **When a case field is picked:** if the case field is marked sensitive, its sample is masked whatever the checks above say.
- **The sample is held in memory only.** It is never stored as a document, a file or a setting. Nothing of its values goes to a log, an audit row or an error message: errors name the line or path, never the value. The audit line for **discover** (`TRIGGER_MAPPING_DISCOVERED`) holds the format found and the count of fields, nothing else.
- **XML is read as today** (no DOCTYPE, no external entities, secure processing on), and so are the XML parts inside an .xlsx. The DELIMITED, KEY_VALUE, FIXED_WIDTH and XLSX readers are our own small readers: no expression language, no formula worked out, no macro run, nothing executed.

### 4. Test, as today

**Test** runs a sample through the mapping on screen (saved or not), as today, for every format (the sample is sent as a file, so .xlsx works).

### 5. What changes where

- **Application.**
  - `TriggerFileRule.Format` gains DELIMITED, KEY_VALUE, FIXED_WIDTH and XLSX, plus their options: delimiter, header or not, the fixed-width columns, the rows' shape, the file-name column, the list separator. The rule also gains the readiness (TRIGGER, MANIFEST_AND_MARKER, LOCK_WHILE_WRITING), the marker or lock pattern and the settle time. All of these live in the stored mapping's JSON, so **no new column**.
  - `problems()` checks the new options.
  - New `TriggerFileDiscovery` (a port, and the result record): the field list, the suggestions and which samples may be shown.
- **Infrastructure.**
  - `LocalWatchedFolderSourceAdapter` (where 0293 finds the trigger file) checks readiness: the marker, the lock and the settle time, from the file names, sizes and times only.
  - `TriggerFileReader` reads the four new formats, and lists fields for discovery: XML elements and attributes with their XPath, JSON keys with their pointer, columns, keys and fixed-width columns.
  - The sensitive-looking check reuses the rule detectors Find already uses (`LocalRuleBasedDetectionAdapter`, infrastructure; no new detector). The discovery itself runs in infrastructure beside the reader, so no layer has to reach across.
- **API:** `POST …/trigger-mapping/discover` (multipart), which uses the same folder check as the other mapping endpoints; Test also takes the sample as a file.
- **Screen** (`TriggerFileSettings.tsx` in Admin; 0293's screen, which the design chat approved changing then): the example button, the field list, the dropdowns and the "Advanced" fold. Question Q1.
- **Schema:** none. The `format` column is free text with room for 16 characters (`FIXED_WIDTH` is 11), and has no check constraint. **Only its column comment changes**, to name the two new formats: one changeset that sets the remark, then the data dictionary. Question Q2.
- **Docs and maps:** `docs/install/` trigger file section, maps 02-intake and 13b, and the LV codes guide if a new code is added. No new code is planned: CSV disagreement uses LV-INT-031.
- **Tests:**
  - discovery on made-up samples of each format (XML with attributes and repeated elements, nested JSON, delimited with quotes, each delimiter, with and without a header, KEY_VALUE with repeats and comments, fixed-width columns, an .xlsx made in the test with shared strings, a date cell and a formula cell whose formula is never worked out, free text read as a marker);
  - the sample rule: a made-up SSN-shaped value under a harmless name is masked, and a harmless value under a sensitive name is masked;
  - readiness: a drop with a manifest but no marker waits, and is taken once the marker arrives; a drop with a lock waits until the lock is gone and the settle time has passed; a file still growing restarts the settle time; marker and lock files are never documents;
  - the reader for every new format, with disagreeing rows refused, a too-large file refused, an .xlsx with too many parts or a part too large unpacked refused, and an .xlsm refused;
  - no value in any log or audit line (the 0293 test pattern);
  - a browser test of the picker on the screen with a made-up sample.

## Questions

- **Q1. The screen.** 0293's Trigger file screen is in `studio/admin` (the frozen Case File area's admin screens). The design chat approved 0293's changes there. May 0304 change it the same way: the example button, the field list with dropdowns, "Advanced" for typed paths?
- **Q2. The column comment.** One changeset to update the `format` column's remarks (a comment, no data or type change), then the data dictionary script. OK, or keep the old comment and name the formats only in the docs?
- **Q3. Row shapes.** Both "one row per document" and "one row for the case", for delimited, fixed-width and Excel? Recommended: both.
- **Q4. The sensitive-looking word list.** The one in section 3, kept in one place and shared with the screen's masking. Add others?
- **Q5. Order.** 0303 is design only and waiting. Start 0304's build as soon as 0293 is in `next` (recommended), before the 2,000-document night tonight?
- **Q6. Excel without a new library.** Our own small .xlsx reader (zip + the safe XML reader; values only) instead of adding Apache POI (a new dependency, which needs your yes)? Recommended: our own reader.
- **Q7. Waiting reason.** A drop waiting for a lock or a marker stays WAITING_FOR_TRIGGER (LV-INT-030), with the reason in the log line only (recommended: no new code, no schema change), or does it get its own LV code?
