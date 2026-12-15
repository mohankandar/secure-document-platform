# 0263 CI flake: cause and fix in the test (no product change)

**What happened.** CI run 49245487097 (Linux, C, 14 Dec 03:44): in `Task0263ReadingServiceDownTest.aServiceThatStopsMidRunIsDownAtItsFirstRefusedPage`, the page read after the fake reading service was closed came back with a reading. The test expects it to be refused. 565 other infrastructure tests passed.

**Not reproduced.** The test's 7 methods as a scratch `@RepeatedTest(400)`, 2800 runs on Windows: 0 failures (the scratch class was deleted).

**Cause, proved.** The flake came back in 2 of A's 6 CI runs at 04:30 (pkg/ID-1, 0395a), each on its own runner, so it is no other process. On Linux, the JDK's `ServerSocket.close()` only signals a thread blocked in `accept()`. The socket keeps listening until that thread leaves `accept`, so a connect right after the close can still be served by the fake service. A standalone check on Linux (JDK 21.0.12, a throwaway `maven:3.9-eclipse-temurin-21` container, `CloseRace.java`): a connect right after the close was answered in **35 of 3000** tries without waiting for the loop thread, and **0 of 3000** with `join`. Windows does not show it (2800 runs of the test, 0 failures). C's two candidates (04:04, a reused client connection or another process on the port) are ruled out by this.

**Change (test only).**
- `stopService()` now waits for the fake service's loop to end: **the fix**.
- Right after the close, the test checks that a plain connect to the port is refused. Each check has its own message, so a recurrence says which cause it was:
  - the connect is refused but the read still succeeds: the client reused a connection;
  - the connect succeeds: something else listens on the port.

**Tests.** `mvn -o -q -Pdev-build -pl securedoc-infrastructure -am test "-Dtest=Task0263ReadingServiceDownTest,Task0270*"`: 7 + 4, 0 failures.

**Map.** No map line names this test's internals; no map change.

No other product's name or behaviour in code.
