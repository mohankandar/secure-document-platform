# Round 18 merge report

Branch `merge/round18`, from `next` `831e6c64` (round 17). Prepared by B on the design chat's orders of 13 Dec 10:18, 12:17 and 12:18. It merges into `next` on the owner's word.

## What is in it

| Item | Branch / commit | Merge | Notes |
|---|---|---|---|
| 0345: work waiting with nobody taking it is shown to IT (LV-SYS-018) | `13b835ef` | `c2381c3f` | Map 11: C1's line and 0345's line both kept (added at the same place) |
| 0347: finished-job cleanup fast at volume | `0e25e0c0` | `11ecb7a2` | clean |
| 0344: card and routing numbers proven by their checksum in the vision's reading (switch, **off**) | port `0c257957`, count fix `d87b6a58`, C-review fix `6fcc6856` | `46478735`, `772207ac`, `82ef06eb` | Ported by A onto `next` (wiring in `roles/AssistantConfig`). The settings count test goes 13 → 14 (on purpose, said by A). |
| 0343a: the test mark stamped last under a test licence and checked (LV-RED-006) | port `36540d31` | `a79f485a` | Ported by A onto `next` (`roles/ManagerConfig`). LV code count set to **181** in both count tests (0345 and 0343a each add one code). |
| 0349: audit_records partial index for the daily counts (changelog 125) | `c38d4f5c` | `77759157` | Owner's yes 13 Dec 10:20; data dictionary +1 line (C's, already in) |
| Answer key: the card deposit date is a must-not (test tools and keys) | `f718ea51` | `db757639` | Report `key-card-deposit-date-report.md` |

Not in it: **0336** (the clerk). It waits for its proof, C's second look and A's port onto this branch. It joins as its own step.

## Proof

- **Backend:**
  - Full `mvn -Pdev-build verify` on `db757639`, own throwaway Postgres (`lexavault-r18-pg`): domain, application, scan bridge and infrastructure green; API 1 failure, from the 0344 port's settings count. A fixed it (`d87b6a58`).
  - Then `mvn -Pdev-build -pl securedoc-api -am verify` on `772207ac` and again on `82ef06eb` (after 0344's review fix): **BUILD SUCCESS, 0 failures**. Domain 238, application 1,356, infrastructure 573 (6 skipped), API 1,685 (11 skipped).
- **Package and data dictionary:** `mvn -q -Pdev-build -DskipTests clean package` exit 0; `scripts/Update-LexaVault-DataDictionary.sh` exit 0, no change (0349's line already in).
- **Frontend:** only `lvCodes.test.ts` changed (the count). `node --experimental-strip-types --test src/studio/lvCodes.test.ts`: 6 of 6. No other frontend change, so no full frontend run (owner rule).
- **GPU proof** (v6d/v6/v6e and ts1w, manager's re-read ON with OFF beside): not run yet. The GPU is A's for the ts1w/fs1w rounds. 0344 is off by default and 0343a changes only the test mark, so no detection result is expected to move. B runs the proof when the GPU is free, or the owner may merge on this proof alone.

No other product's name or behaviour in code.
