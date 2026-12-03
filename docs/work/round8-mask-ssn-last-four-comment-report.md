# Report: the `mask_ssn_last_four` column comment says what the setting does (round 8)

Date: 2026-12-02
Branch: `fix/mask-ssn-last-four-comment`, from `next` `4619107e` (worktree `lv-b-dict`). No task file: design chat 18:57 (QUEUE-B), point 2. Round-8 work: not merged until ROUND 7 DONE (Round-Process §5 step 8).
Outcome: **Done; merged into `next` after ROUND 7 DONE (2026-12-03).**

## What was wrong
The data dictionary said `tenant_redaction_policies.mask_ssn_last_four` is "whether the last four digits of a social security number stay visible". That is the opposite of what it does.

## What the setting really does
- **true (the default):** an SSN's last four digits shown on their own and labelled as an SSN are found and redacted. The admin screen calls it "Treat labeled last-four SSNs as sensitive".
- **false:** they are left visible and are not a finding:
  - the rules' last-four finding is dropped (`SensitiveDataDetectionService.java:569-572`);
  - an AI last four is refused as `SSN_LAST4_POLICY_DISABLED` (`SensitiveCandidatePlausibilityPolicy.java:194-197`);
  - the AI prompt says not to return one (`SensitiveContentPromptBuilder`).
- **Either way:** a full nine-digit SSN is found while SSN is switched on.

## What changed
1. `backend/securedoc-infrastructure/.../db/changelog/090-schema-comments.xml:972`: the column comment, rewritten as above. This is a comment change only: no table, column, type or data change. The changeset is `runOnChange`, so the corrected comment is set on the next schema step.
2. `docs/data/DATA-DICTIONARY.md`: regenerated with `scripts\Update-LexaVault-DataDictionary.ps1`. Exactly one line changed. `RELATIONSHIPS.md` is unchanged.
3. Map `01-detection/01-rules.md` (maskSsnLastFour): what true and false do, and that the comment said the opposite until round 8.

## Commands and results
- `cd backend; mvn -q -Pdev-build clean install -DskipTests`: builds the jar for the dictionary script.
- `.\scripts\Update-LexaVault-DataDictionary.ps1`: exit 0. "Wrote DATA-DICTIONARY.md and RELATIONSHIPS.md (125 tables)" and "every table and column has a comment". It used its own throwaway container, which was removed afterwards.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- `cd backend; mvn -B -Pdev-build clean install`, with the PostgreSQL tests on against a throwaway `postgres:16-alpine` (removed afterwards): **BUILD SUCCESS**. Per module: 176, 605, 149, 332 (2 skipped) and 1,208 (8 skipped). That is 2,470 tests with 0 failures and 0 errors. `DataDictionaryPostgresTest`: 3 of 3 pass, which includes the check that the committed dictionary matches the schema.
- No frontend change, so the frontend suites were not run.

## Pre-merge (2026-12-03, after ROUND 7 DONE, merge slot)
- `origin/next` `690a037e` (the integration head after PR #78) merged into the branch, with no conflict. The cited line numbers still hold.
- `.\scripts\Update-LexaVault-DataDictionary.ps1` on the merged tree changed nothing; every table and column has a comment.
- `cd backend; mvn -B -Pdev-build clean verify` with the PostgreSQL tests on, against my own throwaway `postgres:16-alpine` (removed afterwards): **BUILD SUCCESS**. Per module: 176, 609, 149, 337 (2 skipped) and 1,208 (8 skipped). That is 2,479 tests with 0 failures; `DataDictionaryPostgresTest` passes 3 of 3.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
