# 0392 report: SSN look-alikes under a business reference label (pkg/SSN-1, commit 1)

**Task.** Design chat 13 Dec 22:37 (3): the 2 SSN look-alike wrong covers on ts1w-25 (b1 round 20261214-000103); cause per item from the trace, general fix, PoC on replay (0 true SSNs lost). Branch `pkg/SSN-1` from `merge/round18` (`b56bd7e7`).

**Cause.** Both items are SSN-shaped references in running text with a business's label right before them: "Confirmation No.", "Customer service reference". The own-label rule holds them for a person (`OTHER_LABEL_CLAIMS`). "As proposed" accepts the hold as an SSN cover.

**Fix.**
- The general fix exists: 0313 (a), switch `securedoc.detection.other-label-beats-shape.enabled` (off, never trialled). It recognises both labels already.
- This commit adds "statement reference" (and "statement reference number") to the language pack's business identifiers (`en.properties`), for the same pattern on ts1w-02 and ts1w-33's maintenance-fee statements.
- Data only, read only with the switch on. No code change.
- **No switch of its own (C's review 22:54, design chat 22:57):** it rides on 0313 (a)'s `other-label-beats-shape`, the only reader of the business identifiers. Turning that switch off removes both 0313 (a) and this phrase; neither can be turned off alone.
- **Extra guard: none (option (a)).** The design chat withdrew the dash guard (14 Dec 00:00): all 14 look-alikes are 3-2-4 dashed, so it would cancel the fix. It then asked for guard (c) instead, checked on the replay first: keep the hold when SSN, social security, TIN or taxpayer stands on the value's row or the row above. **(c) failed:** it keeps 3 of the 14 look-alikes (ts1w-02, -33, -48). Their row reads "...Confirmation No. ###-##-####. Please quote it, never your Social Security number". Per the design chat's fallback, **(a) stands**: 0313 (a)'s own guards (a business label right beside the value; the same digits no SSN finding elsewhere in the document) plus the case gate. Replay: `queue/docs/0392-poc/result.md`, "Guard (c)".

**PoC** (`queue/docs/0392-poc/result.md`): every traced round on disk (6). Own-label SSN holds under another label:
- 14 must-not look-alikes: all let go with the switch on and the phrase (12 without it).
- 1 true SSN (under "Mobile"): stays held.
- Covers: 0 changed (the rule acts only on holds).

**Tests.** `Task0392StatementReferenceTest` (2): ts1w-25's labels are business identifiers; "Statement reference" is one (red without the phrase); "Statement", "Reference", "Mobile" alone are not.

**Commands** (single classes; the overnight 60 runs):
- `mvn -o -q -Pdev-build -pl securedoc-application test "-Dtest=Task0392*,Task0313*" -Dsurefire.failIfNoSpecifiedTests=false`: Task0392 2, Task0313LanguagePackDateRoleTest 8, Task0313BusinessLabelHoldsTest 5, Task0313CaseBusinessNumbersTest 12, Task0313VisionDateRoleTest 3: 0 failures.
- Without the phrase: `aStatementReferenceIsOneToo` fails.
- Full build: after the overnight.
- `check-refs.py`: 0 broken.

**Bar** (for B, with 0313 (a) on in b1 + ts1w):
- the look-alikes above no longer covered as proposed or held;
- 0 true SSNs lost;
- 0 new leaks or wrong covers;
- Review down by the holds let go.

**Map.** `01-detection/03-orchestration.md` 7d (0392 sub-item). REGISTER LV-332. `queue/docs/trial-switches.md`: the 0313 (a) row gets this bar.

No other product's name or behaviour in code.

**Widened (design chat 14 Dec 00:00 (2)): round 000103's 9 + 9 look-alike wrong covers.** The replay is fixed (a hold's box from its merge line; a text page's words from its text layer) and re-run over the 6 rounds: 19 look-alike holds, **19 let go, the 1 true SSN hold stays**.
- 17 of the 18 are OTHER_LABEL_CLAIMS holds, let go by 0313 (a) with this package's phrase. No new code.
- 1 (ts1w-50's maintenance-fee statement) is STRONG_SHAPE_NO_LABEL: "Statement reference" ends the line above the value. It needs 0387 part 2's wrapped-label rule to name another kind's label. Proposed as commit 3 once 0387 is merged.
- Details: `queue/docs/0392-poc/result.md`.
