# Report 0157: PDFBox 3.0.2 → 3.0.8, one version property

Date: 2026-12-01
Branch: `feature/0157-pdfbox-308`, from `origin/next` at `e738fe35` (round 7c)
Outcome: **BUILT AND TESTED; waiting for the benchmark** (B runs real-v3, v4 and v6 on the branch; merge under the merge slot after it passes)

## Plan check (also in QUEUE-C.md, 15:12)
- **PDFBox in the build** (`mvn dependency:tree -Dincludes=org.apache.pdfbox`): `pdfbox` 3.0.2 in `securedoc-infrastructure` and `securedoc-scan-bridge`; `pdfbox-io` and `fontbox` come with it at the same version; `securedoc-api` gets them through infrastructure. No other PDFBox artifact.
- **Also found:** 9 test tools load the 3.0.2 jars from the local Maven cache by a fixed path: `owner-run.mjs` (the benchmark), `intake-paths.mjs`, `first-entity.mjs`, `load-run.mjs`, `vision-probe.mjs`, `Invoke-ComplianceReportCheck.ps1`, `Invoke-NoRedactedValueCheck.ps1`, `Invoke-PolicyEstimateCheck.ps1`, `Invoke-TwoServerCheck.ps1`.
- **Release notes 3.0.3 to 3.0.8** (archive.apache.org `RELEASE-NOTES.txt` per version). The ones in what we use:
  - text extraction (text layer, box positions, final check): character positions shifted (PDFBOX-3690), broken words (3774), rotated text over several content streams (5879), CJK shared glyphs (6210), ToUnicode CMap first (5790; its wrong glyphs fixed in 6022), OOM in extraction (6146);
  - content streams: pages with thousands of streams were slow (5799). The 16 KB join is not named in the notes; the 3.0.8 jar has it (0155's measure, and the new test);
  - rendering (burn-flatten at 150 DPI, OCR page images): OOM in `renderImageWithDPI` (4718, 5917), images lost or black (5307, 5802, 5989, 6171), missing text (6165), shading (5966, 6033, 6035);
  - saving: "overwriting" warning only for non-empty files (5814; we save through a stream since 0155), trailer Size after incremental save (5945; not used), document ID by SHA-256 instead of MD5 (5985), a stream turned into a dictionary after save (6194), stack overflows on save (6036, 6097, 6102);
  - decryption (task 0063): a protected PDF that failed to load (5866), RC4 fixes (5955, 6115);
  - fonts: Type 3, Type1C, umlauts (5963, 5987, 6105); FontBox no longer starts a `cmd` process on Windows to read an environment variable (5913);
  - memory and security: hardening against OOM and stack overflow in the parsers (6037-6044, 6189), temp files with fewer rights (6100, 6185).
  - No API removed, no minimum-Java change; two deprecations we don't use (6013, 6192).

## What was done
1. **One property** `pdfbox.version` = `3.0.8` in `backend/pom.xml` `<properties>` (`:44-46`). `securedoc-infrastructure/pom.xml` and `securedoc-scan-bridge/pom.xml` use it. The compile/runtime dependency list of infrastructure, scan bridge and API was compared before and after: only `pdfbox`, `pdfbox-io` and `fontbox` change (3.0.2 → 3.0.8).
2. **0155's `PageContent` stays** (its comment now says 3.0.8 fixes it at the source and the class guards against a downgrade).
3. **New test** `PageContentAcrossStreamsTest.pdfboxItselfJoinsEveryStreamPast16Kb`: a loaded page with about 20 KB in a first stream and text in a second; `PDPage.getContents()` must return more than 16384 bytes, at least the two streams' length, and end with the second stream. It failed in a run that, by mistake, took PDFBox 3.0.2 from the shared Maven cache (see "Commands run"), so a downgrade shows up.
4. **Test tools** read `pdfbox.version` from `backend/pom.xml` (the 9 above), so the benchmark and the checks open PDFs with the same PDFBox as the product. They still need the jars in the local Maven cache: build the backend once first (as before).
5. **No expectation changed.** No existing test failed on 3.0.8; no text-position or rendering expectation was touched.

## Commands run and results
- `mvn -o dependency:tree "-Dincludes=org.apache.pdfbox"` before and after; `mvn -o dependency:list` on infrastructure, scan bridge and API before and after (diff: the three PDFBox jars only).
- Backend, first run: `mvn -o -Pdev-build clean verify` in `backend/` (reactor only; PostgreSQL tests on a throwaway `lv-c-0157-pg`). One failure: `AiPinStartCheckTest.aModelNotListedRefusesTheStart` ("Expecting code to raise a throwable", 10.1 s). Not PDF code: it asks a local stub HTTP server with a 10 s limit, and the frontend's browser suites were running at the same time. Alone it passed (8 of 8, 1 s). Every other module passed.
- Backend, second try `mvn -o -Pdev-build verify -rf :securedoc-api`: **not valid, discarded.** With `-rf` Maven took `securedoc-infrastructure` from the shared `~/.m2` (installed 11:07 by another session, other code, its pom still on PDFBox 3.0.2). Two failures from that: the new downgrade test (as it should) and `DataDictionaryPostgresTest` (the other code's tables). Lesson: run the whole reactor, never `-rf`.
- Backend, full run again: `mvn -o -Pdev-build clean verify` (whole reactor, same throwaway database, nothing else running): **BUILD SUCCESS**, 0 failed. `AiPinStartCheckTest` 8 of 8, `DataDictionaryPostgresTest` 3 of 3, `PageContentAcrossStreamsTest` 8 of 8.
- Its log: 0 `read() returns -1` lines and 0 `overwriting the existing file` lines (first run too).
- Frontend `npm run test:standalone` (`LV_E2E_PORT_BASE=15375`): all passed: auth 10, vocabulary 286, ui-framework 8, oidc-signin 237, tablet 110, a11y 456.
- `test-tools/lexavault-acceptance/Test-ToolGuards.ps1`: 92 passed, 0 failed. The 4 changed `.ps1` tools parse; the 5 changed `.mjs` tools pass `node --check`; the version lookup gives `3.0.8`.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- `bash scripts/ci/check-product-names.sh`: clean (2050 files checked).
- Maven: reactor builds only; nothing installed into the shared repository (rule 11).

## Tests: counts per module, and any failures with their output
Domain 146, application 527, scan bridge 149, infrastructure 282 (2 skipped), API 1164 (8 skipped): 0 failures, 0 errors. API is 1163 + the new test.

## Benchmark (owner): real-v3, v4 and v6 on this branch
Asked of B in QUEUE-B (after B's 7a/7b v6 baseline, round `20261201-150356` on `b67642ef`). Pass: no new leak; covered/missed and wrongly-covered within ±1 value of the baseline on each set (any change explained); every exported file opens; 0 `read() returns -1` and 0 `overwriting` lines in the run's log. Result: waiting.

## Files changed
- `backend/pom.xml` (property), `backend/securedoc-infrastructure/pom.xml`, `backend/securedoc-scan-bridge/pom.xml`.
- `securedoc-infrastructure/.../redaction/PageContent.java` (comment only).
- `securedoc-api/src/test/.../redaction/PageContentAcrossStreamsTest.java` (one test, comment).
- Test tools: the 9 above.
- Maps: `01-detection/05-redaction.md` (page drawing entry, file and test lists), `14-build-ci-tools.md` (PDFBox entry; `backend/pom.xml` line numbers after the new lines), `REGISTER.md` LV-243 ("fixed at the source in 0157", line numbers).
- Third-party notices: the repository keeps none (searched `THIRD`, `NOTICE`, `licenses`).
- `docs/work/0157-task.md`, `docs/work/0157-report.md`.

## Not done, and why
- Merge into `next`: waits for B's benchmark, then under the merge slot (§14) with a fresh test of `origin/next` + 0157.

## Questions for the owner
None.

No other product's name or behaviour in code. Not a frozen area: PDFBox is under V1 processing too, but nothing in its code or tests changed; the full backend tests and the benchmark are the proof.
