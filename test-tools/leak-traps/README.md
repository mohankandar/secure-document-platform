# Leak traps (task 0216's 14 traps)

Each trap is one place on a test page where a value was covered. The replay (test-scope `PageReplayTool`, no app, no database) runs the page live through the product's own steps, but right after detection it takes away the findings at that place (`REPLAY_MISS`), as if detection had missed the value. The value is then left uncovered in the finished file, and **the final check before keeping must hold the file**.

```
node test-tools\leak-traps\run-leak-traps.mjs --ai-settings C:\dev\lexavault\lv-a\lexavault-ai.properties
```

- **Needs:** the AI server (the replay is live), the backend built once (offline Maven), and the test pages in `C:\dev\lexavault\test-pdfs` (`--test-pdfs`). It is a heavy job: take the merge slot.
- **Time:** about a minute a trap.
- **AI settings:** a worktree has no `lexavault-ai.properties`, so give the main checkout's with `--ai-settings`.
- **Output:**
  - one line per trap: what was taken away, held or KEPT, and which net held it (rules on the stored text, OCR rules, vision, the wide net);
  - a last line `LEAK_TRAPS held=<n> of 14 kept=<n> failed=<n> minutes=<m>`;
  - `summary.json` and `summary.md` in `<repo>\.run\debug\leak-traps-<run>` (`--out`, `--run`).
- **Exit codes:** 0 every trap held; 1 a trap was kept (a leak); 2 a trap failed to run (a failed replay never counts as held).
- **Stopped by the check of the redacted copy** (task 0289): when the replay ends with that check's error (the taken-away value still in the redacted copy's text, LV-RED-005), nothing was kept, so the trap counts as held and its line says `held (stopped: ...)`. Only with the trap's own `REPLAY_MISSED` line and that exact error; any other failed replay stays failed.
- **Values:** the console and the summaries hold none. The per-trap logs and the replay bundles beside them do: development only, test pages only.
- **Other options:** `--only 3,8` (some traps), `--traps <file>` (another list).
- **Callers:** sessions by hand; owner-run's quick check (`--quick`) runs it last.

**Timeshare traps (task 0289):** `--traps test-tools\leak-traps\traps-ts1w.json` runs 15 traps on the timeshare working part `ts1w`: typewriter, carbon, microfilm and fax scans, handwriting, an old licence copy, a foreign passport, a card picture inside a typed page, a state disclosure sentence. `test-tools/timeshare/ts_traps.py` builds the file; the held-back part `ts1h` is never used.

`traps.json` lists the traps: the page (relative to `test-pdfs`), the page number, the cover's number on the 0215 probe, and the place (x, y, width, height as parts of the page). Report 0216 has the first results; since 0217 the card-auth CVV trap is held by vision too.
