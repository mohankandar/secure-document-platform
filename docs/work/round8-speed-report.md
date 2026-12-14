# Round 8: speed per set, from the shared benchmark's logs

Date: 2026-12-04. Queue B, for the design chat (4 Dec 17:15, item 3): the round-8 speed numbers per set, so round 9's performance work starts from data. Offline: from the saved run folders only, no AI server.
Rounds: the shared benchmark of 4 Dec (`benchmark-20261204-181818`, `next` `93de3ec7`: v6d, real-v3, real-v4, v6, v6b) and the v6d-layered round of task 0209 (`90df3325`).
Tool: `node test-tools/owner-run/speed.mjs <run folder> ...` (new; tested by `speed.test.mjs`). Run folders are in `%TEMP%\lexavault-0106\<round>`.

## How it is measured
- **The round:** first case taken to last job done (the scorecard's `roundSeconds`). Everything is clipped to it, so the as-proposed work after the round is left out.
- **Each kind of work** the app logs with its duration: summed time, and wall time. Wall time is the clock time during which at least one such job was going on. Summed time divided by wall time is how many ran at once on average.
- **The kinds:**
  - AI text calls (`AI_ANALYSIS_COMPLETED`);
  - vision page reads (`VISION_PAGE_READ`);
  - the final check before keeping (`FINAL_CHECK_COMPLETED`), with its pages that have vision items apart;
  - the text step with OCR (`DOCUMENT_EXTRACTION_COMPLETED`);
  - redaction less its final check (`DOCUMENT_REDACTION_COMPLETED`).
- **"Any AI"** is the wall time during which at least one AI call (text, vision, or a final check with vision pages) was going on.
- **What is not measured:**
  - The find step's own `durationMs`: on staged runs it times only the step that joins a document's page batches. On v6d the AI calls alone are longer than it.
  - OCR inside the find step and the final check: it is not logged apart, so it is inside "the rest".

## Numbers

| Set | v6d | real-v3 | real-v4 | v6 | v6b | v6d-layered |
|---|---|---|---|---|---|---|
| Round | 20261204-155620 | 20261204-162752 | 20261204-165347 | 20261204-172014 | 20261204-174945 | 20261204-211208 |
| Cases | 30 | 24 | 24 | 30 | 30 | 30 |
| Round (s, first case taken to last job done) | 533 | 259 | 245 | 451 | 444 | 469 |
| Round per case (s) | 17.8 | 10.8 | 10.2 | 15 | 14.8 | 15.6 |
| A case, taken to settled (s, median / max) | 474 / 526 | 199 / 257 | 184 / 242 | 393 / 448 | 406 / 436 | 398 / 466 |
| Any AI call going on (s of the round, %) | 524 (98%) | 246 (95%) | 232 (95%) | 446 (99%) | 437 (99%) | 459 (98%) |
| AI text calls: n; summed / wall (s) | 104; 989 / 483 | 83; 442 / 234 | 83; 415 / 214 | 104; 1049 / 386 | 104; 688 / 294 | 104; 828 / 409 |
| Vision page reads: pages; summed / wall (s) | 48; 798 / 344 | 15; 96 / 52 | 15; 82 / 44 | 53; 587 / 243 | 54; 521 / 220 | 48; 675 / 280 |
| Final check before keeping: summed / wall (s) | 559 / 161 | 138 / 101 | 161 / 107 | 737 / 191 | 829 / 210 | 553 / 157 |
| … of which with vision pages: pages; summed / wall (s) | 60; 557 / 160 | 12; 98 / 81 | 15; 125 / 95 | 55; 735 / 191 | 51; 826 / 209 | 60; 551 / 157 |
| Text step with OCR: OCR / typed pages; summed / wall (s) | 68 / 52; 92 / 16 | 25 / 243; 60 / 13 | 32 / 225; 61 / 13 | 69 / 51; 96 / 17 | 67 / 53; 100 / 17 | 68 / 52; 101 / 17 |
| Redaction less its final check: summed / wall (s) | 197 / 118 | 158 / 65 | 155 / 73 | 184 / 116 | 172 / 98 | 200 / 122 |
| Slow AI requests (AI_REQUEST_SLOW) | 10 | 4 | 5 | 12 | 14 | 6 |
| Queue wait, summed over jobs (s): FIND / VISION / REDACT | 32775 / 10647 / 2339 | 10514 / 342 / 123 | 9485 / 268 / 133 | 20564 / 6937 / 2897 | 18355 / 5575 / 5821 | 26304 / 8289 / 1701 |

## What the numbers say
1. **The AI server is the limit.** An AI call is going on for 95 to 99% of every round. Everything else runs in its shadow.
   - Calls run 4.5 to 5.3 at once on v6d, v6 and v6b (summed AI time over the any-AI wall time: v6d 2344 s / 524 s). On real-v3 and real-v4 it is about 2.6.
   - The slow-request warnings (`AI_REQUEST_SLOW`, 4 to 14 per round) come with that crowding.
2. **Time per AI call:**
   - **Text call:** 9.5 s on v6d (989 s / 104), 10.1 s on v6 and 6.6 s on v6b; about 5 s on real-v3 and real-v4.
   - **Vision page:** 16.6 s on v6d, 11.1 s on v6, 9.6 s on v6b; 5 to 6 s on real-v3 and real-v4.
   - **Final check with vision pages:** 9.3 s per vision page on v6d, 13.4 s on v6, 16.2 s on v6b.
3. **The final check before keeping** is the third AI load on the synthetic sets. It sums 553 to 829 s, almost all on documents with vision pages (51 to 60 pages a round), and is going on for 157 to 210 s of the round.
4. **OCR in the text step is small:** 60 to 101 s summed, 13 to 17 s of wall time, about 1.3 to 1.8 s per OCR page. The OCR inside the find step and the final check is not logged apart. Splitting it would need a duration on those reads (a log line, not a measurement change).
5. **Redaction less its final check:** 155 to 200 s summed, going on for 65 to 122 s of the round.
6. **Per case:**
   - Every case is dropped at once, so a case waits for the others. A case takes most of the round, taken to settled: median 184 s on real-v4, 474 s on v6d.
   - Each case adds 10 to 18 s to the round.
   - The queue waits (FIND 9,485 to 32,775 s summed over jobs) are cases waiting for the AI, not idle workers.
7. **The layered set** (0209: its scanned pages are read by our OCR, as v6d's are) takes 469 s against v6d's 533. Its AI text and vision time is lower in that run, and its text step is the same, 17 s wall.

## For round 9
- Fewer or shorter AI calls are what make a round faster. Faster OCR or redaction would not show while the AI is busy for 95 to 99% of the round.
- Candidates to measure, largest first on the synthetic sets:
  - the AI text call per document (about 1000 s summed per 30 cases);
  - the vision page reads (500 to 800 s);
  - the final check's vision reading (550 to 830 s).
- One measurement needs a log change first: OCR time inside the find step and the final check.

Files, kinds and times only; no value is read or shown.
