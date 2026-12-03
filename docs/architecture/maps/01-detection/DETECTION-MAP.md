# LexaVault detection map

**What this is.** A plain-language map of how LexaVault finds sensitive values in documents and decides what to black out, for the owner, developers, reviewers and AI sessions. Read it **before** reading detection code or writing a detection task.
**Built:** 2026-11-29 by the design chat from a line-by-line read of every detection, OCR, vision, AI-reader and redaction class (about 19,000 lines, ~110 files) at integration commit **`336cdc2`** (after round 3). Five areas, each with full detail and `file:line` evidence in `detection-map/01-05`. Sample claims re-checked by the design chat.
**Keeping it true (owner rule, `claude/Round-Process.md` §12):** every task that changes detection updates this map **in the same commit**. A map that disagrees with the code is a bug.

Short names used below: `SDDS` = `SensitiveDataDetectionService`, `SPS` = `StagedProcessingService`, `VF` = `VisionFindings`, `LRB` = `LocalRuleBasedDetectionAdapter`, `OPT` = `OptInPatternDetector`, `OCRG` = `OcrSensitiveFieldSafetyPolicy`, `SCPP` = `SensitiveCandidatePlausibilityPolicy`, `FPC` = `FinalPatternCheck`, `DRS` = `DocumentRedactionService`.

---

## 1. The whole journey in ten steps

1. **TEXT job** (`SPS:638-653`): each page becomes text with word positions. Pages with real PDF text use it; scanned pages are read by **OCR** (Tesseract). Some pages are also sent to the **vision model**: pages with a picture, handwriting, low OCR confidence (< 0.85), a text layer that disagrees with the image, unreadable pages, or failed checks (`PageRouter.java:200-211`). Every scanned ID copy goes to vision because of its photo. **0164:** handwriting is only ink with the shape of writing that no OCR word explains (fax texture, noise and typed words read unsurely no longer count); OCR and the vision model read pages turned upright (deskew, orientation), with their places put back on the page (`04-ocr-vision.md`).
2. **FIND job**, two text readers on every page, one after the other (`SDDS:531-647`):
   - the **AI reader** (the customer's language model through the one OpenAI-compatible connector, task 0139) is asked for the enabled kinds. **0139:** an answer of the wrong shape (after its retries), or no AI set up, no longer fails the document: the rule findings stay and every text page goes to a person as a page to check (`SDDS:549-563`, `586-590`); an AI outage still waits;
   - the **rule readers** (`LRB`, `OPT`, `LockedItemDetector`): patterns, labels and format checks.
3. **AI results are checked** (`SDDS:899-1003`): placed in the page text, format-checked (only SSN, card, date of birth, credit score have a real validator) and plausibility-checked (`SCPP`). Implausible values are dropped. Task 0130: routing (ABA) and licence (state formats) are checked too; a Luhn-failing card or a business-labelled SSN that nothing calls a card/SSN is dropped.
4. **AI + rules are merged** when they cover the same characters; agreement adds +0.05 (`SDDS:1286-1326`).
5. **Extra text checks:** the OCR field guard (`OCRG`), "ITIN beats SSN", **"AI alone goes to a person" (capped at 0.75)**, and names known from the case (`SDDS:578-601`). Task 0130: the cap spares a value bound to its own label on its line that passes its kind's check (kept at ≥ 0.80); and a value equal to one of the case's own non-sensitive field values is not a finding of an ID-like kind (`SDDS:654-713`). **0147:** the case's values are matched loosely, as OCR reads them (split, one character off; `CaseValuePlaces`), and **on every path**: rules and AI here (`SDDS:664-696`), vision (`VF:140-165`) and the final check (`FPC:441-445`). **0147 (owner, D16):** a bank account or routing number needs **bank context** on its page (account, routing, ABA, checking, savings, bank, a check or MICR line …; `BankContext`), on every path; a phone-like value (phone label, bracketed area code, phone shape) is never one. **This replaces task 0103's unlabelled account and routing numbers on pages with no bank words.** **0140 (LV-009):** the AI's "nothing found" on a page with words written to a model, or on a long page (8000 characters by default), sends that page to a person (`SDDS:611`).
6. **Findings are made** with a box from the word positions; **on OCR pages the score is lowered to the OCR word confidence** (`SDDS:1429-1443`), **except a value bound to its own label in a valid format** (task 0131, `OcrLabelBinding`).
7. **VISION job + merge** (`SDDS:420-460`): signature boxes, vision-model items (kind + box; task 0131: **the OCR words inside the box are checked**; since 0163 by the own-label rule, `VF:186-240`; **0147:** a DOB box with a future date or an expiry/issue word left of it is dropped, a bank item on a page with no bank words is dropped, an ID-like box holding the case's own value is dropped, `VF:140-165`), page checks (`UNREAD_PAGE`), then everything is merged by box position (`VF:334-422`). **0178:** on a check, the MICR line is the label of the routing and account numbers (label words `MICR`, covered); another reader's different kind at a MICR value's place joins it instead of `KINDS_DISAGREE`, and the AI's "no label" on that line no longer wins the AI + rules merge (`MicrLine`; 01, 03, 04).
8. **The one decision** (`SDDS:792-799`): a finding is redacted **automatically** only if the review mode is "uncertain only", the kind is not always reviewed (names), **the score is ≥ the entity's threshold (0.80 by default, `TenantRedactionPolicy:141`)** and it has a box. Everything else stays DETECTED, and one DETECTED finding sends the **whole case** to Review.
   - **Task 0163 (owner decision D1): the score no longer decides.** A finding is covered automatically when review mode is "uncertain only", the kind is not always reviewed, it has a box, and its placement names **no reason for a person** (`SDDS.autoConfirms`, `SDDS:786-791`). The reason comes from the own-label rule (`ownlabel.OwnLabelRule`, task 0162): own label and valid shape: covered; one of the two: a person decides, with the reason code (`person_reason`) and the label words (`label_words`, migration 103); neither: no finding. The entity threshold is stored and unused; scores stay as numbers in the logs. Rule readers decide in 0162; AI values are decided where they are placed (`SDDS.byRule`, `SDDS:1035-1044`); vision boxes in `VF.decide` (`VF:186-240`). In a merge the reader that sends a value to a person wins (`SDDS:1340`). The AI-alone cap is removed.
9. **REDACT job** (`DRS`): black boxes are burned into a flattened image of each page, a new OCR text layer is added, then **verification** (9 refusal codes), the **final pattern check** (`FPC`: the rule readers run again on the redacted output) plus, **0180**, a wide net for SSN and card shapes near an SSN or card word that holds them even where the label rules bind nothing (reason `SHAPE_NEAR_KIND_WORD`, reader `final-check-wide`; 05) and the optional **second check** (off by default) run before the file is stored.
10. **Review**: a person confirms or dismisses each item, or checks a whole page; when nothing is left, REDACT runs and the case exports.

## 2. How sure each reader can be (why so many cases wait)

**Since task 0163 this table is history:** the scores below are only numbers in the logs; the own-label rule decides (step 8). Kept to explain the numbers in older runs.

| Reader | Score it gives | Can it be redacted automatically? |
|---|---|---|
| Rule reader, value bound to its own label on the same line | 0.85-0.95 (e.g. licence 0.90, routing 0.95) | Yes |
| Rule reader, shape only / label on another line / damaged | 0.60-0.80 | Mostly no |
| AI reader + rules agree | model score (cap 0.90) + 0.05 | Yes |
| **AI reader alone** (rules didn't find it) | **capped at 0.75** (task 0103; the cap was removed in 0163) | **Never** | Since 0130: **bound to its own label on its line and supported by its kind's check: at least 0.80, yes** (`SDDS:954-963`).
| AI value held by plausibility check | capped at 0.75 (`SDDS:951`) | Never |
| **Vision model alone** | 0.75 (`VF:48`); task 0131: **0.90** when the OCR words in its box hold a value of its kind in its own labelled field on the row (`VF:186-240`); **dropped** when the box holds a masked value or, read clearly, no value of its kind | 0.90: yes; 0.75: never |
| OCR label binding (task 0131): SSN or DOB bound to its label on the same OCR row (no separator, table cell, "pop" for DOB, split value), 0162 removed the licence's "one birth date" layout guess (D5) | 0.90 (`OcrLabelBinding.java:32`), not lowered by word confidence | Yes |
| Any other value on an OCR page | lowered to the OCR word confidence (`SDDS:1429-1443`) | Often not on noisy scans |
| OCR field guard signal | 0.50, "a person should look" | Never (unless threshold ≤ 0.50: see suspects) |
| Page check (`UNREAD_PAGE`) | 0.00 | Never |

**This is the main reason for Review.** A correct, clearly labelled value found by only one reader can never be redacted automatically. Owner decision 2 (2026-11-29) says it should be, when it is bound to its own label and in a valid format. 0130 does this for the AI text path; vision is 0131.

## 3. The observed defects and where they come from

| Defect (owner test 2026-11-29) | Mechanism (evidence) | Area |
|---|---|---|
| **D3** masked card "XXXX…1005" flagged by vision | Vision items carry only kind + box (`VisionPageResult.java:27`), so no value check can run; text-path masked cards are already rejected (`SCPP` `CARD_NOT_FULL_PAN`, parser) | 04 | **0131:** the OCR words in the box are checked; a masked value drops the item (`VF:186-240`, `ValueShapes`). A box placed on empty paper still goes to a person
| **D7** "Servicing Reference 6011…" card 60%, "Form Reference 123-45-6789" SSN 70% | Card: rules' DAMAGED branch (`LRB:794-798`) never checks for a business label; SSN: `OTHER_OWNER_LABEL` (`LRB:422-426, 573-575`). AI path would review them too (`SSN_BUSINESS_IDENTIFIER_CONTEXT`). Never-issued SSNs are not rejected | 01, 02 | **Fixed in 0130** (a never-issued value under a business label with no SSN label: no finding on the rules path, rejected on the AI path because the validator contradicts it). Owner 30 Nov (option B): an issued-range value under a business label still goes to a person. A never-issued value WITH an SSN label is still redacted (fail closed); this replaces the 29 Nov 23:58 note in QUEUE.md.
| **D8** credit score found twice | Vision box + OCR guard's 0.50 row-wide box: same kind, but kept apart because one box is > 10× the other (`VF:59,349`) | 03, 5 | **0131:** the same value on one row is one finding whatever the ratio, with the tighter box (`VF:375-381`, `VF:405-415`); the guard's unsure box covers the value only (`OCRG:642-655`)
| **D10** every ID copy stopped "Page to check" | `groupIncomplete` (task 0103; removed in 0163, D5): a DOB without an SSN holds the page; a licence never has an SSN. Review shows the same "could not be read" text for every page-check reason (`Review.tsx:362`, `words.ts:225`) | 04 | **0131:** held only where an SSN is plausible (`VF.ssnPlausible`, removed in 0163 with the check); each reason has its own sentence (`words.ts:238-265`)
| **D10** DOB on the card 0.00-0.45 | OCR guard only matches `Label:`/`#`/`-` at line start (`OCRG:45-48`) so "DOB 01/02/1980" isn't bound; score lowered to OCR word confidence (`SDDS:1429-1443`); possible AI-path DOB check bug (bare "date", e.g. "Issue Date", in `NON_BIRTH_DATE_CONTEXT`; unconfirmed, needs a test) | 02, 4, 5 | **0131:** `OcrLabelBinding` (row binding, "pop", the ID-card layout) binds all 6 at 0.90, and the score is not lowered
| **D10** bank account/routing on a licence | Vision-only items, no value or OCR-in-box check (`VF:48`, `VisionPageResult:27`); also the final check's vision re-read can report them (`FPC`) | 04, 05 | **0131:** an item whose box clearly holds no value of its kind (a name, a date) is dropped (`VF:186-240`); the final check's vision re-read, including its check-line pair (ACCOUNT+ROUTING on a scanned agreement in round 1), uses the same rule (`VisionFindings.holdsNoValue`)
| **D10** "Member Number" flagged as bank account | Rules' shape-only 0.70 for an unlabelled 8-17-digit number (`OPT` `SHAPE_ONLY`) when the OCR text loses the label; **nothing compares values with the case's own fields** (owner point 6) | 01, 03 | 0130: a case's own field values are no longer findings on the rules and AI paths (vision: 0131). **0147:** matched loosely, on every path (rules, AI, vision, final check); see D14-D16.
| **D10** `UNREAD_PAGE final-check` on two ID copies | `FPC` counts every rule hit on a **fresh OCR of the redacted image** with no confidence floor and no label rule (`FPC:432-455`, `PdfBoxBurnFlatRedactionAdapter:133-136, 277-295`); which kinds fired is in the `DOCUMENT_FINAL_CHECK` audit line | 05 | **0131:** a hit counts only in a valid format (`FinalPatternCheck` (format gate removed in 0165)); the missed DOB is now found at detection
| **D11** co-purchaser SSN/DOB in a scanned table row | OCR text reader / guard didn't bind the row label (`OCRG:45-48`); only vision found it → 0.75 | 03, 04 | **0131:** the row binding finds split values ("_535- … 78-1205"); a vision item whose box holds a valid or OCR-damaged value of its kind with the label on its row gets 0.90 (damaged too: owner decision 2026-11-29 22:35, "yes to item 5": a value one digit off under its own label is redacted automatically when vision names the same kind, per owner decision 2)
| **D12** Indiana licence `0387-13-4909` | `plausibleLicense` tests `DATE_SHAPE` on the value **with dashes** (`OPT:693`); without dashes it fits the state formats. `REDACTION_CATALOG.md` says "dashes ignored": contradicts the code | 01 | **Fixed in 0130** (`OPT:704-724`); `REDACTION_CATALOG.md` corrected.
| **D13** (owner v4 test, 30 Nov) licence expiry date "EXP 03/17/2031" as date of birth 34% | Rule reader, on the card's row as OCR read it ("DOB 03/17/1980 EXP 03/17/2031"): the "damaged date after a birth label" branch took the real but future expiry date as damage (0.60, lowered to 0.34 by OCR word confidence); the old labelled rule knew "expiration date" but not "EXP" as another date's label. Vision: `ValueShapes.dateOfBirth` made an OCR-damaged future year DAMAGED | 01, 02, 04 | **0147 (LV-236):** a future date or one an expiry/issue word owns is never a DOB: rules (`LRB:360-364, 651`), AI (`SCPP` exp/expires/expiry/iss/issued/valid until), vision (`VF:205-209`, `ValueShapes`)
| **D14** member number "14893622130" (OCR "148936221 30") as bank account 61% | Rule reader's unlabelled account by shape on OCR text; 0130's case-value match needed the exact span, and OCR split the value | 01, 03 | **0147 (LV-237):** case values matched loosely (`CaseValuePlaces`) on every path; no bank words on an ID copy, so no account at all
| **D15** contract number "610098955906" in the title as bank account 70% | Same reader; on the OCR page the value was read split or one character off ("61 0098955906"), so the exact-span match failed | 01, 03 | **0147 (LV-238):** as D14
| **D16** bank numbers on pages with no bank context (ID copies) | Task 0103's unlabelled account/routing by shape (rules), shape-only check (AI), no value check (vision) | 01, 02, 04, 05 | **0147 (LV-239, owner rule):** no bank words on the page, no account or routing number, on every path (`BankContext`); a check line counts as bank context. Replaces 0103's unlabelled account/routing on such pages
| **D18** autopay form: "(876) 555-0123" partly boxed as an account 0.85 | "Account Owner" on the line above counted as an account label (header row); the phone test knew only 555-555-5555 | 01, 02 | **0147 (LV-240):** "Account Owner/Holder/Name/Type/Information", "Name on Account" are no account label (`OPT:54-59`); a phone-like value (label, bracketed area code, phone shape) is never a bank number (`BankContext.phoneLike`; rules `OPT:178-181`, AI `SDDS:664-696`). Phones stay unredacted (V2)

## 4. Settings that matter

| Setting | Where read | Effect |
|---|---|---|
| Auto-redact threshold (default 0.80) | `SDDS:796` via `TenantRedactionPolicy:141` | The one automatic/Review line |
| Review mode ("uncertain only" / review all) | `SDDS:792` | Review all = nothing automatic |
| Enabled kinds (catalog) | `SDDS:544-563`, `RedactionCatalog` | What the AI is asked for and what is kept |
| Mask SSN last four | `SCPP`, policy stamp | Last-4-only SSN handling |
| Vision on/off | `SDDS:280-285` | No vision jobs when off |
| Second check (off by default, owner 0083) | `DRS`, `ApplicationServiceConfig:1064` | Extra AI re-read of the output |
| `min-native-characters` | `HybridPdfTextExtractionAdapter:258` | **Not** followed by `PageRouter` (uses its own 32) |
| `lockedItemsOn` | — | Does nothing (see delete list). AI `api-key`: **0139:** used by the one connector when set |
| `lexavault.debug.trace` (off), `lexavault.debug.trace-other-cases` (off), `lexavault.debug.trace-dir` (`.run/debug`) | `DebugTraceSetup.java:51`, `application.yml:346` | **0181:** the development debug trace (section 8). Local profile only: on with any other profile, the start is refused (LV-CFG-001) |

## 5. Delete / clean-up candidates (owner decides; deleted only in a cleanup pass)
Verified by the design chat: ✔ (whole-repo search re-run). Others: evidence in the area file.

**Not called / does nothing**
- ✔ `AiModule`, ✔ `RedactionModule` (empty `securedoc-redaction` module), ✔ `ProcessingPolicyDefaults` (unused copy of 0.80), ✔ `FindingReviewCommand`, ✔ `FindingPlacement.How.GENEROUS_COVER` (never produced), ✔ `Finding.updateLocation`, `Finding.isActionable`, ✔ `formatRate`. **Removed in 0143** (all except `GENEROUS_COVER`, a stored value).
- ✔ **Seven detection/redaction events** are written to `outbox_events` and **nothing ever reads them** (the repository has no reader; the table only grows).
- `ProcessingWorkCoordinator` + `ProcessingWorker` (worker disabled, `pollAndProcess` never called; also bypasses the staged review stop).
- `FindingReviewService` + `FindingReviewController` (`/api/v1/findings/{id}/confirm|dismiss|bounding-box`): **no screen calls it**; duplicates the review service the UI uses and is weaker (can confirm without a box).
- `DetectSensitiveDataResult` decision fields; `SensitiveContentAnalysisPort.analyze(List)`, `v1Defaults`, `AnalysisPolicy.secondCheck()`; `nodeSnapshots`; old constructors and 7-argument `run()` overloads in `FPC`/`SecondCheck`/`DRS`; `ResilientOcrPort` secondary failover; two `OcrProcessingException` constructors (removed in 0143); `VerificationResult.hasExtractableText/failureReason`; `OCRG` patterns `FULL_SSN`, `DOB`, `FULL_PAN` (removed in 0143).
- Email and phone detection (kinds not in the catalog; output dropped); `EntityType` values ADDRESS, MEDICAL_RECORD, IP_ADDRESS, PHONE_NUMBER, EMAIL_ADDRESS; `DetectionMethod.PATTERN`; `lockedItemsOn`.
- `LocalHeuristicSensitiveContentAnalysisAdapter` (dev fallback, out of date, no test); `SensitiveContentPromptBuilder.build()` (long prompt used only by the non-default OpenAI adapter, says different things than `buildCompact`).

**Duplicates** (merge, keep one)
- Two generations of rules run side by side for SSN, DOB, card and score (`LRB` old rules vs task 0103 "by shape" rules).
- Four business-label lists with different contents (`LRB:87-89`, `LRB:422-426`, `OPT:100-103`, `OPT:341-345`) plus the one in `SCPP`; two Luhn implementations, three OCR digit maps, several SSN label patterns, four box-overlap helpers. (0130: `LRB` and `SCPP` share one list, `BusinessIdentifierLabels`; `OPT`'s two remain.)
- `PageRouter.MIN_NATIVE_CHARS` (32) vs the `min-native-characters` setting. (0164: the router reads the setting.)

**Out of date (docs/comments)**
- `docs/operations/REDACTION_CATALOG.md` (opt-in kinds "pattern only"; "dashes ignored"); `SDDS` class comment "run in parallel"; `DetectSensitiveDataUseCase` Javadoc; `PageRouter` Javadoc numbers; `PdfBoxTextExtractionAdapter` "OCR deferred"; `DRS` step list and fail-closed comment; `SCPP` class comment. (0130: corrected.)

## 6. Suspect bugs and gaps (to fix or confirm with a test)
1. **AI-only and vision-only caps (0.75)** block decision 2 for correct, labelled values. (Round 5: 0130, 0131.) 0130 done for the AI text path. **Vision part done in 0131** (LV-067): a vision value in its own labelled field gets 0.90. AI-only: 0130.
2. **`groupIncomplete`** stops every ID copy (D10). (0131.) **Fixed in 0131** (LV-070): only where an SSN is plausible on the page. **0163:** the check is removed (D5).
3. **Final check** can stop a page a person already finished, and then **fails the whole document** (LV-RED-002) instead of sending it to Review; no confidence floor or label rule on a fresh OCR. (0131.) **0131:** the page goes back to a person (LV-076 fixed); a hit counts only in a valid format (LV-074, partly: still no label rule). **0165:** the final check takes the own-label rule's decision and holds each value as itself with its box and reason (LV-074 fixed, LV-262).
4. **Verification fails the whole document** when a covered value appears elsewhere unredacted (e.g. a missed second occurrence) instead of sending it to Review. **0165:** the stop names the value's kind and page, the match form and the output page (LV-263); the case can be continued by hand (0151).
5. OCR guard signals (0.50) would be **redacted automatically if an admin set the threshold ≤ 0.50**.
6. The unused review API can **confirm a finding without a box** or an unread page.
7. Possible AI-path DOB check bug with a bare "date" nearby (needs a test). Confirmed and fixed in 0130 (LV-011).
8. Keep-last-four style applies only to native one-line text, never on OCR pages or vision/hand-drawn boxes.
9. Covered values of 4-7 characters are matched as whole words anywhere in the file during verification (risk of false failures).
10. A scanner's own text layer is trusted over OCR; OCR runs several times per scanned page (speed).
11. An unknown kind from the vision model holds the whole page as `ITEM_NOT_PLACED`.
12. `outbox_events` grows without limit (nothing reads or deletes it).
13. **0139:** the second check's vision path stops the document when no vision model is set up, instead of sending the page to a person (LV-235; 05 redaction S13).
14. **0147, fixed in 0147:** bank context counted as present only for unknown text (null), so a vision page whose OCR text was empty, or a finished page with almost no text in the final or second check's vision reading, would have dropped a bank item the model boxed (a photo of a check). Now a page with fewer than 40 letters and digits is "too little to judge" and nothing is dropped (`BankContext.java:26-37`). Tests: `ScannedPages0131Test.bankContextAndTheCasesOwnValuesOnTheVisionPath` (a page with one word: kept), `SecondCheckRedactionTest.everyKindFitsTheColumn` (the redacted image page keeps its bank items). See LV-239.

## 7. Area files (full detail, every rule with `file:line`, task numbers and tests)
- `detection-map/01-rules.md`: rule readers, labels, format checks, catalog.
- `detection-map/02-ai-reader.md`: the AI text reader, prompts, confidence policy, plausibility checks, which adapters are live.
- `detection-map/03-orchestration.md`: the FIND/VISION/REDACT jobs, merging, the decision, statuses, review routing.
- `detection-map/04-ocr-vision.md`: page text, OCR, page routing, the vision model, page checks.
- `detection-map/05-redaction.md`: burning boxes, verification, final pattern check, second check, manual regions, events.

## 8. Seeing what happened: the debug trace and the page replay (task 0181, owner 09:40)

Development only. Both write the same bundle, with values and page text, for **test-set documents only** (synthetic data). Normal logs are unchanged: codes only.

**Where it goes:** `.run\debug\<contract or case>\<file>\page-<n>\`: `trace.json` (every step, in order; each job of the document adds to it), `trace.md` (the same, to read), `routed.png` (the page as rendered for reading), `straightened.png` (as Tesseract read it, when turned), `vision-sent-*.png` (what the vision model saw), `finalCheck-*.png` (the finished page as the final check read it) and `boxes.png` (every box drawn and labelled: blue found, red covered, orange person, purple vision, green final check). What belongs to the whole document (an AI request over several pages, the replay's settings) is in `<file>\document\`.

**Steps recorded** (each with its values): `reading.ocr` / `reading.textLayer` (rows, every word with confidence and box, the PDF's own text) and `route` (`HybridPdfTextExtractionAdapter.java:167`, `:192`, `:196`); `ocr.straightened` / `ocr.quarterTurn` (`TesseractOcrAdapter.java:73`, `:92`); `ai.request` (prompt, pages, raw answer, status, ms; `OpenAiCompatibleSensitiveContentAnalysisAdapter.java:430`, the scope carried to the AI pool at `:197`); `ai.proposals`, `rules.found`, `ocrSafety.found`, `merged`, `dropped.caseOwnValue`, `ai.rejected`, `ai.notPlaced` (`SensitiveDataDetectionService.java:570`, helpers `:1095`); `rules.evidence` (own label, other label and its place, shape) and `rules.decision` (COVER / PERSON / DROP) for every value the rule readers judge (`OwnLabelRuleReader.java:473`, `:486`); `ownLabel.proposal` (each AI proposal: shape, outcome, drop reason; `SensitiveDataDetectionService.java:1051`); `vision.request` (`VisionModelAdapter.java:319`), `vision.proposal` (words inside the box, decision; `VisionFindings.java:190`), `vision.decided` (`SensitiveDataDetectionService.java:451`, `:1090`); `finding` (kind, value, decision, reason, label words, detector, score, box; `SensitiveDataDetectionService.java:1505`, `:1124`); `finalCheck.*`: the finished file's text layer, each `held` value (`FinalPatternCheck.java:216`, `:238`, `:316`, `:340`) and `result`.

**How a case is traced:** one scope per pipeline job, opened in `StagedProcessingService.java:515` (`:530`): the case's folder is its drop's name (else the case id). Only a case whose drop names `metadata.test_source` (`StagedProcessingService.java:551`; owner-run writes it in every drop's manifest) is traced, unless `trace-other-cases` is on.

**Use it:**
- App: `.\Start-LexaVault-Local.ps1 -DebugTrace` (the start says loudly that the trace is on). Benchmark tool: `node test-tools\owner-run\owner-run.mjs --set v6d --debug-trace` writes to `<run>\debug`.
- One document or page, no app and no database: `.\test-tools\page-replay\Replay-Page.ps1 -File <pdf> [-Pages 2,4-5] [-Case name]` (rules only), `-Ai live` (the models in `lexavault-ai.properties`), or `-Answers .run\debug\<case>\<file>` (the AI proposals and vision items an earlier bundle recorded; no model asked). It runs the product's reader, rule readers, own-label rule, detection service, redaction and final check (test-scope class `PageReplayTool`, never in the jar) and also writes `finished.pdf`.
- Example (v6d-26 paystub, the 0176 leak): `rules.evidence` SSN "5130": `otherLabel=FoundLabel[words=Employee, place=SAME_ROW_BEFORE]` → `rules.decision` DROP.
