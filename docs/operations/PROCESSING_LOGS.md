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

The database driver writes its own error line (logger `org.hibernate.orm.jdbc.error`) before the failure is recorded. It carries the same `correlation=<uuid>`, so search for the correlation id to see both. SQLSTATE class 22 or 23 (a value too long, a refused rule) is LV-SYS-017, a LexaVault fault. A lost connection (class 08) and other database failures are LV-SYS-003 "Database not available".

## Example safe trace

```text
PACKAGE_PROCESSING_STARTED package=<uuid> tenant=<uuid> status=SUBMITTED correlation=<uuid>
AI_ANALYSIS_STARTED provider=ollama model=qwen3.5:9b pages=10 batches=5 batchSize=2 parallelism=2 ...
AI_ANALYSIS_COMPLETED provider=ollama model=qwen3.5:9b pages=10 batches=5 providerCalls=5 findings=... durationMs=... promptTokens=... outputTokens=... outputTokensPerSecond=...
DOCUMENT_EXTRACTION_COMPLETED document=<uuid> package=<uuid> pages=61 nativePages=61 ocrPages=0 chars=... durationMs=...
DOCUMENT_DETECTION_COMPLETED document=<uuid> package=<uuid> findings=1 byType={CREDIT_SCORE=1} pagesByType={CREDIT_SCORE=[59]} autoConfirmed=1 reviewRequired=false decision=REDACT enabledTypes=[SSN, DATE_OF_BIRTH, CREDIT_CARD_NUMBER, CREDIT_SCORE] maskSsnLastFour=true durationMs=...
DOCUMENT_REDACTION_COMPLETED document=<uuid> package=<uuid> targets=1 verifiedTargets=1 pages=61 extractableText=false status=PROCESSED durationMs=...
PACKAGE_DELIVERY_COMPLETED package=<uuid> documents=1 destination=local cycle=1 durationMs=...
PACKAGE_PROCESSING_FINISHED package=<uuid> status=COMPLETED durationMs=...
```

The exact ordering of extraction and AI/detection log lines follows the processing call order. Do not add raw finding values merely to make troubleshooting easier.
