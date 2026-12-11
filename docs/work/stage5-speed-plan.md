# Stage 5 speed plan: pages per minute per GPU and per CPU (R4)

Date: 2026-12-11. Queue C. Design chat order 11 Dec 14:00 (2). Plan only: nothing is run and nothing in the product changes until the design chat says OK. No runs while A or B use the GPU.

## What it answers

1. How many pages a minute LexaVault does on **one 24 GB GPU** (the customer minimum, owner 11 Dec), with the January settings, on the January proof set.
2. The same on **CPU only**, on a small sample, to show the result is the same (R4: leaks, over-redaction and proof identical on every setup).
3. From these, how many GPUs the first customer needs: a normal day about 64,000 pages, a peak day about 112,000 (R4).

Speed is measured, never bought with risk (principle 0 (5)). Nothing here tunes the product; R16's speed switches stay parked.

## What we already know

| Setup | Pages a minute | Source |
|---|---|---|
| CPU only, this laptop, both AIs | 0.72 (84 s a page); vision is ~85 % of the time, most of it the final check's re-read | 0292, 12 pages of v6d |
| Laptop GPU (RTX 5080 Laptop, 16 GB), full rounds | 5 to 9 | design chat 9 Dec 01:10, from round times |
| 24 GB GPU (Lambda RTX 6000) | not measured as pages a minute (round 13's proof ran there) | MERGE-SLOT 10 Dec 04:28 |

None of these used the January settings or set. They are a starting estimate only.

## The three setups

| Name | Machine | Why |
|---|---|---|
| **G24** | One 24 GB GPU: the Lambda box used for 0306 and round 13 (1x RTX 6000 24 GB, USD 0.69/h) | **The number we sell.** Same VRAM as the customer minimum. |
| **G16** | This laptop's RTX 5080 Laptop, 16 GB | Our daily reference; lets every later change be compared without renting. |
| **CPU** | This laptop, second AI server with CUDA and Vulkan hidden (0292's method, own port; the shared 11434 server untouched) | R4's "same result" check. A server-class CPU sizing (Datacap-like 24-core servers) comes after the product settles (owner 11 Dec 16:35). |

Fixed on all three: the same `next` commit, the same models (text `qwen3.5:9b`, vision `qwen3-vl:8b-instruct`, reasoning effort none), the same entity settings (zone check on, turned-text reading as merged, the manager's vision re-read at **Full**), the same AI server version. The run records the commit, the settings snapshot, the AI server version and the GPU driver.

## The sets

- **Speed set (repeatable, not held back):** a fixed list from the working sets (v6d, v6, v6e, ts1w), chosen so each page class is present: **digital text** (most of the first customer's pages, ~90 % DocuSign), **typed scans**, **handwriting and image pages** (ID photos, voided checks, faded copies). About 300 pages. Used on G16 for every later before/after, and on G24 once.
- **CPU sample:** about 40 pages of the speed set, every class present (about 1 hour at 0.72 pages a minute).
- **Held-back proof set (~1,000 contracts, B's 0331):** speed is read off **the final scoring run itself** on G24, so no extra GPU hours are spent on it and the speed number belongs to the scored result.

## What is measured

- First job queued to last job done; pages a minute; the first drop is a warm-up and is not counted (model load).
- Per stage from the app's own `durationMs` lines (reading, detection with text AI, vision in detection, redaction, final check and its vision re-read, export), as in 0292.
- **Seconds a page per page class.** The customer's mix differs from ours, so the GPU count is worked out from the per-class times and the customer's mix, not from our set's average.
- Vision calls and seconds a call; text AI calls and seconds a call (AI server log).
- GPU use and VRAM peak (`nvidia-smi` every 5 s), CPU % and free memory (every 5 s).
- The scorecard (0331's): leaks, over-redaction, system review and true review per 1,000 contracts, and **"found but asked"**.

## "Same result" check (R4)

Totals alike are not enough. For G24, G16 and CPU on the CPU sample, compare **each value's outcome** (covered, kept, held with its reason). Pass: 0 leaks and 0 over-redaction on every setup, and every difference between setups listed with its page and reason. A model's answers can differ slightly between GPU and CPU arithmetic; any difference that changes a cover or a hold is a finding for the design chat, not tuned away.

## Output

`docs/work/stage5-speed-report.md`: one table per setup (pages a minute, seconds a page per class, per stage, VRAM peak), the same-result comparison, and the GPU count for 64,000 and 112,000 pages a day at the customer's mix (with the mix stated). Then the speed sentence for §8: "about X pages a minute on one 24 GB GPU".

## Time and cost (estimate)

| Run | When | Time | Cost |
|---|---|---|---|
| G16 speed set | after A's 0329 and B's round proofs free the laptop GPU (claimed in MERGE-SLOT) | ~0.5 to 1 h | none |
| CPU sample | a quiet slot outside the owner's windows (machine otherwise idle) | ~1 to 1.5 h | none |
| G24 speed set | when the Lambda box is up for B's proofs, or one short launch | ~1 h incl. setup | ~USD 1 |
| G24 on the held-back set | B's stage 5 scoring run (the same run) | in B's run | in B's run |

## Questions for the design chat

1. **G24 box:** use the Lambda RTX 6000 24 GB (as for 0306), within the existing budget? (Recommended.)
2. **Speed set:** about 300 pages from v6d/v6/v6e/ts1w with every page class, fixed now and never changed? (Recommended.)
3. **CPU now:** only the laptop sample for the same-result check; server-class CPU sizing after the product settles? (Recommended, per owner 16:35.)
4. **Parallel jobs:** measure only today's settings (recommended), or also the AI server's parallel requests at 2 and 4 on G24 (a setting, not a code change; more GPU time)?

No other product's name or behaviour in code (this is a plan; no code).
