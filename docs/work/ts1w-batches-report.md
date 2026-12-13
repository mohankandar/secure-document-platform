# ts1w in six fixed batches (owner 13 Dec 13:42-13:44)

**What changed**
- `test-tools/owner-run/sets/ts1w-batches.json`: ts1w's 60 contracts in 6 fixed batches of 10.
- `test-tools/owner-run/set-batches.mjs`: each batch is a set of its own (`ts1w-b1` ... `ts1w-b6`): ts1w's folder, answer key, kinds and settings, limited to the batch's folders, with only its own field-check traps.
- `owner-run.mjs`: `--set ts1w-b1` (also in `--sets`) drops only that batch. Each batch runs on its own; all 60 is still `--set ts1w`.
- Map 14: one row.

**How the batches were picked.** Each batch has 3 or 4 contracts of each era, 6 scanned with mixed and digital, US and foreign IDs, and state disclosures in all 10. The ID-and-payment pages, the stopped cases and the Review load of round 20261213-152618 are spread over them. The traps fall in b1 (02), b2 (28) and b3 (15). Lists: QUEUE-B 13 Dec.

**Run.** `node --test` in `test-tools/owner-run` 112 of 112 (set-batches 5 of them); `node --test test-tools/owner-run/trace/trace.test.mjs` 10 of 10; `node --check owner-run.mjs` OK; check-refs 7,510 references, 0 broken. Each batch finds its 10 folders in `test-pdfs\watched-drops-ts1w`.

No other product's name or behaviour in code.
