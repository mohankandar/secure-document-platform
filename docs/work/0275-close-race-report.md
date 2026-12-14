# 0275 follow-up: the Windows service waited for ever on an app already closing (report)

**Found by:** PR #81's own CI run on next `1d773f7c` (ci 49229680650). `WindowsServiceTest.anAppThatEndsByItselfEndsTheProcessWithAFailureSoWindowsRestartsIt` had the start call still alive after 10 s. Branch `fix/0275-service-close-race`, from next `1d773f7c`.

## Cause

`WindowsService.runUntilStopped` notices that the app ended by itself in two ways: a `ContextClosedEvent` listener, or `!context.isActive()` when it starts.

Spring's `doClose` runs in this order:
1. it sets *closed*;
2. it publishes `ContextClosedEvent`;
3. it destroys the beans;
4. only then does it clear *active*.

A listener added between steps 2 and 4 is never called, and `isActive()` still answers true. The start call then waited for ever: the process never ended, and Windows never restarted the app.

## Change

`api/WindowsService.java`:
- `!context.isActive() || context.isClosed()` counts as ended by itself.
- The start call closes the context only when it is active and not already closed. Otherwise a second `close()` would wait on the closing thread's monitor.

## Proof

| Command | Result |
|---|---|
| `mvn -o -B -q -T1 -Pdev-build -pl securedoc-api -am test -Dtest=WindowsServiceTest` | 8/8 |
| The same on the old `WindowsService` | **1 of 8 fails**: the new test, which waited out its 5 s |

New test `aContextAlreadyClosingByItselfEndsTheWaitAtOnce`. It closes a context whose bean's destroy waits, so the context is held mid-close (closed and still active). The start call must end at once, as "ended by itself".

Not run yet: the full verify (after about 02:30) and CI.

Map: `09-platform-setup.md` F1 step 5 (service mode). The map line went in a second commit: the first one's map edit failed, and nothing is force-pushed.

No other product's name or behaviour in code.
