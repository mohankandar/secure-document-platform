# 0263 CI flake: diagnosis in the test (no product change)

**What happened.** CI run 49245487097 (Linux, C, 14 Dec 03:44): in `Task0263ReadingServiceDownTest.aServiceThatStopsMidRunIsDownAtItsFirstRefusedPage`, the page read after the fake reading service was closed came back with a reading. The test expects it to be refused. 565 other infrastructure tests passed.

**Not reproduced.** The test's 7 methods as a scratch `@RepeatedTest(400)`, 2800 runs on Windows: 0 failures (the scratch class was deleted).

**Two possible causes** (C's look, 04:04): the JDK HTTP client reused a connection despite `Connection: close`, or another process on the runner took the freed port.

**Change (test only).**
- `stopService()` now waits for the fake service's loop to end.
- Right after the close, the test checks that a plain connect to the port is refused. Each check has its own message, so a recurrence says which cause it was:
  - the connect is refused but the read still succeeds: the client reused a connection;
  - the connect succeeds: something else listens on the port.

**Tests.** `mvn -o -q -Pdev-build -pl securedoc-infrastructure -am test "-Dtest=Task0263ReadingServiceDownTest,Task0270*"`: 7 + 4, 0 failures.

**Map.** No map line names this test's internals; no map change.

No other product's name or behaviour in code.
