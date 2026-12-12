# Stage 5: first 24 GB GPU speed run (G24), 11 Dec 2026

Queue C. Plan: `docs/work/stage5-speed-plan.md` (design chat OK 11 Dec 17:12; G24 ordered 17:24, run by B on the owner's Lambda box). Nothing in the product changed.

## How it ran

- **Box:** Lambda 1x **A10 24 GB** (us-east-1), launched by the owner 17:38. Run by B with `queue\docs\g24-speed.sh`, 00:13Z to 01:23Z (19:13 to 20:23 ET).
- **App:** `next` `89987d03` (round 13) with zone check on, python reading, fresh database each level, `owner-run.mjs --set v6d --reading python --scorer-cache --fresh-db`. Models: text `qwen3.5:9b`, vision `qwen3-vl:8b-instruct`, reasoning effort none.
- **Set:** v6d, 30 cases, 104 PDFs, **120 pages**, of which the vision model read **33** (picture, scan and handwriting pages).
- **Levels:** AI requests at once N = 2 (today's default), 4, then 1: the AI server's `OLLAMA_NUM_PARALLEL=N` and the app's `SECUREDOC_AI_PARALLELISM=N`, `SECUREDOC_AI_REQUESTS_AT_ONCE=N`. Warm-up call per model before each level.
- Results: `C:\dev\lexavault\lambda-results\g24-speed` (each level's scorecards carry its round id: p2 `001345`, p4 `003853`, p1 `010015`).

## Results

| | N=1 | N=2 (default) | N=4 |
|---|---|---|---|
| First job queued to last job done | 579 s | 560 s | **471 s** |
| **Pages a minute** (120 pages) | 12.4 | 12.9 | **15.3** |
| Vision read, seconds a page (mean / median / slowest) | 8.0 / 7.7 / 15.6 | 16.0 / 14.4 / 48.2 | 20.0 / 13.8 / 77.3 |
| Working time FIND / VISION / REDACT (s, all jobs) | 348 / 263 / 1018 | 798 / 529 / 1223 | 717 / 661 / 991 |
| VRAM peak (whole level, scoring included) | 14.7 GB | 15.9 GB | **17.4 GB** |
| GPU use, mean over the level (scoring included) | 77 % | 72 % | 82 % |
| Both models on the GPU (`ollama ps`) | 100 % | 100 % | 100 % (7.8 + 6.3 GB) |
| Leaks / must-not wrongly covered (440) | **0 / 0** | **0 / 0** | **0 / 0** |
| Cases to Review (of 30) | 1 | 1 | **2** |
| Extra redaction (words covered that are not sensitive) | 55 | 52 | 56 |
| Unread pages | 0 | 0 | **1** (`v6d-01`, READ_IN_PART) |

"Working" is the sum of each job's own time; jobs run side by side, so it can exceed the elapsed time. Almost all of FIND's queued-to-done time is waiting in line (N=2: 30,326 of 31,124 s), so the AI's requests at once are what limit the speed.

## What it means

1. **One 24 GB GPU does about 12 to 15 pages a minute on v6d**: about 18,000 to 22,000 pages a day if run round the clock. v6d is picture-heavy (33 of 120 pages go to the vision model, and the final check reads picture pages again). The first customer's pages are mostly digital (about 90 % DocuSign), so their rate should be higher. The per-class split (digital vs picture page) is the next measurement, on the laptop with the fixed speed set (plan, G16).
2. **At v6d's mix**, a normal day (~64,000 pages) needs **about 3** such GPUs, and a peak day (~112,000) **about 5 to 6**. That matches the earlier estimate (R4). It is an upper bound for a mostly digital customer.
3. **4 at once is 19 % faster than 2**, and fits easily in 24 GB (17.4 GB peak). On the laptop's 16 GB card it would not: N=2 already peaks at 15.9 GB there.
4. **Same result (R4): not quite.** All three levels have 0 leaks and 0 wrong covers. But **at N=4 one page of `v6d-01` was read only in part** (an unread page, READ_IN_PART), which sent the case to Review. That counts as a system review on a readable page (principle 0 (3)). Extra redaction also varies by a few words (52 to 56). One case in one run is too little to blame the load, but under the plan's rule it is a finding, not something to tune away. **Recommendation:** keep N=2 as the default until the N=4 page is explained (explained below: a context limit of the box's AI server). The app's own log of that level is still on the box (`/tmp/lexavault-0106/20261212-003853/logs/app.log`).

## Per page class (from the same logs, `test-tools/speed/per_class.py`)

A document is *picture* when a page needed OCR or was read by the vision model, otherwise *digital* (its text is in the PDF). v6d has 41 digital documents (46 pages) and 63 picture documents (74 pages, 33 of them read by the vision model). "Work" is the sum of each document's own job times; the run's overlap (work divided by elapsed time) turns it into pages a minute.

| | Digital: work s a page | Digital: pages a minute | Picture: work s a page | Picture: pages a minute |
|---|---|---|---|---|
| N=1 | 4.4 (FIND 2.9, REDACT 1.4) | 41.8 | 21.0 (REDACT 12.9, VISION 3.6, FIND 2.9) | 8.7 |
| N=2 | 11.1 (FIND 9.7) | 25.6 | 29.0 (REDACT 15.7, VISION 7.1) | 9.8 |
| N=4 | 10.7 (FIND 9.3) | 29.8 | 27.1 (REDACT 12.6, VISION 8.9) | 11.7 |

- A picture page costs **3 to 5 times** a digital one. Most of it is the final check's vision re-read (in REDACT), more than detection's vision read.
- With more calls at once, each call takes longer (digital FIND 2.9 s at N=1, about 9.5 s at N=2 and N=4), so the per-class rates are **estimates**, not separate measurements.
- **At the first customer's mix (about 90 % digital pages):** about 22 to 30 pages a minute on one 24 GB GPU, or **about 32,000 to 43,000 pages a day**. So **about 2 GPUs for a normal day (64,000 pages) and 3 to 4 at peak (112,000)**, against 3 and 5 to 6 at v6d's mix. Caveat: v6d's digital documents are short (1 to 2 pages); DocuSign contracts of about 40 pages send more pages per AI call, which may change the digital rate either way. The fixed speed set on G16, run as a digital-only and a picture-only part, measures this directly.

## The N=4 page explained (B 20:41, codes only; `lambda-results\g24-speed\p4-read-in-part.txt`)

- The page was held by the **final check's own vision read** (BEFORE_KEEPING, page 1), not by detection.
- The chain: the model first repeated an item (`VISION_ASKED_AGAIN cause=REPEATED_ITEM`). The next answer ran 84 s and stopped at `finish=length` with **tokensIn 1,935 + tokensOut 2,161 = 4,096**. Then came `AI_ANSWER_CUT_SHORT`, asked again, `VISION_LOOPED_ON_PLACEHOLDER`, and `FINAL_CHECK_HELD kind=UNREAD reason=READ_IN_PART`. It failed closed (a system review), with no leak.
- **4,096 is the box's AI server context per request** (`ollama ps`: 4096 at every level), not the app's answer cap (4,096 tokens of output). **This laptop's AI server runs the vision model with 8,192** (`/api/ps`, 11 Dec 20:45). So the box could never give the app the answer room it asks for, and **the two setups did not run the same settings**. That is an R4 gap in our set-up, not a speed limit of the GPU. The looping answer is what made it long; it can happen at any N, and the load only made it slower.
- **Consequence:** the kit and every AI server we run must pin the context. 8,192 (or more) for the vision model, so input plus the 4,096 answer cap fits. The setting is `OLLAMA_CONTEXT_LENGTH`, or `num_ctx` per request. A quick test: rerun N=4 on a 24 GB box with 8,192 and check the VRAM peak (it grows with N times the context). Proposed for C4 (install settings name each plug-in): the app reads the AI server's context at start, prints it on the start line, and refuses less than input room plus answer cap (fail closed).

## G16: laptop 16 GB GPU, per page class (11 Dec, CPU shared with a Maven build)

The fixed speed set run as two parts, on `next` `227f46b2`: **digital** (63 cases, 141 documents, 174 pages, no image in the PDF) and **picture** (76 cases, 172 documents, 194 pages). Both are made-up copies of v6d, v6 and v6e, split by whether the PDF holds an image (`C:\dev\lexavault\speed-digital`, `speed-picture`, outside the repository). `owner-run.mjs --sets v6d,v6,v6e --reading python --scorer-cache --fresh-db`, the laptop's AI server (qwen3-vl context 8,192; the app learned `requestsAtOnce=1`, `parallelism=2`) and reading service (doctr) as they were. **Both parts ran while B's round-15 build and A's 0327b tests loaded the CPU**, so the CPU stages (TEXT/OCR, REDACT) are slower than on a quiet machine.

| Part | Pages | First job to last job done | Pages a minute | Work s/page | Leaks | Wrongly covered | Unread | To Review before review |
|---|---|---|---|---|---|---|---|---|
| digital | 174 | 326 s | **~32** | 5.9 | 0 | 0 of 663 | 0 | 0 (trap holds not counted) |
| picture | 194 | 1,150 s | **~10** | 38.8 | 0 | 0 of 669 | 0 | 2 + 1 + 3 of 25 + 25 + 26 |

- In the digital part, 26 documents (44 pages) still went through OCR (`ocrPages>0`) without an image object: 8.1 work-s/page against 5.2 for the 130 text-layer pages.
- Picture work per page: REDACT (with the final check's vision re-read) 15.9 s, TEXT/OCR 12.1, VISION 5.5, FIND 5.3. 115 of the 194 pages had a vision read.
- v6e's picture part sent 3 of 26 cases to Review, over the target of 2. These are picture cases only, so the rate is not the mixed set's.
- **At the customer's ~90 % digital mix:** 1 / (0.9/32 + 0.1/10) is **about 26 pages a minute on one 16 GB GPU**, or about 37,000 pages a day. That is within G24's 22 to 30 estimate, measured directly here.
- The digital rate is the one to watch. It is FIND-bound (3.8 s/page, the text AI) on an AI server that takes one request at a time.

## CPU sample (12 Dec 02:03-02:45, quiet machine) and the same-result check (R4)

The setup:
- A second AI server on `127.0.0.1:11435` with the GPU hidden (`CUDA_VISIBLE_DEVICES`, `HIP_VISIBLE_DEVICES` and `GGML_VK_VISIBLE_DEVICES` = -1, `OLLAMA_VULKAN=0`). It reported compute `cpu` and 0 B VRAM. Both models ran with `size_vram` 0 and context 8,192, the same context as the GPU server.
- The same model store and the same models (text `qwen3.5:9b`, vision `qwen3-vl:8b-instruct`). The shared 11434 server was not touched.
- Reading: the 8765 service as it is (doctr, `--device` default `cpu`).
- `next` `227f46b2`, `owner-run --sets v6d --test-pdfs C:\dev\lexavault\speed-cpu --reading python --scorer-cache --fresh-db --ai-link http://127.0.0.1:11435`.
- **Sample:** 9 whole v6d cases (01, 02, 04, 05, 08, 12, 14, 18, 22): 35 documents, 40 pages, digital and picture.
- The machine was quiet: A's 0329b ended 02:01 and B had finished.

| | Pages | First job to last job done | Pages a minute | Work s/page | TEXT | FIND | VISION | REDACT |
|---|---|---|---|---|---|---|---|---|
| all | 40 | 1,263 s | **~1.9** | 132.5 | | | | |
| digital pages (14 documents) | 15 | | (~4.9 alone) | 51.9 | 0.1 | 49.7 | 0 | 2.0 |
| picture pages (21 documents) | 25 | | (~1.4 alone) | 180.9 | 3.4 | 48.6 | 52.0 | 76.8 |

- Vision pages read: 8, 162.5 s a page on average (slowest 606.5 s).
- On the CPU the text AI (FIND) is the cost for digital pages (about 50 s a page against 3.8 on G16), so the CPU is about 10 times slower for digital and 5 times for picture pages.
- 0292's 0.72 pages a minute (8 Dec, 12 pages of v6d) was older settings and a picture-heavy pick; this sample is about 1.9 at v6d's own mix. At the customer's ~90 % digital mix, the CPU estimate is about **4 pages a minute**, or **about 5,800 pages a day per laptop-class machine**. That is far from 64,000, so the CPU is the R4 "same result" check, not a production setup.

**Scores:** 0 leaks, 0 must-not values wrongly covered (of 142), 0 missed (69 values), 0 unread. Before review 8 of 9 cases automatic. As proposed, all 69 covered.

**Same result, per value (CPU vs G16, the same 35 documents):** 33 of 35 files are identical in every value's state, every must-not's state, delivery, leaks and extra words. Two differ:
1. **v6d-02 (`-02-ts-upgrade.pdf`): held on the CPU, delivered on G16.** This is the field-check trap, and its expected result is a **hold** (contract number different). G16 ran the set split into a digital and a picture part, so the case's documents were never together and the cross-document field check could not fire there. On the CPU the case was whole and it held, as expected. So the difference comes from how G16 split the set, not from the CPU. As proposed, the SSN is covered.
2. **v6d-08 (`-04-voided-check.pdf`): one extra word covered on the CPU, by the vision model.** Both values are covered and the must-not check number is kept on both setups, so the scorecard's over-redaction (must-not values) stays 0. This is a small difference in the vision model's box (CPU against GPU arithmetic). It touches no value. **For the design chat:** a cover that differs by one word between CPU and GPU is a real R4 difference, listed here and not tuned away.

**The one word, followed up (design chat 04:05, read only):**
- **It is the vision model's answer, not our rounding.** In detection, the vision model read this page and answered `items=2` on the GPU (G16, `VISION_PAGE_READ ... items=2`, `merged=2`) but `items=0` on the CPU (`durationMs=37899`). With the vision model's item, the account number's box is the union of the OCR words and the model's coordinates. Without it, the box is from the OCR words only (`READER_WORDS`, found by TEXT).
- The delivered page images differ only around the account number. G16's black box runs from 0.4329 to 0.7271 across and 0.3432 to 0.3790 down (fully black). The CPU's is 0.4461 to 0.7271 and 0.3468 to 0.3760 (the OCR box). **The GPU's box is the wider one.** The routing number's box is identical.
- So the "1 extra word" on the CPU does not come from a wider cover. The scorer read the CPU's delivered page with the CPU vision server (`aiServer` 11435), and G16's page with the GPU server. The word count is most likely the scorer's own vision read differing on the CPU. To confirm, score the CPU's delivered file with the GPU server once (not run).
- **Recorded as never-again case NA-0030** (`feature/na-0030-cpu-voided-check` `115a659f`, on B's 0331 branch): this page's account number, python reading, expect HELD (with detection's finding taken away, the final check must still hold the file). The case pins the safety net for the setup where the vision model finds nothing and the OCR words alone carry the cover.

**R4 result on this sample:** the same covers and holds, apart from one word of box width on one picture page. 0 leaks and 0 over-redaction on both setups.

## Limits

- One short level each (about 8 to 10 minutes of work, 30 cases), on round 13's commit. Not the January settings or set.
- GPU use and VRAM include the scorer's own vision reads after each level.
- The app's telemetry file was empty on the box. Per-stage times come from owner-run's "Time per stage" (the app's own `durationMs` lines).
- An A10, not the RTX 6000 named in the plan (both 24 GB).

## Next

- B, before the box stops: the cause of `v6d-01`'s READ_IN_PART at N=4 (one grep of that level's `app.log`, codes only).
- G16 done, and the CPU sample (sections above).
- G16 again on a quiet CPU, and with the AI server taking 2 requests at once, for the January numbers.
- G24 on the held-back set: read off B's stage 5 scoring run.
