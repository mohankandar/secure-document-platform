# 0326: routing reads the original; the test mark keeps off the scan regions; two Add-a-connection defaults

Branch `feature/0326-route-from-original` (from `next` `89987d03`). Source: B's owner-test dry run, findings F1-F4 (MERGE-SLOT 10 Dec 08:10); design chat 08:22 (F1 is a real R12 defect), plan posted 08:31, **OK as planned** 08:38 ("F2-F4 in the same task"). No schema change.

No other product's name or behaviour in code.

## What changed

1. **F1: split routing reads its markers on the original** (`DerivedRoutingService.processDocument`, new `scanSource`). A redacted page becomes a 150 dpi picture; the detector renders it again at 160 dpi and a barcode's thin bars no longer decode, so a barcode on a page that also had a redaction was never routed (Live or Migration). Routing now scans the document's **ORIGINAL** artifact (as sent) when it is still kept, is a PDF and has exactly the master's page count. The same detector, regions and rules are used. The splits are still built **from the redacted master only**: only page numbers cross over, never a byte of the original. Otherwise it scans the master as before. DERIVED_ROUTING_DETECTION_COMPLETED now says `scanned=ORIGINAL|MASTER`, and for the master `scannedBecause=ORIGINAL_MISSING|ORIGINAL_NOT_PDF|PAGES_DIFFER|PAGES_UNREAD`. Choosing what to scan never fails routing.
   - `RoutingMarkerDetectionPort` gains `pageCount(pdf)`, a default method that throws, so any other detector falls back to the master. `PdfRoutingMarkerDetectionAdapter` implements it with PDFBox.
2. **F2: the "TEST – NOT FOR PRODUCTION USE" mark keeps off the two scan regions** (`NonProductionMark`): top right and bottom left, 40 % × 25 % of the page as shown, plus 2 pt. Each region is mapped to the page's own space for its rotation (0/90/180/270), the same way as the existing keep-off around redaction boxes. The region sizes are now public constants of the detector, so both use one definition. This applies to test licences only; a production output has no mark.
3. **F3: "Start from an example" suggests the file pattern** (`triggerMappingRules.applyDiscovery`, `suggestedPattern`). While the pattern is blank or still the built-in `manifest.json`, the example's own extension is suggested: `*.xml` for `TS-425566.xml`. Nothing is suggested for a PDF or a name without an extension. A pattern the admin chose stays.
4. **F4: "Switch on when saved" is ticked for a new connection** (`IntegrationsArea` `baseDraft` `enabled: true`). Editing an existing connection never shows the toggle and is unchanged.

## Limits and notes (please confirm or object)

1. **A marker under a redaction box now routes.** Before, a marker a box covered was lost. Now it is read on the original, which is the purpose of F1. The rule's value is already known to the entity, nothing read leaves routing, and the split carries only the master's (redacted) pages.
2. **The original must still be kept.** If retention has already removed it, or the original is not a PDF (an image intake), routing scans the master as before and the log line says why. The defect then remains for such documents. Rendering a single-picture page at its own resolution (B's second candidate) would cover that case; it is not built here.
3. **Same page count is the only line-up check.** Redaction keeps the page order, and a burned page is the page *as shown* (rendered with its turn and crop box applied, saved unturned). The detector also renders each page as shown. So the fixed regions fall on the same part of the page in the original and in the master.
4. **Two test expectations changed on purpose:**
   - `NonProductionMarkTest.theMarkIsOnEveryPageAndNeverOnARedaction` checked that the mark spans more than half of the page both ways. With both corner regions kept clear it spans about the middle half (page 1: 53 % × 49 %), so the bar is now 40 %. The mark is still on every page and never on a box.
   - `adminIntegrations.spec.ts` "Add a connection: three steps …" now expects the toggle ticked and `enabled: true` saved (was `false`).
5. **Frozen area.** F3 and F4 change two defaults in `src/studio/admin`, under the design chat's OK of 08:38 ("F2-F4 in the same task"). No look or structure changed.

## Files

- Application: `port/out/RoutingMarkerDetectionPort.java` (`pageCount`), `routing/service/DerivedRoutingService.java` (`scanSource`, log fields).
- Infrastructure: `routing/PdfRoutingMarkerDetectionAdapter.java` (`pageCount`, region constants public), `redaction/NonProductionMark.java` (keep off the scan regions).
- Frontend: `studio/admin/triggerMappingRules.ts`, `studio/admin/TriggerFileSettings.tsx`, `studio/admin/IntegrationsArea.tsx`.
- Tests:
  - New: `DerivedRoutingScanSourceTest` (7), `Task0326RouteFromOriginalTest` (2, plus an opt-in proof on a sent file).
  - Added to: `NonProductionMarkTest` (+1, `theMarkKeepsOffTheRoutingScanRegions`; one bar changed, note 4), `triggerMappingRules.test.ts` (+1), `adminIntegrations.spec.ts` (changed, note 4).
- Maps: `01-detection/05-redaction.md`, `06-export.md`, `13b-frontend-admin.md`.

## Proof

| Command | Result |
|---|---|
| `cd backend; mvn -o -B -q -Pdev-build test -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api -Dtest='Task0326RouteFromOriginalTest,DerivedRoutingScanSourceTest,NonProductionMarkTest,PdfRoutingMarkerDetectionAdapterTest,DerivedRouting*Test,PdfBoxDerivedPdfBuilderAdapterTest,OperationsLogLinesTest' -Dsurefire.failIfNoSpecifiedTests=false` | 61 tests, 0 failures. The first run failed `NonProductionMarkTest` on the half-page bar (note 4); the bar was then changed on purpose. |
| The same command with `-Dtest=Task0326RouteFromOriginalTest -Drouting.proof.file=<owner test set 9 Dec>/2-migration/MIG-TS-425566/TS-425566-closing-statement.pdf -Drouting.proof.code=ROUTE-WEST-07` | `ROUTING_PROOF master=null original=[1]`: B's 9 Dec test-2 file, burned at 150 dpi, gives no barcode; as sent, page 1. 3/3 passed. |
| `Task0326RouteFromOriginalTest` (synthetic page built as the 9 Dec generator drew it) | The master is not read (the defect reproduced), the original is; real routing makes exactly one split, and that split is the master's page pixel for pixel, with no text from the original. |
| `node node_modules/typescript/lib/tsc.js --noEmit` | 0 errors |
| `npm run -s test:vocabulary` | 348/348 |
| `LV_E2E_PORT_BASE=15375 npx playwright test --config playwright.oidc-signin.config.ts e2e-oidc/adminIntegrations.spec.ts` | 20/20 |
| `git add -N . ; python docs/architecture/maps/check-refs.py .` | 7428 references, 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |
| Full verify: `cd backend; mvn -o -B -fae -T2 -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api`, Postgres tests on the throwaway `lexavault-0307-pg` | BUILD SUCCESS: domain 235, scan bridge 149, application 1265, infrastructure 511 (3 skipped), API 1573 (11 skipped: the usual 10 and the opt-in proof on a sent file), 0 failures |
