# 0306 report: proof runs on a rented Lambda GPU

Date: 2026-12-09. Queue B. From the design chat, 08:36 (owner 08:30-08:32: a Lambda GPU for proof runs, USD 60 budget).
Branch: `feature/0306-lambda-proof`.

Outcome: **working**. The owner launched `lv-proof-1` (1x Quadro RTX 6000 24 GB, Ubuntu 22.04, driver 580) at 08:42 and added B's key at 08:46. Setup finished at 09:04. A's booked 0298+0300 round has run there since; its first full scorecard (v6d) matches the laptop's.

## What was built

| File | Does |
|---|---|
| `test-tools/lambda/push.sh` | On the owner's machine: packs the commit (git bundle), its API and setup jars, `lexavault-ai.properties` (refused if it holds a key, token or password line), owner-run's Linux support as a patch, the named made-up sets and their answer keys (ts1h refused unless asked), docTR's models and the scorer's PDFBox jars; copies them to the instance. |
| `test-tools/lambda/setup.sh` | On the instance: Docker, JDK 21, Node 22, PowerShell 7, Tesseract 5 (by its key's fingerprint), poppler, Python 3.12 with the pinned CUDA PyTorch for docTR, the AI server on 127.0.0.1 with the two models the settings file names; unpacks; starts the reading service on the GPU, detached. Safe to rerun; stops if the AI server or the reading service listens on a public address. |
| `test-tools/lambda/run.sh`, `fetch.sh` | One owner-run round on the instance; the scorecards home. |
| `test-tools/lambda/README.md` | The rules and the steps. |
| `owner-run.mjs`, `readings.mjs` | owner-run on Linux: PowerShell 7 for the install steps, SIGTERM to stop the app, the Maven cache under `HOME`, the platform's class-path separator (two places), Tesseract's language folder from `TESSDATA_PREFIX` or the packaged folders. |
| map 14 | One row for `test-tools/lambda/`. |

## What went wrong on the first day, and the fix

| Found | Fix |
|---|---|
| `scp` without `-r` skipped the jars folder | `-r` |
| A rerun fetched branch refs the HEAD-only bundle does not have | fetch the bundle's `HEAD` |
| The pinned PyTorch has no build for Ubuntu 22.04's Python 3.10 | Python 3.12 (as on the laptop) |
| Tesseract 4.1 on Ubuntu 22.04; `add-apt-repository` hung | Tesseract 5 from its package source, key by fingerprint. A's first round there ran with 4.1 (noted to A) |
| The install step needs the setup jar too | push sends it |
| Two Windows-only spots in owner-run's scorer (language folder; `;` in a class path) | fixed, then the scorer's reading and OCR smoke-tested on the box before the restart |
| The reading service held the setup's SSH session open | started detached |

Each stop cost a restart: A's round started at 09:17 and ran through to scoring at 10:35.

## Proof

- `node --test` in `test-tools/owner-run`: 68 pass, 0 fail (after every change).
- `bash -n` on the four scripts: OK. `check-refs.py`: 0 broken.
- On the instance: A's 0298+0300 round, v6d: leaks 0, must-not 0 of 440, missed 0 of 207, Review 1 of 30, stopped 0 (as the laptop's round 11 proof). The 90 v6d/v6/v6e cases took 33-35 min to process (the laptop: about 75 min).
- The AI server and the reading service listen on 127.0.0.1 only (checked with `ss`). Lambda's own notebook and terminal are the owner's and left alone.

## Rules kept
- B used only the IP and B's own key; no Lambda account, API key or password.
- Nothing secret was copied: the settings file holds the AI link and model names only (checked by push.sh).
- Only made-up sets went over: v6d, v6, v6e, ts1w and C's mig1. Never ts1h.
- The leak traps do not run there: they build with Maven and need platform-core's packages, whose token never goes to the instance. They run on the laptop.

## Hours
Billing from 08:42. Running count kept in MERGE-SLOT. "Done, terminate" is posted at the end of the last booked run.

No other product's name or behaviour in code.

## Follow-up, 2026-12-09 14:55: Tesseract 5 had no language data

The first round on the box after setup.sh installed Tesseract 5 stopped every case with LV-PRC-005. Tesseract 5 reads only its own folder, and the English data from Ubuntu's 4.x package was not in it, so every OCR call failed. LexaVault failed closed as designed. setup.sh now installs `tesseract-ocr-eng` and `tesseract-ocr-osd` with Tesseract and stops if `tesseract --list-langs` has no `eng`. Checked on the box: Tesseract 5.5.1 with `eng` and `osd`. `bash -n` passes. The failed round is not counted as a result.

No other product's name or behaviour in code.
