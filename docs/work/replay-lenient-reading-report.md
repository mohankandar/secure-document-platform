# Replay: lenient reading switch (A, 14 Dec 2026; design chat 18:19, readability v3 step 1)

## What changed

- `PageReplayTool` (test scope, never in the jar) has a new switch, `REPLAY_LENIENT`: `true` or `false` (default `false`).
  - With `true`, a page whose OCR confidence is below the minimum is read with its words, as the app reads it when
    vision is on (`extractReadable`), and the replay goes on.
  - With `false`, nothing changes: such a page is refused and the replay stops, as the app does without vision.
- Why: the readability ladder's damaged pages stopped every rules-only replay (`REPLAY_AI=off`) with "Failed to
  extract positional page data", caused by "OCR confidence is below the configured minimum". The 18:03 ladder read
  failed on 3 of 4 PDFs this way. The cause is the strict reading without vision; the PDFs being image-only is not the cause.
- Map: `docs/architecture/maps/14-build-ci-tools.md` (Replay-Page row) names the switch.
- No product code changed. No schema change, no new dependency.

## What was run (worktree lv-a-rlr, from `merge/w10-a14-A` `328d2be8`)

| Command | Result |
|---|---|
| `mvn -o -q -B -Pdev-build -pl securedoc-api -am test-compile -DskipTests` | exit 0 |
| `PageReplayTool` on the ACH ladder PDF (26 pages), `REPLAY_AI=off REPLAY_READING=python REPLAY_LENIENT=true` | exit 0; 26 page traces and the document trace |
| The same, without `REPLAY_LENIENT` (default) | exit 1, "OCR confidence is below the configured minimum", as before the change |
| `python docs/architecture/maps/check-refs.py .` | 0 broken |

The tool has no unit test of its own; it runs only with `REPLAY_FILE` set. The two replays above are its proof.

No other product's name or behaviour in code.
