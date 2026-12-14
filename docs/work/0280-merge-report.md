# 0280: the merge into `next`

Date: 2026-12-07. Queue B. Not from a task file. The owner gave the word in session ("merge 0280 into next tonight, full tests and one proof round, ready for my 12:00 test"), as the design chat's 20:20 night plan (1) set out.

Outcome: **done**. The merge was made on `merge/0280`, and `next` moves to it with a merge commit (no force) after the proof below.

## What went in

| Task | Branch | Commit |
|---|---|---|
| 0280 (Review flow by entry point, Done card, back link, D1-D3, no Undo) | `feature/0280-owner-test-defects` | `d01a703f` |

It was based on `next` `930977ea`, so there were no conflicts. It changes only the frontend, plus map 13a and its report. The maps check (`check-refs.py`) found 0 broken references.

## Proof (on `merge/0280` `8e6b3e9d`)

- **Backend:** `mvn -B -o -Pdev-build clean verify` passed with 0 failed: domain 204, application 1126, scan bridge 149, infrastructure 420 (108 skipped), API 1365 (181 skipped).
- **Frontend** (`npm ci`, then each suite with `LV_E2E_PORT_BASE=15275`): 0 failed in every suite.

  | Suite | Tests |
  |---|---|
  | auth | 19 |
  | vocabulary | 317 |
  | ui-framework | 8 |
  | oidc-signin | 263 |
  | tablet | 110 |
  | a11y | 528 |

  a11y has 18 more tests than round 10 had: 0280's new screen tests.
- **Proof round:** `owner-run.mjs --sets v6d,v6,v6e --reading python --fresh-db`, round `20261208-020656`. The AI settings are the ones the main checkout uses.

  | Set | Leaks | Must-not covered | Values missed | Review (before review) |
  |---|---|---|---|---|
  | v6d | 0 | 0 of 440 | 0 of 207 | 1 of 30 |
  | v6 | 0 | 0 of 443 | 0 of 211 | 2 of 30 |
  | v6e | 0 | 0 of 449 | 0 of 198 | 2 of 30 |

  As proposed: 0 leaks and 0 must-not values covered on all three sets, and every value covered. The case-field traps behaved as expected: each was held or passed as its key says. Review is 5 of 90, the same as round 10.
- **Leak traps:** `run-leak-traps.mjs` gave `LEAK_TRAPS held=14 of 14 kept=0 failed=0`.

No other product's name or behaviour in code.
