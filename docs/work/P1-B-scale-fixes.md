# P1-B scale fixes: musts 1 and 2

Design chat 20 Dec 07:31: "then scale must 1 and 2 (a maximum run time per step and a PDF render timeout; a rejected
AI key pauses work and tells IT, never fails cases one by one)". Branch `p1/B-step-time-limit-and-ai-key` from next
`f36583b3`. Sweep report: `docs/work/P1-B-scale.md` (branch `p1/B-scale-sweep`). Must 3 (statement timeout) is
A's S7.

## What changed

1. **A maximum run time per step.** `StageJobWorkers.runWithRenewal` stops renewing a claim past
   `securedoc.processing.stage-jobs.max-run-time` (default 60 min; zero or less is refused at start). It interrupts
   the worker and logs `PIPELINE_JOB_RUN_TIME_EXCEEDED ... lvCode=LV-PRC-008`. The claim then runs out and the sweep
   counts an attempt. At the last attempt the job goes to NEEDS_IT with LV-PRC-008 and stops its case (task 0301's
   path). The interrupt never reaches the worker's next job.
   **Review preview render timeout.** `PdfBoxReviewPageRenderAdapter` renders on its own threads (4) and gives up
   after `securedoc.review.preview-render-timeout` (default 30 s) with LV-PRC-006, retryable (503), logging
   `REVIEW_PREVIEW_RENDER_TIMED_OUT`. The 15 other render calls are in V1 document processing, a frozen area. There
   the step limit covers a hung render. Whether each call also needs its own timeout is asked of the design chat
   (07:54).
2. **A refused AI key pauses the work.** `AiServerOutage` now also asks the servers' own check on AI_REJECTED (text)
   and LV-AI-004 (vision). That check sends the same key to `/models`, so an expired or refused key finds the
   servers down. The work then waits with one alert ("AI model down", status 401/403), and nothing fails case by
   case. A refusal of one request while the check passes (a 400) stays that document's failure, as before.
   Left open: the pause banner still says "AI server unreachable" for a refused key. A server that answers
   `/models` without the key would not be caught.

## Proof

All runs are `cd backend; mvn -B -Pdev-build -pl securedoc-api -am test ...` (CPU slot booked).

- **New tests against the old code** (the fixed files swapped for their old versions; the new setters exist but do
  nothing):
  `-Dtest=AiServerOutageTest,StageJobRunTimeLimitTest,ReviewPreviewRenderTimeoutTest,LvErrorCodeFollowupsTest,ReviewPageRenderExactPageTest`.
  4 failed:
  - AiServerOutageTest: 2, because AI_REJECTED was not an outage kind;
  - StageJobRunTimeLimitTest: the stuck step ran its full 20 s;
  - ReviewPreviewRenderTimeoutTest: the stuck render ran its full 20 s.
  The 4 older AiServerOutage tests and the render, page and code tests passed.
- **Same tests with the fix:** 6 application tests and 19 api tests ran; 0 failed.
- **Suites:**
  | Module | Tests | Failed | Skipped |
  |---|---|---|---|
  | domain | 257 | 0 | 0 |
  | application | 1765 | 0 | 0 |
  | infrastructure | 744 | 0 | 134 |
  | api | 1830 | 0 | 237 |

  The build succeeded.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.

Maps: 03-pipeline (runWithRenewal step 4, AI outage), 05-review (preview render). Their refs were shifted once from
HEAD.

No other product's name or behaviour in code.
