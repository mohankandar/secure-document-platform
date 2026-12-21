# D-050 report: resend-all checks the destination before it audits

Branch `fix/B-D050-resend-all-audit`, from next `ff1e895d`. D-050 is item G16 and item G17 of the tenant isolation
review (`docs/work/D-050-D-051-list.md` on `review/B-tenant-isolation`). This branch fixes G16. G17 is documented
and parked (below).

## G16: the fault

`ExportJobService.resendAll` took the destination id from the request, asked the jobs table for that entity's waiting
jobs at that id, and wrote the "Resend all requested" audit line naming the id. It never checked that the id is one of
the entity's own export destinations. An id from another entity changed nothing (the jobs query is the entity's own,
so 0 jobs) but left that id in the entity's audit.

Expected behaviour: the same as Check now (`checkDestinationNow`). A destination that is not the master destination or
one of the entity's document store or split delivery connections is unknown. It is refused before anything is changed
or audited.

## The change

- `ExportJobService.resendAll` returns `Optional<List<UUID>>`. It is empty, with no job changed and no audit line, when
  `isExportDestination` is false.
- `ExportJobController.resendAll` answers that case LV-CFG-001 "Unknown export destination", the same as Check now.
- Test first: `ExportFollowupsTest.aResendAllForADestinationThatIsNotTheEntitysOwnIsRefusedBeforeAnyAuditLine`.
- `SplitNeverTwiceJobTest`: its split jobs now go to a split destination registered as the entity's own
  (`f.addDestination(true)`). Before, they used a made-up id, which would now be refused as unknown instead of
  proving that a split is never resent.
- Map `06-export.md`: the resend-all entry (lines, the refusal, tests) and the ExportFollowupsTest count. Other
  `ExportJobService` line references in the maps were already behind the file before this change. They are not
  shifted here.

## Proof

From `backend`:

| Run | Result |
|---|---|
| `mvn -B -q -Pdev-build -pl securedoc-api -am test -Dtest=ExportFollowupsTest -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.test.failure.ignore=true`, **before the fix** | 22 run, **1 failed**: the new test; the audit line was written for an unknown destination |
| `-Dtest='com.securedoc.platform.application.pipeline.*Test,ExportResendAuthorizationTest,ExportJob*Test'`, after the fix | 120 run, 0 failed |

`python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.

## G17: parked (a schema change)

`export_destination_states` is keyed by `connection_id` alone (`CL/043-pipeline-jobs.xml:120`), and
`JdbcExportDestinationStateRepository` reads and writes it by that key. It is safe today only because connection ids are
random UUIDs that belong to one entity. The fix adds the entity to the key and to every query. That is a schema change,
so it waits for the owner's decision (owner 23:54: a design decision, document it and park it).

No other product's name or behaviour in code.
