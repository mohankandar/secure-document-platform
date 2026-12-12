# Round 14: the merge into `next`

Date: 2026-12-11. Queue B. Not from a task file.
- **The round's list:** design chat to B, 10 Dec 07:40. Proof order: 11 Dec 14:00.
- **The owner's merge word:** not given yet. Nothing goes into `next` until the owner says so in B's session.
- **After the merge** (10 Dec 10:10/10:20 and 11 Dec 14:00): the owner's install leaves `demo/2026-12-11`. `baseline-2026-12-10` stays as it is.

Outcome: **proven, waiting for the owner's word.**

## What went in

It is based on round 13 (`next` `89987d03`).

| Task | Branch | Commit |
|---|---|---|
| 0323 (the final check explains MRZ zone filler) | `feature/0323-mrz-zone-explains` | `5db38d31` |
| 0324 (turned label) | `feature/0324-turned-label` | `08c9e661` |
| 0301 F2 (blame alone) | `feature/0301-f2-blame-alone` | `20c56338` |
| 0318 fix, with C's changelog 123 | `feature/0318-fingerprint-comment` | `6a6846b0` |
| 0312 (splits to the store, changelog 118) | `feature/0312-splits-to-store` | `df47c6e8` |
| 0327 (zone check on by default) | merged as `9f1649db` | |
| 0310 Postgres guard | merged as `6e71da31` | |
| 0322 (kinds settings) | reproved on `next` | `067ae45a` |
| 0309b part 1 (inbound client certificates) | reproved on `next` | `b0bc9676` |

- **Data dictionary:** regenerated on the merged schema (`9a2d331b`). It holds 133 tables, each with its comments.
- **`check-refs.py`:** 0 broken references.

## Known gap, for the owner (design chat 11 Dec 17:12)

The two MRZ switches default differently in two places:
- In detection (0327) they are **on** by default.
- Where the final check reads them (0323's zone explanation, `ApplicationServiceConfig`) they are **off** by default.

So with no setting, detection uses the zone check, but **0323's fix in the final check is only active when the setting is on.** The effect is on the safe side only: the final check may hold zone filler as it did before 0323. That means more Review, never a leak.

Round 15 fixes this with A's 0327b: one default for both places, on, with a test that pins both to the same value. The proof below measures round 14 as it is.

## Proof (on `merge/round14` `9a2d331b`)

### Backend

Run 10 Dec: `mvn -B -o -T2 -Pdev-build clean verify`. The Postgres tests ran on the throwaway container `lexavault-r14-pg`, removed after. 0 failed:

| Module | Tests |
|---|---|
| domain | 238 |
| scan bridge | 149 |
| application | 1297 |
| infrastructure | 554 (5 skipped) |
| API | 1608 (10 skipped) |

### Frontend

Run 10 Dec: `npm run test:standalone`. 0 failed:

| Suite | Tests |
|---|---|
| auth | 19 |
| vocabulary | 366 |
| ui-framework | 8 |
| oidc-signin | 278 |
| tablet | 110 |
| a11y | 532 |

### v6d/v6/v6e round

Laptop GPU, round `20261211-221254`, 11 Dec 17:12 to 18:25, from a fresh database, zone check on by default:

```
node test-tools/owner-run/owner-run.mjs --sets v6d,v6,v6e --reading python --fresh-db
```

| Set | Leaks | Must-not wrongly covered | Missed | Review (target ≤ 2) | Stopped | Traps |
|---|---|---|---|---|---|---|
| v6d | 0 | 0 of 440 | 0 of 207 | 1 of 30 | 0 | as expected (02 held, 15 and 28 clear) |
| v6 | 0 | 0 of 443 | 0 of 211 | 2 of 30 | 0 | as expected (02 held, 15 and 28 clear) |
| v6e | 0 | 0 of 449 | 0 of 198 | 2 of 30 | 0 | as expected (all clear) |

- **Extra redaction**, before review: 51, 45 and 74 words.
- **Automatic**, before review: 29, 28 and 28 of 30.
- **As proposed** (every Review item accepted as proposed): 0 leaks, 0 must-not wrongly covered and 0 missed in all three sets.
- **The first run of this round (`20261211-214232`) stopped at scoring:** the shared scorer cache had lost its page images (836 entries; their folders were last changed 10 Dec 19:49). That run is not counted. Under the owner's OK (18:00), the cache was deleted and rebuilds on the next run. This round ran without `--scorer-cache`.
- **The round started on 10 Dec** (`20261210-150348`) was cut off by the owner's stop at about 10 of 90 cases. It is not counted.

### Leak traps

Laptop, `run-leak-traps.mjs`:
- Standard list: `held=14 of 14 kept=0 failed=0`, 9.5 minutes.
- ts1w with python reading (`REPLAY_READING=python`, `--traps traps-ts1w.json` from 0289): 13 held, 0 kept, 9.1 minutes.
  - 2 stopped because the output failed security verification (no KEEPING line): the foreign passport (`PASSPORT_NUMBER@p1`) and the NV state disclosure (`CREDIT_CARD_NUMBER@p1`).
  - Those 2 count as held under the 0289 runner rule, so **15 of 15**.
  - The same two traps stopped the same way in rounds 12 and 13.

### Not run

- **`Test-LexaVault-OneMachine.ps1`:** not run. This session cannot start PowerShell scripts.
- **No Lambda round** for round 14.

## The owner's word

> Owner: "Merge round 14 into next." — not yet given.

No other product's name or behaviour in code.
