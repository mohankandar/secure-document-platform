# Report: the 14 leak traps run from the repository

Date: 2026-12-05
Branch: `feature/a-leak-traps`, from `next` `93f2adc1`.
Request: the design chat, 5 Dec 00:36. The 14-trap runner moves into `test-tools/`, with repository paths and nothing in a scratchpad, so B's `--quick` can call it. Before this it was A's `p0216.sh` with fixed scratchpad paths.

Outcome: **DONE.** The traps run from the repository. The live run held all 14.

## What was built
`test-tools/leak-traps/`:
- `traps.json` holds task 0216's 14 traps. Each trap has:
  - its test page, relative to `test-pdfs`;
  - the page number;
  - the cover's number on the 0215 probe;
  - the place: x, y, width and height as parts of the page.
- The data comes from A's `p0215-traps.json` and `p0215-pages.json`. One page had been read from an owner-run temporary copy (`…\lexavault-0106\…\prepared\v6-16-bank-cordova\588811154786-02-credit-auth.pdf`). It now points to the `test-pdfs` file, whose SHA-256 is the same.
- `run-leak-traps.mjs` replays each trap's page live through `PageReplayTool` with `REPLAY_MISS` and kinds K9, as `p0216.sh` did.
  - **Held** means the final check before keeping held the file (`REPLAY_KEEPING kept=false`).
  - A replay that failed, or left no `REPLAY_MISSED` or `REPLAY_KEEPING` line, is **failed** and never counts as held.
  - It prints one line per trap: what was taken away, held or KEPT, and which net held it.
  - The last line is `LEAK_TRAPS held=<n> of 14 kept=<n> failed=<n> minutes=<m>`.
  - It writes `summary.json` and `summary.md` in `<repo>\.run\debug\leak-traps-<run>`.
  - Exit codes: 0 every trap held, 1 a leak, 2 a failed replay.
  - Options: `--ai-settings` (a worktree has no `lexavault-ai.properties`), `--test-pdfs`, `--out`, `--run`, `--only`, `--traps`.
- `leak-traps.mjs` holds the pure parts: the list check, `REPLAY_MISS`, reading the log, the lines and the summary.
  - It reads only counts and kinds from the logs; no value reaches the console or the summaries.
  - `leak-traps.test.mjs` has 8 tests.
- `README.md` explains how to run it.

Map: `14-build-ci-tools.md`, one row.

No product code, schema, dependency or frontend change. No other product's name or behaviour in code.

## Proof
- **Tests:** `node --test test-tools/leak-traps/leak-traps.test.mjs` gives 8 passed.
  - Red check: with a kept file counted as held, 2 of the 8 fail.
- **Option checks:**
  - An unknown option stops the run with exit 2.
  - A missing AI settings file stops it with exit 2 and names the file.
- **Live run:** under the slot, 5 Dec 00:51 to 01:02, on `next` `93f2adc1`. Command: `node test-tools/leak-traps/run-leak-traps.mjs --ai-settings C:/dev/lexavault/lv-a/lexavault-ai.properties --run a1`. Result: **`LEAK_TRAPS held=14 of 14 kept=0 failed=0 minutes=11.0`**, exit 0.

| trap | taken away | held by |
|---|---|---|
| 463633326710-04 credit auth #0 | DOB | rules |
| 463633326710-04 credit auth #2 | credit score | vision |
| 463972612519-02 URLA #2 | 2 accounts | rules 2, vision 1 |
| 464715447455-03 passport #0 | DOB | rules |
| 465109821653-05 bank statement #1 | routing | rules |
| 610099717670 purchase agreement #2 | DOB | rules |
| 733367657253-01 timeshare purchase #1 | DOB | rules, vision |
| 733367657253-02 card auth #1 | CVV | vision (since 0217; kept in 0216) |
| 739744724706-04 handwritten profile #1 | licence | vision |
| 610087916827 ID copy #1 | DOB | OCR rules |
| 588811154786-02 credit auth #0 | SSN | rules, vision |
| 737719443871-01 timeshare purchase #0 | SSN | vision |
| 584947863492-02 W-2 #0 | SSN | vision |
| 736519420825-02 photo ID #0 | licence + DOB | OCR rules 2 |

Each net matches report 0216's table, and the CVV trap is now held by vision, as 0217 expected.

- **Maps:** `python -I docs/architecture/maps/check-refs.py .`: 0 broken.
