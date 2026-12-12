# 0329d: own label for every cover; try the keep proof on a named non-sensitive kind (plan, for the design chat's OK)

Written 12 Dec, before any run. 0329c (`docs/work/0329c-asked-items-poc.md`, result in `docs/work/0329-result-ts1w-v1.md`) failed on one wrong cover: an SSN-shaped reservation confirmation with no label, covered on "check passes, no other label". 0329d is 0329c with two general changes, both named by the design chat (12 Dec 05:22). Everything else is unchanged: the same asked items, the same C1 prompt, the same suspect lists, the same kinds switched on, the same bar. Made-up documents only; no product change.

## Change 1: the cover proof is the kind's own label, for every kind

- A cover needs `OwnLabelRule.evaluate(kind, page, place).covers()` in at least one reading (dates of birth: not when `DateRole.hasRole`).
- A passing check (SSN rules, Luhn, ABA) counts **only together with** the own label. A missing label is never a proof. The proof `CHECK_NO_OTHER_LABEL` is removed.
- **Machine-readable zone fields:** their proof stays the zone's check digits (`MrzZone`, as the product's 0327 zone check uses it). The zone's fixed line format is the field's label; a zone field has no printed label beside it. **Your OK is asked on this point.** If not, zone fields need a printed own label too and nearly all of them stay with a person.

## Change 2: a named non-sensitive kind tries the keep proof

- When the clerk names a kind that is not one of the sensitive kinds (a reference, a confirmation, member or rewards number, statement reference, phone, amount, date…), it is treated like `not_sensitive`: our keep proof is tried.
- A clerk kind that maps to a sensitive kind (as in 0329c's `kindOf`) is never treated so, even when that kind is switched off: it stays with a person.
- The keep proof is unchanged from 0329c, except one point. "No own label of the item's kind" becomes "**no own label of any sensitive kind** beside it" (the design chat's wording):
  - another label claims it, and no sensitive kind's own label is beside it, and no check passes with its own label; or
  - already masked; or
  - a date with a role other than birth.
- A 4-digit group of a longer number is still never kept on its own.
- Keep only when that proof holds; else a person (logged as `KEEP_NO_PROOF`).

## Run

- Fresh C1 answers (variant `C1`, prompt unchanged) on the laptop GPU after B's 0331 round. They go to a separate folder so 0329c's answers stay as they are.
- The asked items are 0329c's, unchanged: ts1w's 305 matched items (306 found but asked), and on v6d/v6/v6e every suspect.
- Decisions by `Proof.java decide` with a `--rules d` switch for the two changes. Scoring by `score-c.mjs`, unchanged.
- About 50 min of GPU (0329c took 45 min for 613 pages).
- One run, no re-tuning; a harness gap found during the run is reported, not fixed in place.

## Bar (unchanged from 0329c)

| Item | Needed |
|---|---|
| New leaks | **0** |
| New wrong covers on ts1w and v6d/v6/v6e must-nots | **0** |
| Leak traps (ts1w) | **15 of 15** |
| Found but asked | stated: n of 306 covered / kept, by kind, reason and truth |
| Cases with no person | counted, no bar |
| Seconds per page and per asked item | stated |

No other product's name or behaviour in code.
