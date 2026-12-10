# The night kit (task 0299)

Rehearses one night of a bulk archive migration: thousands of made-up documents arrive in the watched folder in waves, and the morning report shows where every one of them ended. Design: `docs/work/0299-design.md`.

Everything is made-up. Nothing touches the protected containers or the owner's folders. The reports hold counts, codes and times only, never a value.

## 1. Build the made-up set `mig1` (once)

`mig1` comes from B's timeshare generator (task 0289), used read-only. It has its own seed, and it never uses ts1w or ts1h. Export the generator from B's branch into a scratch folder, then build in a throwaway container:

```
git archive <0289 commit> test-tools/timeshare test-tools/v6b test-tools/owner-run/sets | tar -x -C <scratch>
MSYS_NO_PATHCONV=1 docker run --rm --name lexavault-0299-gen --cpus 2 -v "<scratch>/test-tools:/tools:ro" \
  -v "C:/dev/lexavault/test-pdfs:/out" -v "<repo>/test-tools/night-kit:/kit:ro" -e CASES=250 python:3.13-slim sh /kit/build-mig1.sh
```

- 250 cases is about 2,000 PDFs. A 3-case trial gave 24 PDFs in about a minute.
- The build writes `test-pdfs\migration-mig1` and `test-pdfs\mig1-check.log`.
- The check log holds values: never paste it anywhere.

## 2. Run a night

```
node test-tools/night-kit/night.mjs --set C:\dev\lexavault\test-pdfs\migration-mig1 --night n1 --limit 20 --wave 5 --every 60 --stops 1
```

**What it starts:**

- a throwaway database `lv-night-<night>-pg` (port 55499), removed at the end unless you pass `--keep`;
- the built app (port 18299, local profile, watched folder, local delivery);
- with `--ai mock` (the default), a stand-in AI on port 18298 that finds nothing, so no GPU is used. With `--ai real`, the link and models come from `test-tools/lib/ai-settings.mjs`, and `hw-sample.mjs` records whether the AI ran on the GPU or the CPU.

**How the drops arrive:** `drop.mjs` drips the cases in waves, in its own process, so it carries on while the app is down. Each case gets its PDFs first, then its trigger file, which is moved in last and whole.

**Settings:**

- `--stops N` hard-stops the app N times while cases are mid-pipeline (like a power cut), then starts it again.
- `--stop-at TEXT,FIND,REDACT,EXPORT` (task 0301) stops once per listed stage, each while a job of that stage runs, `--stop-every-min` apart; `PICKUP` stops while a drop is in `_processing`. Not with `--stops`.
- `--stop-at REDACT --same-job N` (task 0301) stops N times (1 to 5) while the same job runs, waiting each time for its claim to run out (about 2 minutes) and the job to be claimed again: finding F2 on purpose. TEXT, FIND or REDACT only.
- After the run, `restarted-jobs.txt` lists each job whose claim ran out: stage, status, attempts, claim expiries and code.
- `--coordination on|off`: `on` is the installed setting, `off` is owner-run's (see finding F1 in the design).

**On a Linux GPU box (Lambda, design chat 9 Dec 08:55):** the same command, with PowerShell 7 (`pwsh`) installed for the database install step, Docker, Java 21 and Node 22. Build `mig1` there with section 1 (same seed, so the same set); pass `--jar` for the jar built from the branch and `--ai real` with `SECUREDOC_AI_BASE_URL`, `SECUREDOC_AI_MODEL` and `SECUREDOC_AI_VISION_MODEL` set for the box's AI server.

**When it stops:** the run waits until nothing moves, then reconciles and writes `morning-report.md` into `%TEMP%\lexavault-night\<night>`. It exits with code 1 when a document is unaccounted or something was taken in twice. With an app that records each case's intake type (task 0307), the report also counts live and migration cases apart and says for how many cases split routing was skipped (migration); with an older app it is as before. Two sections name what the counts can't (task 0299, findings F7 and F8): **Stopped documents** lists each stopped case's jobs that carry a code, with the document's file name, stage, job status and code (read from the database before it is removed), and **Waiting in Review, by reason** counts the cases in Review by the reason codes the product wrote on each case's last `CASE_FINISHED` line in `app.log` (for example `LOW_CONFIDENCE:SSN`, `FINAL_CHECK:CARD`), plus how many Review cases have no such line.

## 3. Parts

| File | Does |
|---|---|
| `drop.mjs` | drips a set into a watched folder; writes `drops-<night>.json` (the "documents in" list) |
| `buckets.mjs` | the reconciliation rules: every document in exactly one bucket, plus the doubles |
| `reconcile.mjs` | reads the database (read-only SQL through `docker exec`) and the folders, then applies the rules. It refuses the protected containers. |
| `morning-report.mjs` | writes the operator's page, using the product's own code list for "what to do" |
| `hw-sample.mjs` | samples GPU use and models in GPU memory during a real-AI night |
| `night.mjs` | runs all of the above for one night |

**Tests:** `node --test test-tools/night-kit/*.test.mjs` (made-up rows only).
