# D-036: a date of birth OCR misread on an ID card, placed by its context's row

## Why
On a working-set Iowa licence (ts1w-14 `737956747005-04-us-dl` p1), the birth date stayed readable with D-035 on and off. The trace (D-035 gate, standard reader, read-only, shapes only) shows:
- the page reads at 0.58 and is held whole for a person (ID_PAGE_TO_PERSON);
- OCR read "3 DOB" as one word at confidence 0.00, and the date with a stray letter glued in front and 7 of its 8 digits wrong;
- the AI read the date correctly, but its value stands nowhere in the page's text, so it was an item with no place ("place unknown");
- the vision model gave no DOB item.

## Change (switch, default off)
`securedoc.detection.context-row-placement.enabled` (`contextRowPlacement=` in the start-up line).

An AI value found nowhere on the page is placed when all of these hold:
- the AI's context names the line next to it (here, the licence-number line above);
- that line stands on the page word for word;
- the row next to it, in the same direction, has exactly one word of the value's shape (same separators and digit count, one glued stray letter allowed).

The value is then placed on that word and **held for a person** (CHARACTERS_UNSURE), never covered on its own. A person's yes covers it at its place. No such word, or more than one: nothing changes.

- Code: `ContextRowPlace`; hook in `SensitiveDataDetectionService`.
- Wiring: `withContextRowPlacement`, `AssistantConfig`, `OperationsLogLines`.
- Replay: `ReplaySwitches.FIND`.
- Map: `03-orchestration.md`.

## Tests (made-up licence pages and values)
- `ContextRowPlaceTest` (7): placed under the context's line; placed above when the context's line follows; off; two words of the shape; neighbour line not on the page; another shape or two stray letters; a row too far.
- `AiValueMisreadPlacedByContextRowTest` (2), through the detection service: on, the date is held for a person on its word; off, it has no place, as before.
- No rule drops the placed value. Without it, the own-label rule dropped the date on the made-up page; the first run of the service test failed on that. Otherwise the value would go to a person with no place, so holding it at its place is never less safe.
- `mvn -o -Pdev-build -pl securedoc-application test`: 1677/0.
- securedoc-api: the new test, StartupSettingsLineTest, ReplaySwitchesTest, Task0318EvidenceDetectionTest, DetectionScoring0130Test, DebugTraceDetection0181Test: 34/0.
- Maps: `python docs/architecture/maps/check-refs.py .` 0 broken.

The DD number on that page is no kind we cover (a document discriminator), so it stays readable by design.

No held-back or sealed page became a case or a test.

No other product's name or behaviour in code.

## The real page: a letter in a digit's place
The replay of the ts1w run (20261215-160816), switch off against on, showed no change at 3e7d1b03. The cause was not the geometry. The neighbour line "4d OLN <licence>" stands on the page word for word, and the date row's centre is 0.027 below the line's, inside the window (0.011, 0.054]. OCR read the date's **first digit as a letter** (masked `Q#/##/####`: same length as the value, the letter in a digit's place). The rule allowed only a stray letter glued on as an extra character.

The fix: at either end, one stray letter is allowed glued on **or in a digit's place**. A letter inside the word, or two stray letters, still places nothing.
- `ContextRowPlaceTest` 9/0 (+2).
- `mvn -o -Pdev-build -pl securedoc-application test` 1679/0.
- api `AiValueMisreadPlacedByContextRowTest`, `StartupSettingsLineTest` 4/0.
- Maps 0 broken.

Replay of that run again (110 pages), switch on with the fix, against off: **2 changes, one page**. `737956747005-04-us-dl` p1: DATE_OF_BIRTH NOT_PLACED whole page → CHARACTERS_UNSURE, box on the date word, held for a person. (`queue/replay-gate/context-row-shape2-on-vs-off-ts1w-160816.md`.)

## The placed value stays not placed as well (C's should, design chat 05:17)
The held box is a guess on a misread word. So the value **also stays an unlocated finding**, and the page's "value not placed" check stays. If the guess is the wrong word, a person still sees that the value was not placed, and a wrong guess can never hide the real one. The hook no longer skips the unlocated finding after placing. `AiValueMisreadPlacedByContextRowTest` now asserts both findings with the switch on: the held box, and the value with no place.

**What the rule serves:** values of digits and separators (dates, numbers). `shape` keeps letters as they stand, so a misread letter inside an ID ("123HU4567" read "123HV4567") never matches. For such IDs the rule does nothing. Only a stray letter at an end is allowed (glued on, or in a digit's place).

The `besideLine` comment now says what the code does: the nearest row more than half a line height and at most 2.5 line heights away.
