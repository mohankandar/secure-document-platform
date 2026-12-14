# Round 17: the merge into `next`

Date: 2026-12-13. Queue B. Not from a task file.
- **The round's list:** the design chat, 12 Dec 19:12: C1/C2, 0339, 0338 (the owner said yes, 12 Dec 11:55), and 0331's test tools.
- **The owner's merge word:** "Merge round 17" (13 Dec, about 10:50).

Outcome: **proof done; merged into `next` on the owner's word.**

| What | Manager's vision ON (the merge column) | OFF (test run, beside it) |
|---|---|---|
| Leaks, v6d/v6/v6e | 0 / 0 / 0 | 0 / 0 / 1 (the v6e-16 card number) |
| Must-not wrongly covered, v6d/v6/v6e | 0 / 0 / 0 | 0 / 0 / 0 |
| Review, v6d/v6/v6e (target ≤ 2) | **3 / 5 / 6**, as in round 16 | 1 / 1 / 1 |
| ts1w before review: leaks, wrong covers | 0, 0 | 0, 0 |
| ts1w as proposed: leaks, wrong covers | 28, 102 | 29, 102 |
| ts1w Review / stopped | 47 / 13 of 60 | 48 / 12 of 60 |
| Leak traps | 14/14 and 15/15 held | |
| Backend | green (C's full verify on the identical tree) | |
| Frontend | not changed in this round | |

## What went in

It is based on round 16 (`next` `83e33d78`).

| Task | Branch | Commit | Tests |
|---|---|---|---|
| C1/C2 (the reading service must run the proven engine; its Java side moved to `ocr/readingservice`) | `feature/c1-reading-engine-check` | `b0bef9e8` | reproved by C on `next` `30a6178a` |
| 0338 (test-only switch: the manager's vision kept off the finished file, only under a licence for tests) | `feature/0338-final-check-vision-off-for-tests` | `5f52f5e9` | A's targeted tests (12 Dec 11:35); in C's full verify below |
| 0331 test tools (review measures, the standard result block, `--final-check-vision`, kind-groups in qualify) | `feature/0331-review-measure` | `a608f5a9` | `node --test` owner-run, qualify, never-again: 103 pass |
| 0339 (role configs: the configuration split by role; brought up to date with the three above by C) | `feature/0339-role-configs` | `86fdb57f` | C's full verify on `8349ed96`, 0 failures |

**Merge order and details** (`merge/round17`):
1. C1/C2 → `86666137`: clean.
2. 0338 → `7ff837b9`: clean. Git combined `ApplicationServiceConfig`, `OperationsLogLines` and its test by itself.
3. 0331 tools → `673314c1`: clean (test tools and docs only).
4. 0339 → `259959bd`: clean.
   - Before C's update, 0339 conflicted with the first three in 3 files: `ApplicationServiceConfig` (C1's engine check sat in the code 0339 moved to `ReadersConfig`), `OperationsLogLines` (0338's `finalCheckVision` start-up word) and map `01-detection/04-ocr-vision.md`.
   - C merged the three into 0339 (merges, no rewrite) and resolved them there, so the round's last merge is clean.
- **The tree of `259959bd` is identical to C's `86fdb57f`** (`git diff` empty), so C's full verify ran on exactly this code.
- **The data dictionary is unchanged.**
- **No file under `frontend/` changes** in this round.

## Proof (on `merge/round17` `259959bd`)

- **Backend:** C's `mvn -Pdev-build verify` on `86fdb57f` (the same tree), 12 Dec 19:22-19:42, own throwaway Postgres: **BUILD SUCCESS, 0 failures**.

  | Module | Tests | Skipped |
  |---|---|---|
  | Domain | 238 | |
  | Application | 1344 | |
  | Scan bridge | 149 | |
  | Infrastructure | 566 | 6 |
  | API | 1659 | 11 |

  B built the merge itself: `cd backend; mvn -q -Pdev-build -DskipTests package`, exit 0.
- **Data dictionary:** `bash scripts/Update-LexaVault-DataDictionary.sh`, exit 0: 135 tables, every table and column has a comment, no change to `docs/data`.
- **Frontend:** not run. The round changes no frontend file, and the owner's rule is one frontend run, only when the frontend changes. Round 16's run on the same frontend stands.
- **v6d/v6/v6e:** on the laptop GPU from a fresh database each, python reading; the CPU was shared with C's verify (02:51-03:12).

  ```
  node test-tools/owner-run/owner-run.mjs --sets v6d,v6,v6e --reading python --fresh-db --final-check-vision on|off
  ```

  - **ON** (`20261213-070021`, 13 Dec 02:00-03:21):

    | Set | Leaks (before review / as proposed) | Must-not wrongly covered | Review system / true | Stopped | Sent by the manager alone |
    |---|---|---|---|---|---|
    | v6d | 0 / 0 | 0 of 440 | 3 / 0 | 0 | 2 |
    | v6 | 0 / 0 | 0 of 443 | 5 / 0 | 0 | 4 |
    | v6e | 0 / 0 | 0 of 449 | 6 / 0 | 0 | 5 |

  - **OFF** (`20261213-082159`, 03:21-04:31; STARTUP_SETTINGS `finalCheckVision=off-for-tests`): Review 1 / 1 / 1, wrong covers 0, stopped 0. One leak: v6e-16, card number on `04-card-auth` p1, the same value as in 0338's OFF round on 12 Dec. The clerk and assistants' three Review cases are the same as there: v6d-02 and v6-02 (the field-check traps) and v6e-09 (card).
  - **Review is over the target with the manager's vision on**, as in round 16. B's 0338 comparison (12 Dec) found 1 real value among the manager's 9 vision holds; the design chat's plan (12 Dec 15:46) is "Flagged items" as the manager's first vision mode.
- **ts1w** (`--set ts1w`, same command):
  - **ON** (`20261213-093146`, 04:31-06:47): before review 0 leaks, 0 wrong covers; Review 47 / 0 of 60, stopped 13 (LV-RED-005, a second copy in the text); as proposed 28 leaks, 102 wrong covers of 2,312; the manager's vision held 44 items and sent no case to Review alone.
  - **OFF** (`20261213-114746`, 06:47-09:05): before review 0 and 0; Review 48 / 0, stopped 12; as proposed 29 leaks, 102 wrong covers.
  - ts1w stays the hard set, decided by the first check (design chat 13 Dec 07:35: A's tuning list).
- **Leak traps:** `REPLAY_READING=python node test-tools/leak-traps/run-leak-traps.mjs --run r17-traps14` → **14 of 14 held**, 9.6 min; `... --run r17-traps15 --traps test-tools/leak-traps/traps-ts1w.json` → **15 of 15 held**, 8.3 min (traps 6 and 13 held by verification stopping the case, counted held as before).
- Scorecards: `test-tools/owner-run/results/20261213-070021-*`, `-082159-*`, `-093146-*`, `-114746-*` (git-ignored, numbers only, made-up sets).

No other product's name or behaviour in code: this round adds none (the known `SdvDeliveryAdapter` exception is unchanged).
