# A sideways note written one word per line (w10, ts1w-13's NV disclosure)

Order: design chat 14 Dec 12:10: "a label never owns a value written in another direction", built behind its own
switch after a read-only check of the text layer. Bar: replay, 0 true values lost, NV freed, a sideways true value
under a sideways label still covered.

## Cause (read-only check)

The rules already set a turned line upright (`TurnedLine`, task 0324), and then label it only from within that line.
That needs two words on the value's text line. On a scanned page, the burn writes every OCR word as hidden text,
upright and squeezed into its box (`PdfBoxBurnFlatRedactionAdapter.addInvisibleText`). So on the finished page a
sideways note comes out one word per text line, and the final check's row search gave the note's number to "Savings"
printed above it. Word shape alone cannot tell the direction (the held word's glyph boxes look upright).

## Change

Switch `securedoc.detection.stacked-turned-words.enabled` (default off; STARTUP_SETTINGS `stackedTurnedWords=`).
With it on, when the value's text line holds the value alone, `TurnedLine.stack` adds the one-word lines right before
and after it in the text that stand in one column (their boxes share width, within 3 column widths of each other). A
neighbour of 3 characters or more must itself be taller than wide, so an upright label or column header never joins a
note. TurnedLine's existing check then decides: the long words must be turned, so a column of upright values is no
turned line. I chose this rule-side way over changing the burn's hidden text, because it leaves the delivered PDF as
it is.

## Proof

- `StackedTurnedWordsTest` (application, 3): off, "Savings" above owns the note's number, as before; on, the note is
  a turned line and the upright label owns nothing in it; on, a column of upright account numbers keeps its header. My
  first version let the one-word "Savings" line above join the stack. The test caught it, and the guard for upright
  words was added; the test was not changed.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=StackedTurnedWordsTest,TaskC3DetectionSettingsTest,OwnLabelRule*Test,Task0324TurnedLabelTest,TurnedTextTest,*TurnedLine*Test,Task0358SidewaysTextTest,SpentLabelTest" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 52, infrastructure 30, API 13, 0 failures. `TaskC3DetectionSettingsTest` counts 32 settings. Full suite
  on GitHub's CI (STANDING-RULES §5).
- Replay: the rule copied in Python, over every text layer of every trace (local rounds and the Lambda chain), for each
  key value standing alone on its line. Only the final check's finished-page layer changes. 22 must-not readings
  (authorisation codes, NV's included; check numbers; member numbers) are now on a turned line, so an upright label
  outside the note no longer claims them. Two true SSNs (round 20261214-095529) land on a turned line. One has its
  "SSN" label inside the stack, so it stays labelled. The other is a dashed SSN (strong shape) with no label inside the
  stack, so it goes to a person (STRONG_SHAPE_NO_LABEL) and is not lost. B's run will confirm it. This replay is a copy
  of the rule, not the product run.

No other product's name or behaviour in code.
