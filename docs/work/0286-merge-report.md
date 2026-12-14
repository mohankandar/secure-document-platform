# 0286: the merge into `next`

Date: 2026-12-08. Queue B. Not from a task file. The owner gave the word in B's session ("merge 0286 into next, full tests and one proof round, ready for my 19:00 test"), as the design chat's 09:48 plan set out.

Outcome: **done**. The merge was made on `merge/0286`. After the proof below, `next` moves to it with a merge commit (no force).

## What went in

| Task | Branch | Commit |
|---|---|---|
| 0286 (field check on another open case said once, Use printed value not offered, Keep pre-picked; Review tab badge counts cases; one message at a case's end, no Done card from the Review tab) | `feature/0286-field-check-other-case` | `3150e159` |

It was based on `next` `c0aab292`, so there were no conflicts. It changes only the frontend, plus map 13a and its report. The maps check (`check-refs.py`) found 0 broken references.

## Proof (on `merge/0286` `c6e83b15`)

- **Backend:** `mvn -B -o -Pdev-build clean verify` passed with 0 failed: domain 204, application 1126, scan bridge 149, infrastructure 420, API 1365.
- **Frontend** (`npm ci`, then each suite with `LV_E2E_PORT_BASE=15275`): 0 failed in every suite.

  | Suite | Tests |
  |---|---|
  | auth | 19 |
  | vocabulary | 319 |
  | ui-framework | 8 |
  | oidc-signin | 263 |
  | tablet | 110 |
  | a11y | 532 |

  vocabulary has 2 more tests than the 0280 merge, and a11y has 4 more: 0286's new tests.
- **Proof round:** `owner-run.mjs --sets v6d,v6,v6e --reading python --fresh-db`, round `20261208-173447`. The AI settings are the ones the main checkout uses.

  | Set | Leaks | Must-not covered | Values missed | Review (before review) |
  |---|---|---|---|---|
  | v6d | 0 | 0 of 440 | 0 of 207 | 2 of 30 |
  | v6 | 0 | 0 of 443 | 0 of 211 | 1 of 30 |
  | v6e | 0 | 0 of 449 | 0 of 198 | 2 of 30 |

  As proposed: 0 leaks and 0 must-not values covered on all three sets, and every value covered. The case-field traps behaved as expected: each was held or passed as its key says. Review is 5 of 90, the same as the 0280 merge.
- **Leak traps:** `run-leak-traps.mjs` gave `LEAK_TRAPS held=14 of 14 kept=0 failed=0`.

No other product's name or behaviour in code.
