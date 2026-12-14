# 0359 report: every picture-AI proposal accounted for

Branch `feature/0359-proposals-accounted`, from `origin/merge/round18` `1bc97df2`. The design chat accepted it in QUEUE-A at 13 Dec 15:32, from A's proposal (the per-page count, a log line that holds no case).

## The problem

The batch-1 trace could not show what became of some picture-AI proposals. ts1w-01's passport DOB is one example; the fs1w-09 candidates showed "DROPPED reason=null". `VisionFindings.decide` ends a proposal on several paths that log no `PROPOSAL_DROPPED` line:

- the W-2 state-ID check;
- `decided` giving no value;
- a kind that `typeOf` does not decide.

A proposal that ends on one of these paths leaves no record.

## What changed

- **Every item of a kind that is on now ends in one of three named ways** in `VisionFindings.of`:
  - **decided:** a finding;
  - **dropped:** a `PROPOSAL_DROPPED` line;
  - **held:** its page goes to a person (`ITEM_NOT_PLACED`, or a box that is not valid).
- **A drop on a path that named none is now named** from the step that ended it: `STATE_ID_ON_FORM_W2`, `NO_VALUE_DECIDED` or `KIND_NOT_DECIDED`.
  - `decide` only remembers the reason; the line is logged once, in `of`.
  - The final check's own use of `decide` logs nothing new.
- **A page where an item is still none of these** logs `PROPOSALS_UNACCOUNTED page= worker=picture-ai proposed= decided= dropped= held= unaccounted=`. It is a log line only: it holds no case.
- **Not covered here:** the text AI's and the rules' proposals are accounted elsewhere (the drop lines of `OwnLabelRule` and the plausibility policy). This line covers the picture AI, where the silent loss was.

## Tests

Command (from `backend/`):

```
mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0359*,Task0194*,Task0195*,Task0184*,*Vision*,ScannedPages0131Test,Task0225*,Task0222*,Task0197*" -Dsurefire.failIfNoSpecifiedTests=false
```

Result: exit 0, 189 tests in 25 classes, 0 failed.

- No test page logged `PROPOSALS_UNACCOUNTED`.
- The new fallback named 6 drops that had no line before: `NO_VALUE_DECIDED` ×3 and `KIND_NOT_DECIDED` ×3.

New test `Task0359ProposalsAccountedTest` (3 tests):

- A weak value under the model's "Loan #" is counted as dropped.
- On a page with three items, each one is decided, dropped or held, and none is unaccounted.
- A kind that is off is not a proposal.

On the proof branch `proof/b1-fixes`, the same change ran in a wider set: 198 tests in 26 classes, plus `WorkerTraceTextTest`.

Map: `01-detection/04-ocr-vision.md`, new 0359 line. `check-refs.py`: 0 broken.

## Bar (design chat 15:32)

0 `PROPOSALS_UNACCOUNTED` lines on ts1w-b1 and the v6 sets. The ts1w-b1 rerun counts them, because 0359 is in its jar.

## Other products

No other product's name or behaviour in code.
