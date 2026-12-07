# Round 10: the merge of round 10 and the overnight work into `next`

Date: 2026-12-07. Queue B. Not from a task file: the owner's word in session ("merge round 10 and the overnight work into next, design chat 07:15 order") and the design chat's orders of 07:15 and 07:30.
Outcome: **done**. Merged on `merge/round10`; `next` moves to it (no force) after the proof below.

## What went in

In the 07:15 order, each from `next` `1a03eca6`:

| Task | Branch | Commit |
|---|---|---|
| 0263 parts 1-2, 0264, 0269 (the 0269 → 0268 chain's base) | `feature/0263-reading-service-up`, `feature/0264-readers-agree`, `feature/0269-field-check-panel` | `af2eca1e`, `3abc5616`, `c9e8b5be` |
| 0269a (on 0264) | `feature/0269a-either-reader-matches` | `a104941d` |
| 0270 (no standard fallback under the Python reading) | `feature/0270-python-reader-only` | `55c4ea5a` |
| 0271 | `feature/0271-support-per-entity` | `fa0aa880` |
| 0272 | `feature/0272-local-entity-picker` | `5bf1fec0` |
| 0273 | `feature/0273-cluster-small-fixes` | `ae281a10` |
| 0274 | `feature/0274-watched-folder-per-entity` | `70b6ff2e` |
| 0275 | `feature/0275-graceful-stop` | `4039acc8` |
| 0276 (read rights approved 07:15) | `feature/0276-schema-compat` | `50bcf360` |
| 0277 | `feature/0277-ui-runtime-config` | `807ee3ce` |
| 0265 | `feature/0265-held-box-cut` | `9a3f7ed1` |
| 0266 (its switch off) | `feature/0266-image-cleanup` | `c1d2ad5b` |
| 0268 (name comparison off, design chat 07:30) | `feature/0268-case-fields` | `0e44aa2b` |
| 0279 (design chat 07:30, after A's proof) | `feature/0279-label-column-span` | `8808d046` |

Not in: 0278 (moved to C, design chat 08:30).

## What the merge itself changed

- `ReadingScope`: 0263 part 2 and 0264 each added `fellBack()`. They are now one method (flag and count). Since 0270 nothing in product code calls it, because the Python reading no longer falls back.
- `Task0218ReadingServiceTest`: 0264's fallback test is replaced by one for 0270's rule. A page the service does not read throws `READING_SERVICE_UNAVAILABLE`; it is neither told to the field check nor counted. A served page counts once as python.
- STARTUP_SETTINGS line (`OperationsLogLines`): every branch's settings are kept, before the reading switches. Three tests (0274, 0275, 0276) checked their setting with `endsWith`. **I changed them to `contains`**, because the line no longer ends with their setting; the values they check are the same.
- `CaseFieldCheckService`/`CaseFieldCheckConfig`: 0268 and 0269a are joined. Both readers and the either-reader rule are kept, the name switch is added (`securedoc.casefields.name-comparison`, default off), and so is 0268's look-up for missing fields. 0268's test helper got 0264's new `readersAgree` argument (`null`).
- Maps: line numbers remapped. REGISTER: 0265's entry is now **LV-321**, because 0263 holds LV-320. `check-refs.py`: 0 broken.

## Proof (on `474f76e4`)

- `mvn -B -o -Pdev-build clean verify`, 0 failed: domain 204, application 1126, scan bridge 149, infrastructure 420 (108 skipped), API 1365 (181 skipped).
- Postgres tests (`-pl securedoc-api -am test -Dtest='*PostgresTest'`, throwaway container): infrastructure 105, API 175, 0 failed (also on `504bdc37` before 0279).
- Frontend on `504bdc37` (0279 is backend only): auth 19, vocabulary 317, ui-framework 8, oidc-signin 263, tablet 110, a11y 510, 0 failed.
- **Proof round** `owner-run.mjs --sets v6d,v6,v6e --reading python --fresh-db` (round `20261207-142210`):

| Set | Leaks | Must-not covered | Values missed | Review (before review) |
|---|---|---|---|---|
| v6d | 0 | 0 of 440 | 0 of 207 | 2 of 30 |
| v6 | 0 | 0 of 443 | 0 of 211 | 1 of 30 |
| v6e | 0 | 0 of 449 | 0 of 198 | 2 of 30 |

  As proposed: leaks 0 and must-not 0 on all three; every value covered. The case-field traps behaved as expected (held or clear).
- **Leak traps:** `LEAK_TRAPS held=14 of 14 kept=0 failed=0`.

No other product's name or behaviour in code.
