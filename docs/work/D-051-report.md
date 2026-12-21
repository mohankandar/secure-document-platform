# D-051 report: three wrong answers found in E's isolation run

Branch `fix/B-D051-small-answers`, from next `ff1e895d`. E found these while testing two entities of one customer on
1.3.0. None of them crosses between entities. Each fix was tested first: the new test failed on next and passes now.

## 1. A successful slot activation said "could not be changed"

Fault: `EntitySlotService.answer` used the code's catalogue message for every answer. In platform-core 1.3.0,
`ActivationOutcome.Result.codes.properties` and `TimeZoneOutcome.Result.codes.properties` give their whole family one
message, the refusal text: "The entity could not be changed. The screen says why." and "The time zone could not be
set. ...". So ACTIVATED, RENAMED, SUSPENDED, RESUMED, SET and CLEARED answered `done: true` with a refusal message.

Expected: a success says what happened.

Change: a refusal keeps the code's message and fix. A success carries the outcome's own neutral text
(`ActivationOutcome.message()`, e.g. "Entity slot ENT-… activated."). A time-zone success carries a LexaVault text
(`timeZoneDone`), because `TimeZoneOutcome` has no message of its own. The screen shows its own success text and was
not changed.

Test: `EntitySlotsPostgresTest`. The activation's exact text, and every other success answer (rename, suspend,
resume, time zone set and cleared) must not say "could not". On next: 2 failures.

The catalogue text itself belongs to platform-core. It is passed to E, not changed here.

## 2. Finding confirm / dismiss / bounding box answered 500 for an unknown finding

Fault: the routes read `reviewTaskId` from the body with `ReviewTaskId.fromString`, which throws a
NullPointerException when it is missing. The generic handler answers that 500 LV-SYS-001. A caller who has no review
task for the finding (E's case: another entity's finding id) always got 500. A missing box number did the same.

Expected: a client mistake is 400, an unknown finding under a review task is 404, never 500. The answer is the same for
every unknown id.

Change: `FindingReviewController` refuses a missing `reviewTaskId` or box number with LV-CFG-001 (400) before the
service runs. An unknown finding under a task was already 404 (`NotFoundException`).

Test: new `FindingReviewAnswersTest` (the real controller and `GlobalExceptionHandler`). It covers all three routes
without a review task, a box without its numbers, and the 404 control. On next: 2 failures (500).

## 3. The case-field page answered 409 LV-SYS-001 for a document outside the case

Fault: `CaseFieldCheckPages.redactedPage` first refused a case whose check is not waiting for a person
(`IllegalStateException`, 409). Only after that did it look the document up in the case. A document from another case
got 409 whenever the case was not held.

Expected: a document that is not in the case is not found (404), whatever the case's state.

Change: the document lookup comes before the held check. A document of the case is still refused while the check is
not waiting.

Test: new `CaseFieldCheckPageAnswersTest`, with a document of another case, an unknown document, and the control. On
next: 2 failures.

## Proof

From `backend`, with `LEXAVAULT_TEST_PG_URL/_USER/_PASSWORD` set to a throwaway PostgreSQL 16 container (port 55751,
removed afterwards):

| Run | Result |
|---|---|
| `mvn -B -q -Pdev-build -pl securedoc-api -am test -Dtest='FindingReviewAnswersTest,CaseFieldCheckPageAnswersTest,EntitySlotsPostgresTest' -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.test.failure.ignore=true`, **before the fix** | 14 run, **6 failed** (2 per item, as above) |
| after the fix, with also `FirstEntityPostgresTest, EntitySeparationAppPostgresTest, LastEntityPostgresTest, CaseFieldCheck*Test, *Finding*Test, ClientMistakeResponsesTest, AuthorizationEndpointContractTest` | 116 run in 19 classes, 1 failed: my new activation assertion expected "Entity B activated." but platform-core's text is "Entity slot B activated." The assertion was corrected |
| `-Dtest=EntitySlotsPostgresTest` again | 8 run, 0 failed |

`python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.

Maps: `05-review.md`, `08-casefields-admin.md`, `09-platform-setup.md` and `10-security.md`. Each has the new
behaviour and tests, and references after the inserted lines are shifted once from next.

No other product's name or behaviour in code.
