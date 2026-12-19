# The reading service: install on Windows (task 0218)

The reading service reads page images into words for LexaVault. It runs on the same machine as LexaVault, as Ollama does. LexaVault uses it only when its platform setting `SECUREDOC_READING_ENGINE` is `PYTHON`. That setting is for us and IT, not a customer setting: it applies to every entity at once and no screen shows it. LexaVault's burn check and final check always read pages the standard way.

**Needed with `PYTHON`.** With `PYTHON` but no service address, LexaVault does not start (task 0270: no page is read the standard way instead).

Two engines. By default it runs Tesseract exactly as LexaVault does (engine `tesseract-passthrough`), so both paths give the same words. The docTR engine (`--engine doctr`, task 0224) reads pages with docTR and is set up in section 5; it needs Python packages that the default does not. The contract between the two is [docs/architecture/READING-SERVICE-CONTRACT.md](../architecture/READING-SERVICE-CONTRACT.md).

**LexaVault reads only with docTR (task C1, 11 Dec 2026).** Every proof ran with `--engine doctr`, so LexaVault checks the engine the service names: its setting `securedoc.reading.python.engine` (ours, default `doctr`, on the start line as `readingServiceEngine`) must match. A page read by another engine is not used (`READING_NOT_READ reason=OTHER_ENGINE`) and the case waits, the reading service check shows it down (expected "engine doctr"), and a service already running another engine stops LexaVault's start. The install kit refuses reader options without `--engine doctr`; `Start-LexaVault-Local.ps1` adds it when `reading-service.args` names no engine. The pass-through engine stays for comparisons (`ReadingServiceComparisonTest` sets the setting to `tesseract-passthrough`).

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

Since task 0278 it can run as a Windows service, installed with LexaVault's service (`INSTALL.md`, "Run LexaVault as a Windows service", point 6): started with Windows, restarted when it fails, its log in `<install>\logs\reader`. Use that or the task below, not both.

Or use Task Scheduler, as for Ollama:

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

LexaVault uses it by default (task 0230): the reading is `PYTHON`, at `http://127.0.0.1:8765`. A page the service does not read (not running, busy) is read the standard way, so LexaVault works without the service, only with the standard reading. Set these for the LexaVault service only to change that, then restart LexaVault:

```
SECUREDOC_READING_ENGINE=PYTHON                      (the default; STANDARD turns the service off)
SECUREDOC_READING_PYTHON_URL=http://127.0.0.1:8765   (the default; another address if the service runs elsewhere)
```

Optional: `SECUREDOC_READING_PYTHON_CONNECT_TIMEOUT_MS` (default 2000). Waiting for a page is limited by the OCR timeout, `SECUREDOC_OCR_TESSERACT_TIMEOUT_SECONDS` (default 60).

At start-up the LexaVault log says which reading it uses: `READING_ENGINE engine=PYTHON service=http://127.0.0.1:8765`. Since task 0263 it then asks the service's health once and says `READING_SERVICE state=UP`, or warns loudly (a starred block) `READING_SERVICE state=DOWN`: LexaVault starts either way and reads the standard way until the service answers. With `PYTHON` and no address it warns `READING_ENGINE engine=PYTHON service=NOT_CONFIGURED`. Any value other than `STANDARD` or `PYTHON` stops the start.

## 4. Check it works

- Process a case. Pages the service read show `READING_SERVICE` lines in the LexaVault log, at debug level.
- **`READING_NOT_READ` warnings** mean the service did not read a page; since task 0270 it is never read the standard way instead, and when the service is down the case waits (see below). The reason code says why: `CONNECT_FAILED` (not running, or the connection was refused; since task 0235 the line's `cause=` names the exception's class (since 0236 with its message, digits shown as `#`), and the service keeps up to 64 connections waiting instead of Python's default 5), `HTTP_503_BUSY` (a page waited longer than `--wait-seconds` for a free slot: raise `--max-reads` if the machine has the cores, or `--wait-seconds`), `NOT_CONFIGURED` (no address set).
- **The service down (task 0263).** A refused connection is not retried: the first page logs `READING_NOT_READ reason=CONNECT_FAILED` and `READING_SERVICE_DOWN reason=CONNECT_FAILED`, and cases wait (task 0270). While it is down, LexaVault asks the service's health at each page it would read; when it answers, the log says `READING_SERVICE_BACK durationSeconds=N` and the next page is read by the service again, by itself. A connection that times out does not: a busy service can be slow to take a connection, so only that page is not read (the document's own failure: its tries, then an incident). A refused connection marks the service down only when its health is refused too.
- **Which reading read each document (task 0263 part 2, for us only).** Each Text, Find and Vision step logs `DOCUMENT_READING document=... stage=... reading=PYTHON|STANDARD|MIXED pythonPages= standardPages= fallbackPages=`, and the database keeps it per document (`documents.reading`, `documents.reading_fallback_pages`) and per entity and day (`reading_fallback_days`, UTC). No customer screen, report or summary shows it.
- **IT is told.** The status check `service-reading` (Support, the checks every 30 seconds) is DOWN while the service does not answer. Down for more than 2 minutes, the condition "Python reader down" is raised once (critical: mail to IT at once, by the notification settings), and "Recovered" is sent when the service answers again. Support > Status says, in plain words: "The reading service is not answering. Documents kept being processed, checked and redacted; nothing is waiting." and "Restart the LexaVault reading service. Contact support if it keeps happening."
- To compare both paths on your own pages, see `ReadingServiceComparisonTest` (developers).

## 5. The docTR engine (optional)

The docTR engine reads a page with docTR (better on handwriting, skewed and noisy scans) and a sparse page with Tesseract, as before. LexaVault's side does not change: same contract, same settings, same fallback.

1. **Packages** (once, about 0.6 GB for the CPU build), in a Command Prompt in `C:\LexaVault\reading-service`:

   ```
   python -m pip install --index-url https://download.pytorch.org/whl/cpu torch==2.15.0 torchvision==0.29.2
   python -m pip install -r requirements-doctr.txt
   ```

   For a GPU instead (NVIDIA, driver with CUDA 13.2; about 2.9 GB), see the line in `requirements-doctr.txt`.
2. **Models** (once, about 124 MB): `python reading_service.py --fetch-models`. It downloads the two pinned model files into `reading-service\models` and checks each against its SHA-256; a file that does not match is not kept. The service never downloads anything while it runs. To install without internet, copy the `models` folder from a machine that fetched them.
3. **Start** with `python reading_service.py --engine doctr` (or set `READING_ENGINE=doctr`). The health answer names `"engine": "doctr+tesseract-sparse"`.

| Option | Default | Meaning |
|---|---|---|
| `--engine` (`READING_ENGINE`) | `tesseract-passthrough` | `doctr` for the docTR engine |
| `--models` (`READING_MODELS`) | `reading-service\models` | Folder of the pinned model files |
| `--device` (`READING_DEVICE`) | `cpu` | `cuda` to run docTR on the GPU. Beside LexaVault's two AI models the 16 GB card has only about 370 MB to spare, so `cpu` is the default |
| `--max-reads` (`READING_MAX_READS`) | `16` with `doctr` | Pages taken at once. docTR reads one page at a time and the others wait in line; LexaVault reads several pages in parallel; a page over the limit waits up to `--wait-seconds` |
| `--clean-up-steps` (`READING_CLEAN_UP_STEPS`) | all five | Task 0266: the clean-up steps a page gets when LexaVault asks for the clean-up (comma-separated from `perspective,deskew,contrast,watermark,despeckle`). The clean-up runs only when LexaVault's internal switch `securedoc.reading.python.clean-up` is `true` (off by default); it needs OpenCV, installed with `requirements-doctr.txt` |

A model missing or not the pinned file, or `cuda` asked for where there is none, makes the service answer `503 ENGINE_NOT_READY`: no page is read and cases wait. docTR reads one page at a time; a page over `--timeout` answers `504` and that page is not read (its tries, then an incident).

## 6. On a developer machine: Start-LexaVault-Local.ps1 (task 0263)

With the reading `PYTHON` (the default), `Start-LexaVault-Local.ps1` asks the service's health before it starts the app. It answers: nothing to do (`Reading service: UP`). It does not answer and its address is on this machine: the script starts it as its own process without a window, which keeps running when the script's window or the session ends. Its log is `.run\logs\reading-service.log` (and `.log.out`); the script waits up to 2 minutes for its health, then starts the app either way. `Stop-LexaVault-Local.ps1` stops the service only when the start script started it (marker `.run\reading-service-started-by-script`, its process number in `.run\reading-service.pid`); a service started another way keeps running.

Which Python and which options, in `lexavault-ai.properties` (or the environment variable in brackets):

```
reading-service.python=C:\path\to\python.exe          (LEXAVAULT_READING_PYTHON; default: python on the PATH)
reading-service.args=--engine doctr --max-reads 16     (LEXAVAULT_READING_ARGS; the options of section 1 and 5)
```

The port is taken from the address (`SECUREDOC_READING_PYTHON_URL` or `securedoc.reading.python.url`, default 8765). An address on another machine is not started: the script only warns.

## 7. When the service is down (task 0270)

With the Python reading, LexaVault does **not** read a page the standard way when the service does not read it. Cases wait instead: their jobs show `WAITING_FOR_READING`, no try is used, and they go on by themselves when the service answers (`READING_OUTAGE_STARTED`, `READING_OUTAGE_ENDED`). IT is told by the existing reading service check.

- **The app starts the service again** where it can: only when its address is on the same machine and the program is set. At most 3 tries per outage, at least 60 seconds apart; no window (on Windows `pythonw.exe` is used when it stands beside `python.exe`); its process number goes to the same files the start script writes, so the stop script stops it. Settings (internal):
  ```
  securedoc.reading.python.restart.python      the Python program
  securedoc.reading.python.restart.directory   the reading-service folder
  securedoc.reading.python.restart.args        reading_service.py --port 8765 --engine doctr ...
  securedoc.reading.python.restart.log-file    its log file
  securedoc.reading.python.restart.pid-file / marker-file
  securedoc.reading.python.restart.max-tries   3
  securedoc.reading.python.restart.min-seconds 60
  securedoc.reading.outage.probe-seconds       15 (how often a waiting app asks the service)
  ```
- **No standard fallback (owner 7 Dec):** the former support switch `securedoc.reading.standard-fallback` is removed; set to `true`, LexaVault does not start (remove the setting).
- With `securedoc.reading.engine=PYTHON` and no address, LexaVault does not start.

## Stop or remove it

Set `SECUREDOC_READING_ENGINE=STANDARD` and restart LexaVault, then stop the scheduled task. Removing the setting is not enough: `PYTHON` is the default. If the service stops while LexaVault still uses `PYTHON`, no page is read the standard way instead: the work that reads pages waits (`WAITING_FOR_READING`) and goes on by itself once the service answers.
