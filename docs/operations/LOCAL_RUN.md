# LOCAL Run

## Prerequisites

- Java 21
- Node.js / npm
- a local AI server that speaks the OpenAI-compatible chat format, on port 11434 (the start script starts `ollama serve` when nothing listens there)
- Tesseract
- PostgreSQL on `localhost:5432`, or Docker so the start script can launch the repository PostgreSQL compose service
- a previously built backend JAR and frontend dependencies/build prerequisites

- `lexavault-ai.properties` at the repository root (ignored, never committed), naming the AI link and the text and vision models (README.md, "AI settings"; `LOCAL_AI_SETUP.md`)

The product names no model (task 0139). The start script reads the model names from `lexavault-ai.properties` (or `-AiModel` / `SECUREDOC_AI_MODEL`) and refuses to start when no text model is named; `-AiOff` starts without the AI.

## Recommended workflow

From the repository root on Windows:

```powershell
.\build-all.cmd
.\start-local.cmd              # default Scanner Bridge mode: SIMULATOR
```

Scanner mode can also be selected explicitly:

```powershell
.\start-local.cmd SIMULATOR
.\start-local.cmd PHYSICAL
.\start-local.cmd PRINTER      # alias for PHYSICAL
```

The start script:

1. verifies Java, Node/npm, the local AI server command, and Tesseract;
2. reuses PostgreSQL on port 5432 or starts the repository Docker Compose PostgreSQL service;
3. reuses the AI server on port 11434 or starts `ollama serve` (context length 8192, keep-alive 30m);
4. requires the text and vision models named in `lexavault-ai.properties` (or pulls them when `Start-LexaVault-Local.ps1 -PullModelIfMissing` is used);
5. brings the database up to date with the real install steps (task 0037, `scripts/Initialize-LexaVault-LocalDatabase.ps1`):
   the schema step every time; on a fresh database, setup with the demo input files (`install/demo/`); then the
   LexaVault demo step, which makes the demo entity "Local Demo Tenant" (UUID `30216241-b724-5a3a-aef3-3034fd546d17`,
   derived from slot `ENT-DEMO-0001`). The app itself inserts nothing at startup. See `install/demo/README.md`;
6. starts the already-built executable `securedoc-api-*.jar` with the `local` profile on port 8080;
7. starts the already-built Scanner Bridge on loopback port 10090 in the selected mode;
8. starts the Vite frontend on port 5173;
9. records only processes it launched under `.run/`.

If a project-managed Scanner Bridge is already running in the other acquisition mode, the launcher restarts that bridge in the requested mode. `SIMULATOR` is the normal QA/development mode. `PHYSICAL` / `PRINTER` now selects the Windows WIA physical-acquisition candidate; it never silently falls back to the simulator. Full physical readiness still requires successful E2E verification against the target Windows scanner/driver.

The backend intentionally starts from the built executable JAR rather than `mvn spring-boot:run`, avoiding Maven plugin-resolution dependency during normal local startup.

## URLs

- UI: `http://localhost:5173`
- Backend: `http://localhost:8080`
- Local AI server: `http://localhost:11434`
- Scanner Bridge: `http://127.0.0.1:10090`

## Stop application processes

```powershell
.\stop-local.cmd
```

or:

```powershell
.\Stop-LexaVault-Local.ps1
```

This stops the backend/frontend process trees and the project-managed Scanner Bridge launched by the start script, while leaving pre-existing PostgreSQL/AI server infrastructure alone unless explicitly requested.

## Stop infrastructure started by the script

```powershell
.\Stop-LexaVault-Local.ps1 -IncludeInfrastructure
```

PostgreSQL/the AI server are stopped only when the start script recorded that it launched them.

## Scanner simulator workflow

In `SIMULATOR` mode use the Scanner Intake UI in this order:

1. Enter the tenant business identifiers.
2. Select **Start Scan**.
3. Select **Select Test PDF** and choose the PDF.
4. Wait for **DOCUMENT RECEIVED**, then select **Submit**.

Do not pre-place the PDF in `C:\LexaVaultTest\scanner-inbox` before **Start Scan**. Pre-existing unclaimed input is intentionally rejected by the stale-file/misassociation guard.

The standalone `start-scanner-bridge.cmd` / `Start-LexaVault-ScannerBridge.ps1` and corresponding stop scripts remain available for focused bridge troubleshooting, but they are no longer required for the normal LOCAL workflow.

## Physical scanner workflow (R5 WIA candidate)

On a Windows workstation with a WIA-compatible scanner:

1. Load the complete paper package into the scanner/ADF.
2. Start LexaVault with `./start-local.cmd PHYSICAL` (or `PRINTER`).
3. Open **Scan Documents**, enter the tenant business identifiers, and select **Start Scan**.
4. Wait for the WIA acquisition to finish and the UI to reach document-ready state.
5. Select **Submit** and confirm the package/document enters the normal LexaVault processing lifecycle.

The bridge defaults to WIA, 300 DPI, `AUTO` source and simplex. Optional workstation settings include `SECUREDOC_SCAN_BRIDGE_PHYSICAL_DEVICE_NAME`, `SECUREDOC_SCAN_BRIDGE_PHYSICAL_DEVICE_ID`, `SECUREDOC_SCAN_BRIDGE_PHYSICAL_SOURCE` (`AUTO|FEEDER|FLATBED`), `SECUREDOC_SCAN_BRIDGE_PHYSICAL_DUPLEX`, `SECUREDOC_SCAN_BRIDGE_PHYSICAL_DPI`, `SECUREDOC_SCAN_BRIDGE_PHYSICAL_MAX_PAGES`, and `SECUREDOC_SCAN_BRIDGE_PHYSICAL_TIMEOUT_SECONDS`. If multiple WIA scanners exist and no selector is configured, Windows may show its scanner picker. Hardware that is not exposed through WIA remains unavailable; the bridge does not fall back to simulator.

## Configuration references

- AI/provider profiles: `AI_PROVIDER_CONFIGURATION.md`
- local AI behavior: `LOCAL_AI_SETUP.md`
- OCR: `OCR_CONFIGURATION.md`
