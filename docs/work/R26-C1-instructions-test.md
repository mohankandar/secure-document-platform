# R26-C1 follow-up: case instructions never in a row

## The ask
Case instructions are free text a customer writes and may hold a name or number: store only a hash and length, never the text. Add an end-to-end never-again test: a made-up case instruction holding a made-up SSN never appears in a row.

## Found
R26-C1 (merged in round 26) already meets it. `case_search_records` keeps no instruction text and no hash: only `policy.caseInstructions` (true or false) from the entity's policy (`SearchRecordFromSettings.settings`). The record is built per entity (`SearchRecordSource.now(TenantId)`), before it knows the case, so no case text can reach it. The instructions themselves are a file of the case (`CaseInstructionsService`); `case_instructions` holds only the file's id and place (changelog 085).

## Changed
- New test `CaseInstructionsNeverInARowPostgresTest` (securedoc-api, throwaway PostgreSQL, the install's schema step). It keeps instructions holding a made-up SSN and a made-up name through `CaseInstructionsService` with the real `JdbcCaseInstructionsRepository`, records the search with the real `SearchRecordFromSettings` and `JdbcCaseSearchRecords`, then reads every text, character and JSON column of every table: none holds the SSN (with or without dashes), the name or a phrase of the text. No audit record holds them either. It first checks that the text was kept (as the case's file), so the search is not empty.
- Map 12-database: the test named under R26-C1's entry.
- No production code changed. No schema change.

## Proof
- Local: not run. The CPU was A's (three gates); GitHub CI runs the Postgres tests (lvtest).
- CI: see the queue post.

No other product's name or behaviour in code.
