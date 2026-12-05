# The reading service: install on Windows (task 0218)

The reading service reads page images into words for LexaVault. It runs on the same machine as LexaVault, as Ollama does. LexaVault uses it only when its platform setting `SECUREDOC_READING_ENGINE` is `PYTHON`. That setting is for us and IT, not a customer setting: it applies to every entity at once and no screen shows it. LexaVault's burn check and final check always read pages the standard way.

**Optional.** With `PYTHON` but no service address, LexaVault reads every page the standard way, and its log says so at start-up and for each page (`READING_FALLBACK ... reason=NOT_CONFIGURED`).

What it does today: the skeleton runs Tesseract exactly as LexaVault does (engine `tesseract-passthrough`), so both paths give the same words. Better engines come later (task 0219); each library they need is named to the owner first. The contract between the two is [docs/architecture/READING-SERVICE-CONTRACT.md](../architecture/READING-SERVICE-CONTRACT.md).

## What you need

- **Python 3.12** from python.org (64-bit), with "Add python.exe to PATH" ticked. No packages: the skeleton uses the standard library only.
- **Tesseract 5.4**, the same one LexaVault uses (already installed for LexaVault). The service finds `tesseract` on the PATH, or give `--tesseract "C:\Program Files\Tesseract-OCR\tesseract.exe"`.
- The folder `reading-service` from the LexaVault repository (one file, `reading_service.py`; not yet in an install bundle).

## 1. Start it and check it

In a Command Prompt:

```
cd C:\LexaVault\reading-service
python reading_service.py
```

It answers on `127.0.0.1:8765` only (this machine). Check it from another window:

```
curl http://127.0.0.1:8765/v1/health
```

The answer is `{"status": "ok", "contract": "1", "engine": "tesseract-passthrough", ...}`. A `503 ENGINE_NOT_READY` answer means Tesseract was not found.

Options (or the environment variable in brackets):

| Option | Default | Meaning |
|---|---|---|
| `--host` (`READING_HOST`) | `127.0.0.1` | Keep this unless LexaVault runs on another machine. The service has no sign-in, so only open it to that machine. |
| `--port` (`READING_PORT`) | `8765` | |
| `--tesseract` (`READING_TESSERACT`) | `tesseract` | Tesseract's path |
| `--timeout` (`READING_TIMEOUT_SECONDS`) | `60` | Longest a page may take |
| `--max-reads` (`READING_MAX_READS`) | `4` | Pages read at once. More wait for a free slot (below); this limits the CPU, never what is read |
| `--wait-seconds` (`READING_WAIT_SECONDS`) | `30` | How long a page waits for a free slot. Only a page whose wait runs out is answered "busy", and LexaVault reads it the standard way. Keep this plus a page's reading under LexaVault's OCR timeout (`SECUREDOC_OCR_TESSERACT_TIMEOUT_SECONDS`, 60 s by default) |

## 2. Start it with Windows

Use Task Scheduler, as for Ollama:

1. Task Scheduler → **Create Task**. Name: `LexaVault reading service`.
2. General: **Run whether user is logged on or not**, with the account LexaVault runs as.
3. Triggers: **At startup**.
4. Actions: **Start a program**.
   - Program: `python`
   - Arguments: `reading_service.py`
   - Start in: `C:\LexaVault\reading-service`
5. Settings: tick **If the task fails, restart every 1 minute**. Untick **Stop the task if it runs longer than**.

The service writes its log to the console. To keep it, run it through `cmd /c python reading_service.py >> reading-service.log 2>&1` instead. The log holds the method, the path and the status of each request, never page text.

## 3. Tell LexaVault to use it

Set these for the LexaVault service, then restart LexaVault:

```
SECUREDOC_READING_ENGINE=PYTHON
SECUREDOC_READING_PYTHON_URL=http://127.0.0.1:8765
```

Optional: `SECUREDOC_READING_PYTHON_CONNECT_TIMEOUT_MS` (default 2000). Waiting for a page is limited by the OCR timeout, `SECUREDOC_OCR_TESSERACT_TIMEOUT_SECONDS` (default 60).

At start-up the LexaVault log says which reading it uses: `READING_ENGINE engine=PYTHON service=http://127.0.0.1:8765`. With `PYTHON` and no address it warns `READING_ENGINE engine=PYTHON service=NOT_CONFIGURED`. Any value other than `STANDARD` or `PYTHON` stops the start.

## 4. Check it works

- Process a case. Pages the service read show `READING_SERVICE` lines in the LexaVault log, at debug level.
- **`READING_FALLBACK` warnings** mean pages were read the standard way. The reason code says why: `CONNECT_FAILED` (not running), `HTTP_503_BUSY` (a page waited longer than `--wait-seconds` for a free slot: raise `--max-reads` if the machine has the cores, or `--wait-seconds`), `NOT_CONFIGURED` (no address set).
- To compare both paths on your own pages, see `ReadingServiceComparisonTest` (developers).

## Stop or remove it

Set `SECUREDOC_READING_ENGINE=STANDARD` (or remove it) and restart LexaVault, then stop the scheduled task. If the service stops while LexaVault still uses `PYTHON`, every page is read the standard way and logged.
