# D-041: label words under a cover still name the value below

Branch `r26/D041-labels-under-covers`, from next `5198659a`.

## Why
The design chat's mark (shapes only): a boxed card table on a photo-copy, tilted 1–2°. The "Credit Card #" label and number sit in one cell; the security code's caption ("CSC"/"CVV") is a small caption at the top of the cell below, with the 3-digit code under it. The card's cover was taller than its row and ran over the caption. On the finished page the caption is gone, the code stands with no label, and the final check let it through.

Made-up pages built from that layout (`queue/review/d041-d042-made-up/d041-e/f/g-*.pdf`, live-AI run on next): not reproduced. Vision found the code on all three, and the card's cover kept to its row. The leak needs both the first pass missing the code and a tall card cover, which a made-up page can't make the model do. The design chat chose (a) (19 Dec 17:11): the general cause is a cover hiding a label from the check that reads the finished page.

## Rule
Switch `securedoc.redaction.final-check-labels-under-covers.enabled` (`DetectionSettings.FINAL_CHECK_LABELS_UNDER_COVERS`), default off. General cause: a cover hides a label from the final check.

In `FinalPatternCheck.search`, each finished page with a cover is read with the original's words added back:
- the original's pages come from `DocumentRedactionService.originalPages` (the reading Find used), the same source the page-before rule already uses; they are read once per run and shared (`readOnce`);
- a word is added when at least half of it stands under one of the page's covers and it holds letters and no digit (a label);
- added words come after the page's own text, at their places, so every offset into the finished page is unchanged; they start on a line of their own, and a word on another row starts a new line, so a text rule never reads the page's last word or another row's words as one phrase with a label (C's look, could);
- a hit wholly on the added words is dropped: labels only, a covered value is never raised from the original. A hit that starts on the finished text is partly readable and is kept (C's look, should: fail closed).

A label under its own value's cover is spent as before (final-cover-spends). No original given, unreadable, or no such word: as before.

## Tests
`FinalCheckLabelsUnderCoversTest` (6, api), a made-up page with a tall card cover over the "CVV" caption's line:
- off: the code is let through, as before;
- on: the code is held (`CVV`);
- on: the card number under the cover is not raised from the original;
- on, no original, an unreadable one, or one without the caption: as before;
- a hit that starts on the finished text and runs into the added words is kept; one wholly on them is dropped; another page's hits are untouched;
- the added words start on a line of their own, one line per row.

StartupSettingsLineTest counts 72 settings and checks the default and the flipped value.

## Replay
`REPLAY_FINAL_CHECK_LABELS_UNDER_COVERS=on` turns it on in `PageReplayTool` and gives the check before review the original's pages, as the app does. Keeping goes through the app's service, which always gives them. Off, the replay is as before. On, the check before review also gets the page-before rule (which the app always runs), so a gate with this on shows both; the report of that gate says which change each difference comes from.

## Proof
`mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: domain 257, application 1717, infrastructure 744 (134 skipped), API 1822 (237 skipped), 0 failures, BUILD SUCCESS. `FinalCheckLabelsUnderCoversTest` 4/4, `FinalCheckPageBeforeOriginalTest` 4/4, `StartupSettingsLineTest` 2/2. Map refs: `check-refs.py` 0 broken.

After C's look (a hit across the join kept; added words on their own lines), the same suites: domain 257, application 1717, infrastructure 744 (134 skipped), API 1824 (237 skipped), 0 failures; `FinalCheckLabelsUnderCoversTest` 6/6.

Gate with the switch on: to follow. With the switch on, the replay's check before review is also given the original pages, which the page-before rule reads too; the gate's changes are sorted by which rule made them.

## Map
`01-detection/05-redaction.md`, after the page-before entry.

No other product's name or behaviour in code.
