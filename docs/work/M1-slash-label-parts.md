# M1: slash-glued passport caption (D-029, cause 1b)

**What:** a passport caption of three languages read with its slashes glued ("Pass-Nr/Passport", "No./Passeport", "N°") gave the printed passport number no label, so Verify stopped on the page (its machine-readable copy was covered). D-024's slash split, the one rule for slash-glued captions, is extended. No new rule:
- a part may keep inner hyphens and a closing full stop ("Pass-Nr.", "No.");
- a slashed word also splits when its first part ends a pack label phrase with the words just before it ("Passport" then "No./Passeport");
- a slash right after a label ends its caption, because the rest is the same caption in another language (`OwnLabelRule.endsItsCell`, `afterSlash`).

**Switch:** D-024's `securedoc.detection.id-date-forms.enabled` (default off); no new switch.

**General cause (§4c):** label place, a caption of several languages joined by slashes; every kind's labels.

**Tests run (lv-a55, from `r26/M1-D024-id-date-forms` `82649c0a`):**
- `mvn -o -q -Pdev-build -pl securedoc-application -am install -DskipTests`: exit 0.
- `mvn -o -q -Pdev-build -pl securedoc-application test`: 1573 tests, 0 failures, 0 errors.
- `SlashGluedLabelTest` 7: the cover test was red (PERSON, LABEL_NOT_RECOGNISED) before the caption-end change; the switched-off test shows the same page uncovered.
- `python docs/architecture/maps/check-refs.py .`: 7574 references, 0 broken.

**Own pages:** `queue/review/m1-own-pages-d029/` (facts.md).

## Rebuilt inside the narrowing (on next `28544184`)

The design chat's 20:51 order: rebuild the slash parts inside the narrowing's scope, for batch 3.
- The split on a part's own word uses the narrowing's `ID_CAPTION_WORDS` (date of birth, passport, driving licence, national ID, ID date roles), not every pack word.
- "Ends a phrase" counts only a phrase of those kinds (`endsIdCaptionPhrase`): another kind's phrase never splits a word ("Individual Taxpayer" then "ID/NIF" stays as read; "SSN/ITIN" stays one SSN label).
- Test first: `aSlashedWordWhoseFirstPartEndsAnotherKindsLabelStaysWhole` fails on the slash parts as first built.

No other product's name or behaviour in code.
