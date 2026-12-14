# Never again (task 0331)

Owner, 11 Dec 16:35: every leak, wrong cover or found-but-asked item that is fixed becomes a case that every later
qualification run must pass. `qualify.mjs` runs the whole library as its first step.

- **A case** is one file in `cases/`, `NA-nnnn-<short-name>.json`. It holds the id, a title, where it came from (task and
  date), what must happen (`expect`), the reading (`standard` or `python`), the kinds switched on, and the page:
  a test-set page in the test pages folder (`watched-drops-.../...pdf`), its page number, the value's place (`box`) and
  `cover`. **Never a value, never a customer page, never a held-back page** (`never-again.mjs` refuses them).
- **expect HELD** (the only one with a runner today): with detection's finding at the place taken away, the final check
  must still hold the file. That is the leak trap's test; the run goes through `run-leak-traps.mjs`.
- **Add a case in the same commit as its fix.** COVERED, KEPT and NOT_ASKED get their runner with their first case.

Seeded on 11 Dec with the 29 leak traps (NA-0001 to NA-0014 from `traps.json`, NA-0015 to NA-0029 from
`traps-ts1w.json`). `node --test` in this folder checks every case and that the seed matches the trap lists.
