# 0362 report: the document type on the redaction record (leak playbook GAP 2b)

Backlog C5. Branch `feature/0362-record-document-type`, from `next` `831e6c64`.

## What changed

- `RedactionRecordService` writes a `documentType` key into each record body: the type the sender declared in the case metadata key `documentType`.
  - The value is kept only if, once trimmed, it matches `[A-Za-z0-9 _.-]{1,40}`. Any other value is written as `UNSAFE`, so no free text and no value from a sender can reach a record.
  - If no type was declared, there is no key, as before.
  - If the read fails, the record is still written, with `UNREAD`. This differs from the design note ("not recorded"): losing the whole record because of a label would be worse than marking the label unread. It matches how a failed settings read is handled (task 0322).
  - The type is read once per case. The key goes after `kindsListVersion`. The format stays 1 (an added key).
- Wiring: `ApplicationServiceConfig.redactionRecordService` reads the type with `PackageRepository.findByIdAndTenantId` → `PackageMetadata.get("documentType")`.
- Map 06 (redaction record) is updated.

Leak playbook step 2 can now ask:
`select document_id from document_redaction_records where tenant_id = :tenant and body::jsonb ->> 'documentType' = :type`.

No schema change. No other product's name or behaviour in code.

## What was run

`mvn -o -B -q -T2 -Pdev-build -pl securedoc-api -am test -Dtest=RedactionRecordServiceTest,RedactionRecordPostgresTest,'*RedactionRecord*'` (throwaway PostgreSQL on port 55407): green.

| Test class | Tests |
|---|---|
| RedactionRecordServiceTest | 15 (2 new: safe, unsafe, too long and none; a failed read gives `UNREAD`) |
| RedactionRecordPostgresTest | 5 (1 new: the step-2 query finds this entity's records of the type only) |
| RedactionRecordRoutingPdfTest | 1 |

Not run yet: the full verify. It is queued with C3's verify, once the GPU and CPU are free.

## Next

- The 0351 step 6 branch also changes `RedactionRecordService.build` (engine key). Whichever branch merges second needs a small merge.

## Full verify on round 18 (13 Dec, design chat 18:10)

- `merge/round18` `73dfb763` merged in, with no conflicts.
- `mvn -o -B -fae -T1 -Pdev-build verify` (throwaway PostgreSQL): **BUILD SUCCESS**.

  | Module | Tests |
  |---|---|
  | Domain | 238 |
  | Application | 1358 |
  | Scan bridge | 149 |
  | Infrastructure | 573 (6 skipped) |
  | API | 1686 (11 skipped) |

- No frontend change.
- The design chat accepted both design differences as built (18:10). A key named per entity stays a PROPOSAL.
