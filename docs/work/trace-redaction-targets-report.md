# The cover list in the development trace: report

Queue A, 14 Dec 2026. Design chat 11:48 (B's 11:46 proposal): "trace-only `redaction.targets` section per page when page tracing is on (kind, box, kept digits count, source step; no value written; test builds only)". Branch `feature/trace-redaction-targets`, on `merge/w10-a6-A` (`09c5100c`), for the run after a6.

## Why

In round 20261214-155145, two wrong covers (the NV disclosure's authorization code, the ACH card expiry) had no finding and no box in the page trace. The covers that hit them were added by the redaction step (turned-line or same-page copies), which the trace did not record, and the round does not keep the finished file's cover list.

## The change

`DocumentRedactionService` builds the cover list in three named steps, the same as before: the findings' covers, then the turned-line copies, then the same-page copies. After that, `traceTargets` records one `redaction.targets` entry per cover on its page, at BEFORE_REVIEW and at FINAL:
- moment;
- kind (for a finding's cover);
- box;
- kept digits (0 or 4);
- step (`finding:<detector>`, `turnedLineCopy`, `samePageCopy`).

No value is written. With page tracing off (production), nothing is recorded. The covers themselves are unchanged.

## Tests

- New `TraceRedactionTargetsTest` (application, 2): each cover with its step and kind, no value; tracing off records nothing.
- Targeted: `*Redaction*`, `Task0395*`, `Task0328*` and `DebugTrace*` across the modules (`mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=*Redaction*,Task0395*,Task0328*,TraceRedactionTargetsTest,DebugTrace*"`), 0 failures.
- The full suite runs on GitHub CI: B's GPU run is on (STANDING-RULES §5).

## Docs

Map `docs/architecture/maps/01-detection/05-redaction.md`.

No other product's name or behaviour in code.
