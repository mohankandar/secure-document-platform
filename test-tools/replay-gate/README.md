# Replay gate

Shows every change in what Find decided between two builds, on a fixed set of test pages, before a merge.

- **run**: `node test-tools/replay-gate/replay-gate.mjs run <record.json> [--traps]` replays the case set on this
  checkout's build in one Maven run (`PageReplayTool` with a list file, `REPLAY_LIST`), each page with its recorded
  AI and vision answers and the built-in reader (no model, no reading service, no GPU), then records it. `--traps`:
  only the leak-trap pages. A heavy CPU job: book the slot. The page traces go to `.run/replay-gate/`.
- **Side by side:** `run ... --workers <n>` (1 to 16; default 1, one Maven run as above) compiles the build once
  and writes its test classpath (`target/replay-classpath.txt`), then deals the files out in turn over n JVMs
  (`PageReplayWorker`, the replay outside the test runner) writing into one case folder. The record is the same as
  one run's (each JVM capped at a 4 GB heap): a parallel gate on the same code must give 0 changes against a one-at-a-time gate, and if two runs of
  the same code ever differ, side by side is off until the cause is found. A share that fails fails the run.
- **Saved page readings:** `run ... --saved-readings <folder>` (built-in reader only) keeps each OCR reading of a page
  image and gives it back when the same image is read again with the same reader. The key holds the exact image bytes,
  its size and page number, the kind of reading, every OCR setting, and the reader's fingerprint: the class files the
  OCR reader reaches (found with `jdeps`, our own classes only, about 50), the library jars by name, the OCR program's
  version and its model files. Any change to one of them reads fresh; anything that can't be found stops the run. A
  redacted page whose covers changed is a new image, so the final check reads it fresh. **Fresh reading for the gates
  that matter:** before anything goes into `next`, before a milestone and once a night, run without it.
  The fingerprint also takes the whole OCR model folder (configs and word lists included), the content of every
  SNAPSHOT jar, and `TESSDATA_PREFIX` / `OMP_THREAD_LIMIT`. **Clearing:** readings of an old reader are never used
  again but stay on disk; delete the folder after a reader change and once a week.
- **record**: `node test-tools/replay-gate/replay-gate.mjs record <case folder> <record.json>` reads the page
  traces the page replay (`test-tools/page-replay/Replay-Page.ps1`) wrote for one case and writes a record: per
  page, every value Find saw with its kind, outcome (cover, person, visible), reason, reader (rule, AI, both,
  vision) and place (box, or reading offsets for a value left visible), plus counts per kind and outcome.
  Verify's own steps are left out. Apart from those entries, `pageChecks` lists every page check the document
  ended with on that page (the whole page to a person), with its reason and the step that made it. These are
  detection's page checks only: a hold the final check or Verify makes later is not among them. A tree that traces
  them writes one `pageChecksTraced` marker per document; without it the record has none recorded, not zero.
- **compare**: `node test-tools/replay-gate/replay-gate.mjs compare <before.json> <after.json>` lists each added,
  removed, moved or changed entry, one line each. A box counts as moved when it no longer holds the whole earlier
  box (a cover that shrinks or shifts, by any amount above the 0.001 rounding) or grew by more than 0.005 of the page
  on a side. A page check added or removed is a change too. When only one record has page checks recorded (a
  record made before they were), they are not compared and a line says so. The last line counts the changes on
  pages whose reading changed apart. Exit 0 no change, 1 changes, 2 a record could not be read.
- **Verify's stop:** when the redacted copy's safety check stops a file (a cover not covering, or a covered value
  still in its text), the replay reports it as stopped, not failed; the record lists those files with the check's
  code, and compare lists a stop that appears or goes away. Any other failure still fails the whole run.
- **Values:** a record holds no values and no label words; the page traces it reads do (test pages only).
- **Reading:** each page carries a fingerprint of its first reading. When it differs, the page's changes are
  marked `[reading changed]`: the reading moved, not necessarily a decision.
- **Case set:** `corpus.json`: the kept traces of the five-set baseline (each traced file found exactly once in
  its set's test-PDF folder, its trace folder holding the recorded AI and vision answers) plus the leak-trap
  pages no run traced, each pinned to one earlier live replay's bundle. `cases.mjs` builds the list and refuses
  anything it can't find exactly. 691 files, 781 pages.
- **Tests:** `node --test test-tools/replay-gate/covers.test.mjs test-tools/replay-gate/cases.test.mjs test-tools/replay-gate/replay-gate.test.mjs` (made-up traces, folders and lists).
