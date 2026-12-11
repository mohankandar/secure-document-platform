# 0330 (a): health checks for the reading service, the vision model and the page layout reader

**Asked for:** the design chat, 10 Dec 10:15: "0330: OK ... plug-in points now only where we will swap soon: **(a) health items** (small, now)". Ordered again on 11 Dec 14:00 as item 1 of A's order. Path Review §7a: every plug-in has a health check, and an unhealthy one fails closed.
**Design note:** `docs/work/0330-plugin-points.md` (branch `docs/0330-plugin-points`), gap 3.
**Branch:** `feature/0330a-health-items`, from `next` `89987d03`.

## What was found

The note said the reading service had no health item. That was wrong. Task 0263 already gave it a status check, `service-reading` (Support › Status, plus the "Python reader down" alert). The design note was written against the platform page's provider list (`PlatformHealthService`), not the status checks. Status checks are where the other services' health lives, with codes, start-up checks and alerts.

So this task adds the two checks that were really missing, using the same pattern. It does not create a second way of checking health.

## What changed

| Item | Check | When it is checked | Working when | Down means |
|---|---|---|---|---|
| Reading service | `service-reading` (0263, unchanged) | `securedoc.reading.engine=PYTHON` with an address | `/v1/health` 200, contract 1 | pages are read the standard way |
| **Vision model** (the clerk's eye) | **`service-vision-model`** (new) | a vision model is set (`securedoc.ai.vision.model`) and has a link (its own `securedoc.ai.vision.base-url`, otherwise the AI link). Never with the heuristic provider. | the server's `GET /v1/models` lists that model | pages that need vision go to a person (unchanged behaviour) |
| **Page layout** (Docling table cells) | **`service-page-layout`** (new) | `securedoc.detection.context-layer.enabled=true`, `.regions=docling`, and an address (`.regions-url`, otherwise the reading service's) | `/v1/health` 200, contract 1, **and** `"regions":"docling"` | the context layer reads the page's lines (unchanged behaviour) |

Neither new check is required at start. Each sends no document. Each is built under the same conditions as the adapter it checks (`ApplicationServiceConfig.visionLink`, `ApplicationServiceConfig.pageRegions`).

| File | Change |
|---|---|
| `ModelServerCheck` | A second constructor takes the check's name. The text model's check keeps `service-model-server`. |
| `ReadingServiceCheck` | `layout(url)`: the same check under `service-page-layout`. It also requires `"regions":"docling"` in the health answer. |
| `MonitoringConfig` | The beans `visionModelCheck` (`UsesVisionModel`) and `pageLayoutCheck` (`UsesPageLayout`). |
| `SupportStatusController.CheckView` | Plain words when either is down, as 0263 did for reading. Vision: "The image AI is not answering. Documents that need it are sent to a person; none is passed unchecked." / "Check that the AI server runs and offers the image model. Contact support if it keeps happening." Layout: "The table layout reader is not answering. Documents kept being processed, checked and redacted; tables are read line by line." / "Restart the LexaVault reading service with table layout on. Contact support if it keeps happening." |
| `statusRules.ts` (Support › Status) | Names: Reading service, Image AI, Table layout reader. Before, these showed as "Service: reading" and similar. |
| `docs/install/MONITORING.md` | Three rows: `service-vision-model`, `service-reading`, `service-page-layout`. |
| Map `11-operations.md` | A 0330 (a) entry beside 0263's. |

**Not done here (and why):**
- No alert (notice) for vision or layout being down. 0263's alert needed the owner's wording; ask if wanted.
- The platform page's provider list (`PlatformHealthService`) is unchanged.
- No model version or digest on STARTUP_SETTINGS. That is part of the qualification lock, (c), after 0331.

## Tests

- `Task0330HealthItemsTest` (new, 9 tests):
  - vision model working only when its server offers it; down when its server does not answer;
  - the text model's check keeps its name and its "required" setting;
  - layout working only with `regions=docling`; a service with `regions=off` or an older answer is down for layout but still working for reading;
  - down when the service does not answer;
  - Support words for both, with no model, engine or address names;
  - both conditions: when each check is built and when it is not.
- `statusRules.test.ts`: the three names.
- Unchanged and green: `Task0263ReadingServiceCheckTest`, `MonitoringChecksTest`, `OwnCheckNoticesTest`.

## Run

From `backend/`, Maven 3.9.16, Java 21:

1. `mvn -Pdev-build -pl securedoc-api -o test -Dtest=Task0330HealthItemsTest,Task0263ReadingServiceCheckTest,MonitoringChecksTest,OwnCheckNoticesTest`: 22 of 22 pass.
2. `mvn -Pdev-build -o clean install` without a test database: **failed**, on 1 test this task does not touch. `RoutedDeliveryCommentsPostgresTest` (0310, already on `next`) has no `LEXAVAULT_TEST_PG_URL` guard and errors with "The url cannot be null". 0327's report already noted it.
3. The same command against a throwaway PostgreSQL 16 container (`lexavault-0330a-pg`, port 55433, removed afterwards; `LEXAVAULT_TEST_PG_URL`/`_USER`/`_PASSWORD` set as in CI): **BUILD SUCCESS**.

| Module | Tests | Failures / errors | Skipped |
|---|---|---|---|
| domain | 235 | 0 | 0 |
| application | 1,265 | 0 | 0 |
| scan bridge | 149 | 0 | 0 |
| infrastructure | 511 | 0 | 3 |
| API (incl. `Task0330HealthItemsTest` 9/9) | 1,571 | 0 | 10 |

From `frontend/securedoc-ui`: `npm run test:standalone`, exit 0. Node suites 19, 347 and 8, all passing. Playwright 274, 110 and 532 passed, the tablet suite among them.

No other product's name or behaviour in code.
