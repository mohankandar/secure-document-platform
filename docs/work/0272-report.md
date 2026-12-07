# Report 0272: a second entity in local test mode (dev-only entity picker)

Date: 2026-12-07
Task: design chat 01:03 (R11-2, owner 01:02 "fill idle time, approved round 11 items"): keep the demo entity as the default; pick a second entity without Keycloak or Okta; impossible in a non-dev build. Plan doc: Two-Tenant-System-Test-Plan (stage 1).
Branch: `feature/0272-local-entity-picker`, from `next` `1a03eca6`. Not merged into `next`.

## What changed

LOCAL mode already took the entity from the `X-Tenant-Id` header and fell back to the demo entity; the screens always sent the demo entity. Now:

- **The list.** `GET /api/v1/local/entities` (`LocalEntityController`) lists the active entities of the demo entity's customer: id, name, and which is the demo one. It answers only in LOCAL mode of a development build. Anywhere else (OIDC, or a production build) the address does not exist (404). A production build also refuses to start in LOCAL mode (`DevelopmentBuildOnly`, unchanged). It is an open endpoint (listed in `OpenEndpoint.LISTED`), as anyone in local test mode can already send any entity id.
- **The pick.** The account menu gets "Test entity · local only" next to "Test role · local only", shown only in local mode and only with two entities or more. A pick is kept for the browser tab (`sessionStorage`) and the page reloads, so nothing of the other entity stays on screen or in a cache. The demo entity stays the default; a stored id that is malformed is never sent.
- **A pick that is gone** (the entity was suspended, or the list is empty) falls back to the demo entity before the person is read.

No switch: the picker exists only where LOCAL mode exists, and LOCAL mode exists only in a development build. Nothing new is trusted on the server.

To use it: activate a second entity in Admin › Entities (as Business Admin in local mode), then pick it under the account menu.

## Tests

Added:
- `LocalEntityControllerTest` (3): LOCAL mode of a development build lists the demo customer's active entities (suspended and not activated left out); no customer gives an empty list; OIDC or a production build gives 404 and reads nothing.
- `src/security/localEntity.test.ts` (2, added to `test:auth`): the demo entity unless a well-formed id was picked; a pick that can no longer be picked goes back to the demo entity.
- `e2e-oidc/entitySwitch.spec.ts` (1): outside local mode the menu has no test-entity picker and the screen never asks for the list.

Changed: `OpenEndpoint.LISTED` names the new endpoint (`EveryEndpointHasARuleTest` checks the list).

Not covered by a browser test: the picker in local mode itself. There is no standalone browser suite in local mode (the one LOCAL Playwright config needs a running app); the rules are covered by the unit tests above.

## Proof

Below-normal priority:
- `cd backend; mvn -o -B -Pdev-build test`: BUILD SUCCESS. Domain 193, application 1088, scan bridge 149, infrastructure 399 (107 skipped), API 1289 (171 skipped); 0 failures, 0 errors.
- Frontend, from `frontend/securedoc-ui`, `LV_E2E_PORT_BASE=15375` (`npm run test:<suite>`): test:auth 12, test:vocabulary 301, test:ui-framework 8 (`tsc --noEmit` clean), test:oidc-signin 258, test:tablet 110, test:a11y 488; 0 failed.

The new `LocalEntityControllerTest` failed on its first runs, four times on its own test data: slot ids must be `ENT-...`, customer ids `TEN-...`, and every entity id (a not-activated slot's too) must be the one platform-core derives from the slot id (`EntityUuid.fromSlotId`). The test now builds its records that way. Test fixes, not product changes.

## Maps

- 10 security: new step 3b (the list, the pick, the fallback, tests).
- 13b: what LOCAL sends.
- Line references moved in maps 02 to 16, CLEANUP and REGISTER (mostly `client.ts`, which gained `getLocalEntities`).

`python docs/architecture/maps/check-refs.py .`: 0 broken.

No schema change, no dependency (`npm ci` from the existing lockfile in the new worktree). No other product's name or behaviour in code.
