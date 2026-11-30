# Report: `VisionModelAdapterTest` made independent of order and load (B's note, 30 Nov)

Date: 2026-11-30
Branch: `fix/vision-test-incomplete`, from `next`. Test-only change; no product code changed.

## The failure
B saw `VisionModelAdapterTest.anItemThatCannotBePlacedMakesThePageIncomplete:228` fail once in a full `clean verify`: expected true, was false, for `{"type": "SSN", "box": [5, 5, 5, 9]}`. Run alone it passed. That item is the third of six asked in one loop, and the first two passed in the same run. The item's own outcome is fixed: a zero-width box is always "not placed". So the assertion could only fail because the page was not read at all.

## Why it can depend on order and load
- **Shared static state.** `AiServerRequestLimit` is static and shared by every test in the module's JVM. A test that starts the application (`ProcessingCapacity`) turns learning on, with its database store, and leaves it on. Its test servers' ports are reused by later tests, which then also inherit a learned per-server state (limit, pause) keyed by that host and port. `VisionModelAdapterTest` never reset it, so whether its requests went straight out, or through the learner with an earlier test's state, depended on which classes ran before it.
- **A short timeout.** The tests used a 5-second limit for a request that is not about time. The late-answer test gave its second page 1 second. On a machine running three sessions' full builds, one slow answer makes a page "not read" and fails an assertion that is not about time.

## The change
- `@BeforeEach` resets the request limit (`AiServerRequestLimit.set(0)`: no limit, no learning, no remembered servers). These tests are about the adapter, not the limit, and the limit tests reset it themselves.
- Every test that is not about time uses a 30-second limit (`ENOUGH`). The late-answer test keeps its point: the server waits 8 s against a 3 s limit, and the next page is asked as usual.
- The failing assertion now names the read flag, the code, the reason, incomplete and the item count. If it ever fails again, the run says why.

## Proof
- `mvn -Pdev-build -o -pl securedoc-api test -Dtest=VisionModelAdapterTest`, five runs in a row: 11/11 each time.
- With a throwaway PostgreSQL (`lv-a-flaky-pg`, removed afterwards), in alphabetical order so the application test runs first in the same JVM:
  - `-Dtest=CaseFieldsAppPostgresTest,VisionModelAdapterTest,AiServerRequestLimitTest,AiServerLearnedLimitTest,WorkersThatGrowTest -Dsurefire.runOrder=alphabetical`: 34 tests, 0 failed.
- **Not reproduced:** the old test, run after `CaseFieldsAppPostgresTest` in the same way, also passed (20/20). So the leftover learning state alone does not break it. The likeliest single cause is load against the 5-second limit. The change removes both dependencies. I could not show the original failure on demand.
- Map 04 cites a line in this test file; moved (`VisionModelAdapterTest.java:110`). check-refs: 0 broken.

Other stub-server AI tests (the text connector's) have the same shape, with a 5-second limit and no reset. They have not been seen failing. Same fix if they ever do.

No other product's name or behaviour in code.
