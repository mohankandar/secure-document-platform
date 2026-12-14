# Report 0269: the field check panel (reason dropdown, one button)

Date: 2026-12-06
Task: design chat 23:20 (QUEUE-C), owner approval 23:11 of canvas artboard ReviewR10FieldCheck; options from the owner at 22:59, pre-pick from the owner at 23:03. Frozen `studio` area: this is the owner's own screen decision.
Branch: `feature/0269-field-check-panel`, from `fb034a10` (0258 part 5).

## What changed

**Reason dropdown** (`FieldCheck.tsx`, `fieldCheckRules.ts`). It replaces the radio rows. There are two groups, each option on one line:
- "Use the printed value": Case was entered with a typo; Document shows the right value; Other… (use the printed value).
- "Keep the case value": Document shows an older or related value; Page was misread; Other… (keep the case value).
- "Other…" asks for a short note. The audit records "Other: <note>".

**Pre-pick** (`suggestedReason`). The panel opens with a reason already picked and a one-line hint under the dropdown:
- A typed page whose value is 1–2 characters from the case value opens with "Case was entered with a typo".
- A scan the readers did not agree on, or a character they were unsure of, opens with "Page was misread".
- Otherwise nothing is picked.
- When the reviewer sends the suggested reason, the audit text ends with "(suggested)". When they change it, the reason is recorded as picked. A pre-pick alone is not unsaved work.

**One button** whose label follows the reason ("Use printed value" or "Keep case value"), with Enter shown on it.
- With no reason picked, the button's place reads "Pick a reason". It is plain text: not greyed, no no-entry cursor.
- Enter presses the button (`Review.tsx:297`), except when focus is on another button or a link.
- R and V still work: each picks its group's first reason and sends.

**Undo.** Both choices now wait out the 10 s Undo time. Undo shows in the button's place.

**Bug fixes from the owner's video:**
- The greyed "Use printed value" button with the no-entry cursor. The cause was my F-b change in 0258: both buttons were disabled during the 10 s wait. The Undo line now replaces them.
- Wrapping. The select and the button are one line each (`nowrap`, ellipsis).

## Tests

All in `src/studio/fieldCheckRules.test.ts` (test:vocabulary) and `e2e-a11y/screens0258.spec.ts` (test:a11y).

Added:
- Unit tests: the groups and reasonChoice; the six reasons and the Other note; charactersApart; suggestedReason (typed 1 and 2 characters off, a scan the readers were unsure of, no suggestion); the "(suggested)" text.
- Browser tests:
  - "Pick a reason" is plain text;
  - Keep waits out the Undo time too;
  - six reasons in two groups;
  - one character off opens with the typo reason, and Enter sends it as suggested;
  - a scan the readers were unsure of opens with "Page was misread".

Changed (they described the old screen):
- 0258 V3 (two radio groups) is replaced by the 0269 dropdown tests above.
- 0258 F-a now picks reasons with the dropdown (`selectOption`).
- 0258 F-b pending: it now expects no decision buttons and no `not-allowed` cursor during the Undo time. Before, it expected the disabled buttons, which were the bug.
- 0258 U8 scan: Use printed value is enabled; clicking it shows the scan-blocked alert with the reason.
- 0258 V2 picks "Page was misread".
- 0258 V6: the alert is compared with the one "Use printed value" button. It was compared with the removed "Keep case value" button and failed (timeout) on the first run. This was a test fix, not a product change.
- The F-b unit test uses `changedToLine` and `UNDO_SECONDS`.

## Proof

All commands run from `frontend/securedoc-ui`, with `LV_E2E_PORT_BASE=15375`, at below-normal priority (`cmd /c "start /belownormal /wait /b npm run test:<suite>"`):
- test:auth 10 pass; test:vocabulary 303 pass; test:ui-framework 8 pass (`tsc --noEmit` clean); test:oidc-signin 257 pass; test:tablet 110 pass.
- test:a11y: 487 passed, 7 failed. The failures were in `cases0108.spec.ts` (3) and `cases0111.spec.ts` (2 x light and dark), the Cases list, which 0269 does not touch. That run crossed midnight. Those specs make "today's" cases a few minutes before the current time, so just after midnight some of them land on yesterday and a group is one row short. A rerun of the two files after midnight: 12 passed. The cause is the time of day in the test data, not this change. I have not changed those specs; making them clock-independent is a small separate fix (not done).
- `screens0258.spec.ts` alone, before the V6 fix: 36 passed, 2 failed (V6 light and dark, the removed button). After the fix: V6 4 passed.

`python docs/architecture/maps/check-refs.py .`: 0 broken.

## Maps

- 13a: the field check part of F-Review (dropdown, pre-pick, one button, Undo in the button's place, Enter at `Review.tsx:297`, the imperative handle at `FieldCheck.tsx:139-144`).
- 05, 08, REGISTER: Review.tsx line references moved.

No schema change, no dependency, no switch (a screen decision by the owner, not a new reading technique). No other product's name or behaviour in code.
