# Report 0269a: a scan field matches when either reader read the exact case value

Date: 2026-12-06
Branch: `feature/0269a-either-reader-matches`, on `feature/0264-readers-agree` `3abc5616`. Not merged (the owner merges).
Asked by: design chat 6 Dec 22:36 (owner test 22:30: a contract number read by the Standard reading as "58088961 E070" held the case, though the Python reading has it exactly).

## What changed
- **The rule:** when the field check finds a **scan** result that is Close or Different, it reads that document again from its original, once with the Python reading and once with the Standard one.
  - If **either** reading has the exact case value (by the same value-first rule), the field **Matches**: no hold, no Review.
  - Otherwise the first result stands as it was. Another reading never makes a result Close or Different.
- **Why it is safe:** a misread can't produce the exact case value by chance.
- **Which pages:** every scan page of the document when it has at most 6; otherwise only the pages of the held results. Typed documents are never read again.
- **Fail closed:** a reading that fell back (the Python reading done by the Standard one), failed or had no original counts as not read. Its pages are blank, so it can't match.
- **One page reading for both rules:** the 0264 agreement check and this rule share `CaseFieldPageReadings` (the newest 64 pages kept in memory), so a page is read once.
- **The view:** `GET /api/v1/packages/{id}/case-field-check` → `fields[].results[]` gains `read1` (Python) and `read2` (Standard), what each read in the field's place.
  - Null when the document wasn't read again, that reading failed, the result already Matches, or the field is hidden.
  - The shape was posted to C on 6 Dec at 22:41, before the code lands.
- **Internal switch (owner rule 19:17):** `securedoc.casefields.either-reader`.
  - Default **true**, not customer-visible.
  - Off gives the 0264 behaviour exactly.
  - Named on the STARTUP_SETTINGS line as `eitherReader=`, and logged at start as `CASE_FIELD_CHECK_EITHER_READER_SETTING enabled=`.
- **Log:** `CASE_FIELD_CHECK_EITHER_READER documents= nowMatching=` (counts only). Unread pages are logged as `CASE_FIELD_CHECK_READERS_UNREAD`, now from `CaseFieldPageReadings`.
- **Cost:** only for a scan document with a Close or Different field: about 1–3 s per page for each reader, when the check runs or is opened.
- **No schema change; no new dependency.**

## Tests (both switch positions)
`CaseFieldCheckServiceTest` (application, 3 new; made-up values):

| Test | What it shows |
|---|---|
| `task0269a_eitherReaderWithTheExactCaseValueIsAMatch` | **Switch on:** the Standard reading is "E070", the Python reading is exact. Matches, the case goes on. |
| `task0269a_switchedOffOrNoReaderExact_heldAsBefore_withBothReadsShown` | **Switch off:** the same case is held Close/unconfirmed (as before 0269a). **Switch on, neither reading exact:** still held, and the view's `read1`/`read2` show each reading's value. |
| `task0269a_aTypedDifferenceIsNeverReadAgain_andAReadingNeverMakesItWorse` | A typed Different is never read again. Another reading with another value leaves a Close as Close. |

- `OperationsLogLinesTest.theSettingsLineNamesTheTechniqueSwitches` expects `eitherReader=true` by default and `false` when set.
- **Test changed:** `Task0264ReadersAgreeTest` now listens on `CaseFieldPageReadings`'s logger too, because the unread lines moved there. Its assertions are unchanged.

## Commands run
- From the scratchpad, below-normal priority (`lowtest.cmd`), `MODS=securedoc-domain,securedoc-application,securedoc-api TESTS=CaseFieldCheck*,Task0264*,OperationsLogLinesTest,Task0218Reading*,Task0156*`:
  - application 36, API 24 (4 DB skipped), 0 failed, EXIT=0.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0264`: 7114 references, 0 broken.
- **Full backend build** (`cd backend; mvn -o -B -Pdev-build clean verify`; `verify`, not install: the sessions share `~/.m2`): BUILD SUCCESS. Domain 193, application 1087, scan bridge 149, infrastructure 393 (107 skipped), API 1280 (168 skipped), **0 failed**.
- **Replay of the owner's case** (`queue/docs/check-0269a-replay.sh`, folder `queue/docs/check-0269a-replay-20261207-0526`): v6e, `--fresh-db`, the **standard** reading for the pipeline (as the owner's 17:12 run, when the Python service was down) and the Python service on 8785 for the field check's second reading.
  - **The owner's case, v6e-16** (contract number on the photo ID, page 1; the standard reading misreads it, the Python reading reads it exactly): `CASE_FIELD_CHECK_EITHER_READER documents=1 nowMatching=1`, then in the same second its field check `state=CLEAR contract_number=MATCHES`. **Not held.** Before 0269a (the 17:12 run) it was held Close.
  - In the whole run: 5 documents read again; no field check ended held. The run's switch line: `eitherReader=true`.
  - **The rest of that run is the standard reading's, not 0269a's:** Review 11 of 30 before review. As proposed: 1 leak (a passport file, page 1, DATE_OF_BIRTH; the same leak 0270's fallback round had, which supports the Python-only default) and 1 must-not value covered. 0269a changes no finding: it only decides a field check.
  - Scorecards `test-tools/owner-run/results/20261207-102651-before-review.md` and `-as-proposed.md` (not committed; values never shown).
- **Test tool:** `owner-run.mjs` passes `--reading-url` with `--reading standard` too, when it is given. The pipeline then reads the standard way and the field check's second reading (Python) has the service. Map `14-build-ci-tools.md`; 22 line references remapped; check-refs 7116, 0 broken.

**Maps:**
- `08-casefields-admin.md` (0269a bullet; the config's range is now 31-49);
- `09-platform-setup.md` (wiring and switch);
- `11-operations.md` (the switches on STARTUP_SETTINGS).

**No REGISTER entry:** this is a new rule, not a defect.

No other product's name or behaviour in code.
