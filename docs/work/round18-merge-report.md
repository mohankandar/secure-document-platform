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
- **GPU proof** (13 Dec, round `20261213-194953`, jar `1bc97df2`, manager's re-read ON, python reading; the manager-OFF passes were dropped by the design chat at 15:14). Scorecards: `test-tools/owner-run/results/20261213-194953-*`.

| Set | Leaks (before / as proposed) | Wrong covers | Covered | Review system / true | Stopped | First check alone: Review | With the manager: Review (caught, cases alone) |
|---|---|---|---|---|---|---|---|
| v6d | 0 / 0 | 0 / 0 of 440 | 182 of 207 / 207 | 3 / 0 of 30 | 0 | 1 | 3 (2, 2) |
| v6 | 0 / 0 | 0 / 0 of 443 | 197 of 211 / 211 | 2 / 0 of 30 | 0 | 1 | 2 (1, 1) |
| v6e | 0 / 0 | **0 / 1** of 449 | 163 of 198 / 198 | 4 / 0 of 30 | 0 | 1 | 4 (4, 3) |

  - Field-check traps as expected in every set.
  - Leak traps 14 (standard): 14 of 14 held.
  - Leak traps 15 (ts1w): **14 of 15 held, 1 kept**.
  - **The v6e wrong cover.** Case v6e-06, a Review case: the passport number in the machine-readable line was covered as a licence number by the manager's final check. It is 0 in the 10 earlier v6e runs. The design chat decided at 16:33 to test first: v6e-06 three times on each of the round 17 and round 18 jars, traced. 0343a is the round 18 change that touches what the final check reads.
  - **The kept trap.** `739991977873-03-voided-check` p1, the account number. The final check's vision read it, but the OCR words in its box carried stray characters, so it was decided LABEL_NOT_RECOGNISED, a reason the final check drops (`VisionFindings.decideModelBox`). In round 17 the same items were decided CHARACTERS_UNSURE and held. The code is unchanged between the two jars, so it is an existing leak path that today's reading exposed, not a round 18 change. A fixes it; never-again case NA-0034 (`feature/b-ts1w-batches` `fe2d40f2`) is its bar.
  - **v6e-06 test (13 Dec 16:4x to 18:09).** On the round 17 jar, 3 runs (214214, 214757, 215328) gave 0 wrong covers each. On the round 18 jar, 3 runs (214515, 215040, 215616) gave 1 each. The traces show the same vision items on both jars, but round 18's box on the machine-readable line is wider (0.28 against 0.191), which leads to a DRIVERS_LICENSE_NUMBER proposal. The design chat (17:08) put the fix with A as **0366** (`feature/0366-zone-row-guard` `8a393a1e`, the final check's guard), and 0343a stays. On round 18 + 0366, 3 runs (230228, 230504, 230725): **0 wrong covers and 0 leaks in each**, and the photo-ID date of birth was still proposed and covered in all 3. Bar met.
  - **The merge is on hold** only until tonight's overnight ts1w 60 on round 18. The kept trap goes to A as **0365**, with NA-0034 as its bar.

No other product's name or behaviour in code.
