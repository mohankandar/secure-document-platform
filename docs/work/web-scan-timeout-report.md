# web-scan timeout 45 → 60 min (session C, 14 Dec 2026)

Asked by: the design chat, 19:27 ("raise web-scan's timeout from 45 to 60 min in ci.yml, one line, on a fix branch with its own CI").

## Why

The `web-scan` job (task 0051, ZAP baseline and API scans) now takes 42-45 minutes. It was cancelled at the 45-minute limit
twice on 14 Dec: on `fix/card-row-date-number` (49372269110) and on a14 `328d2be8` (49418961454, 45m17s, in the ZAP step).
Every other job in those runs was green.

## What changed

- `.github/workflows/ci.yml`: the `web-scan` job's `timeout-minutes` is 60 (was 45), with a one-line comment saying why.
- Map `docs/architecture/maps/14-build-ci-tools.md`: the web-scan entry names the 60-minute limit.

Nothing else: no code, no test, no other job.

## Proof

| What | Result |
|---|---|
| The branch's own CI (`gh workflow run ci.yml --ref fix/web-scan-timeout`) | see QUEUE-C (run id posted there) |

No Maven run: the change is to the workflow file only, and its proof is the CI run itself.

No other product's name or behaviour in code.
