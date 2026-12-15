# A card proposal with a card word near it (w10, ts1w-05)

Order: NOW.md (14 Dec 12:36), A task 5, (9): ts1w-05's imprinted card with no label. The card imprint slip's card went to a
person in rounds 162642, 170208 and 173538 (`STRONG_SHAPE_NO_LABEL`).

## Cause

The slip prints the card with no label; "SALES DRAFT CARDHOLDER COPY" is the line above it. The rules' own reading already
covers such a card: under `card-context-words` (W10 cause 2), a strong card held only for want of a label is covered when
a card word stands within two lines, and the trace shows the rule's COVER with "cardholder copy". But the AI's proposal and
the vision model's proposal of the same card go through `OwnLabelRule.evaluateProposal`, which never had that step. Both
held it for a person, and in the merge the hold won.

## Change

Switch `securedoc.detection.card-context-proposals.enabled` (default off; STARTUP_SETTINGS `cardContextProposals=`). With it
on, `evaluateProposal` takes the same step: a strong card, held only STRONG_SHAPE_NO_LABEL, with a card-context phrase on
its lines or within two lines, is covered with that phrase as its label words. The phrase search moved from
`OwnLabelRuleReader` to `LanguagePack.cardWordNear` (the reader now calls it), so both read it one way. Any other kind,
shape or hold reason is unchanged.

## Proof

- `CardContextProposalsTest` (application, 3): off, held STRONG_SHAPE_NO_LABEL as before; on, "cardholder copy" on the line
  above covers it; on, a card word three lines away does not.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=CardContextProposalsTest,CardContextWordsTest,OwnLabelRule*Test,TaskC3DetectionSettingsTest,*Proposal*Test" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 53, infrastructure 4 (`CardContextWordsTest`, the moved search), API 2, 0 failures. `TaskC3DetectionSettingsTest`
  counts 32 settings. Full suite on GitHub's CI (STANDING-RULES §5).
- Replay over every trace of 14 Dec and the Lambda chain: every AI or vision card proposal held STRONG_SHAPE_NO_LABEL.
  **41 items, every one a true card of the key, every one with a card word within two lines.** No must-not value is among
  them. So 0 new wrong covers and 0 true values lost; these 41 holds are freed.

No other product's name or behaviour in code.
