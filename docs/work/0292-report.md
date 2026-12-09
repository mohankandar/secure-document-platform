# 0292: CPU-only speed (no GPU)

Date: 2026-12-09. Queue C. Task 0292 (R4), design chat 2026-12-08 21:10 (Q1: measure from per-page vision times, no switch; Q2: tonight after "A off the GPU").

Outcome: **measured**. Nothing in the product changed. One test-tool option was added (`--vision-off`, below).

## How it was run

- **Machine:** this laptop, quiet (A off the GPU at 23:15; B and A waited for "0292 done", posted 00:14). 61.6 GiB memory (the AI server's own report). The CPU model was not read (C's permission check refused a hardware query).
- **AI server:** a second Ollama 0.40.18 on `127.0.0.1:11435`, started with `CUDA_VISIBLE_DEVICES=-1 OLLAMA_VULKAN=false GGML_VK_VISIBLE_DEVICES=-1`. Its log says `library=cpu`, `total_vram="0 B"`. (With CUDA hidden alone it still used the GPU through Vulkan.) The shared server on 11434 and the GPU were not touched. The server was stopped afterwards.
- **Models:** today's Qwen pair, text `qwen3.5:9b`, vision `qwen3-vl:8b-instruct`, reasoning effort none.
- **App:** `next` `89c941ce`, run by `owner-run.mjs --set v6d --only v6d-03,v6d-13,v6d-23 --ai-link http://127.0.0.1:11435 --text-model qwen3.5:9b --vision-model qwen3-vl:8b-instruct --scorer-cache`, once as is and once with `--vision-off`.
- **Set:** 3 of v6d's 30 drops, one per document type (timeshare, bank, mortgage): **10 PDFs, 12 pages**. The whole set was not run, so as not to hold the GPU from B all night. This set's scorecards are partial (`-part`); they are not comparable with a full round.
- **CPU and memory:** `typeperf` every 5 s (total CPU %, available memory).
- **Times:** owner-run's "Time per stage" (from the app's own `durationMs` and pipeline lines) and the app's `FINAL_CHECK_COMPLETED` lines.

## Results

| | Vision on | Vision off |
|---|---|---|
| First job queued to last job done | **1005 s** | **157 s** |
| Pages per minute | **0.72** (84 s a page) | **4.6** (13 s a page) |
| Reading (TEXT), working | 17 s | 17 s |
| Detection with the text AI (FIND), working | 82 s | 270 s |
| Vision during detection | 9 pages, 817 s; per page mean 90.8 s, median 73.8 s, slowest 337.4 s | none |
| Redaction + final check (REDACT), working | 2655 s | 3 s |
| of which the final check's vision re-reads | 12 page reads in 10 documents; check 87 s to 684 s a document, 2628 s in all | 0 |
| Export, working | 1 s | (none: all held) |
| Text AI call on CPU | 2 s to 37 s a call | same |
| CPU, total (mean / max) | 64 % / 83 % | 56 % / 73 % |
| Free memory, lowest | 10.5 GB | 11.5 GB |
| Leaks / must-not wrongly covered | 0 / 0 of 35 | 0 / 0 of 35 |
| Cases automatic / to Review | 3 / 0 | 0 / **3** (9 unread pages) |

"Working" is the sum of each job's own time. Jobs run side by side, so working time can exceed the elapsed time.

## What it means

1. **Without a GPU, vision costs most of the time.** With vision on, about 85 % of the working time is the vision model, and about three quarters of that is the **final check** re-reading redacted pages (12 reads), not detection (9 reads). Text reading, rules and the text AI together took under 2 minutes for 12 pages.
2. **Vision off is about 6 times faster, but it is not a working setting for this set.** Every case went to Review: the 9 image pages (voided check, scanned forms) could not be read, so they were held for a person.
3. **Q1, vision only on pages the rules hold:** in this set, the pages held with vision off (9 unread) are the same 9 pages vision read during detection. So limiting detection's vision to held pages **saves nothing here**: detection already reads only those pages. The large cost is the final check's re-read (about 2,630 s of 3,570 s working). Any CPU-only saving would have to come from there. That is a product question, not measured further here.
4. **Size of a CPU-only install:** at 0.72 pages a minute with both AIs, this laptop does about 43 pages an hour, if the pages are like v6d's (many image pages). Text-only pages would be much faster (13 s a page here, including the text AI).

## Changed

- `test-tools/owner-run/owner-run.mjs`: `--vision-off` saves the entity's policy with `visionEnabled: false` for the round, and stops the round if the stored switch is still on. The next round without it puts the first policy back (vision on). README section "Vision off for a round (task 0292)".
- Map 03-pipeline: two references to owner-run's `/finalize` line moved (they were already out of date).

## Checks

- `node --check test-tools/owner-run/owner-run.mjs`: passed.
- The option, proved by the run itself: "Vision switched off for the round (--vision-off)" (the stored switch read back as off); 0 vision pages read.
- Maps: `python docs/architecture/maps/check-refs.py .`: 7332 references, 0 broken. `bash scripts/ci/check-product-names.sh`: clean.
- No other product's name or behaviour in code.

## Files kept (outside the repo)

The scorecards are in `test-tools/owner-run/results/20261209-041915-*-part.md` (vision on) and `20261209-045754-*-part.md` (vision off). Results are not committed, as usual.
