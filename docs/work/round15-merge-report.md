# Round 15: the merge into `next`

Date: 2026-12-11. Queue B. Not from a task file.
- **The round's list:** the design chat, 11 Dec 14:00: 0325, 0326, 0309b part 2, 0328, 0303 if C's branch takes `next`, and the 0289 and 0321 test tools.
- **The owner's merge word:** not given yet. Nothing goes into `next` until the owner says so in B's session.

Outcome: **proof done, waiting for the owner's word.**

| What | Result |
|---|---|
| Leaks | 0 |
| Must-not wrongly covered | 0 |
| Missed | 0 |
| Leak traps | 14/14 and 15/15 held |
| Backend | green |
| Frontend | 2 faults, both shown below: one timing flake, and one fault already on `next` |
| Review | **over the target**: 3, 5 and 3 of 30, all from the final check's vision model |

## What went in

It is based on round 14 (`next` `227f46b2`).

| Task | Branch | Commit | Reproved on `next` |
|---|---|---|---|
| 0326 (split routing reads markers on the original) | `feature/0326-route-from-original` | `0a7d2d06` | by C |
| 0309b part 2 (sender certificate store, changelog 122) | `feature/0309b2-sender-certificate-store` | `12e10310` | by C; dictionary regenerated here |
| 0325 (a date of birth takes its label only from its own place; switch off) | `feature/0325-dob-own-place` | `45667a99` | merged here |
| 0328 (turned-line copies covered before the burn; switch off) | `feature/0328-turned-line-reading` | `e54f6559` | merged here |
| 0289 (timeshare test set, ts1w traps, review split) | `feature/0289-timeshare-test-set` | `8bcc3202` | test tools only |
| 0321 (financial test set) | `feature/0321-financial-test-set` | `05b1fef5` | test tools only |
| 0303 (trial report) | `feature/0303-trial-report-build` | `de9a1839` | by C |

**Merge details:**
- **0325** (map 01-rules): both lines were kept. 0325's new line stays, and the MRZ line stays as on `next` (default on since 0327).
- **0328** (`ApplicationServiceConfig`, `DocumentRedactionService`): both kept. The redaction bean takes 0323's zone lines **and** 0328's turned-line copies; both `with...` setters are chained, and the two parameter lists are joined.
- **0289 and 0321** (map 14 rows): the newer text of each row.
- **The rest:** clean.
- **Data dictionary:** regenerated once on the merged schema by `scripts/Update-LexaVault-DataDictionary.sh`, on its own throwaway database. That covers 0309b part 2's changelog 122, which C could not regenerate (C's 20:03).
- **`check-refs.py`:** 0 broken references.

**Not in this round:**
- **0327b**, one MRZ default for both readers (A). It is not built yet, so round 14's known gap stays: 0323's zone explanation in the final check is active only when the setting is on. The effect is on the safe side only.

## Proof (on `merge/round15`)

- **Backend:** `mvn -Pdev-build clean verify` on a throwaway Postgres: **BUILD SUCCESS, 0 failures**.

  | Module | Tests | Skipped |
  |---|---|---|
  | Domain | 238 | |
  | Scan bridge | 149 | |
  | Application | 1343 | |
  | Infrastructure | 566 | 6 |
  | API | 1639 | 11 |

  The data dictionary was regenerated and committed (`2620a153`).
- **Frontend:** `LV_E2E_PORT_BASE=15275 npm run test:standalone`:

  | Suite | Result |
  |---|---|
  | `test:auth` | 19 passed |
  | `test:vocabulary` | 368 passed |
  | `test:ui-framework` | 8 passed |
  | `test:oidc-signin` | 278 passed, 1 failed |
  | `test:tablet` | 110 passed (run on its own, since the chain stops at a failure) |

  **The failure:** `review.spec.ts:673` (0258 U6, moving the yellow box). The box's position was read while the box was not on screen (`boundingBox()` gave null). The run shared the CPU with C's G16 speed run.
  - Rerun alone three times (`--repeat-each 3`): 3 passed.
  - No round 15 branch touches the review screen. Its frontend changes are admin integrations, sender certificates and trigger files only.
  - So this is a timing flake, not a round 15 regression. It is recorded here and not hidden.
- **Accessibility:** `LV_E2E_PORT_BASE=15275 npm run test:a11y`: **531 passed, 1 failed**.
  - **The failure:** `e2e-a11y/shortcuts.spec.ts:41` (Review shortcuts A2). After `v` keeps a finding, the next key `r` sometimes doesn't reach the next finding: the poll waits for `f2:confirm` and times out.
  - **Rerun alone:** 2 of 6 passed. The whole file three times over (12 Dec 00:20): 98 passed, 4 failed.
  - **The same test on round 14's checkout (`next` `227f46b2`):** also 2 of 6 passed. The test file is unchanged since 0258, and no round 15 branch touches the review screen.
  - **On a quiet machine** (12 Dec 03:55, after the 0311 load test): it still fails, 3 of 4 in light and 2 of 4 in dark. So load does not explain it.
  - It is a **fault already on `next`**, not a round 15 regression. In a full suite run it usually passes, because each worker runs it once. Round 14's proof passed it that way.
  - It should go to the 0258 review-screen owner as a separate fix. Round 15 does not change it.
- **v6d/v6/v6e round:** run on the laptop GPU from a fresh database, round `20261212-034123`, 11 Dec 22:43 to 23:59. CPU was shared with A's 0327b and C's 0334 full verifies.

  ```
  node test-tools/owner-run/owner-run.mjs --sets v6d,v6,v6e --reading python --fresh-db
  ```

  | Set | Leaks | Must-not wrongly covered | Missed | Review (target ≤ 2) | Stopped | Traps |
  |---|---|---|---|---|---|---|
  | v6d | 0 | 0 of 440 | 0 of 207 | **3 of 30** | 0 | as expected (02 held, 15 and 28 clear) |
  | v6 | 0 | 0 of 443 | 0 of 211 | **5 of 30** | 0 | as expected (02 held, 15 and 28 clear) |
  | v6e | 0 | 0 of 449 | 0 of 198 | **3 of 30** | 0 | as expected (all clear) |

  - **Extra redaction**, before review: 47, 41 and 64 words.
  - **Automatic**, before review: 27, 25 and 27 of 30.
  - **As proposed** (every Review item accepted as proposed): 0 leaks, 0 must-not wrongly covered and 0 missed in all three sets.

  **Review is over the target in all three sets.** Round 14 sent 1, 2 and 2 cases to Review; round 15 sends 3, 5 and 3. Apart from the field-check hold traps, every case that goes to Review goes because of the final check's vision model, one item each:

  | Set | Reason | Cases |
  |---|---|---|
  | v6d | READ_IN_PART | 16 |
  | v6d | CHARACTERS_UNSURE | 23 |
  | v6 | CHARACTERS_UNSURE | 23 (and one more item that sends no case alone) |
  | v6 | ITEMS_NOT_PLACED | 06 |
  | v6 | READ_IN_PART | 09 |
  | v6e | CHARACTERS_UNSURE | 06 |
  | v6e | SHAPE_NOT_VALID | 16 |

  - **What did not cause it:** no change in round 15 that is on by default touches the final check. 0325 and 0328 are behind switches that are off (checked: `securedoc.redaction.turned-line-copies.enabled:false`). 0326 changes split routing only. 0309b2 and 0303 are sender certificates and the trial report.
  - **READ_IN_PART** is the vision answer cut short, as found in C's G24 speed run. Its rate depends on the model's load and length of answer, not on this code.
  - **What could not be checked:** round 14's run folder no longer holds its app log, so the two runs' AI settings cannot be compared line by line.
  - **Where these errors fall:** every extra item sends a case to a person. None leaks, and none covers a must-not value.
  - **My reading:** model variance on a loaded machine, not a round 15 regression. It is shown here as measured, and the owner decides.
- **Leak traps:** on the laptop, `run-leak-traps.mjs`, 11 Dec 23:59 to 12 Dec 00:17.
  - **Standard list:** `held=14 of 14 kept=0 failed=0`, 9.0 minutes.
  - **ts1w with python reading** (`REPLAY_READING=python`, `--traps traps-ts1w.json`): `held=15 of 15 kept=0 failed=0`, 9.2 minutes.
    - 2 of the 15 were stopped by the security verification (the redacted copy's text still held the value): the foreign passport and the NV state disclosure. They count as held under the 0289 runner rule.
    - The same two traps stopped the same way in rounds 12, 13 and 14.

### Not run

- **`Test-LexaVault-OneMachine.ps1`:** not run. This session cannot start PowerShell scripts.
- **No Lambda round:** the box was terminated by the owner at 22:42.

## The owner's word

> Owner: "Merge round 15 into next." Not yet given.

No other product's name or behaviour in code.
