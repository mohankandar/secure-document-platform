# 0329c: the clerk answers only what the product would ask a person (plan, for the design chat's OK)

Written 12 Dec, before any run. Follows 0329 (V1/V3) and 0329b (S1), both failed (`docs/work/0329-result-ts1w-v1.md`). Made-up documents only. Proof of concept in `test-tools/clerk-poc/`; no product change.

## Aim

The owner's first priority (11 Dec 16:33): never ask a person about a value already found and placed. 0329c measures how many of those questions the clerk and our proof can answer **without adding one leak or one wrong cover**.

## What stays as it is

The product's own flow is the finder and the safety net: rules, covers, burn and final check are unchanged. **The clerk never clears a page and never removes a cover.** A document the product stopped stays stopped unless the burn and final check pass with the added covers (P1Run, as before).

## What the clerk is asked

Only the items the product would send to a person, from round 13 ts1w (`ts1w-zone-on-data.sql`, zone check on): the **306 placed DETECTED findings** ("found but asked"). The 29 pages to check with no place stay with a person (counted, not asked).

- The page image (product render, as in S1) and the page's suspect list (0329b's, unchanged), with the asked item's suspect ids marked.
- The question, per asked id: `kind` with `reason` quoted from the page, or `not_sensitive` with `reason` quoted from the page, or `unreadable`. The quote is asked for in both cases.
- No `more`, no page-level answer.

An asked item is matched to suspects by place (share ≥ 0.5 either way, as in score-b). An item with no suspect there stays with a person.

## Decisions (our code, `Proof.java` mode `asked`)

1. **Cover** only when all of these hold:
   - the clerk names a sensitive kind;
   - that kind is **switched on** for the set (the set's kinds list, as the product reads it);
   - our proof holds. Either a check (SSN rules, Luhn, ABA, zone check digits) with `OwnLabelRule.otherLabel` empty, or the kind's own label found by `OwnLabelRule.evaluate` (dates of birth also by `DateRole`).
2. **Keep** only on **positive proof that it is not sensitive**, whatever the clerk says:
   - another label claims the value (`OwnLabelRule.otherLabel` not empty), and no own label of the item's kind is beside it; or
   - the value is already masked (`ValueShape.MASKED`); or
   - a date with a role other than birth (`DateRole`).

   **Never** on the clerk's word plus a missing label. **A 4-digit group inside a longer number is never kept on its own.**
3. A kind **switched off** is never covered (0329b's 13 passport wrong covers).
4. Everything else **stays with a person**, logged with kind and reason.

The clerk's answer only chooses which proof to try. It is never the proof.

## Bar (fixed before the run)

| Item | Needed |
|---|---|
| New leaks (a true value kept; a stopped document passing with a true value uncovered) | **0** |
| New wrong covers on ts1w and v6d/v6/v6e must-nots | **0** |
| Leak traps (ts1w) | **15 of 15** |
| Found but asked | **stated: n of 306 answered** (covered, kept), split by kind, reason and truth |
| Cases with no person | counted, no bar (true reviews and stops remain) |
| Seconds per asked item and per page | stated |

v6d/v6/v6e have no data dump of waiting items here (only ts1w and mig1 have one). So on those sets the clerk is asked about **every suspect** (a harder test than the asked items alone), decided by the same rules, and scored on wrong covers and kept true values.

## Cost and order

About 306 items on about 200 ts1w pages plus the v6 suspects: about 1 h on the laptop GPU (S1 measured 5.7 to 6.4 s per page). It runs in the morning, when the GPU is free, after the OK. One run, no re-tuning; a harness gap found during the run is reported, not fixed in place.

No other product's name or behaviour in code.
