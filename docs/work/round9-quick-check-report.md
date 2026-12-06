# Round 9: the quick check per fix, the reading-fallback count, and the quick check's speed-ups

Date: 2026-12-05. Queue B. Not from a task file; the decisions are the design chat's and the owner's in QUEUE-B (5 Dec 00:14/00:16, 00:36, 07:46, 08:01).
Outcome: **done**. In `next` with the round 9 batch (`3fa252a2`), except the one-character follow-up on `fix/b-proof-line-space`.

## What changed

All of it is test tooling under `test-tools/owner-run/`; no product code.

1. **`--quick`, the quick check per fix** (owner 00:14, design chat 00:16 and 00:36; `quick.mjs`). From round 9 on, each fix is checked on a fixed 60-case set (v6d 30, v6 30) and A's 14 leak traps. It writes one summary against the round targets (`benchmark-summary.mjs`, at most 12% to Review: 7 of 60). It fails on a round that fails, on a leak or a failed replay in the traps, and on a scorer proof that differs. It refuses options that are not one plain round.
2. **The reading-fallback count** (design chat 07:46; `reading-fallbacks.mjs`). Every scorecard that names its reading shows how many pages the app read the standard way (`READING_FALLBACK` lines). A python run with any fallback is marked a mixed run, so it never passes for a reading-service result.
3. **The speed-ups** (owner 08:01, 1 to 4):
   1. **Reuse** (`reuse-score.mjs`): the as-proposed pass keeps a file's before-review result only when the delivered bytes (SHA-256) and the case's findings are the same; anything else is scored again. The scorecard counts the files reused.
   2. **The scorer cache** (task 0171, merged in; its reads moved into `readings.mjs`): page reads and OCR kept by content, one JVM per pass. `--quick` reads the new way. `--quick --prove-scorer-cache` scores both ways and fails on any field that differs.
   3. **One app, both sets** (`combined-round.mjs`, `owner-run.mjs --sets a,b`): every set's folders dropped together, each scored against its own expected file into `<run>\sets\<set>`. It is refused when the sets switch on other kinds, need other settings or share a folder name. A set's time per stage and its fallback count take only its own cases' log lines.
   4. **Traps alongside the scoring**: they start when the round's scoring starts.
4. **Follow-up** (`fix/b-proof-line-space`): the proof line has its space after the colon.

## Proof

- Tool tests: `node --test test-tools/owner-run/*.test.mjs test-tools/leak-traps/*.test.mjs`, 58 pass, 0 fail (on `batch/round9`). On `fix/b-proof-line-space`: 50 pass, 0 fail (owner-run's tests).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- **Live, `--quick --prove-scorer-cache` on `next` `3fa252a2`** (round `20261205-141813`):
  - Leaks 0 / 0, over-redaction 0 / 0, Review 5 of 60, traps 14 of 14.
  - **Scorer proof EQUAL in all four passes** (every field). Time, new way against old: 160 s vs 983 s, 155 s vs 779 s, 28 s vs 122 s, 33 s vs 142 s.
  - As proposed reused 95 of 104 (v6d) and 91 of 104 (v6) files.
  - Both sets processed on one app in one stretch (941 s and 952 s).
  - 57 min 26 s in all, scoring both ways.
- **Live, `--quick --reading python`** on `feature/0225-model-swap` `e211d7fd` (round `20261205-192632`): 44 min 44 s with the new way only. Reading fallbacks were 0 on both sets.

## Maps

`docs/architecture/maps/14-build-ci-tools.md`: the owner-run row (0171, 0218, 0223 sentences kept together), and the rows for `quick.mjs`, `combined-round.mjs` and `reuse-score.mjs`.

No other product's name or behaviour in code.
