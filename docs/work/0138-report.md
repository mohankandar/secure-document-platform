# Report 0138: 9xx (ITIN) numbers count as SSNs on every path

Date: 2026-11-30
Branch: `feature/0138-itin-as-ssn`, from `next` at `29119f0c` (round 6)
Outcome: **DONE** (detection change; queue B runs the real-v3 benchmark once it is in `next`)

## Plan check (also in QUEUE-A.md)
The places in the task were right, checked at `29119f0c`. `FinalPatternCheck` has no SSN range rule of its own: it runs the rule readers and then `ValueShapes`, so it follows those two changes. One place was not on the list: an "ITIN:" label is one of the owner labels (`BusinessIdentifierLabels.TAX_ID_WORDS`), so a 9xx value under it would have gone to a person even after `isIssuable` changed.

## What changed
1. **Rule readers** (`LocalRuleBasedDetectionAdapter`):
   - `isIssuable` no longer counts area 9xx as never issued. A labelled 9xx value is 0.95 (was 0.75); an unlabelled 3-2-4 9xx value is covered at 0.90 (was nothing); under another label ("Batch", "Reference no.") it goes to a person at 0.70, like any other issued-range value. The nine-digits-after-the-label rule and the old labelled rule follow.
   - The `itinShaped` skip and its copy of the ITIN groups are gone.
   - An ITIN label right before a 9xx value ("ITIN:", "Individual Taxpayer ID No.") counts as its SSN label (new `ITIN_LABEL_OWNS_NEXT`).
   - "Individual Taxpayer Identification Number" no longer counts as another tax ID's label in the validator.
2. **AI path** (`SensitiveCandidatePlausibilityPolicy`): the same change to the tax-ID label list, so the AI's 9xx SSN under that label is accepted, not sent to a person. Plain "Taxpayer Identification Number" still sends it to a person.
3. **Vision path and final check** (`ValueShapes.validSsn`): area 9xx is VALID (was DAMAGED). The OCR label binding now binds "SSN 912-78-1234", and the final check counts a 9xx SSN left on a page.
4. **Kind name (smallest change):** the ITIN kind stays where it was found before (ITIN on, ITIN label or "SSN or ITIN" label, ITIN groups). Every other 9xx value is an SSN finding. "ITIN beats SSN" (`SensitiveDataDetectionService`) still folds the two into one ITIN finding, and now keeps the higher of the two confidences, so an unlabelled ITIN-group value the SSN rules cover is never lowered to a person by the fold.
5. **Never-issued values unchanged:** 000, 666, group 00, serial 0000, 123-45-6789 and 078-05-1120.
6. Comments in `OptInPatternDetector` and `SensitiveDataDetectionService` that said "an SSN never starts with 9" are corrected.

## Tests
- New `Task0138ItinAsSsnRulesTest` (infrastructure): labelled, ITIN-labelled, unlabelled, another label, never-issued, EIN.
- New `ScannedPages0131Test.a9xxValueIsAnSsnOnTheVisionPath`: shapes, OCR label binding, final-check format rule.
- New `SensitiveCandidatePlausibilityPolicyTest.a9xxValueTheAiReportsAsAnSsnIsAcceptedLikeAnyOther`.
- New `OptInPatternKindsDetectionTest.a9xxValueIsCoveredLikeAnSsnWithItinOnOrOff` (API, through the detection service): "ITIN:" and unlabelled, with ITIN off (one SSN, covered) and on (one finding, covered).
- **Changed (said here as the rules require):** `OptInPatternDetectorTest$LicenseAndPassport.impossibleSsnRanges`: 987-65-4320 labelled 0.75 → 0.95, "Batch 987-65-4320" nothing → 0.70 (it was in the never-issued list). `OptInPatternDetectorTest$TaxIds.taxIdsAreNotSsnFindings`: the ITIN value is now also an SSN at the rule readers (0.95; the service folds it); the EIN is still never an SSN.
- The other tests in my proposal (`Task0130RuleReadersTest`, `LabelFreeDetectionHardSetTest`, `VisionFindingsTest`, `DeterministicContextPrecisionTest`, the ITIN cases in `SensitiveCandidatePlausibilityPolicyTest`) needed no change.

## Proof
- Throwaway PostgreSQL `lv-a-0138-pg` (postgres:16-alpine, port 15632, removed afterwards); `cd backend; mvn -Pdev-build -o -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api install` (shared `~/.m2`, queue A): domain 139, application 483, infrastructure 267 (2 skipped), API 1073 (8 skipped), **0 failed**; the Postgres classes ran.
- The four new tests against the old main code (main changes stashed, same command with `-Dtest=...`): **all four fail** (rules 4 of 6 methods; the two that pass are the "unchanged" cases: never-issued and EIN). Restored afterwards.
- `python docs/architecture/maps/check-refs.py .` (Python 3.12, full path): 0 broken.
- `bash scripts/ci/check-product-names.sh`: clean (2048 files).
- Not run (rule 9): no frontend change, no two-server proof, no benchmark (B runs real-v3).

## Maps
- `01-detection/01-rules.md`: SSN by shape, never-issued, the ITIN-shaped line (removed), the duplicates list. `02-ai-reader.md`, `03-orchestration.md` (fold confidence), `04-ocr-vision.md` (`ValueShapes`), `DETECTION-MAP.md` (duplicates). Line references to the five changed files were moved by the diff in every map (script, then the changed places checked by hand).
- `REGISTER.md`: **LV-232, FIXED (0138)**, high. The counts table gets +1 high FIXED. It was already behind the rows before this task (for example medium FIXED shows 1, the rows have 9; LV-231 is not counted). I did not recount it: that is for the design chat.
- `docs/operations/REDACTION_CATALOG.md`: SSN and ITIN rows.

## Notes
- Seen while testing, not changed (old behaviour, outside this task): an SSN-shaped value right after "Employer Identification Number" is covered at 0.90 for any area, because that long EIN wording is not in the owner-label list (only "EIN", "TIN", "tax id" are).
- Detection change: queue B, please run real-v3 on `next` after this merge.

No other product's name or behaviour in code.
