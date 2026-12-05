# Report 0226: design of our own trained word labeller

Date: 2026-12-05
Branch: `feature/0226-labeller-design`, from `next` `513fe66e`.
Asked by: the owner, 5 Dec 08:22 and 08:26–08:28 (`queue\0226-task.md`). Design only; no code, as the task says.

## Delivered
`docs/architecture/TRAINED-LABELLER.md`:
- the labels: 12 kinds plus `OTHER_ID` and `OTHER_DATE`, each split into value and label;
- the base model and its licence: ModernBERT-base (Apache-2.0), with DeBERTa-v3-base (MIT) as the fallback. Not LayoutLMv3 or LiLT, and nothing Chinese-made;
- the features: words, boxes, line order and reading confidence;
- the training data: real blank public forms filled with made-up values, some printed, scanned or photographed; about 6,000 training pages and 1,000 checking pages; held-out sets guarded by hash;
- where it plugs in: in Find, before the rules and the AI, through the own-label rule and the hard checks. It is off by default behind `securedoc.labeller.engine`;
- uncertainty: a page or value the labeller is unsure of goes to a person (`LABELLER_UNSURE`, `READERS_DISAGREE`);
- the proof steps: per-word scores, the 14 traps, `--quick`, the full benchmark, then v6e and the owner's outside documents;
- the pilot training tool: trained on the customer's own servers from their Review decisions, signed off on a part kept aside;
- time on the owner's machine, and what the owner must install.

## Questions
Six questions for the design chat (§13): base model, labels, where it sits, four new dependencies, one schema column, and the cover line.

## Checks
- Design text only: no product code, schema or dependency changed.
- No other product's name or behaviour in code.
