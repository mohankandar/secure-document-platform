# P1-C support must 1: no customer value in the log when the database refuses a write

C started this before the 10:13 stop and pushed it as work in progress (`804dad18`, design chat 13:11). The design chat
gave it to B at 13:22 to finish. The branch is `p1/B-S1-driver-error-detail`, taken from next `a6c5018e`. C's commit
was cherry-picked onto it, so C's branch keeps its history and nothing was force-pushed.

## The risk

When PostgreSQL refuses a write (a duplicate key, a broken check), the driver puts the server's detail into the
exception's message: `Key (name)=(<value>)` or `Failing row contains (<the whole row>)`. Two things could then write
that value into LexaVault's log:
- the driver's own error line, logger `org.hibernate.orm.jdbc.error`;
- anything that logs the exception.

## What changed

- `application.yml`:
  - `spring.datasource.hikari.data-source-properties.logServerErrorDetail: false`. The driver leaves the server's
    detail out of the message.
  - `logging.level.org.hibernate.orm.jdbc.error: "OFF"`. The quotes are needed: a bare `OFF` is the YAML value
    `false`, not the level OFF.
  - The time limits that S7 added to the connection stay in their own document and apply as well.
- `DatabaseFailure` now also names the constraint the write broke, next to the SQLSTATE and the table. It never
  carries a value: names are kept only when they look like a PostgreSQL name. LexaVault's failure line reads
  `type=… sqlState=23514 table=… constraint=…`.
- Install guide, database section: the database server's own log. Either keep `log_error_verbosity = terse`, or
  treat that log as customer data. B added one sentence: keep `log_parameter_max_length_on_error` at 0, the default,
  because above 0 the server also logs a refused statement's values.
- `PROCESSING_LOGS.md` describes the failure line.
- Maps 03 and 11 keep C's text. Every line ref was shifted once from next. B's ref-shift script now handles
  `application.yml` refs too. A few `application.yml` refs were already stale on next before this change, for
  example map 09's `spring.flyway.enabled`. They are left for the cleanup.

## Proof

The test is `DriverErrorDetailPostgresTest`. It runs on a throwaway PostgreSQL 16 of B's own, removed afterwards. The
connection settings come from the app's own `application.yml`. The value it uses is made up.

Command: `cd backend; mvn -B -Pdev-build -pl securedoc-api -am test -Dtest=DriverErrorDetailPostgresTest`, with
`LEXAVAULT_TEST_PG_*` set.

| `application.yml` | Result |
|---|---|
| next's, without the two settings | 3 of 3 failed. The refusal's message held `Failing row contains (<the made-up value>, -1)`, and the settings check found nothing. |
| the change with a bare `OFF` | 1 failed: the settings check read `false` instead of `OFF`. |
| as changed | 3 of 3 passed. |

The suites ran with `mvn -B -Pdev-build -pl securedoc-api -am test`. The build succeeded.

| Module | Tests | Failed | Skipped |
|---|---|---|---|
| domain | 257 | 0 | 0 |
| application | 1770 | 0 | 0 |
| infrastructure | 753 | 0 | 140 |
| api | 1893 | 0 | 252 |

check-refs reports 0 broken. Because redaction does not change, the two replay gates run on the commit merged into
next, as the design chat decided.

No other product's name or behaviour in code.
