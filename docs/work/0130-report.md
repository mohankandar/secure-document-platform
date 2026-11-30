# Report 0130: detection scoring: format and label evidence, the 0.75 caps, case fields are not findings

Date: 2026-11-30
Branch: `feature/0130-detection-scoring`, from `next` at `334f7fe` (round 5, after 0134, 0136, 0135). Step 0 skipped (the map is in the repo since 0134, 22:25 note).
Outcome: **DONE (code and tests); benchmark still to run.** The machine's one owner-run slot was taken (C's round, then B's). The real-v3 numbers come from the next round-5 run, requested in QUEUE-B.md.

## Plan check (also in QUEUE.md)
The code matched the task and the map. One difference: two kinds of rule were written by task 0103 and confirmed by the owner on 27 Nov ("an SSN- or card-shaped number the document calls something else goes to a person"). Item 2 and item 3 replace them for SSNs and damaged cards, per the 29 Nov decision. The tests that encoded the old rule are changed, and each says why (list below).

## What changed, per item
1. **D12 (Indiana licence taken for a date).** A dashed value now counts as a date only when its three parts form a real calendar date (month-day-year, year-month-day or day-month-year; a year is 2 digits or 1900-2100): `OptInPatternDetector.plausibleDateParts`, used by `plausibleLicense`. The state formats were already tested on the dash-free value. `0387-13-4909` and `6370-74-6211` are licences again; real dates are still not. The final check uses the same rules. `docs/operations/REDACTION_CATALOG.md` is corrected: the licence-format sentence, the SSN, card and routing checks, and the out-of-date "a number without its label is not found by a pattern" (wrong since 0103).
2. **D7 in the rule readers.**
   - **SSN by shape:** when a business label owns the value and no SSN wording is on its line, there is no finding (was 0.70 for a person). With SSN wording on the line ("Reference number 412-55-7531 (SSN on file)") it still goes to a person. That is the fail-closed reading of "nearer than any SSN label": the value could be the SSN.
   - **Card by shape:** the damaged branch (Luhn fails) now needs no business label owning the value, so D7's "Servicing Reference 6011…" gives no finding. A Luhn-valid issuer number under a business label stays at 0.75 for a person. A statement may call the card number "Account number", and dropping it would leak it.
   - **One business-label list:** `BusinessIdentifierLabels` (application module). It replaces `LRB`'s two lists and `SCPP`'s. Its tax-ID words (ITIN, EIN, TIN, tax ID) own the value right after them but don't count as a business label elsewhere. Without that rule, "SSN or ITIN: …" lost its SSN (task 0047). `OPT`'s two lists stay as they are: there a label competes as one kind among others; it does not veto. Noted in the map.
3. **D7 on the AI path (`SCPP`).**
   - A card whose check digit fails and that no card label names is rejected (`CARD_LUHN_NO_CARD_LABEL`; was Review).
   - An SSN with a business label right before it (within 40 characters) and no SSN label within 80 is rejected (was Review). With an SSN label near, the older review rule still applies.
   - The validator (`LRB.validate`): a never-issued SSN (000, 666, 9xx, group 00, serial 0000, 123-45-6789, 078-05-1120) **contradicts when no SSN word is near**. With an SSN word it is still supported (see the question below).
4. **Value checks for more kinds.** The validator now answers for:
   - **routing numbers:** a valid ABA check digit supports; a failing one contradicts, unless a routing label owns the value (then "no opinion", for a person). `SCPP` rejects a contradicted routing number.
   - **licences:** `OPT.plausibleLicense` supports; any other format gets "no opinion", so a foreign licence is never dropped.

   Account, passport, ITIN and EIN have no check digit, so they get no opinion.
5. **The 0.75 cap (owner decision 2).** A new port method, `SensitiveDataValidationPort.ownLabelOnLine(kind, text, start, end)`. Its default is "no", so nothing is raised. `LRB` implements it with the rule readers' own bindings: SSN, card, date of birth, score, and the opt-in kinds through `OPT.bind`, same line only. In `resolveSemanticDiscoveries`, an AI value counts as bound when all of these hold:
   - it is placed exactly once;
   - it is not a name;
   - plausibility passes;
   - the validator **supports** it;
   - its own label owns it on its line.

   It is then marked `;label=OWN` and keeps max(score, 0.80). `aiAloneGoesToAPerson` leaves marked values alone. Every other AI-alone value stays at 0.75. A plausibility hold stays at 0.75, and names are always reviewed. **V1 review behaviour change (owner-approved for this task):** such values are now redacted automatically at the default threshold instead of going to Review. Vision-only values are 0131's.
6. **A case's own field values are not findings (owner decision 6).** A new `CaseOwnValues` source, wired in `ApplicationServiceConfig`: the case's business record, then `CaseFieldService.get`, which leaves sensitive values hidden, so only non-sensitive fields are used and nothing sensitive is opened. After the rules and the AI results are merged, an account, routing, licence, passport or SSN finding whose value equals one of them is dropped. The comparison uses letters and digits only, ignores dashes and spaces, and needs at least 4 characters. Only a count is logged. If the values can't be read, nothing is dropped (fail closed). Vision is 0131's.
7. **The "date" bug (map 01 #7): confirmed by a test first, then fixed.** "Birth Date 01/02/1980" and "DOB: 01/02/1980 Issue Date …" were both rejected as not a birth date (`DOB_CONTEXT_NOT_BIRTH`). Three fixes:
   - a birth label's own "date" no longer counts as another date's label;
   - a birth label right before the value owns it;
   - only a strictly nearer other-date label rejects.

## Tests changed because the owner's rule changed (were 0103's "a person decides"): four
- `SensitiveCandidatePlausibilityPolicyTest.rejectsSsnShapedBusinessReferenceWithoutSsnContext`: "Reference Number: 123-45-6789" is now rejected (was Review).
- `OptInPatternDetectorTest$LicenseAndPassport.impossibleSsnRanges`: "Batch 412-55-7531" now gives no finding (was 0.70).
- `DeterministicContextPrecisionTest.ssnShapedBusinessReferenceIsNotDeterministicallyDiscovered` ("Servicing Reference Number: 123-45-6789") and `.formReferenceIsNotPromotedToSsnByNearbyNegatedSsnWording` (D7's sentence): now no SSN finding (were 0.70). Their names already said "not discovered", from before 0103.

Two other 0103 tests still pass unchanged: `LockedCardDetectionTest.anSsnLabelAfterItsValueStillLosesToABusinessLabelBeforeIt` (SSN wording on the line keeps it for a person) and `rejectsBusinessIdentifierThatOnlyLooksLikePan` (a Luhn-valid card is still kept).

## Question for the design chat (written in QUEUE.md); answered 30 Nov, see the follow-up below
`LRB.validateSsn` says on purpose that synthetic SSNs in never-issued ranges (for example 987-xx-xxxx) are protected when labelled "SSN". I made a never-issued value contradict only when no SSN word is near, so a labelled one is still redacted (fail closed). D7's "Form Reference 123-45-6789" is rejected either way. If labelled never-issued values must be rejected too, it is a one-line change, but test documents with synthetic SSNs would then leak.

## Proof
Build `mvn -Pdev-build -o`, local repository `~/.m2`. Throwaway PostgreSQL `lv-0135-pg` for the Postgres classes.
- New tests:
  - `OptInPatternDetectorTest$Task0130LicenceFormats` (4): IN, FL, WI, OH and NC formats; real dates are not licences; only real calendar dates count.
  - `Task0130RuleReadersTest` (10): D7 on the rules path; the card exceptions; the validator for never-issued SSNs, routing and licence; `ownLabelOnLine` for each kind.
  - `SensitiveCandidatePlausibilityPolicyTest`: 6 new tests (D7 for SSN and card, an SSN label further away, routing, and the two item-7 tests, which **failed before the fix**).
  - `DetectionScoring0130Test` (11, through the detection service): AI-alone values with their own label are confirmed (SSN, routing at a 0.55 model score → 0.80, Indiana licence); a label on the line above, an unlabelled value, an account number and a name still go to a person; case field values are dropped on the rules path (dashes ignored) and the AI path; other values and kinds are kept; nothing is dropped when the values are unavailable or shorter than 4 characters.
- Modules: domain 139, application 466, infrastructure 259, all 0 failed (the infrastructure run without the test database, so its Postgres classes were skipped).
- API detection set (`DetectionScoring0130Test`, `*Detection*Test` including `LabelFreeDetectionHardSetTest` with real OCR, `NoRedactedValueSavedTest`, `PageBatchesEqualWholeDocumentTest`, `DocumentContextTest`): 64, 0 failed. Redaction and second-check classes: green.
- Full securedoc-api module (throwaway PostgreSQL): 1070 tests, 8 skipped, **2 failed**. Both were `DeterministicContextPrecisionTest` expectations of the replaced 0103 rule (listed above). After updating them, those classes and the detection set: 36/36. Domain 139, application 466, infrastructure 259 (2 skipped): 0 failed.
- Map references (Node port of `check-refs.py`; Python is not installed here): 6434, 0 broken.
- **Benchmark (real-v3): not run here.** One round per machine, and C's and then B's rounds held the slot. Wanted from the round-5 run: `610001573194` and `610006060422` finish without Review, 0 new leaks, before/after per kind.

## Maps
- `01-detection/DETECTION-MAP.md`: §1 steps 3 and 5, §2 table, §3 D7, D10 and D12, §5, §6 #1 and #7.
- `01-rules.md`, `02-ai-reader.md`, `03-orchestration.md`: "0130:" notes on each changed rule.
- REGISTER: LV-010, LV-011, LV-064 and LV-188 are **FIXED (0130)**. LV-060, LV-063, LV-066 and LV-067 keep their status with a note on what 0130 did. Counts: OPEN 179, FIXED 6.
- CLEANUP CL-169 has a note.
- Every map reference to the eight changed files was moved to its new line, worked out from the diff (292 lines in 17 maps).

## Shared code (C's 0131)
Only my SDDS ranges, plus one field and setter next to `withContext` (announced in QUEUE.md and QUEUE-C.md first). Nothing in `withVision`, `createFindings`, `VF`, `OCRG` or `FPC`. For C's vision value check, the shared validator is `SensitiveDataValidationPort` (`LRB`).

No other product's name or behaviour in code.

## Follow-up, 30 Nov (branch `feature/0130-owner-answers`)
- **Count:** four 0103-era tests changed, the four listed above. My chat message and the QUEUE.md note said five; that was wrong.
- **Owner answers:** a labelled never-issued SSN stays redacted (fail closed); this replaces the 29 Nov 23:58 note in QUEUE.md. The two fail-closed choices are approved. Point 3: **option B** (below). 9xx in the pattern rules: proposed as a task in QUEUE.md, not done here.
- **Option B (owner 30 Nov):** an issued-range SSN-shaped value under a business label goes to a person again (0.70 on the rules path, Review on the AI path), as task 0103 had it. Only a never-issued value under a business label with no SSN label is dropped. Rules path: the D7 branch in `LRB.detectSsnsByShape` now also needs `neverIssuedSsn`. AI path: `SCPP` sends a business-labelled value to Review instead of rejecting it; a never-issued one is still rejected, because the validator contradicts it. "Batch 412-55-7531" → 0.70 again. Tests changed back or added: `OptInPatternDetectorTest$LicenseAndPassport.impossibleSsnRanges`, `Task0130RuleReadersTest.d7FormReferenceIsNoSsn` and new `.anIssuedRangeValueUnderABusinessLabelStillGoesToAPerson`, `SensitiveCandidatePlausibilityPolicyTest.ssnShapedBusinessReferenceGoesToAPersonUnlessNeverIssued` (was `rejectsSsnShapedBusinessReferenceWithoutSsnContext`) and `.d7FormReferenceIsNotAnSsn`. **All four failed before the change** (3 modules, `-Dmaven.test.failure.ignore=true`: application 2 failures, infrastructure 2) and pass after it.
- **Missed owner decision (QUEUE.md, 30 Nov 00:02), now done:** area 900-999 is not on the never-issued list, because an ITIN is treated as an SSN. In 0130, `neverIssuedSsn` used `isIssuable`, which counts 9xx as never issued, so an unlabelled 9xx value found by the AI was rejected. It now follows the normal SSN rules: no opinion, so the value goes to a person. `LRB.neverIssuedSsn` lists 000, 666, group 00, serial 0000, 123-45-6789 and 078-05-1120 itself. New test `Task0130RuleReadersTest.areas900To999AreNotNeverIssued` **failed before the fix** (CONTRADICTS) and passes after it. `912-34-5678` is removed from `neverIssuedSsnsContradictWithoutAnSsnLabel`.
- **Not changed:** the rule readers' own 9xx handling from before 0130 (`LRB.isIssuable`: by shape only in the issued ranges, 0.75 with an SSN label; ITIN-shaped values are skipped unless labelled). A question for the owner is in QUEUE.md.
- **Proof (both changes):** throwaway PostgreSQL `lv-0130b-pg` (removed afterwards), `mvn -o -Pdev-build install -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api`: domain 139, application 481, infrastructure 261 (2 skipped), API 1072 (8 skipped), **0 failed**; the Postgres classes ran. `& "$env:LOCALAPPDATAProgramsPythonPython312python.exe" docs/architecture/maps/check-refs.py .`: 0 broken.
- **Maps:** `01-rules.md` S5 note and D7, `02-ai-reader.md` S1 tests, DETECTION-MAP D7 row, REGISTER LV-012 and LV-063, `REDACTION_CATALOG.md` SSN row; LRB and SCPP references moved to their new lines (worked out from the diff).

No other product's name or behaviour in code.
