# R26-C1 follow-up: case instructions never in a row

## The ask
Case instructions are free text a customer writes and may hold a name or number: store only a hash and length, never the text. Add an end-to-end never-again test: a made-up case instruction holding a made-up SSN never appears in a row.

## Found
R26-C1 (merged in round 26) already meets it. `case_search_records` keeps no instruction text and no hash: only `policy.caseInstructions` (true or false) from the entity's policy (`SearchRecordFromSettings.settings`). The record is built per entity (`SearchRecordSource.now(TenantId)`), before it knows the case, so no case text can reach it. The instructions themselves are a file of the case (`CaseInstructionsService`); `case_instructions` holds only the file's id and place (changelog 085).

## Changed
- New test `CaseInstructionsNeverInARowPostgresTest` (securedoc-api, throwaway PostgreSQL, the install's schema step). It keeps instructions holding a made-up SSN and a made-up name through `CaseInstructionsService` with the real `JdbcCaseInstructionsRepository`, records the search with the real `SearchRecordFromSettings` and `JdbcCaseSearchRecords`, then reads every text, character and JSON column of every table: none holds the SSN (with or without dashes), the name or a phrase of the text. No audit record holds them either. It first checks that the text was kept (as the case's file), so the search is not empty.
- Map 12-database: the test named under R26-C1's entry.
- No production code changed. No schema change.

## A's look (04:26)
- Should: the scan matched case-sensitively; now `ilike`, so an upper- or lower-case copy is found too.
- Note 1: a guard that fails on a column type the scan can't read. Run locally, it found 8 text-array columns in platform-core's tables (`notif_outbox.body_lines`, `fld_field_definition.options`, and others). The scan now reads array columns as well, and the guard stays for custom types (citext and the like).

## Proof
- First commit `89b68461`: CI 50468409869, backend green, the test ran (1/0/0 skipped).
- After the look, locally on a throwaway PostgreSQL 16 container (removed after): `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest=CaseInstructionsNeverInARowPostgresTest,CaseSearchRecordsPostgresTest,SearchRecordFromSettingsTest`: 1/0, 2/0, 3/0. The guard's first run failed on the 8 array columns, as above, before they were read.

No other product's name or behaviour in code.
