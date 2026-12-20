# P1-C D1: a send's outcome never writes back IT's connection settings

Branch `p1/C-D1-connection-health-save`, from next `f36583b3`. Finding: delivery must 1 in `docs/work/P1-C-delivery.md` (branch `p1/C-delivery-sweep`); register LV-006 (06 S2).

## What was wrong

A document-store send, a split send, a polling run and both connection tests read the connection at their start and, at their end, saved that whole copy with its new health (`JpaIntegrationConnectionRepositoryAdapter.save` writes every column; the entity has no `@Version`). If IT disabled the connection, or changed its address, allowed hosts or secret, while the send ran, the end of the send put the old settings back without anyone noticing.

## What changed

- New `IntegrationConnectionRepository.saveHealth(connection)`: the JPA adapter runs one UPDATE (`SpringDataIntegrationConnectionRepository.updateHealth`) of `health_status`, `last_success_at`, `last_failure_at` and `last_failure_category`, `where id, tenant_id and configuration_version` are the copy's. `updated_at` (when the settings last changed) is left alone. It returns false when the connection changed meanwhile: an outcome about a configuration that is gone is dropped. No schema change: `configuration_version` already rises by 1 on every IT change.
- `saveHealth` has no default (A's look): an adapter that forgets it does not compile, so the whole save can't come back by accident. The test fakes implement it.
- Every outcome save uses it: `ProfileDestinationDeliveryAdapter` (document-store send), `DerivedDeliveryService` (split send, 4 places), `IntegrationConnectionService.recordOperationalSuccess/Failure` (polling and the document-store connection test), `DerivedConnectionTestService` (split destination test).
- Not done: a `@Version` check between two IT edits made at the same moment (two admins). That is an admin race, not a send's; left in LV-006's note.
- Maps: 06 (Health from use, S2 marked fixed, table row), 12 (integration_connections row), REGISTER LV-006 FIXED with counts.

## Tests (written first)

- `ConnectionHealthSavePostgresTest` (api module, real PostgreSQL, own throwaway database): IT disables during a send, the send's success leaves it disabled; IT changes address and secret, the send's failure keeps the new ones and is not recorded; an unchanged connection gets health and nothing else (setting columns and `updated_at` byte-equal); a copy naming another entity changes nothing.
- `IntegrationConnectionServiceTest.anOutcomeRecordedAfterITChangedTheConnectionDoesNotWriteItsSettingsBack`: the service never saves an outcome as a whole connection.

## Proof

All from `backend/`, offline, with `LEXAVAULT_TEST_PG_URL`/`_USER`/`_PASSWORD` set to a throwaway PostgreSQL 16 container of my own (`lexavault-c-d1-pg`, removed afterwards):

- Before the fix (the adapter's `saveHealth` temporarily the port's default, the whole save of before): `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test -Dtest=ConnectionHealthSavePostgresTest,IntegrationConnectionServiceTest -Dsurefire.failIfNoSpecifiedTests=false`: ConnectionHealthSavePostgresTest 4 of 4 fail (IT's disable, address and secret put back, settings row rewritten, another entity's row overwritten). The probe was then removed (checked: no probe line left).
- After: the same command passes (4/4 and 9/9).
- Suites: `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test` with the test database set, so every PostgreSQL test ran (11 skipped instead of 237): domain 257, application 1764, infrastructure 744 (6 skipped) all green; api 1832 with 8 failing, **all in `CaseFieldsAppPostgresTest`** (case fields: "Credit score can't be a case field while Credit score is redacted in this entity"). That test does not touch connections and passes in CI on the same base (backend job green on CI runs 50626645901, 50626394782 and 50632219568), so it depends on this machine; not changed here. This branch's CI runs the whole PostgreSQL suite.
- After A's look: the finding id was removed from the code comments, and `saveHealth` was made abstract, with the 7 test fakes implementing it. `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test -Dtest=IntegrationConnectionServiceTest,ExternalIntakeServiceTest,ScannerAttentionReportsTest,DraftConnectionTestServiceTest,ProfileDestinationDeliveryTest,Task0274WatchedFolderPathsTest,Task0274EntityWatchedFolderTest,DerivedDeliveryNeverTwiceTest -Dsurefire.failIfNoSpecifiedTests=false` passes; all test code compiles.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
