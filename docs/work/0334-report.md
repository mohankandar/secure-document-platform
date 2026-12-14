# 0334: the owner's list of kinds is the install default (report)

Asked by the design chat, 11 Dec 23:35 (R1/R17), after C's read-only check (QUEUE-C 22:44). Branch `feature/0334-owner-kinds-by-default`, from `next` `227f46b2`, for round 16.

## The gap

A new entity's kinds come from `RedactionCatalog.onByDefault()`:

- Switch `securedoc.detection.kinds-list.enabled` off: the `default` column of `domain/kinds/kinds.properties`.
- Switch on: the `suggested` column.

The switch defaulted to **off**, and no kit file set it. So a fresh install left **ITIN, DL/state ID, passport and bank account off** and **credit score on**, against the owner's 9 Dec decision. The `suggested` column is the owner's list (owner 9 Dec 16:14).

## What changed

- `KindsList.SWITCH` and `KindsList.ON_UNLESS_SET = "true"` (`backend/securedoc-domain/.../domain/kinds/KindsList.java`): **the one place the default is written**. Every reader uses it:
  - the three `@Value`s in `ApplicationServiceConfig`: the `kindsList` bean, the business admin service, and detection;
  - the STARTUP_SETTINGS line (`OperationsLogLines`, `kindsList=on/<version>` by default).
- So the switch is **on unless an install sets it off**, in code and not only in the kit. A fresh install's new entity gets exactly: SSN, ITIN, DOB, card number, CVV, bank account, DL/state ID, passport, national ID and PIN. Off: routing, EIN, credit score and card expiry. Phone, email, address and reference numbers are not in the kinds list and are never offered.
- `RedactionCatalog`'s static field still starts false in plain unit tests. The app always sets it once at startup from the switch (`kindsList` bean).

## The switch's other effects, now on by default

- **Nothing is locked.** Card number, CVV and PIN become the entity's own switches; every change is audited as a policy change. They start on.
- **Data-only kinds** of the list are offered and found by key (card expiry today, off at install).
- The rules read their kind facts from the list. Task 0317 proved the same answers in both switch positions.

## Not changed

- **Existing entities are not touched.** Changelog 121 (0322 Q2, `kept-at-upgrade`) stored each entity's then-effective settings, by design. The owner's own entity (bank account off) is a one-time audited admin change, which the design chat puts to the owner.
- No schema change, no migration and no new dependency.

## Answer keys (posted to B, MERGE-SLOT)

owner-run's entity is its stored policy, plus the set's `kindsOn`, minus the expected file's `kinds_off`. So:
- **Unchanged:** v6, v6b, v6c, v6d, v6e, v7x and v7x-off. real-v3/v4 differ only in credit score.
- **Changes:** v7 (`kindsOn: []`) now starts from the owner's list.
- **Leak traps:** they name their kinds, so they don't change.
- **ts1w, ts1h, ts2h, fs1w, fs1h and fs2h (B, MERGE-SLOT 23:40):** unchanged. Their `kindsOn` switch on routing, bank account, DL, passport and credit score (fs adds EIN and national ID). None of their keys holds an ITIN value. `traps-ts1w.json` names its kinds.
- So only **v7** changes, and real-v3/v4 if they count credit score. In round 16, this branch's `owner-run.mjs` is untouched, so the 0289/0321 set entries on `merge/round15` stay as they are.

## Tests

`Task0334KindsListOnByDefaultTest` (API, 4 tests) checks that:
- all three wiring readers default to `true`;
- a fresh environment resolves on, and an install may set it off;
- a new entity of a fresh install gets exactly the owner's list (routing, EIN, credit score, phone, email, address and name off), with nothing locked;
- with the switch off, the old defaults and locks return.

`OperationsLogLinesTest` was changed: the default is now `kindsList=on`, and `off` is shown when set.

## Proof

Commands and results (11 Dec, from `backend/`):

- `mvn -o -B -fae -T2 -Pdev-build verify`, with C's throwaway Postgres `lexavault-0307-pg` (`LEXAVAULT_TEST_PG_*`). Results: domain 238, application 1297, scan bridge 149, infrastructure 554 (5 skipped), all green. **API 1612 (10 skipped), 1 failure:** `WindowsServiceTest.anAppThatEndsByItselfEndsTheProcessWithAFailureSoWindowsRestartsIt`. That test waits 10 s for a thread to end. The CPU was shared with B's leak traps and A's build at the time, and the test does not touch the kinds list.
- `mvn -o -B -q -Pdev-build surefire:test -pl securedoc-api -Dtest=WindowsServiceTest,Task0334KindsListOnByDefaultTest`, 3 times: **7/7 and 4/4 green each time.** So the failure was timing, not this change.
- Earlier, targeted with `-am`: `Task0334KindsListOnByDefaultTest` 4, `OperationsLogLinesTest` 21, every `Task0317*` class (domain, application, API; the Postgres one skipped without a db there), all green.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.
- **Reproved on `next` `30a6178a` (round 15 merged; 12 Dec):** merge `21929d6b`, one conflict in `OperationsLogLines`: round 15's `dateOfBirthPlace` and 0334's `kindsList` default are both kept. Full verify -T2: domain 238, scan bridge 149, application 1343, infrastructure 566 (6 skipped), API 1643 (11 skipped), **BUILD SUCCESS, 0 failures**. Maps 0 broken, names clean.
- Maps updated: `01-detection/01-rules.md` (kinds list, the switch's default) and `08-casefields-admin.md` (locked items, the owner's list).

No other product's name or behaviour in code.
