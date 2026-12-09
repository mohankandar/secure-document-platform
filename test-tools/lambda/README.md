# Lambda GPU proof machine (task 0306)

Runs owner-run rounds on a rented Lambda GPU instance, so proof rounds don't need the owner's laptop GPU.

**Rules.** The owner launches and terminates the instance. A session uses only its IP and the session's own SSH key
(`~/.ssh/lexavault-lambda`), never a Lambda account, API key or password. Only made-up test sets go over (never ts1h
unless the owner asks; `push.sh` refuses it otherwise); no secret and no real document. The AI server and the reading
service listen on 127.0.0.1 only; `setup.sh` stops if either listens on a public address (Lambda's own browser terminal and notebook are left alone). Each session ends by
posting "done, terminate" so the owner stops the billing.

| Script | Where it runs | What it does |
|---|---|---|
| `push.sh <ip> <code-worktree> <set-folder>...` | owner's machine (Git Bash) | packs the commit (git bundle), its built API jar, `lexavault-ai.properties` (refused if it holds a key, token or password line), owner-run's Linux support as a patch (applied only where the commit lacks it), the named sets and their answer keys, docTR's models and the scorer's PDFBox jars; copies them to `~/lv-in` |
| `setup.sh` | the instance | installs Docker, JDK 21, Node 22, PowerShell 7, Tesseract, poppler, a CUDA PyTorch venv for docTR, Ollama (127.0.0.1) with the two models the settings file names; unpacks; starts the reading service on the GPU. Safe to rerun |
| `run.sh <owner-run options>` | the instance | one owner-run round against `~/lexavault/test-pdfs`; log in `~/lexavault/last-run.log` |
| `fetch.sh <ip> <folder>` | owner's machine | copies the scorecards and the last log home |

Example:

```bash
test-tools/lambda/push.sh 68.209.104.105 /c/dev/lexavault/lv-b-merge-r11 watched-drops-v6d watched-drops-v6 watched-drops-v6e
ssh -i ~/.ssh/lexavault-lambda ubuntu@68.209.104.105 'bash ~/lv-in/setup.sh'
ssh -i ~/.ssh/lexavault-lambda ubuntu@68.209.104.105 'bash ~/lv-in/run.sh --sets v6d,v6,v6e --reading python --fresh-db'
test-tools/lambda/fetch.sh 68.209.104.105 /c/dev/lexavault/lambda-results/$(date +%Y%m%d-%H%M)
```

owner-run works on Linux since task 0306 (PowerShell 7 for the install steps, `SIGTERM` to stop the app, the Maven
cache under `HOME`, `:` between class-path entries, Tesseract's language folder from `TESSDATA_PREFIX` or the packaged
folders). The leak traps still run locally: they build with Maven and need
platform-core's packages, whose token never goes to the instance.

**Learned on the first day (9 Dec):** the database install step needs the setup jar as well as the API jar (both are
sent); Ubuntu 22.04's own Python (3.10) has no build of the pinned PyTorch, so setup installs Python 3.12; its own
Tesseract is 4.1, so setup installs Tesseract 5 from its package source by the key's fingerprint
(`add-apt-repository` hung). Lambda's own browser terminal and notebook listen on the instance: they are the owner's and
are left alone.
