# A one-page AI answer cut short is asked in halves (w10, (2))

**Status: FAILED, closed (design chat 14 Dec 15:00 and 15:59). Never merged; `753fb033` stays out of every merge.**

- First bar failed at 13:26 (the PoC winner did not hold on the rerun).
- Rerun with the built algorithm (14:56; Lambda 095529 pages, key labels only):
  - 11-ach: every part ended, yet the bank account number and the CVV were missed. Nothing else covers that account number, so releasing the page would leak.
  - 01-ach: every part ended, yet all 4 key items were missed.
  - 07-card-auth and 05-ach were not cut short this time.
- Why it cannot be saved: a run where every part ended can still miss everything, so no runtime guard can tell a complete answer from an incomplete one. The only fail-closed guard ("a page answered in parts stays held") leaves the switch nothing to do.
- Result: AI answers cut short stay held for a person, as today. The map line for this switch describes a branch that is not merged.

Order: design chat 14 Dec 12:10 (2) and 12:28 (PoC (a)/(b)/(c) agreed). The text AI loops on dense pages (ACH,
card authorisation): its answer repeats items up to the 2048-token cap (`finish_reason=length`), the answer is not
usable, and a retry at temperature 0 loops again.

## PoC (GPU 13:23-13:26, recorded prompts, scratch script, no app)

| Page | base | (a) frequency penalty 0.3 | (b) halves, 3-line overlap | (c) both |
|---|---|---|---|---|
| 11-ts-ach-down-payment | cut, 1/4 key items | cut, 1/4 | 3/4 | 3/4 |
| 07-card-auth | cut, 0/2 | cut, 0/2 | 2/2 | 1/2 (a half cut) |

Two of the four recorded pages could not be read by the script (their trace paths had changed); they are still to run.
(b) wins on both pages it ran; the penalty does not stop this loop.

## Change

Switch `securedoc.ai.answer-in-parts.enabled` (default off; STARTUP_SETTINGS `aiAnswerInParts=`). With it on, a
one-page KINDS answer cut short is asked again in two halves sharing 3 lines, each under the page's own number (an
item carries its page and text, never an offset, so it is placed on the whole page as before). The two answers are
joined, one item for each kind and text, the higher confidence kept. A half cut short again is halved once more; deeper,
a page under 8 lines, a batch of several pages, or another ask (second check, summary, names) fails as before.

## Proof

- `AiAnswerInPartsTest` (api, 3) with a stub AI server (the whole page loops to the cap, each half answers): off, the
  page fails as before (1 request); on, both halves' values come back on page 1 (3 requests); on, a page too short to
  halve fails as before.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=AiAnswerInPartsTest,AiPageRetryTest,AiRequestLogTest,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`:
  api 19, 0 failures. `TaskC3DetectionSettingsTest` counts 32 settings. Full suite on GitHub's CI.
- Not yet proven: the design chat's bar (every page of the 14 rounds that logged AI_ANSWER_CUT_SHORT gives a usable
  answer, 0 change elsewhere) needs a run with the switch on; with it off nothing changes (same code path), and with it
  on only a page whose answer was cut is touched.

No other product's name or behaviour in code.
