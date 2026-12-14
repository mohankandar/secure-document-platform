# 0392 report: SSN look-alikes under a business reference label (pkg/SSN-1, commit 1)

**Task.** Design chat 13 Dec 22:37 (3): the 2 SSN look-alike wrong covers on ts1w-25 (b1 round 20261214-000103); cause per item from the trace, general fix, PoC on replay (0 true SSNs lost). Branch `pkg/SSN-1` from `merge/round18` (`b56bd7e7`).

**Cause.** Both items are SSN-shaped references in running text with a business's label right before them: "Confirmation No.", "Customer service reference". The own-label rule holds them for a person (`OTHER_LABEL_CLAIMS`). "As proposed" accepts the hold as an SSN cover.

**Fix.**
- The general fix exists: 0313 (a), switch `securedoc.detection.other-label-beats-shape.enabled` (off, never trialled). It recognises both labels already.
- This commit adds "statement reference" (and "statement reference number") to the language pack's business identifiers (`en.properties`), for the same pattern on ts1w-02 and ts1w-33's maintenance-fee statements.
- Data only, read only with the switch on. No code change.
- **No switch of its own (C's review 22:54, design chat 22:57):** it rides on 0313 (a)'s `other-label-beats-shape`, the only reader of the business identifiers. Turning that switch off removes both 0313 (a) and this phrase; neither can be turned off alone.
- **Dash guard (design chat 22:57 (3)): not built, question open.** All 14 look-alike holds in the replay are 3-2-4 dashed, because only a strong shape gets OTHER_LABEL_CLAIMS. Keeping every dashed run held would let go none of them. Options are with the design chat (QUEUE-A).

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
