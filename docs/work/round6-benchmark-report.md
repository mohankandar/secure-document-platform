# Report: round-6 benchmark (real-v3)

Date: 2026-11-30
Branch: `feature/round6-benchmark-result`, from `next` at `96e6c2f0`
Outcome: **real-v3 run; 0 leaks, 6 of 24 to Review (round 5: 2).** Owner decision 19:48: **the Review rise is deferred to round 7, round 6 goes ahead as it is; no v4 run.**

## Runs
All on `next` `96e6c2f0` (0138-0149 in), with the backend jar built from that commit. Text model `qwen3.5:9b`, vision `qwen3-vl:8b-instruct`, the local AI server at context 8192, reasoning effort `none` (task 0149).

| Round | Mode | Leaks | To Review | Sent to a person | Unread pages | Controls flagged | Extra redaction (before review) |
|---|---|---|---|---|---|---|---|
| round 5 (`20261130-144819`) | unattended | 0 | 2 of 24 | 1 | 1 | 1 | 338 words |
| `20261130-234915` | unattended | **0** | **6 of 24** | 16 | 5 | 0 | 260 words |
| `20261201-001524` | kept (`--review`) | **0** | **6 of 24** | 16 | 5 | 0 | 260 words |

The kept round repeats the first exactly; it was ended without review (`--stop`).

Two earlier v3 starts were stopped and are not scorecards:
- the first, at context 4096;
- the second, before task 0149: the connector left the model's thinking on, so its answers came back empty or cut short. That is LV-242, fixed by 0149.

## Why the six cases wait (codes only; full table in QUEUE-B.md, 2026-12-01)
- **Final check held a page** (scanned pages):
  - three ID copies, page 1: `UNREAD` twice, `ID` once (the `ID` one is the same as round 5);
  - one purchase-agreement scan, page 2: `CARD,ID`.
- **A vision item with no place:** one purchase-agreement scan, page 2 (`ITEM_NOT_PLACED`).
- **Low-confidence findings:** all vision findings at exactly 0.75 (`vision-prompt-v2`, a box from the model), on the scanned purchase agreements, pages 2-3: DATE_OF_BIRTH, DRIVERS_LICENSE_NUMBER, CREDIT_SCORE, CREDIT_CARD_NUMBER.
- **Reading (design chat, 19:50):** every new hold is on the vision path, so likely a 0139 regression in the image requests. A round-7 task; nothing changed in round 6.

## Files
`test-tools/owner-run/results/20261130-234915-before-review.md`, `-as-proposed.md`, `20261201-001524-before-review.md` (kinds, pages, counts; no values).

No other product's name or behaviour in code (no code change).
