# Report: the text connector's stub-server tests made independent of order and load (owner, 30 Nov)

Date: 2026-11-30
Branch: `fix/text-connector-tests-reliable`, from `next`. Test-only change; no product code changed. It follows `fix/vision-test-incomplete` (`docs/work/fix-vision-test-incomplete-report.md`), which explains why.

## The change
The same fix as `VisionModelAdapterTest`, in the 12 test classes that talk to a stub AI server through the text connector or the server pool:
- `AiAnswerSchemaTest`, `AiPageRetryTest`, `AiPagesForAPersonDetectionTest`, `AiPerformanceProfileTest`, `AiPoolProbeLoggingTest`, `AiServerPoolTest`, `CreditCardPrecisionTest`, `NoRedactedValueSavedTest`, `OpenAiCompatibleAnalysisAdapterTest`, `PromptInjectionDetectionTest`, `Task0147FalseAlarmsDetectionTest`, `PageBatchesEqualWholeDocumentTest`.

In each class:
1. **The AI request limit is reset before each test.** A `@BeforeEach` calls `AiServerRequestLimit.set(0)`: no limit, no learning, no remembered servers. Shared static state left by an app-starting test, or by an earlier test on the same port, no longer reaches these tests.
2. **Request timeouts not about time are 30 s** (were 5 s, or 20 s in two classes).
   - In the two pool tests only the request timeout changed (2 s to 30 s). No node there hangs, so the request timeout is not what they test.
   - Their health-probe, circuit, queue-wait and interval timings are what they test, and are unchanged.

Not changed:
- `AiModelWarmupTest` and `AiPinStartCheckTest`: their requests do not go through the request limit, and the pin's own timeouts are product constants.
- The request-limit tests themselves: they set the limit on purpose and reset it after each test.

## Proof
- The 12 classes, plus `AiServerRequestLimitTest`, `AiServerLearnedLimitTest` and `VisionModelAdapterTest`, in one run: **69 tests, 0 failed**. Run twice, the same both times. Command: `mvn -Pdev-build -o -pl securedoc-api test -Dtest=...`.
- These tests had not been seen failing, so there was no failure to reproduce. The change removes the same two dependencies as the vision test's.
- Map references to lines in two of these files moved by the 11 new lines and were updated: `CLEANUP.md` (NoRedactedValueSavedTest) and `REGISTER.md` (Task0147FalseAlarmsDetectionTest, LV-236..LV-240). check-refs: 0 broken.

No other product's name or behaviour in code.
