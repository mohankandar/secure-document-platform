# High-Level Processing Logs

These INFO-level events are intentionally safe operational summaries. They must not contain raw OCR text, document text, finding values, SSNs, DOBs, credit-card values, names, email addresses, tokens, credentials, or storage paths.

## Events

- `PACKAGE_PROCESSING_STARTED`
  - package ID, tenant ID, starting status, correlation ID
- `AI_ANALYSIS_STARTED`
  - provider, model, non-blank page count, bounded parallelism
- `AI_ANALYSIS_COMPLETED`
  - provider, model, page count, finding count, duration
- `DOCUMENT_EXTRACTION_COMPLETED`
  - document/package IDs, total pages, native pages, OCR pages, character count, duration
- `DOCUMENT_DETECTION_COMPLETED`
  - document/package IDs, finding count, counts by category, page numbers by category, auto-confirm count, review requirement, policy decision, enabled categories, SSN-last-four policy flag, duration
- `DOCUMENT_REDACTION_COMPLETED`
  - document/package IDs, expected targets, verified targets, page count, extractable-text verification result, final document status, duration
- `PACKAGE_DELIVERY_COMPLETED`
  - package ID, document count, destination type, successful export cycle, duration
- `PACKAGE_PROCESSING_FINISHED`
  - package ID, final status, total trigger duration

Failure logs remain deliberately generic and direct operators to safe audit/technical-exception metadata instead of printing raw exception payloads.

## The failure line (task 0150)

A processing failure that becomes a Support incident writes one failure line with its code and reference. After the code's cause it says what really happened: the type of the failure, and for a database failure the database's SQLSTATE and, when the database names it, the table. It ends with the correlation id. It never holds the exception's message or a value.

```text
code=LV-SYS-017 ref=R-… cause="The database refused to save part of the work. This is a LexaVault fault, not an outage. IT has the details. (type=JpaSystemException sqlState=22001 correlation=<uuid>)"
```

For a database failure the failure line names the SQLSTATE, the table and the constraint the write broke (`type=… sqlState=23505 table=documents constraint=… correlation=<uuid>`). It never holds a value. The database driver's own error line (logger `org.hibernate.orm.jdbc.error`) is off, and the app's connection asks the driver to leave the server's detail out (`logServerErrorDetail=false`), because that detail is a key's value or the whole failing row. The database server's own log can still hold it: see the install guide, "The database server's log". SQLSTATE class 22 or 23 (a value too long, a refused rule) is LV-SYS-017, a LexaVault fault. A lost connection (class 08) and other database failures are LV-SYS-003 "Database not available".

## Example safe trace

```text
PACKAGE_PROCESSING_STARTED package=<uuid> tenant=<uuid> status=SUBMITTED correlation=<uuid>
AI_ANALYSIS_STARTED provider=openai-compatible model=<text model> pages=10 batches=5 batchSize=2 parallelism=2 ...
AI_ANALYSIS_COMPLETED provider=openai-compatible model=<text model> pages=10 batches=5 providerCalls=5 findings=... durationMs=... promptTokens=... outputTokens=... outputTokensPerSecond=...
DOCUMENT_EXTRACTION_COMPLETED document=<uuid> package=<uuid> pages=61 nativePages=61 ocrPages=0 chars=... durationMs=...
DOCUMENT_DETECTION_COMPLETED document=<uuid> package=<uuid> findings=1 byType={CREDIT_SCORE=1} pagesByType={CREDIT_SCORE=[59]} autoConfirmed=1 reviewRequired=false decision=REDACT enabledTypes=[SSN, DATE_OF_BIRTH, CREDIT_CARD_NUMBER, CREDIT_SCORE] maskSsnLastFour=true durationMs=...
DOCUMENT_REDACTION_COMPLETED document=<uuid> package=<uuid> targets=1 verifiedTargets=1 pages=61 extractableText=false status=PROCESSED durationMs=...
PACKAGE_DELIVERY_COMPLETED package=<uuid> documents=1 destination=local cycle=1 durationMs=...
PACKAGE_PROCESSING_FINISHED package=<uuid> status=COMPLETED durationMs=...
```

The exact ordering of extraction and AI/detection log lines follows the processing call order. Do not add raw finding values merely to make troubleshooting easier.

## Reading the log (task 0152)

**Where it is.** A local start (`Start-LexaVault-Local.ps1`, `start-local.cmd`) writes the log to `<repo>\.run\logs\` by default: `securedoc-platform.json` (one JSON line per event) or, with `-LoggingFormat Readable`, `securedoc-platform.log`. The file rolls over daily and at 50 MB; 7 days are kept, 1 GB in all. `-NoFileLog` writes to the console only. The app's own level is INFO by default (`-LogLevel DEBUG` for more). The start summary prints the file's path. Installs: `docs/install/INSTALL.md`, "The log file".

**The lines to look for.** All of them hold codes, counts, ids and times only: never a document value, a name, page text, a file name or an exception message.

| Line | When | What it says |
|---|---|---|
| `STARTUP_SETTINGS` | once, when the app is ready | AI host (no path, no key), text and vision model names, reasoning effort, parallelism, requests at once, page batch, work folder, log file, log level |
| `PIPELINE_STATUS` | every 2 minutes, only while there is work | per stage (TEXT, FIND, VISION, REDACT, EXPORT) the jobs waiting and running; AI requests in flight on this server; the average AI answer time of the last 2 minutes, text and vision apart |
| `CASE_FINISHED` | when a case leaves processing | case id; outcome `EXPORTED`, `REVIEW`, `APPROVAL`, `STOPPED` (or `CLOSED`); documents; pages; per stage the time waiting and working on this server; for Review the reasons as codes (for example `FINAL_CHECK:SSN`, `VISION_SCORE:SSN`, `LOW_CONFIDENCE:BANK_ACCOUNT_NUMBER`, `NO_PLACE_FOUND:DATE_OF_BIRTH`, `PAGE_CHECK:GROUP_INCOMPLETE`, `FIELD_CHECK`); for Stopped the LV code and the reference |
| `AI_REQUEST` | each AI request, at DEBUG | kind (TEXT or VISION), time, tokens in and out, finish reason (or `TIMEOUT`, `HTTP_503` and the like) |
| `AI_REQUEST_SLOW` | WARN, an AI request more than 3 times the running average of its kind | the same, with the average |
| `STAGE_NOT_TAKING_WORK` | WARN, a stage has work waiting longer than its limit (10 minutes for processing, 15 for exports) and nothing running, with no AI outage pause; or a worker thread on this server died; repeated every 10 minutes while it lasts | stage; jobs waiting; minutes the oldest has waited; jobs running; workers on this server, alive/set; reason `NOBODY_TAKING` or `WORKER_DIED`; `lvCode=LV-SYS-018` (task 0345) |
| `STAGE_TAKING_WORK_AGAIN` | INFO, the same stage takes work again | stage; minutes it had waited |
| `code=LV-… ref=… cause="…"` | a failure | see "The failure line" above |

A scheduled watched-folder scan writes `WATCHED_FOLDER_SCAN_COMPLETED` at INFO only when it accepted, rejected or skipped a file, or found something new; the same file waiting for its trigger is not repeated (DEBUG). The scanner bridge writes `SCAN_BRIDGE_ACCEPTANCE_PENDING` once when a wait begins.

**"Stuck or slow?"**
- No `PIPELINE_STATUS` line for a while: nothing is waiting or running. A case that is not moving is waiting for a person (look for its `CASE_FINISHED … outcome=REVIEW`) or it stopped (`outcome=STOPPED code=…`, and the failure line with the same `ref`).
- `PIPELINE_STATUS` with the same jobs waiting, none running, line after line: nothing takes the work. Check that the workers run and that the AI servers are up (the Cases banner says when work waits for them).
- `STAGE_NOT_TAKING_WORK`: the app noticed it itself (LV-SYS-018, also on Support › Status as "Processing stages" and as a notification). `reason=WORKER_DIED` means a worker thread on this server stopped: restart the app. `reason=NOBODY_TAKING` counts only work the claim rules allow now (work held by a closed bulk window or a paused destination is left out), so with live workers in `workersHere=` look for failure lines from the workers, and on several servers at the other servers' lines; the limits are `securedoc.processing.stage-gate.not-taken-minutes` (the start line shows them as `stageGateMinutes=`).
- Jobs running but slowly: `aiTextAvgMs` / `aiVisionAvgMs` show the AI's answer time; `AI_REQUEST_SLOW` lines show single slow requests. `CASE_FINISHED … time=` shows where a case spent its time, waiting or working, per stage.
- Search by the case id (`case=` in `CASE_FINISHED`, `package=` elsewhere) or by the correlation id to see one case's lines.
