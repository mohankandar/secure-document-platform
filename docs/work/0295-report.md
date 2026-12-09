# 0295 report: the context layer, part 1 (context from the page's words; the confirm step)

Branch: `feature/0295-context-layer`, from `feature/0295-context-layer-design`, which is from `next` `89c941ce`. Not merged (the owner merges).

Asked by the design chat at 08:33 on 9 Dec (owner 08:28): code 0295 from the approved design (`docs/work/0295-design.md`), CPU only, behind its switch, beside the proofs.

## What changed

New switch **`securedoc.detection.context-layer.enabled`**, default **off**. The startup settings line shows `contextLayer=on|off`.

1. **Context records** (`ContextLayer`, design steps 1–2, Source B: the reader's word boxes, no model):
   - **Text:** the value's sentence (words before and after it) and the sentence before, when the value's row is prose. A prose row has ordinary word gaps; a table's cells stand far apart. Sentence ends skip abbreviations ("No.", "Sec.").
   - **Table:** the header of the value's column, two or more rows up through aligned cells. The cell directly above stays the own-label rule's.
   - The kinds named come from the own-label rule's label phrases (`KindLabels`).
2. **Confirm step** (design step 5), in detection after the case's own values. A held value is decided (covered) only when two separate sources agree:
   - the context names its kind and no other (SSN and ITIN are one family);
   - and the value's own check passes: an issuable SSN written 3-2-4, a card number with Luhn and an issuer prefix, a routing number with its ABA check digit.

   Only holds of `STRONG_SHAPE_NO_LABEL`, `NO_OWN_LABEL` or `OTHER_LABEL_CLAIMS` are looked at. Kinds with no own check are never decided here. The step never removes a cover.
3. **Conflicts stay with a person:**
   - in a sentence, another label phrase right beside the value ("the loan number 412-…"; everyday words like "closing" or "payment" elsewhere in the sentence are not labels there);
   - another catalog kind named in the sentence or header.
4. A decided finding's label words are **only the naming phrase** ("Social Security Number"), never the sentence, which may hold other values.
5. Each held finding gets a `context` line in the debug trace: region, kinds, label, confirmed or not.
7. **Hold 4, a value split over two lines after its own label** (DET-25, same switch, in the rules reader).
   - Off: each piece waits for a person (`CHARACTERS_UNSURE`), as today.
   - On: when the joined value passes its kind's own check (ABA; Luhn with an issuer prefix), the label and the check are two sources, so both pieces are covered.
   - A join that fails the check stays with a person.
6. **True review vs system review** (owner 01:19, design §7): `ReviewKind` on each Review item. The API field is `reviewKind`; no table change, and it is not on screen yet.
   - `TRUE_REVIEW` only when the vision page check found the page's text unreadable, or a label stands with no letter or digit read after it and vision read nothing there either.
   - Everything else, and anything unsure, is `SYSTEM_REVIEW`.
   - Its split is measured against B's human-readable key before any screen shows it.

## Not yet

These follow in the design's order:
- showing the true/system review kind on screen, after it is measured;
- hold 6: vision's card form, two fields read as one line;
- Docling (Source A). **Docling is a new dependency** (a Python service and its weights), so I ask the owner before adding it.

Measurement comes first: a round with the switch on against off, on v6d/v6/v6e/v7/v7x and ts1w, plus the traps.

## Tests

| Test | What |
|---|---|
| `ContextLayerTest` (application, 10) | the sentence naming the kind (hold 1) is confirmed; the sentence before and a label after the value count; another kind or a label right beside the value is a conflict; a sentence naming nothing is no source; the value's own check must pass (area 666, Luhn, ABA; a date has no check); a column header two rows up confirms, the cell directly above alone is no column; a header naming another kind is a conflict; a form line is no sentence; sentence ends |
| `ContextLayerDetectionTest` (API, 2) | through the detection service and the real AI connector against a stub server: a contract's SSN named only by the sentence before is held for a person with the switch off and covered with it on |
| `OperationsLogLinesTest.task0295_*` (API, 1) | `contextLayer=off` by default, `on` when set |
| `Task0295SplitValueTest` (infrastructure, 3) | off: both pieces CHARACTERS_UNSURE; on: both covered when the joined routing number passes ABA; a failing join stays with a person |
| `Task0130RuleReadersTest` (infrastructure, 12, existing) | unchanged |
| `ReviewKindTest` (application, 2) | true review: the page unreadable; a label with nothing read after it. System review: characters read there, vision read it, every other reason, and when unsure |
| `FocusedReviewControllerSerializationTest` (API, 2, existing) | still passes with the new field |

## Commands run

From `backend`, `MAVEN_OPTS=-XX:ActiveProcessorCount=2`:
- `mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest='OperationsLogLinesTest,ContextLayerDetectionTest,ContextLayerTest' -Dsurefire.failIfNoSpecifiedTests=false`: OperationsLogLinesTest 13, ContextLayerDetectionTest 2, ContextLayerTest 10; 0 failed.
- Full verify: **pending**, in a quiet CPU slot.

## Maps

- `01-detection/03-orchestration.md`: step 7c. Numbered 7c because 0298 holds 7b on its own branch.
- `11-operations.md`: the settings line.
- 243 line references remapped for the changed service, config and settings files.

No other product's name or behaviour in code.
