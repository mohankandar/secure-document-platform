# 0342: cases from pages alone, what exists today and the gap to R18 (report)

Asked by the design chat (QUEUE-C, 12 Dec 12:34; owner 12:30, new requirement R18). Some customers only upload pages: no trigger file, and no contract number, member number or other fields. LexaVault must read the case fields from the pages, with proof. This report is read only: it says what exists and what is missing, with no design and nothing built. References are to `next` `83e33d78`.

## 1. A drop with no trigger file or no fields, today

**Every way in is refused before a case exists.** All intake paths make the case through `CreatePackageService.execute` → `CaseFieldService.resolveOrCreate` (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/service/CreatePackageService.java:126`). The paths are the watched folder, manual upload, the push API, the scanner and polling. `resolveOrCreate` makes these checks:
- The entity has no active case fields: refused with IDENTIFIER_CONFIGURATION_MISSING (`backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/CaseFieldService.java:78-80`).
- The entity does not have exactly one Primary field: refused with IDENTIFIER_CONFIGURATION_INVALID (`:82-85`).
- A required or Primary field has no value: refused with MISSING_REQUIRED_IDENTIFIER, **LV-INT-013** (`:106-110`). The **Primary field is always required**, so a case can never start without its Primary value.

How each kind of drop ends:

| Drop | What happens now |
|---|---|
| Watched folder with readiness TRIGGER (the default) and no trigger file | **Never taken.** It waits as WAITING_FOR_TRIGGER (LV-INT-030), shown after 15 minutes (`incomplete-visibility-minutes`), audit INTAKE_WAITING_FOR_TRIGGER once. Map 02, Flow A step 6. |
| Watched folder whose trigger rule is MARKER (0293), or LOCK_WHILE_WRITING with a MARKER rule (0304: no trigger file needed) | Every PDF is taken, but **no field values come with it**, so the drop is refused with MISSING_REQUIRED_IDENTIFIER (the Primary is always required). The setup screen warns about this (`triggerMappingRules.markerWarning`, design chat 8 Dec 23:14). Map 02, features 0293 and 0304. |
| Manual upload ("New case") with no field values | Refused at create with LV-INT-013. The screen asks for the required fields. |
| Push API or scanner with no ids | Refused: required ids, LV-INT-013. The scanner bridge asks the operator for the fields before scanning. |

**So today a pages-only upload never becomes a case, not even one with empty fields.** The refusal is fail-closed and named. Nothing is guessed.

## 2. What already reads case fields from pages

All of it lives in the **case field check** (task 0107, redesigned in 0156; 0257, 0264, 0268, 0269a). That check runs once per case **after** every document is processed, before final approval and export (`TriggerPackageProcessingService.java:228-240`). It compares values the case **already has** with the text read from its pages. Map 08, F7.

- **Where it sits:**
  - `backend/securedoc-application/src/main/java/com/securedoc/platform/application/casefields/check/CaseFieldCheckService.java` (case level);
  - `backend/securedoc-domain/src/main/java/com/securedoc/platform/domain/casefield/check/CaseFieldDocumentCheck.java` (the reading and the rules);
  - `LooseValues.java` (matching across separators and look-alikes);
  - wired in `api/config/CaseFieldCheckConfig.java`.

  It is **not** in the role configs of 0339 (readers, clerk, assistant, manager, case memory). By role it is nearest the case memory (the case's own values), but it has its own configuration.
- **What it reads:**
  - **The values the case has**, per document and field: MATCHES anywhere in the document, after look-alikes, across any separator. A number or id is also read in **its own place**: the label from the field's display name (Number/No./#/ID…), then the value after it on the line or under it (`OwnPlace`, `CaseFieldDocumentCheck.java:299-426`). The value read there is compared: 0 differences MATCHES, 1 on an OCR page CLOSE, otherwise DIFFERENT. Names, dates and amounts are only MATCHES or NOT_PRINTED.
  - **A value the case is missing** (task 0268, `lookFor`, `CaseFieldDocumentCheck.java:168-190`). This applies only to a field **required at export** that has no value. Each document's own place for that field is read, for **numbers and ids only**, of the field's length (`expected`). A value found there is shown as a DIFFERENT result carrying the printed value. **Nothing is stored as the case's value**: the outcome is always MISSING, which holds, and a person enters the value on the Field check screen. Names, dates, amounts and plain text are not looked for.
- **The proof it keeps:** per document and field, `DocumentResult(documentId, fieldKey, result, source TYPED|OCR, page, found)` (`CaseFieldDocumentCheck.java:101-107`):
  - the **page** that decided, the **reader** (typed text layer or OCR), and the **value as printed** (for the screen only, never logged);
  - **no box** (no place on the page as coordinates);
  - a value only scans show is read again by the Python and the standard reading (`readersAgree`, 0264/0269a), with its first 3 scan places' pages;
  - while the case is held, the Review screen shows the page (redacted copy only, `CaseFieldCheckPages.java:44-51`).
- **How well it does:** against B's answer key it agrees **58 of 58** (v6e 30, v7 14, v7x 14; QUEUE-B, 7-11 Dec). Every hold is one the key expects. That measures **checking** values that were given, not finding values that were not given.
- **Other readers of case fields from pages:**
  - Detection's own-case-values cover (task 0147, `CaseOwnValues`) uses the **given** values to find and cover them.
  - The final check never treats them as left behind (`withOwnCaseValues`, `ManagerConfig`).
  - Neither reads a new value.

## 3. The gap to R18

R18 needs fields read **from the pages as the source**, set **per watched folder as data**, with an unsure or missing value **asked, never guessed**.

1. **A case without field values must be allowed to exist.** Today `resolveOrCreate` refuses before a case exists (Primary always required). R18 needs a case whose fields are "to be read from its pages", decided by the watched folder's setting (data, like 0293's trigger rule). It also needs a way to tell such a case from a broken drop, which stays refused.
2. **Everything that keys on the fields at intake would have to wait for them, or work without them.** In particular:
   - joining an open case and holding a batch (0104 contract key, `CreatePackageService.java:135`, `CaseBatchIntake.join`);
   - duplicate-case and fingerprint checks;
   - detection's own case values (0147), and the final check's own values;
   - export and delivery (paths, names and profiles that use field values);
   - the Field check screen, which assumes entered values.
3. **Reading for real, not only checking.** `lookFor` today:
   - covers numbers and ids only, and only fields required at export;
   - finds the value only by the label word from the display name;
   - never stores what it reads.

   R18 needs, per field (as data per folder or entity), where and how its value is read, for every kind: numbers, ids, names, dates and amounts. Today names, dates and amounts are never looked for.
4. **Proof per value.** Today the proof is the page, the reader and the printed text. R18 asks for proof, so a box (place on the page) per value is missing, and so is a second reader's agreement on typed pages (0264 does this for scan-only values).
5. **Unsure or missing → asked, never guessed.** The holding half exists:
   - MISSING always holds;
   - CLOSE needs confirmation;
   - DIFFERENT holds;
   - the Field check screen makes a person enter a missing field (0268, Save refused until every missing field has a value).

   Still missing:
   - a rule for **two different values** read for one field (two contract numbers in one upload);
   - a rule for a value read on only one page;
   - when a read value is **sure enough to use** without a person, or whether every read value is always asked.

   That is the owner's decision.
6. **Order in the pipeline.** Field values would be read after the pages are read (text and OCR), but detection and its own-case-values cover use them **during** detection. A case reading its fields from its pages needs them either before detection or without them there.
7. **Tests and the answer key.** The 58/58 key holds expected **outcomes of a check**, not expected **read values with places**. A key for R18 needs, per case, each field's value and its page and place, including cases with no value or two values. Per the owner's rule (proof of concept before integration), a scripted proof on named cases with a pass bar should come before anything is built in.

## The owner's decision (13:58, through the design chat 13:59)

- **Build after January.** Nothing is built now. This gap list is the starting design.
- **Once proven, a field read from the pages may be used without a person**, for example when two pages agree and the label and shape match. Otherwise a person is asked. This answers point 5's open question.
- Until then, nothing is added at intake that makes R18 harder: fields stay data per folder.

## What is already reusable

- `OwnPlace` (label → value after or under it) and `LooseValues` (separators, look-alikes) for numbers and ids.
- 0264/0269a's second reading of scan-only values.
- The Field check hold and its screen (a person enters or confirms; audited).
- 0293/0304's per-folder trigger rules, stored as data (mapping JSON with versions), as the place a per-folder "fields from pages" setting could go.
- The per-page reader proof (TYPED or OCR, page).

## Proof

Read-only:
- maps 02 and 08;
- `CaseFieldService.java:75-115`;
- `CreatePackageService.java:126,135`;
- `CaseFieldDocumentCheck.java:95-190`;
- QUEUE-B's field-check results.

No code changed and nothing was run.

No other product's name or behaviour in code (no code changed).
