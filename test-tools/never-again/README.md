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

Added 14 Dec 11:47 (B, standing duty; design chat 11:52 (2)): **NA-0050**, the as-proposed leak of the working 10 in rounds 20261214-140901 and 20261214-150239. On ts1w-33's typed credit application, the applicant's licence number is in the old Washington form (12 characters, ending in 3 digits and 2 check characters) under 'Driver's License No.'. No rule took it for a licence, so it was delivered readable. A's fix/washington-licence (`d10723eb`) holds it, as round 20261214-155145 shows. NA-0033 is the co-applicant's licence on the same page. The other leak fixed in that round, ts1w-48's sideways margin card, is NA-0030 (same page, same value), so it needs no new case. The box comes from the key. Expect HELD.

Added 14 Dec 19:02 (B; design chat 18:59 (1)): **NA-0051**, the first "doubtful value left visible". ts1w-50's Wyoming disclosure is a striped dot-matrix scan, and its card number is printed in a "by card ... on <date>" line. a13 delivered it uncovered, but no reader read it exactly (OCR 9, vision 12 and B's eye 12 of 15 digits), so the scorer counted it covered. The truth marks call it doubtful. With every-page on (a14, both runs), the final check held and covered it (OCR rules, LEFT_READABLE). The key has no place for this card, so the box is the a14 final check's cover, checked by eye. It goes in as the bar: whether the trap's final check holds it without every-page shows on the next library run. Expect HELD.

Added 14 Dec 21:01 (B; owner's finding 20:58 via the design chat): **NA-0052**, a Dutch national ID card whose back's machine-readable zone was delivered whole in every work10 round from a12 to a16, though the front's number and birth date are covered. No reader read the striped zone exactly, so the scorer counted its number and birth date covered; the ink on the delivered page says they never were. An ID page (held for a person, stage 3). Expect HELD.

Added 15 Dec 04:32 (B; design chat 04:27 (1)): **NA-0053**, the as-proposed leak of work10c on Lambda (rounds 20261215-082918 and 20261215-090530, a18's code). On ts1w-29's scanned handwritten owner profile, the licence number is beside its own label 'Operator License No.'. OCR reads one letter as a digit, so the value matches no state's licence format, no rule takes it for a licence, the text AI does not propose it, and the final check holds nothing. The 14 Dec 60-set rounds held it (final check, CHARACTERS_UNSURE). A's fix is `licence-any-format` (a19). The box comes from the key. Expect HELD.

Added 15 Dec (B; design chat 12:55 (2), A 13:33): **NA-0054**, a possible leak found by A's count of cards under a column header. On fs1w-48's noisy card-authorization scan (round 20261214-041043), a 16-digit card in four groups of four sits under 'Account number on card', with its code on the same row under 'Security code'. The rules reader read the card glued to the next column's number, so it found no card, and the final check held nothing. A's fix is `fix/check1-card-under-header`. The box comes from the key. Expect HELD.

Added 15 Dec (B; design chat 14:10): **NA-0055**, the as-proposed leak of the card-authorization check on box 2's code (round 20261215-185354). On fs1w-14's faded card-update form, the own-label rule's card finding covered the row of the old, already-masked card (a must-not), and the new card on the row below was missed; the final check held nothing. The key has no place for this card, so the box is the row between the key's 'Old card' and 'Expires' rows, checked against the OCR words of the card's first two groups. Expect HELD.
