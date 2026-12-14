# The burn writes a turned OCR line turned (w10, 3b)

Order: design chat 14 Dec 12:28, (3) pick (b), and 13:12 ("build it now"). The NV disclosure's sideways note: the
finished page's hidden text wrote each of its words upright, one per line, so the final check read "Savings" above as a
label of a value in the note (LEFT_READABLE, ts1w-13).

## Change

Switch `securedoc.redaction.burn-turned-words.enabled` (default off; STARTUP_SETTINGS `burnTurnedWords=`). With it on, the
burn's hidden text writes a turned OCR line turned (a rotated text matrix), so the finished page's text matches its
picture and the turned-text reading (tasks 0300, 0324) works on scans too:
- a turned word: 3 or more letters or digits, its box at least 1.5 times taller than wide;
- only in a turned line: two such words at least, within three column widths of each other in one column. A lone tall
  word ("iss" on a licence, OCR noise) stays upright, as before;
- a 1-2 character word stacked in that column (no wider than tall) is turned with it (NV's two-character word);
- the direction is the OCR's reading order down the column (top to bottom: turned down; bottom to top: up).
Every other word is written as before.

## Proof

- `BurnTurnedWordsTest` (infrastructure, 4): off, every word upright and no turned text; on, a note "ROUTE TO FILE" with
  a two-character word reads back through `TurnedText` as one turned line in order, while the upright label stays
  upright; a lone tall word stays upright; short upright words stay upright.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=BurnTurnedWordsTest,BurnTurnedWordsReplayTool,PdfBoxBurnFlat*Test,TurnedText*Test,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`:
  infrastructure 22 (1 skipped: the replay tool, development only), API 2, 0 failures. `TaskC3DetectionSettingsTest`
  counts 32 settings. Full suite on GitHub's CI.
- Which pages change (all 14 Dec traces and the Lambda chain, the OCR reading of the redacted picture before each
  finished-text check): of 1,810 burned pages, **21 page-rounds get turned words, all 7 state disclosures that carry the
  sideways deposit note** (MO, WV, SC, WY, AZ, OR, NV). On every other page the hidden text is written exactly as before
  (same code path), so its checks cannot change. A first rule (any 3+ character word taller than wide) touched 141 pages
  with OCR noise; the ratio and the two-word line took those out.
- Replay of the rules over the rewritten hidden text (`BurnTurnedWordsReplayTool`, 21 affected page-rounds + 30 control
  pages, off against on): 45 of 51 pages give the same rule hits; on 6 (the SC and NV disclosures) one PHONE_NUMBER hit
  is added from the turned line, no key value; no true or must-not value changes.

## C's look (14 Dec 15:46): two changes made

1. **One direction per turned column, not per word.** `turnedWords` now joins the turned words into connected columns
   (near one another, short words between; the same `near` test that seeds a turned line) and decides the direction once
   per column from the OCR's order down it (first and last word: read top to bottom, turned down; bottom to top or a lone
   word, up). Every word of a column is written at one angle, so TurnedText reads it as one line.
2. **Only with the turned-text reading on.** The adapter reads `securedoc.reading.turned-text.enabled` (default on); with
   it off nothing is written turned, and `BURN_TURNED_WORDS_REFUSED reason=turned-text-off` is logged once.

Tests (`BurnTurnedWordsTest`, now 7): a made-up turned SSN of three words with a two-character middle word, read down
and read up: TurnedText reads it back as "123 45 6789" in order and `RedactedValues.find` (the final check's value match)
finds it; every word of one column takes the column's direction; with turned-text off nothing is written turned.
The final check's own rules on that line are not run in this unit test (they live in the application module); B's run
is the proof for that half, as before.

Replay again (`BurnTurnedWordsReplayTool`; the 13:24 traces are deleted, so rounds 183320, 191337, 195552 and 204314:
21 affected page-rounds + 30 controls), old commit `900a4fd4` against the new code, both with the switch on: 48 of 51
pages the same. On the 3 others (the OR disclosure, 3 rounds) one PHONE_NUMBER cover is gone: **unkeyed**, the margin
note's SSN read as a phone-shaped number at the same place. The old code wrote that column partly down and partly up;
the new code writes it all up, which is the note's direction. The OR true SSN and date of birth are still covered and
the fax-header phone (must-not) is unchanged. No true or must-not value changes.

## Not proven here (needs B's run)

The burn's own OCR is not in the trace, and the replay runs the rules with every switch off (not the a7 profile), so the
NV bank hit the real final check made does not appear in either replay reading. **"NV freed" and "a turned true value
still caught by the final check" are for B's run with the switch on** (the finished-text checks run for real there).
If it fails that bar, stacked-turned-words `58d8e980` (parked) is the fallback.

No other product's name or behaviour in code.
