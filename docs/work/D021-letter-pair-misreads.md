# D-021 reopened: a CVV2 under a label read "CW2"

## Why
On a held-back ACH and card authorization (ts1h-02 -08), "CVV2: NNN" stayed readable while the card number above it was covered. The trace (read-only, shapes only) shows:
- OCR read the label "CVV2:" as "CW2:", the two V's merged into one W;
- the rules found no CVV label (NO_LABEL);
- the AI's proposal carried the misread label in its value and was refused (CVV_SHAPE).

D-021's earlier fix (a label glued to its value) does not reach this.

## Change (switch, default off)
`securedoc.detection.letter-pair-misreads.enabled` (`letterPairMisreads=` in the start-up line). A word reads as a label word when OCR merged two narrow letters or split one: a "w" for two v's ("CW2" for "CVV2"), and "rn" for an m ("Nurnber" for "Number"). It is one general rule in `KindLabels.matches` and the page's label keys, not a new spelling in the list.

- Code: `KindLabels.pairsFor`, `KindLabels.letterPairs`, `OwnLabelRule.letterPairMisreads`.
- Wiring: `withLetterPairMisreads`, `AssistantConfig`, `OperationsLogLines`.
- Replay: `ReplaySwitches.FIND`.
- Map: `01-rules.md`.

## Tests (made-up pages)
- `LetterPairMisreadsTest` (4): "CW2" labels the code; "Nurnber" reads as "number" only with the switch on; off as before; "Cow" stays no label. 4/0.
- `mvn -o -Pdev-build -pl securedoc-application test`: 1674/0.
- securedoc-api: StartupSettingsLineTest, ReplaySwitchesTest, PageReplayTool tests: 18/0.
- securedoc-infrastructure: Task0162OwnLabelRulesTest, CVV and label tests: 89/0.
- Maps: 0 broken.

No held-back page became a case or a test.

No other product's name or behaviour in code.
