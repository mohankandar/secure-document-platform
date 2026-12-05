# Report: page replay follow-ups (task 0181)

Date: 2026-12-03
Branch: `fix/0181-replay-ai-settings`, from `next` `3a4ba695`.
Outcome: **DONE**, merged into `next` under the slot (see the slot line for the pre-merge test).

## Why
- **B (QUEUE-C 11:16):** with `REPLAY_AI=live`, the text AI gave nothing. `qwen3.5:9b` spent the whole answer limit thinking, so every page came back `AI_ANSWER_NOT_USABLE` after 163 s. B's tools also refuse to start `Replay-Page.ps1` (`-ExecutionPolicy Bypass`), and so do mine.
- **A (QUEUE-C 11:34):** with recorded answers, the final check got detection's vision items instead of its own. On v6d-26 credit-auth, the live run held one SSN; the recorded run showed a DOB and an SSN elsewhere, both dropped.

## Change
- **`PageReplayTool` (test scope), live mode:** both AI adapters are built with the local profile's settings (`application-local.yml`):
  - `reasoning_effort` `none` (a thinking model's thinking is off);
  - a 2048-token answer cap and 2 pages per call;
  - vision: 4096 answer tokens.
  
  Each value can be overridden in the settings file.
- **Final check's vision in the replay:**
  - Live: it reads the finished page with the second-check prompt (`SECOND_CHECK_VERSION`), as the app does.
  - Recorded: it gets its own recorded items back.
  - A bundle written before this change has no final-check items. The check then runs without vision, and the replay prints `REPLAY_NOTE`.
- **`SecondCheck` (application):** with the debug trace on, the final check records its own vision items as `finalCheck.vision.decided` (`SecondCheck.java:336`, `:364`). When the trace is off, nothing changes.
- **DETECTION-MAP section 8:**
  - the plain Maven command, with the `REPLAY_*` settings, for sessions that can't start PowerShell scripts;
  - the live AI settings;
  - the final check's own vision and the new step.
  
  Five map references to `SecondCheck` lines moved to the new lines. check-refs: 0 broken.

## Proof
Tests:
- `PageReplayToolSettingsTest` (2): with nothing set, the settings are the local ones; the settings file overrides them.
- `FinalPatternCheckVisionTest.theDebugTraceKeepsTheFinalChecksOwnVisionItems` (new): the check's items are recorded as `finalCheck.vision.decided`, not as detection's `vision.decided`.
- Runs:
  - `mvn -o -B -q -Pdev-build test -pl securedoc-api -am -Dtest='PageReplayToolSettingsTest,DebugTrace*Test' -Dsurefire.failIfNoSpecifiedTests=false`: 0 failed (2 + 2 + 4).
  - `mvn -o -B -q -Pdev-build test -pl securedoc-application -am -Dtest='FinalPatternCheck*Test,DebugTraceTest' -Dsurefire.failIfNoSpecifiedTests=false`: FinalPatternCheckVisionTest 6 / 0 failed.

Replays (from `backend`, `mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest=PageReplayTool -Dsurefire.failIfNoSpecifiedTests=false` with the `REPLAY_*` settings):
- **v6d-06 ts-purchase, live:** `ai.request` status 200 in 8.8 s for both pages; 4 proposals received, 3 accepted. B's run had given nothing after 163 s a page.
- **v6d-26 credit-auth, live and then recorded from the live bundle:** the final check's vision items match:
  - live: SSN 0.273, SSN 0.557, CREDIT_SCORE 0.223, held 0;
  - recorded: SSN 0.273, SSN 0.557, CREDIT_SCORE 0.223, held 0.
- Full pre-merge backend clean verify: in the MERGE-SLOT line. No frontend change.

## Notes
- Normal logs are unchanged (codes only). The new step is written only with the local debug trace on.
- No schema change, no dependency change.

No other product's name or behaviour in code.
