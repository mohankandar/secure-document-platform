# Round 16: the merge into `next`

Date: 2026-12-12. Queue B. Not from a task file.
- **The round's list:** the design chat, 12 Dec 08:16: 0327b, 0334 and 0335.
- **The owner's merge word:** "Merge round 16" (12 Dec, about 10:12), and on B's question: after the proof.

Outcome: **proof done; merged into `next` on the owner's word.**

| What | Result |
|---|---|
| Leaks | 0 |
| Must-not wrongly covered | 0 |
| Missed | 0 |
| Leak traps | 14/14 and 15/15 held |
| Backend | green |
| Frontend | green, except one occasional tablet timeout that `next` already has |
| Review | **over the target**: 3, 5 and 6 of 30, all from the final check's vision model |

## What went in

It is based on round 15 (`next` `30a6178a`).

| Task | Branch | Commit | Reproved on `next` `30a6178a` |
|---|---|---|---|
| 0334 (the kinds list on by default, so a new entity gets the owner's list) | `feature/0334-owner-kinds-by-default` | `068e85bd` | by C, full verify green |
| 0327b (one MRZ default for both readers) | `feature/0327b-mrz-defaults-one-place` | `47bed17a` | by A, full verify green |
| 0335 (the Review shortcuts test waits for the current finding) | `feature/0335-review-key-race` | `f4f5e5c5` | by C, `test:standalone` green, a11y 532/532 |

**Merge details:**
- **0334:** clean.
- **0327b:** clean. Git combined `OperationsLogLines` by itself, and the result was checked by hand: it keeps 0334's kinds-list default (`KindsList.ON_UNLESS_SET`) and 0327b's MRZ setting (`MrzCheckSetting.KEY` / `DEFAULT`). It also combined `ApplicationServiceConfig` and map `01-rules` by itself.
- **0335:** clean. It changes only the test file `e2e-a11y/shortcuts.spec.ts`, map `13a` and its report.
- **0335 has no change to the Review screen, by design.** Its report finds the cause in the test, and the screen fix C tried did not help.
  - One behaviour is left for the design chat: a key pressed while a decision is saving does nothing. That would be a new screen task.
- **The data dictionary is unchanged**, because no round 16 branch changes the schema.

**Round 15's known gap is closed:** with 0327b in, the MRZ zone check has one default for both readers. It is on.

## Proof (on `merge/round16` `30007a0e`)

- **Backend:** `mvn -Pdev-build verify` on a throwaway Postgres: **BUILD SUCCESS, 0 failures**. The run took 20 minutes.

  | Module | Tests | Skipped |
  |---|---|---|
  | Domain | 238 | |
  | Scan bridge | 149 | |
  | Application | 1343 | |
  | Infrastructure | 566 | 6 |
  | API | 1645 | 11 |

- **Frontend:** `LV_E2E_PORT_BASE=15275`, each suite on its own:

  | Suite | Result |
  |---|---|
  | `test:auth` | 19 passed |
  | `test:vocabulary` | 368 passed |
  | `test:ui-framework` | 8 passed |
  | `test:oidc-signin` | 279 passed |
  | `test:tablet` | 109 passed, 1 failed |
  | `test:a11y` | **532 passed** (the shortcuts test that failed in round 15 now passes) |

  **The tablet failure:** `e2e-tablet/tablet.spec.ts:651` ("Waiting for you (Supervisor)", ipad-1024x768) timed out on a visibility check.
  - Rerun alone three times over (15 runs): 1 failed.
  - **The same rerun on round 15's checkout (`next` `30a6178a`):** also 1 of 15 failed.
  - No round 16 branch touches that screen.
  - So it is an **occasional fault already on `next`**, seen with the CPU loaded (the proof round ran beside it). It needs a fix by the tablet screen's owner. Round 16 does not change it.
- **v6d/v6/v6e round:** on the laptop GPU from a fresh database, round `20261212-143210`, 12 Dec 09:32 to about 10:58. The CPU was shared with the frontend suites and C's verifies.

  ```
  node test-tools/owner-run/owner-run.mjs --sets v6d,v6,v6e --reading python --fresh-db
  ```

  | Set | Leaks | Must-not wrongly covered | Missed | Review (target ≤ 2) | Stopped | Traps |
  |---|---|---|---|---|---|---|
  | v6d | 0 | 0 of 440 | 0 of 207 | **3 of 30** | 0 | as expected (02 held, 15 and 28 clear) |
  | v6 | 0 | 0 of 443 | 0 of 211 | **5 of 30** | 0 | as expected (02 held, 15 and 28 clear) |
  | v6e | 0 | 0 of 449 | 0 of 198 | **6 of 30** | 0 | as expected (all clear) |

  - **Extra redaction**, before review: 49, 41 and 52 words.
  - **Automatic**, before review: 27, 25 and 24 of 30.
  - **As proposed** (every Review item accepted as proposed): 0 leaks, 0 must-not wrongly covered and 0 missed in all three sets.

  **Review is still over the target.** Round 15 sent 3, 5 and 3 cases to Review; round 16 sends 3, 5 and 6.
  - **v6d and v6:** the same cases as in round 15, for the same reasons. Every one is a final-check vision item:
    - v6d: READ_IN_PART in 16, CHARACTERS_UNSURE in 23.
    - v6: CHARACTERS_UNSURE in 23, ITEMS_NOT_PLACED in 06, READ_IN_PART in 09, BOX_WORDS_NOT_KIND in 26.
  - **v6e:** 3 more cases than round 15, again all final-check vision items, one each:
    - CHARACTERS_UNSURE in 05, 06 and 26;
    - READ_IN_PART in 20;
    - SHAPE_NOT_VALID in 16.
  - None of these is a passport page, which is where 0327b's MRZ default works. 0334 changes which kinds are on for a new entity, not this round's entity, whose kinds the round sets itself.
  - So this reads as the same vision-model variance as round 15, not a round 16 change. It is on the safe side: a person is asked, nothing leaks. The figure is shown as measured.
- **Leak traps:** on the laptop, `run-leak-traps.mjs`, 12 Dec 10:58 to 11:16.
  - **Standard list:** `held=14 of 14 kept=0 failed=0`, 10.0 minutes.
  - **ts1w with python reading** (`REPLAY_READING=python`, `--traps traps-ts1w.json`): `held=15 of 15 kept=0 failed=0`, 10.3 minutes.
    - 2 of the 15 were stopped by the security verification: the foreign passport and the NV state disclosure. They count as held, as in rounds 12 to 15.

### Not run

- **`Test-LexaVault-OneMachine.ps1`:** not run.

## The owner's word

> Owner, 12 Dec: "Merge round 16", after the proof. B fast-forwards `next` once the proof is in.

No other product's name or behaviour in code.
