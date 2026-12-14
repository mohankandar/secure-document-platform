# Report 0264: both readers must agree before a scan value can fill in the case (F-c, backend)

Date: 2026-12-06
Branch: `feature/0264-readers-agree`, from `test/r10-evening` `57056166`. Not merged (the owner merges).
Asked by: owner 6 Dec 18:06 (F-c: "Use printed value" from a scan only when both readers, Python and Standard, read exactly the same characters at that place); split C 18:06 / A 18:20 (A builds the backend, C the screen); design chat 18:42: option 1 (worked out when the check is opened, no schema change).

## What changed
- **The field check's values (`GET /api/v1/packages/{id}/case-field-check`, `fields[].values[]`) carry `readersAgree`:**
  - `null`: the entered value, and any found value a typed document shows (unchanged: `offered` decides).
  - `true` / `false`: a found value that **only scans** show.
    - **True** only when both readers read exactly its characters at each of its first 3 scan places:
      - the page of the document's original is read again by OCR, once with the Python reading and once with the Standard one;
      - each reading must have the value's letters and digits, exactly (nothing folded: `b` is not `B`), as one run of words on one row;
      - the two runs' boxes must overlap.
    - **False** otherwise.
  - A value only scans show is now `offered` when `readersAgree` is true (and it passes the field's rules and is not the entered value). Before, it was never offered.
- **Fail closed:** each of these is "not agreed":
  - the Python reading fell back to the Standard one (the reading service was down or busy), which would otherwise compare one reading with itself;
  - a reading failed;
  - no original;
  - a page without word boxes;
  - a value found by only one reader.

  A failed reading is not kept, so it is asked again the next time the check is opened. Without the readers wired, no scan value agrees.
- **How a fallback is seen:** `ReadingScope.tracked(engine, work)` reports whether any page of `work` fell back. The OCR adapter tells it where it logs `READING_FALLBACK` (`ReadingScope.fellBack()`). Nothing else changes in the pipeline.
- **Cost:** only when a person opens a held field check that shows such a value: about 1–3 s per scan page the first time. The answers are kept in memory: per document, page and a hash of the value, 512 at most. No value or page text is logged:
  - `CASE_FIELD_CHECK_READERS document= page= python=<places> standard=<places> agree=`
  - `CASE_FIELD_CHECK_READERS_UNREAD document= page= reading= reason=`
- **No schema change; no new setting.** The decision endpoint is unchanged: a person can still type any correction, as before.

## Tests
`Task0264ReadersAgreeTest` (application, 9; made-up values):
- both readers read the value at one place: they agree, and no value is logged;
- one character differs, or a letter's case: not agreed;
- the same characters at two different places: not agreed;
- words on another row do not join the value;
- the Python reading fell back: not agreed, and asked again next time (then it agrees);
- no original, a failed reading, no page, no characters, no document: not agreed, nothing thrown;
- an answer is kept: one Python and one Standard reading for two asks;
- the view's values:
  - a scan-only value carries `readersAgree` and is offered only when it is true;
  - typed and entered values carry none;
  - only scan-only values are asked;
  - without the readers nothing agrees;
- `ReadingScope.tracked`: a nested fallback is seen outside too, and nothing is left behind.

`Task0218ReadingServiceTest.aFallbackIsToldToTrackedWork_andAPageTheServiceReadIsNot` (API module, 1): **red on the old code** (the adapter's `ReadingScope.fellBack()` call commented out: 12 run, 1 failed), green now.

## Commands run
- From the scratchpad, below-normal priority (`lowtest.cmd`):
  - `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=Task0264*,CaseFieldCheck*,Task0218Reading*,Task0156*,Task0107*`: application 33, API 19 (4 DB skipped), 0 failed.
  - The same API test with the adapter's call commented out: `Task0218ReadingServiceTest` 12 run, **1 failed**; restored afterwards.
  - `MODS=securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*` (final code): domain 193, application 1084, infrastructure 395 (109 DB skipped), API 1282 (171 DB skipped), 0 failed, BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0264`: 7106 references, 0 broken.

**Maps:**
- `08-casefields-admin.md` (F7 step 4, 0264);
- `09-platform-setup.md` (the wiring's lines).

The new code sits at the end of `CaseFieldCheckService`, and the adapter's call is on its log line, so the maps' line references hold.

**No REGISTER entry:** this is a new rule, not a defect.

No other product's name or behaviour in code.
