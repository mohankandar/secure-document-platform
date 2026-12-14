# Report 0271: Support per customer/entity

Date: 2026-12-07
Task: design chat 01:03 (R11-1, owner 01:02 "fill idle time, approved round 11 items"); answers in QUEUE-C 01:12 (by the current entity; failures with no entity for our support only) and 01:13 (owner 01:11: the diagnostic bundle is for our support only).
Branch: `feature/0271-support-per-entity`, from `next` `1a03eca6`. Not merged into `next`.

## What changed

**Support › Status: the last failures are the current entity's.**
- Platform-core's `FailureLog` keeps failures for the whole installation and knows no entity. The new `EntityFailures` (`backend/securedoc-api/.../api/error/EntityFailures.java`) records each failure in that log as before and also keeps which entity it belongs to: reference and entity id only, for as many failures as the log keeps.
- A failure gets its entity in two places:
  - an error answer (`FailureReferences`) takes the entity already resolved for the request (`RequestContextResolver.resolvedTenant`). It never resolves one itself, so an error before sign-in can't trigger sign-in work or refusals;
  - a processing failure (`ProcessingIncidentService.withEntityFailureReferences`) takes the case's entity. The old hook is kept for callers without an entity.
- Status shows the caller's current entity's failures (same rule as every screen). Failures with no entity (before sign-in, or platform-core's own) are shown to the platform-operations role only, never to an entity's IT admin. Nobody sees another entity's failures.
- The card says "Since this server started, for this entity."

**Diagnostic bundle: our support only** (owner 01:11).
- `GET /api/v1/support/diagnostic-bundle` needs `PLATFORM_OPERATIONS` (was `TENANT_AUTH_MANAGE`). An entity's IT admin gets 403, and the refusal is audited (`AUTHORIZATION_FAILED`, DENIED) by the existing capability check.
- The bundle itself is unchanged (installation-wide). No platform-core change, no version bump.
- The Support screen shows the button and its note only with `PLATFORM_OPERATIONS` (frozen `studio` area: the owner's own decision).
- `docs/product/AUTHORIZATION.md`: "Diagnostic bundle" is its own row (Platform Ops only).

Like the failure log, this is per server; nothing is stored in the database.

## Tests

Added:
- `EntityFailuresTest` (2): each entity sees only its own failures; a failure with no entity goes to our support only; never another entity's; the limit; no more entities kept than the log keeps.
- `RequestContextResolverOncePerRequestTest` (1): an error answer before sign-in belongs to no entity and resolves nothing; after sign-in it is the entity's.
- `ProcessingIncidentServiceTest` (1): with the entity hook, the failure is recorded for the case's entity and the old hook is not used.

Changed:
- `FreshDatabaseStartPostgresTest` (real app): the IT admin is now refused the bundle (was allowed), and Platform Operations downloads it (was refused). Both bundle refusals are audited. Platform Operations also sees the entity's Status failures.
- `e2e-a11y/screens.spec.ts` "Support status": the IT Admin no longer sees the bundle button; Platform Operations does (the two tests swapped expectations), and the card says "for this entity".

## Proof

Below-normal priority:
- `cd backend; mvn -o -B -Pdev-build test`: BUILD SUCCESS. Domain 193, application 1089, scan bridge 149, infrastructure 399 (107 skipped), API 1289 (171 skipped); 0 failures, 0 errors.
- Real app on a throwaway Postgres container `lv-c-0271-pg` (created for this, removed after), `LEXAVAULT_TEST_PG_URL/USER/PASSWORD` set: `mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest=FreshDatabaseStartPostgresTest`: 6 passed (IT admin refused the bundle and audited, Platform Operations downloads it and sees the entity's failures).
- Frontend, from `frontend/securedoc-ui`, `LV_E2E_PORT_BASE=15375`: test:auth 10, test:vocabulary 301, test:ui-framework 8 (`tsc --noEmit` clean), test:oidc-signin 257, test:tablet 110, test:a11y 488; 0 failed.

A first run failed once in the new advice test: the logged reference differed from the answer's (`expected: <[R-0VJP0FXKZ8FC]> but was: <[R-0VJP0FXA52K4]>`). The test had not set the request's reference, which the app sets for every request; it now does, as `MonitoringChecksTest` does. A test fix, not a product change.

## Maps

- 11 operations: Support line, the endpoint table, the new "Failures per entity" entry, known issue 6 fixed.
- 10 security: the bundle's capability. 13b: the button's capability, S14 moot.
- REGISTER: LV-037 FIXED (0271); LV-219 MOOT (owner 01:11); counts updated.

`python docs/architecture/maps/check-refs.py .`: 0 broken.

No schema change, no dependency (`npm ci` from the existing lockfile in the new worktree). No other product's name or behaviour in code.
