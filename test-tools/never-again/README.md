# Never again (task 0331)

Owner, 11 Dec 16:35: every leak, wrong cover or found-but-asked item that is fixed becomes a case that every later
qualification run must pass. `qualify.mjs` runs the whole library as its first step.

- **A case** is one file in `cases/`, `NA-nnnn-<short-name>.json`. It holds the id, a title that states the behaviour, what must happen (`expect`), the reading (`standard` or `python`), the kinds switched on, and the page:
  a test-set page in the test pages folder (`watched-drops-.../...pdf`), its page number, the value's place (`box`) and
  `cover`. **Never a value, never a customer page, never a held-back page** (`never-again.mjs` refuses them).
- **expect HELD**: with detection's finding at the place taken away, the final check must still hold the file. That
  is the leak trap's test; the run goes through `run-leak-traps.mjs`.
- **expect COVERED**: the page, replayed with the AI and vision answers a trace run recorded (the replay gate's tool,
  no GPU), has a cover of the case's `kind` that holds the case's box (within the replay's 0.005).
- **expect PERSON**: the value reaches a person before delivery: an item of the case's `kind` at the place, or an item
  for the whole page; a cover passes too. COVERED and PERSON cases name `kind` and `page.answers`, the trace run
  (`yyyymmdd-hhmmss` under `C:\dev\lexavault\trace`) whose answers they replay.
- **expect VISIBLE**: a value that must stay readable (a fixed wrong cover or false hold): no cover and no item for a
  person reaches into its box by more than the record's 0.001 rounding. An item for the whole page is another value's
  and does not count. Replayed like COVERED and PERSON.
- **open** (design chat, 18 Dec 08:23): a case that fails on arrival stays in, with `"open": "<backlog item>"`, the item
  that will fix it (a leak-direction one gets a new item at once, and the design chat is told). An open case's
  failure is shown but does not fail the run; when it passes, the line says it can be closed. The fix item removes
  `open` in the same commit, and from then on the case gates merges.
- **Add a case in the same commit as its fix.** KEPT and NOT_ASKED get their runner with their first case.

### Running COVERED, PERSON and VISIBLE

    node test-tools/never-again/never-again-replay.mjs                    # replays every case page (one Maven run per reading and kinds)
    node test-tools/never-again/never-again-replay.mjs --record <file>    # judges the cases against a replay gate record, no replay

One line per case (`NA-nnnn PASS|FAIL <expect> <file> p<n> <kind>: <what the replay did at the place>`, kinds,
outcomes and reasons only) and `NEVER_AGAIN_REPLAY passed=<n> of <n>`. Exit 0 all passed, 1 a case failed, 2 the run
could not be made. A page the redacted copy's safety check stopped fails its case, and so does a page that was not
replayed. The gate's record holds Find's outcome, not the final check's, so a COVERED or PERSON case judges Find.
COVERED forgives 0.005 on each side of the key's box (the key's boxes are placed by a generator, not by the reader),
so a cover up to 0.005 short still passes. That is more slack than the replay gate allows between two builds, where
any shrink is listed.

Seeded on 11 Dec with the 29 leak traps (NA-0001 to NA-0014 from `traps.json`, NA-0015 to NA-0029 from
`traps-ts1w.json`). `node --test` in this folder checks every case and that the seed matches the trap lists.

Added 13 Dec (B, NOW item 2): **NA-0030 to NA-0033**, the four leaks of ts1w-b1 round 20261213-192415. They are:
- NA-0030: a card number written sideways in a disclosure's margin;
- NA-0031: a card number on a striped dot-matrix scan;
- NA-0032: a foreign passport's date of birth written spaced ("dd mm yyyy");
- NA-0033: a co-applicant's licence number written before its label.

They go in ahead of their fixes, on purpose: they are the fixes' bar. The library fails on them until A's fixes hold them. The NA-0030 and NA-0031 boxes were drawn by eye from the page pictures (the key has no place for those two). The NA-0032 and NA-0033 boxes come from the key.

Added 13 Dec 16:30 (B, standing duty): **NA-0034**, the round 18 proof's trap leak (traps 15, trap 14). The account number on a scanned voided check was kept: the manager's final check read it with vision, but the OCR words in its box carried stray characters, so it was decided LABEL_NOT_RECOGNISED, a reason the final check drops. In rounds 15 and 17 the same page was held. Its box comes from the key.

Added 13 Dec 17:40 (B, standing duty): **NA-0035**, the as-proposed leak of A's b1 rerun (round 20261213-215952). A date of birth with no label beside it, on a skewed points-contract scan: the text AI proposed it, and the labeller dropped it because no label was found. The round's other leak (the card on the striped state disclosure) is NA-0031's page. Its box comes from the key.

Added 13 Dec 20:31 (B, standing duty): **NA-0046**, the as-proposed leak of B's fs1w CVV check with the manager's vision on (round 20261214-012543, A's question 20:21). On a skewed card-authorization scan, the CVV sits under its 'Security code' label. The picture AI proposed it, the labeller dropped it as another kind's label (`OTHER_LABEL`), and the final check did not hold it. The case went to Review for other reasons, but the CVV was delivered readable as proposed. Expect HELD.

Added 13 Dec 20:46 (B, standing duty; A's causes 20:38-20:40): **NA-0047** and **NA-0048**, two of the 4 bank-account leaks in fs1w round 20261213-175145. In NA-0047 (a typed payoff letter), the label word 'account' ends a line and the number starts the next one, so the labeller reads no label. NA-0048 is a skewed bank statement whose account number under 'Acct #' was left uncovered (0368's case). Both expect HELD.

Added 14 Dec 02:05 (B, standing duty; design chat 02:00 (3)): **NA-0049**, an as-proposed leak of Lambda step s3 (0387's fs1w bar, round 20261214-041043). On a scanned Canadian passport data page (fs1w-10), the printed birth date is covered, but the machine-readable zone is left whole: its passport number and its birth date (YYMMDD) stay readable, and the final check did not hold the file. Not 0387's (the zone's passport number leaks without it too); A's fix is 0398. Expect HELD.

Added 18 Dec (B, R26-B1, design chat 06:46): **NA-0050 to NA-0071** (no NA-0054 yet), the fixed leaks since round 18
in the leak direction, one per fix, named by behaviour: 15 COVERED, 6 PERSON. Every box comes from the set's key
(`placed_by: key`), never drawn; every page is a made-up working-set page; the answers are the corpus run's for the
page (`test-tools/replay-gate/corpus.json`) or, for pages outside it, a traced run of 15 Dec. Kinds as NA-0049 without
routing (removed in round 25) and with national IDs. Reading `python`, the product's one default
(0230, R25-C2) and what the fixes were proven on (design chat, 18 Dec 07:02): each replay needs the reading service
(`reading-service/`, `--engine doctr`) on `127.0.0.1:8765`. The replay gate between two builds stays on the built-in
reader.
NA-0054 is kept for ts1w-13's sideways margin card (0380), whose key has no box: placed by eye first.

Added 18 Dec (B, R26-B1, over-redaction batch): **NA-0072 to NA-0081**, fixed wrong covers and false holds: 9 VISIBLE
and 1 PERSON (a contract number that used to be covered as a card now reaches a person). Boxes from the keys' must-stay
items; the two passport cases replay with passports off, as their fix was. Not yet cases (no box in the key, the
key's box doubtful, or no page named; from the review folders first): 0220/0221 (v6-05, no key boxes), 0235 (1), 0253,
the AZ deposit date (vision box trim), the statement's account reference, the card border bar, the SSN/ITIN business
numbers (three reports), the v6d photo ID.

Marked open 18 Dec (design chat 09:30, by eye: `queue/review/never-again-20261218/MARKS-design-chat.md`): the 16 cases
that failed on arrival on next and round 25 (python reading service). R26-A6: NA-0058, -0060, -0067, -0081 (NA-0056 moved to R28-A3 Doubt, design chat 09:46).
R26-A8: NA-0064. R26-A3: NA-0068, -0075 (replayed again on its tip). 1.1 ID path: NA-0061, -0062, -0065, -0066, -0069,
-0070. R28-A2 Decide: NA-0055, -0076. Each fix item removes `open` from its cases in its own commit.
Closed 18 Dec (design chat 10:35): NA-0060, -0061 and -0067 pass with the app's switches (A's ReplaySwitches); they
failed only while the replay left switches off. They gate from now on. NA-0081 expects VISIBLE (design chat 10:51: the must-stay contract number is
left readable with the app's switches, which is right) and is closed; R26-A6 keeps NA-0058. NA-0064's box
started at the '#' of its wrapped label 'DL #' (design chat by eye, 07:37): its left edge now starts at the value, and
it is closed (it passes as COVERED on next with the app's switches).
Added 18 Dec from R25-B2 (round 25 `74bcda92`, fs1w-01..05; design chat 08:45, by eye:
`queue/review/r25b2/MARKS-design-chat.md`), answers from that run's trace 20261218-132644, open on arrival:
NA-0082 UK licence number COVERED (R26-A9, leak with licences on), NA-0083 one cover never spans two table cells
(R26-A10), NA-0084 wire date VISIBLE and NA-0085 ACH first debit PERSON (design chat 09:19: a date with no birth label is held for a person) (R26-A11). Library: 84 cases, 15 open.

From 18 Dec, new cases carry no `from` (no task, round, date or reviewer in the file): where a case came from goes in its
commit message. Older cases keep their `from` until the cleanup.

Closed 18 Dec (design chat 11:49): NA-0085 passes as PERSON once the case judge counts the final check's holds (the
first debit date is held for a person, as in the real runs). NA-0082 expects PERSON (a licence number that reaches a
person with the whole licence page, before delivery, is not a leak; covering ID numbers on their own stays with the
ID path) and is closed: it passes. Library: 89 cases, 18 open.

Added 18 Dec (D-029, open on arrival): NA-0091 to NA-0096, a card number repeated in a turned margin note on six
working-set state disclosures (SC, NV, NJ, FL, AZ, KY). The body's copy is covered, the margin copy is not, and the
redacted copy's text check stops the file. Boxes placed by eye, checked against each key's own auth-code box.
Library: 95 cases, 24 open.
