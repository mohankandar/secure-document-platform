# Check 1, §8.2: the score no longer changes an outcome (report)

Orders: owner decisions 11:30-11:36 (the map with its §8 additions); design chat 11:37 and 12:02. Map: queue `docs/check1-map.md` §8.2, with C's merge rule, C's must 11:41 (one cover test) and C's should 11:41 (the merged box). Branch `feature/check1-score-places`, from `feature/check1-dead-code` 45c3c56b.

## What changed

The map found three places where a finding's score still changed an outcome. All three are gone.

1. **Another kind's hold where the value is covered** (`SensitiveDataDetectionService.notAnotherKindWhereCovered`). An `OTHER_LABEL_CLAIMS` hold is dropped when a finding of another kind covers the same place without a person. "Covers" is now the cover test itself, one method `coversWithoutAPerson`, which `autoConfirms` also calls. That test means: review mode "uncertain only", not a kind a person always decides, a box at its place (resolved from the page as the finding will be), and no reason. The threshold term is gone.
2. **Batch merge** (`PageBatchFindings.union`). When two batches find one place, the stricter one wins, never the higher score. A candidate with a reason for a person beats one without; with both or neither, the first wins. The winner's source, placement and evidence are kept. The box is the union of both. A merged item for a person keeps the box either has, so the cover after review has its place. A merged cover still needs both boxes, so it never covers only part of the value. The score is kept as the higher number, for the log only.
3. **The rules reader's line split** (`LocalRuleBasedDetectionAdapter`, `x.confidence() >= confidence`). This was inside the dead `addLines`, so it was deleted with the dead code in 45c3c56b. Nothing is left to change.

After this step, detection no longer compares the entity's auto-redact threshold anywhere. It stays stored and appears only in the audit text and the Review screen's label.

## Behaviour changes (stated)

- **A covering finding with a low score now drops the other kind's hold.** Before: a licence covered without a person but scored 0.70 kept the routing hold, because 0.70 < 0.80. Now the reason decides, as it does for the cover itself. The test that asserted the old outcome (`low` → 2 findings) now asserts 1. This is the change the map asked for, not a test bent to pass.
- **A covering finding with no box, or under REVIEW_ALL, now keeps the hold.** Before, a high score without a box dropped it, even though that finding goes to a person. This closes the old gap.
- **Batch merge:** the merged item goes to a person when either batch's reading did. Before, the higher score's placement won, so a cover could beat a reason.

The three rules act after the readers, so the rules replay below cannot show them. They need B's full replay (map §8.2).

## Kept-list

| Map row | Kept as | Where |
|---|---|---|
| score place 1, the other kind's hold | one cover test, shared | `SDDS.coversWithoutAPerson`, used by `autoConfirms` and `covers` |
| score place 2, batch merge | stricter wins; box rule from C's should | `PBF.union`, `hasReason` |
| score place 3, line split | deleted with the dead code (45c3c56b) | none |

## Tests

- `Task0188NoOverRedactionTest`:
  - `aLicenceNumberCoveredAsALicenceIsNotAlsoOfferedAsARoutingNumber`: now on a page with word places. The low-score case changed, as stated above.
  - New: `theHoldStaysWhenTheOtherKindIsNotCoveredWithoutAPerson`. The hold stays in four cases: the licence held too, no box, REVIEW_ALL, and another reason on the hold.
- New `PageBatchUnionTest`:
  - `aReasonForAPersonWinsOverAHigherScoredCover`, in both orders. The old union kept the higher score's cover.
  - `aMergedItemForAPersonKeepsTheBoxEitherHas`. The old union had no box here.
  - `aMergedCoverNeedsBothBoxes`. The old union did this too; the test keeps it.

## Maps

`01-detection/03-orchestration.md`:
- the auto-confirm rule (no score);
- the threshold row (stored, not compared);
- the other-kind hold;
- the batch merge;
- line refs moved to today's code.

check-refs: see Proof.

## Proof

- Full backend tests (`mvn -o -Pdev-build test -Dmaven.install.skip=true -fae`): domain 238, application 1538 (+4: `PageBatchUnionTest` 3, `Task0188NoOverRedactionTest` 1), scan bridge 149, infrastructure 647 (132 skipped), API 1718 (229 skipped). **0 failures, exit 0.**
- Rules replay against 45c3c56b (`replay_compare.sh`), find step and outside: find step: 4478 readings, 0 errors, **0 changes** (H1 true values freed 0, H2 new covers not true 0); outside the find step (`RC_STEP=outside`): 4567 readings, 0 errors, **0 changes**. As expected: the three places act after the readers. The page count grew since the dead-code replay, because new rounds were recorded.
- `python docs/architecture/maps/check-refs.py .`: 7556 references, **0 broken**.

No other product's name or behaviour in code.
