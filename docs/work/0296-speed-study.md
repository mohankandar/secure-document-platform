# 0296: speed study (first part): the final check's vision re-read, CPU and GPU

Date: 2026-12-09. Queue A. Asked by: design chat 2026-12-09 00:50 (R4/R11; from C's 0292). **Analysis only; nothing in the product changed.**
Status: part (1) measured from saved rounds; part (2) measured in the quiet CPU slot (9 Dec 04:22-05:07); part (3) from the rounds we have.

## The question
C's 0292 measured the whole product on CPU only at **0.72 pages a minute**, with the final check's vision re-read of 12 redacted pages taking 2,628 s, the biggest single cost. Can that re-read be skipped, made cheaper, or moved to a GPU, **without any loss of safety** (R1 absolute, fail closed)?

## (1) What the vision re-read changes
Source: the `FINAL_CHECK_COMPLETED` and `FINAL_CHECK_HELD` lines of every saved owner-run round (`%TEMP%\lexavault-0106\*\logs\app.log`), and each round's as-proposed scorecard (`sets\*\score-as-proposed.json`). Counts only.

- **How much it reads.** 114 saved rounds log the fields: the final check re-read **8,582 pages** with vision. In the 34 full rounds since 5 Dec: 5,903 pages, about **170 a round** (of about 368 pages in v6d + v6 + v6e). It reads only pages that were a picture in the original or have under 20 characters of text (`FinalPatternCheck`), so typed pages never cost a re-read.
- **How often it holds a page.** In those 34 rounds the re-read held a page **961 times (about 28 a round)**. In all 54 saved rounds since 5 Dec (full and partial) the rules held pages 40 times, the re-read 1,031 times; by reason the re-read's holds were mostly `CHARACTERS_UNSURE` (SSN 260, DOB 181, ID 159, account 85, score 45, routing 30), then unread pages (`ITEMS_NOT_PLACED` 144, `READ_IN_PART` 43, `MODEL_NOT_ASKED` 15), card `SHAPE_NOT_VALID` 26.
- **How often a hold was a real catch.** In the as-proposed scorecards (94 set scorecards since 5 Dec), a final-check finding that became a cover on an expected value of its kind, with **no other finding of that kind on that page**, happened **34 times, on 4 distinct values, all in v6e**:
  - **v6e-16's card number (card-auth form, fax scan): caught in 30 rounds**, every round since 6 Dec. The log shows it plainly: Find found only the CVV on that page; the final check held the page with `kind=CARD reason=SHAPE_NOT_VALID reader=VISION`, `heldByVision=1`, rules 0. **Without the vision re-read that card number leaks.**
  - v6e-12's date of birth and licence number, and v6e-26's account number, in rounds of 6 Dec up to 07:19; not after (since then Find covers them itself).
  - So in today's code the re-read is the only thing between one test-set value and a leak, about **1 real catch per 170 re-read pages, against about 28 holds** (the other 27 are Review cost).
  - Caveat: a hold whose kind also had another finding on the page (505 such covers) is counted as not a catch. A second value of the same kind missed by Find would hide there, so 34 is a lower bound.

### Can a page skip it when its covered values are all proven?
**No, not on that rule alone.** The one catch that matters today (v6e-16) was a value **Find never found**. Its page's covered value (the CVV) was found and fine; proof of the covered values says nothing about a value nobody covered. A skip rule based on "every cover is confirmed by proof" (check digits, two readers agreeing, the context layer) would have skipped v6e-16's page and leaked the card.

A skip is safe only if it proves that **nothing else on the page can be a value**. Options, each still to be measured against the 4 real catches (all must stay re-read):
- **S1, no unexplained digits.** Skip only when both readers' words on the page (outside the covers) hold no run of 4 or more digits, or digit-like letters, that is not explained: a date not of birth, a page number, an amount with a currency sign or decimals, a phone number with its label. v6e-16's fax card would show an unexplained digit run, so it stays re-read. Safety: the re-read is skipped only where there is nothing a value could be made of. Risk: a value OCR reads as letters ("S5N" for digits). Needs a run on all saved picture pages: how many it skips, and that it skips none of the 4.
- **S2, the reading is the same.** Skip when detection already read the same page with vision and the final check's only change is our own covers. **Not safe on the evidence:** on v6e-16, detection's vision read of the original did not report the card; the second read did. Two reads of one page differ, so the re-read is partly a second chance.
- **S3, the page type says so** (0295's page-type layer): e.g. a photo ID or a voided check whose every field has a place in the type. Not before 0295 measures page types.

## (2) A smaller vision model or a smaller image for the re-read on CPU (measured 9 Dec 04:22-05:07, quiet slot)
Set-up: a CPU-only AI server (every GPU hidden; 16 threads, AVX-512), the final check's own prompt (`second-check-vision-v1`), `test-tools/vision-probe` with one image per page; 11 sample pages (the real catches and picture pages from the saved rounds); three sizes of the same vision model family (8B is today's; 4B and 2B). Seconds are wall time per page, the first page of a model with its load.

| Model, image | Median s | Mean s | Max s | Real catches held (v6e-16 card, v6e-12 DOB/licence, v6e-26 account) |
|---|---|---|---|---|
| **8B, whole page 1400 px (today)** | **27** | 29.6 | 45 | **3 of 3** |
| 8B, whole page 1000 px | 18 | 39.0 | 225 (one runaway answer) | 3 of 3 |
| 8B, bands (S4) | 15 | 17.3 | 25 | 2 of 3 (misses the cheque's account; names a card instead) |
| 4B, whole page 1400 px | 29 | 74.6 | 144 | 1 of 3; 3 of 11 pages run away (2,048-token limit, nothing read) |
| 4B, bands | 16 | 37.3 | 134 | 2 of 3 |
| 2B, whole page 1400 px | 20 | 26.1 | 73 | not usable: it names nearly every kind on every page |
| 2B, bands | 17 | 16.4 | 19 | not usable (same) |

- **Smaller models are not a safe swap:** 4B loses catches and runs away; 2B repeats the prompt's list of kinds, so its "catches" mean nothing.
- **A smaller image (1000 px)** keeps the catches and saves about a third at the median, but one page ran away (225 s). Worth a proof round only together with a cap on the answer's length.
- **Bands (S4)** save about 45 % but lose the cheque's account, a real catch. **Not proposed as is.**
- **Not like for like with C's 0292 figure** (about 220 s per re-read page on CPU, (3)): the probe sends one image per page with the reasoning off and nothing else on the server. The product's final check does more per page and ran beside the text model. The probe's numbers compare the options with each other; the product's own time per page on CPU stays the 0292 figure until a product round runs CPU-only.

## (3) GPU for N pages a night
Measured on this machine's **NVIDIA GeForce RTX 5080 Laptop GPU (16 GB)** with today's Qwen pair (text 9B, vision 8B), full rounds of v6d + v6 + v6e (368 pages, about half of them pictures):
| Round | Pages a minute | Detection vision | Final-check vision |
|---|---|---|---|
| 8 Dec 17:34 | 5.2 | 115 pages, 2,035 s (median 11.9 s) | 193 pages, 2,255 s |
| 8 Dec 19:14 | 8.9 | 115 pages, 1,117 s (median 7.6 s) | 164 pages, 1,506 s |
| 9 Dec 04:19, **CPU only** (C's 0292, 12 pages) | 0.72 | 9 pages, 817 s (median 73.8 s) | 12 pages, 2,628 s |

- On this GPU the final check's re-read costs about **8 to 12 s a re-read page**, against about **220 s on CPU**: about 20 times faster.
- At 5 to 9 pages a minute, **one such GPU gives about 2,400 to 4,300 pages in an 8-hour night** for a mix like our sets (half pictures). A night of N pages needs about N / 3,000 GPUs of this class (16 GB, enough for both models at once), or fewer if a share of pages is typed (typed pages need no vision).
- On CPU only, the same mix gives about 350 pages a night (0.72 a minute): too slow for the first customer's bulk migration.
- Server GPUs were not measured; a customer's GPU should be checked with the same round (owner-run, one full round) before a promise is made.

## S1 and S4 measured (design chat 01:10: "yes, measure S1"; 9 Dec, saved files only)
Input per picture page (970 pages, five saved rounds: 6 Dec 02:22 and 05:04, 8 Dec 16:32, 17:34 and 19:14): the original page's saved Tesseract words (`read\original\...\page-N.png.tsv`), less the words under a cover made by anything but the final check (boxes from the as-proposed scorecard). That is what the final check sees before its own covers.

"Unexplained run": 4 or more digits (or digit-like letters among digits) on a line, after taking out dates (unless a birth word is on that line or within 3 lines), amounts, "page n of m" and, on a line with a phone word, a phone number.

- **S1, skip the page's re-read when it has no unexplained run:** **safe on every real catch** (all 8 catches of the 4 values kept for the re-read), but it **skips only 75 of 970 picture pages (7.7 %)**. Our pages are full of harmless numbers: street numbers and ZIP codes, statement lines, NMLS and loan numbers, form numbers. **Not worth a switch.**
- **S4, re-read only the bands around unexplained runs** (each such line with two line-heights above and below, the full page width): the bands are a **median 25 % of the page's height** (mean 27 %, 90 % of pages under 45 %).
  - **Every real catch lies fully inside a band** (8 of 8).
  - Of all 32 covers the final check made on these pages, 25 lie fully inside, 4 partly (77-98 %; a wider band fixes it), 3 outside. The 3 outside: v6d-19's date of birth twice (**already covered by Find**; the final check only covered it again a little shifted) and v6d-14's passport number read as a licence number (passport numbers are off in v6d: an over-redaction, not a catch).
  - **Safety argument:** the re-read still looks at every place where a value could be made of the page's digits, with its label lines, at full resolution. **What S4 cannot see: a value no reader reads as digits at all** (handwriting read as letters, a value lost in noise). So S4 must keep the whole-page re-read for: pages whose readers disagree a lot or read little (low word count or low confidence), handwriting and photo pages, and any page where a label of a switched-on kind has no readable value after it. That list must be measured too.
  - **Speed, measured in (2):** bands take a median 15 s against 27 s for the whole page (8B, CPU), about 45 % less, but the bands lost v6e-26's account (a real catch). S4 is not proposed as is.

## What I propose next
1. **S1: drop** (safe but saves under 8 %).
2. **S4: drop as is** (loses a real catch). **Smaller models: drop** (lose catches, run away, or name every kind).
3. **Keep the re-read on today's 8B model at the whole page.** It is today's only guard for v6e-16's card, and for handwritten values (B's trap, 9 Dec 04:06).
4. Speed for a CPU-only install comes from fewer re-read pages and a capped answer length, not a smaller model: a later task can try 1000 px with a length cap, with a proof round.
5. The second vision look at handwritten fields (design chat 04:35) costs about one more re-read per handwriting page: about 27 s on CPU by the probe, 8-12 s on the GPU.

## How it was measured
- `FINAL_CHECK_COMPLETED`/`FINAL_CHECK_HELD` lines collected with grep from the saved rounds; per round sums by a short script (scratchpad, not committed); round speed from the `VISION_PAGE_READ`, `FINAL_CHECK_COMPLETED` and `DOCUMENT_EXTRACTION_COMPLETED` lines (first to last), `nvidia-smi` for the GPU name.
- (2): `vision-probe.mjs --prompt second-check-vision-v1 --variants b --image <prepared image>` against a CPU-only server on A's port 8790; times from the run log, kinds from each answer's summary line (`perKind`). Scripts in the scratchpad, not committed.
- No values were read or written: kinds, pages, case numbers and times only.

No other product's name or behaviour in code.
