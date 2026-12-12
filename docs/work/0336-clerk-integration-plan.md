# 0336: the asked-items clerk in the product (plan, for the design chat's OK)

Written 12 Dec, nothing built. It brings 0329d into the product (`docs/work/0329-result-ts1w-v1.md` on `poc/0329-ai-first`, 0329d section).

0329d passed the safety bar on ts1w, v6d, v6 and v6e:
- 0 leaks; 0 wrong covers (one v6 ITIN question open, below); 15 of 15 traps;
- 117 of round 13 ts1w's 306 "found but asked" items settled without a person.

The design chat's 08:05 and 09:10 lines set the frame: new code in role packages, behind its own switch, the product's own rules, never clearing a page or removing a cover, every decision recorded.

## What it does, in one paragraph

After detection has decided a document, the product still asks a person about some placed values: DETECTED findings with a box and a person reason. With the switch on, the clerk takes only those items.

1. It shows the vision model the page image and the page's suspect list, with the asked items marked.
2. The model answers per item: a kind with a quoted reason, not sensitive with a quoted reason, or unreadable.
3. **Our own rules decide, never the model.**
   - **Covered:** the named kind is switched on for the entity, and the kind's own label is beside the value (`OwnLabelRule.evaluate`). Zone fields are covered by passing the zone's check digits (`MrzZone`).
   - **Kept (dismissed):** positive proof that it is not sensitive: another label claims it and no sensitive kind's own label is beside it, or it is already masked, or it is a date with a non-birth role (`DateRole`). A 4-digit group of a longer number is never kept on its own.
   - **Anything else stays with a person**, unchanged.

Pages to check (UNREAD_PAGE), confirmed covers and stopped documents are never touched.

## Where it goes (role packages)

| Piece | Package | What |
|---|---|---|
| Suspect list | `application/detection/suspects` | `SuspectList.of(PageWords, zones, placedFindings)`: runs of 1-4 words with ≥ 4 digits or a date shape, every confirmed zone field, every placed finding; merged by place. From the product's own page text (one reading, see Differences). |
| Decision rules | `application/detection/clerk` | `ClerkRules.decide(item, answer, page, kindsOn)` → `COVER(proof)` / `KEEP(proof)` / `PERSON(why)`. Pure and tested; the 0329d rules exactly. |
| The question | `application/port/out/ClerkPort` | `ClerkAnswer ask(PageImage, SuspectList, askedIds)`: per id a kind word, a reason, or unreadable. Unusable answer, no model or timeout means no answer (fail closed: the items stay with a person). |
| The adapter | `ai/.../ClerkVisionAdapter` | Uses the vision model server and model already set up (0330 (a)'s `service-vision-model` health item covers it). C1 prompt as a versioned profile (`clerk-profile=1`). This is 0330 (d), vision value + reason, done the plug-in way: a new port and profile, not a change to `VisionModelPort`. |
| Wiring | `application/processing` (SPS) | A **CLERK job** per document that has asked items, after gathering (`completeFromBatches` → `complete`) and before the case gate. The page is rendered and the model asked outside the transaction, as the VISION job does; the decisions are applied inside it. |

## Records (every decision)

- **Finding:**
  - a COVER confirms the finding (CONFIRMED, as auto-confirm does), with placement reason `CLERK_OWN_LABEL` or `CLERK_ZONE_CHECK`;
  - a KEEP dismisses it, with `CLERK_OTHER_LABEL`, `CLERK_MASKED` or `CLERK_DATE_ROLE`;
  - the label words that proved it go on the evidence (`EvidenceOf`), never the value;
  - the model's quoted reason is kept only as label words (digits dropped), as today's reason words are.
- **Redaction record** (`RedactionRecordService`): each confirmed or dismissed item says "decided by the clerk with proof …", like today's rule decisions.
- **Log:** `CLERK_DECIDED doc=… asked=n covered=c kept=k person=p millis=…`, counts only. `STARTUP_SETTINGS clerk=on|off clerkProfile=1`.
- **Schema:** none planned (existing placement reasons and evidence). If the record needs a new field, or `pipeline_jobs` checks its stage names in the database, I ask first.

## Switch

`securedoc.detection.clerk.enabled`, **default off** until proven in the product. It is internal: never a Business Admin or customer setting, per the owner's 16:25 rule for the vision re-read. With it off, everything is exactly as before (tested). Kinds switched on come from the entity's policy, as detection reads them.

## Differences from the PoC (said now; the proof measures them)

1. **One reading, not two.** The PoC built suspects and proofs from docTR **and** the final check's Tesseract reading. The product has one page text per page (PDF text or the reading service's OCR), so some values the PoC proved via Tesseract may stay with a person. That costs settled items, not safety.
2. The asked items come live from the round, not from round 13's dump.
3. The answers for one document run in one job: time per document is stated in the proof.

## Tests (each step green before the next)

- `SuspectList`: made-up pages (runs, dates, zone fields, a finding with no run).
- `ClerkRules`: every 0329d case, including:
  - an SSN-shaped value with no label is not covered (0329c's wrong cover);
  - a named non-sensitive kind is kept only with another label;
  - a 4-digit group of a card is never kept;
  - a switched-off kind is never covered;
  - a zone field is covered by its check digits.
- Adapter: stub server answers (good, unusable, timeout); no answer means every item stays.
- Wiring, both switch positions:
  - off: identical findings;
  - on: only DETECTED placed items change;
  - UNREAD_PAGE, CONFIRMED and stopped documents are untouched;
  - records and log lines are written.

## Proof (after the build, on the laptop GPU)

`qualify.mjs` (0331) with the switch on, against the same rounds with it off:
- ts1w (with its 15 traps), fs1w, v6d, v6, v6e;
- the leak traps (standard 14 and ts1w 15).

**Bar:**
- 0 new leaks;
- 0 new wrong covers;
- traps held;
- found-but-asked reduced (stated, against the switch-off round);
- time per page and per document stated.

## Order (separate commits)

1. Suspects.
2. Rules.
3. Port and adapter.
4. Wiring and records, switch off.
5. Proof.

Each is a role-package addition; no move of existing code (owner 10 Dec 10:04).

## Open point for the design chat

The v6 ITIN (0329d rescored, 09:2x). On a loan application the clerk covered an ITIN as an SSN, because the form's caption is the SSN field's own label, while ITIN is switched off in v6. If the answer is "wrong cover", `ClerkRules` would also need: a value whose own-label caption also names a switched-off kind is not covered. I'd add that as one more tested rule before the build.

No other product's name or behaviour in code.
