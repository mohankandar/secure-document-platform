# Report 0153: the vision regression from 0139, answers cut short, and speed measured again

Date: 2026-12-01
Branch: `feature/0153-vision-regression`, from `next` at `6df889ab` (round 7a; `next` = integration head after PR #75)
Outcome: **DONE.** v3 and v4 meet the round-5 target (0 leaks, 1 of 24 to Review each). The v6 baseline ran without A's 0150 (not in `next` yet); v6 runs again once it is.

## Step 0: round-7 start
"ROUND 6 DONE:" written in QUEUE-B.md; TO-TEST entries added for 0137, 0141, 0142, 0148, 0149 (0137 and 0149 written from their reports, which had no draft; the other three as drafted); `next` fast-forwarded `33789670` → `6df889ab` (a push of the integration head, no force) and said so in all three queue files.

## Plan check (also in QUEUE-B.md)
- The request is as the task says, with one difference: `response_format` (now) and `format` (before 0139) are sent only on the second asking of a page whose first answer was not JSON (0119), so on a first asking the answer shape is not a difference.
- The image is the same before and after 0139: 1400 px on the long side, RGB PNG (`VisionModelPort.IMAGE_LONG_SIDE`, unchanged since 0064).
- The v6 expected file holds **222 values to cover and 432 must-not values (403 distinct)**, not the 235 and 419 the task names. The score counts what the file holds.

## Step 2: the cause, measured
Tool: `test-tools/vision-probe` (new; renders the page as the product does and sends it to the local vision model in several ways; boxes scored by OCR inside each box and on the page with the boxes blacked out). Same image bytes in every way, temperature 0, reasoning effort `none`; each run twice, the answers repeat. (a) = the round-5 way (the server's own `/api/chat`, `images`), (b) = the request at `6df889ab`.

| Page (prompt) | On the page | (a) round 5 | (b) at `6df889ab` | image first | `response_format` | 1000 px | 1800 px | top_p 0.8 + presence 1.5 |
|---|---|---|---|---|---|---|---|---|
| real-08 p2 (final check) | nothing sensitive | 0 | **2 (CARD, ID)** = the round-6 hold | **0** | 2 | 1 | 2 | 2 |
| real-08 p3 (find) | names, signing dates | 0 | **14** | **0** | 14 | 10 | 5 | 5 |
| real-08 p3 (final check) | same | 0 | 3 | **0** | 3 | 4 | 3 | 3 |
| real-16 p2 / p3 (find) | nothing sensitive | 0 / 0 | 1 / 8 | **0 / 0** | | | | |
| real-24 p2 / p3 (find) | nothing sensitive | 0 / 0 | 2 / 8 | **0 / 0** | | | | |
| real-08 p1 (find) | SSN, DOB | 2 items, 1 boxed | 2, 1 boxed | 2, 1 boxed | | | | |
| real-16 p1 (find) | 2 SSN, 2 DOB | 4, 3 boxed | 4, 2 boxed | 4, **3 boxed** | | | | |
| real-05 ID copy (find) | DL, DOB | 1 (DL) | 3, both boxed | 1 (as a) | 3 | 2 | 3 | 2 |
| real-02 ID copy (find) | DL, DOB | 1 (DL) | 3, DOB only | **2, both boxed** | | | | |

**Cause: the order of the content parts.** Before 0139 the server's own format carried the image on the message, ahead of its words; 0139 sent `content` = [text, image]. With the text first, the model returned items on scanned pages with nothing sensitive (names and signing dates as dates of birth and ID numbers; a card and an ID on a page with no number, which the final check held): exactly the round-6 holds. With the image first it answers as in round 5 (the same token counts on every quiet page: 6, 12, 37). The answer shape, the image size and the sampling settings don't explain it; nor do the image bytes (identical), the context (8192 both) or thinking (off).

## Step 3: the fix (standard OpenAI format only)
- `VisionModelAdapter.ask`: `content` = [`image_url`, `text`] for both prompts (find and the final check). No server-specific field, no model name.
- Kept as in round 5: real-05's ID copy, where the date of birth is not boxed by vision and the final check holds the page, as in round 5.

## Step 4: answers cut short
- `securedoc.ai.vision.max-output-tokens` (`SECUREDOC_AI_VISION_MAX_OUTPUT_TOKENS`), **default 4096** (was a fixed 2048), for both vision adapters.
- A page whose answer is still cut short (`finish_reason` "length") is read again in **two halves**: top 0-55 % and bottom 45-100 % of the page's height (10 % shared). Items are joined (an item of the same kind overlapping another by at least half of the smaller box is one item, with the box that holds both) and every box is put back on the whole page. A half still cut short (or not read) leaves the page not read, LV-AI-005 (fail closed). An image that can't be decoded is not split. Log line `VISION_PAGE_READ_IN_HALVES` (counts only).
- `AI_ANSWER_CUT_SHORT` for vision now names `securedoc.ai.vision.max-output-tokens` and says the page is read in two halves next.
- README "AI settings": the new setting and the halves.

## Step 5: v6 in owner-run
- `--set v6`: the 30 folders of `test-pdfs\watched-drops-v6`; the expected file and `check_v6.py` copied to `test-tools/owner-run/sets/` (the design chat's; `check_v6.py` checks the made files, not delivered ones, so the score is written in owner-run with its three readers).
- Kinds switched on for the round's entity: routing, account, driver's licence, passport, EIN, ITIN, credit score.
- Score: values to cover covered or missed per kind on their page (a CVV or score only next to its label; passport MRZ values anywhere on their page), hard-for-OCR values apart; must-not values wrongly covered (read on the original page, not on the delivered one; read on neither: unknown); cases exported / to Review / stopped; field-check outcome of the traps v6-02, v6-15, v6-28 against what the set expects.
- Every scorecard now has **Time per stage**: jobs done, queued to done, working (each stage's `durationMs` log line), waiting, and seconds per vision page.

## Step 6: benchmark (the round-7 baseline)
AI settings in effect for every run: text and vision models from `lexavault-ai.properties` (the scorecard names them), reasoning effort `none`, server context 8192, `OLLAMA_NUM_PARALLEL` not set (the server's default), keep-alive 30m, both models in GPU memory together (14.7 of 16.3 GB); app `securedoc.ai.parallelism` 2, page batch 1, vision answer limit 4096.

| Set | Round | Leaks | To Review | Sent to a person | Unread pages | Controls flagged | Extra words |
|---|---|---|---|---|---|---|---|
| real-v3, round 5 | `20261130-144819` | 0 | 2 of 24 | 1 | 1 | 1 | 338 |
| real-v3, round 6 | `20261130-234915` | 0 | 6 of 24 | 16 | 5 | 0 | 260 |
| **real-v3, this fix** | `20261201-061047` | **0** | **1 of 24** | 0 | 0 | 0 | 293 |
| **real-v4** | `20261201-064524` | **0** | **1 of 24** | 1 | 1 | 0 | 323 |
| **v6** (without 0150) | `20261201-071344` | **0** (as proposed: 5) | 22 of 30 | 58 | 10 | 0 | 8 (as proposed: 121) |

real-v3: the one case in Review is real-16, held by its case-field check (LOOKS_ALIKE), the same hold as round 5. 0 `AI_ANSWER_CUT_SHORT`, 0 pages not read.

real-v4: the one case in Review is real-21 (one vision page with an item that could not be placed, `GROUP_INCOMPLETE`). 0 answers cut short.

**v6, the baseline 7c improves on** (with 0155, **without A's 0150**, which was not in `next` yet: its merge waits for the owner, QUEUE-A.md 02:15; v6 runs again once it is):
- Before review: 0 leaks. 22 of 30 cases to Review, **6 stopped** (v6-08, -11, -13, -14, -24, -26): `LV-SYS-003`, "value too long for type character varying(50)" in FIND, which is D21 (0150).
- **0 answers cut short at 4096** (at 2048 on 1 Dec they were), so no page needed halves; 0 pages not read.
- As proposed (everything accepted): 163 of 222 values covered, **5 missed** (date of birth 2 on credit authorizations; EIN 2 and CVV 1, all three hard for OCR), 54 in the stopped cases' files. Must-not: **15 wrongly covered** of 432 (document discriminator 7, signing date 3, phone 2, masked SSN 2, issue date 1); 28 read on neither page.
- Field-check traps: **v6-02 CLEAR** (expected hold), **v6-15 HELD LOOKS_ALIKE** (expected pass), **v6-28 HELD NOT_FOUND** (expected pass). For the design chat (QUEUE-B.md); not changed here.
- Speed: 377 s from the first job to the last for 30 cases (30 Nov: about 9 minutes); 54 vision pages, 9.5 s each on average.

**v6 with 0150** (round `20261201-075208`, a **local trial merge** of this branch and A's `feature/0150-detector-version` `94abb4e8`, not pushed, because 0150 is not in `next` yet):
- Before review: 0 leaks; 25 of 30 to Review (68 findings to a person, 12 pages to check); **stopped 3** (was 6): the D21 database errors are gone. The 3 left (v6-08, -14, -24) are `LV-RED-005`, "a redacted value is in the output text": the final verification refuses to deliver (fail closed). They were in the first v6 run too. For 7c / the design chat.
- As proposed: 187 of 222 covered, **6 missed** (the 5 above and an EIN on a pay stub of a case that now goes through), 29 in stopped cases; must-not 20 wrongly covered, 33 read on neither page. Traps as before. 0 answers cut short.

## Step 7: speed, measured
| real-v3 | per case average / slowest | find working (83 docs) | vision (15 pages) |
|---|---|---|---|
| round 5 | 268 s / 332 s | 646 s | 220 s |
| round 6 | 291 s / 359 s | 708 s | 287 s |
| this fix | 372 s / 437 s | 858 s | 353 s |

The round was slower, so the three named causes were measured one request at a time on the same pages:
- (c) `image_url`: a vision request with the image first averages **0.87 s** (12 requests); the round-5 `/api/chat` with `images` 1.17 s; the round-6 order 2.58 s (it wrote 3x the answer tokens).
- (b) `response_format`: a text request averages **0.28 s** (12 requests); the round-5 `/api/chat` with `format` 0.41 s; the same answers.
- (a) `OLLAMA_NUM_PARALLEL`: not set, as in rounds 5 and 6.

Find is text-model work this task did not change, and it was 21 % slower than round 6 on the same code: queues A and C were building and testing on this machine during the round. **Speed: no regression in the AI requests**; the slower round is the shared machine. Nothing changed for speed. The real-v4 round right after it (same code, 24 cases, 83 documents) took 196 s per case on average (slowest 258 s), find 574 s, vision 15 pages 99 s (6.6 s per page).

## Proof
- Backend, whole build with the PostgreSQL tests on (throwaway `lv-b-0137-pg`, Maven `-o -Pdev-build -Dmaven.repo.local=C:\dev\lexavault\m2-queue-B clean verify`, on `e86e5053` = this task with 0155 merged in): domain 139, application 496, scan bridge 145, infrastructure 278 (2 skipped), API 1130 (8 skipped); **0 failed, BUILD SUCCESS**. No frontend change, so no frontend run.
- `VisionModelAdapterTest` 17/17 (4 new: the image first; the limit is the setting and 4096 when not set; a stub server that cuts at the limit for the whole page: two halves of 110 rows of a 200-row page, the shared item joined, boxes put back; a half still cut short: not read, the second half not asked). Second-check tests 13/13.
- owner-run: `node --check`; the three rounds above ran with it.
- Maps: `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Maps and REGISTER
- `01-detection/04-ocr-vision.md`: the model call (image first, limit, halves), two new rules, the setting row (its yml lines were out of date: 151-154, now 159-164).
- `14-build-ci-tools.md`: owner-run's v6 set and time per stage; the new `vision-probe` tool.
- Line references to `VisionModelAdapter`, `ApplicationServiceConfig`, `application.yml` and `owner-run.mjs` moved in every map (from the diff; then the flow text by hand).
- REGISTER: **LV-244** (the vision request order, high, FIXED 0153) and **LV-245** (the fixed 2048 vision limit, medium, FIXED 0153). C took LV-243 (0155); counts updated by two.

## Not done / follow-ups
- `tools/vision-benchmark` (`VisionClient.request`) still sends the text first. It doesn't compile against the backend jars in the local Maven repository (`TextPathRunner.java:194`, a method that no longer overrides; it was so before this task), so a change there could not be proven. A small follow-up: make it compile and put the image first, as the product does.
- owner-run's own vision transcription for scoring (`vision()`) still sends the text first. It is the scorer's reading, kept as it was so scorecards stay comparable with earlier rounds.

No other product's name or behaviour in code.
