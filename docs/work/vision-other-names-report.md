# T41: the vision model's other names for an asked kind (behind a switch)

Order: design chat 14 Dec 20:03. Cause: `queue/docs/t39-poc/result-part1-tilt.md`. PoC: `poc_t41_names.py`, `run-t41.txt`, with the bar written before the run.

**Branch:** `fix/vision-other-names`, built on `fix/turned-card-covers` (`ae2bb57e`), because both add a setting to the same list, count and startup line.

## Cause

On ts1w-39 ACH p1 the model typed a card's security code "CVC", but the prompt asks for "CVV". An unknown type is refused, which marks the page "incomplete", and the page goes to a person with ITEM_NOT_PLACED. The three other items were placed.

Over 2,485 pages with a vision answer, an unknown type appeared on 9 pages:
- "CVC" on 2 (one of them in work10b);
- "AMOUNT" on 5;
- "REWARDS_MEMBER_NO" on 2.

## What changed

- **Switch** `securedoc.detection.vision-other-names.enabled`, default **off**. STARTUP_SETTINGS `visionOtherNames=`, C3 count 46 → 47. It is wired in `ClerkConfig` (detection's vision) and `ManagerConfig` (the finished file's vision).
- **`VisionModelAdapter.OTHER_NAMES`:** CVC, CVC2, CVV2, CID, CSC, SECURITY_CODE and CARD_SECURITY_CODE are read as **CVV**, normalised as `namesNothingSensitive` (case, spaces, dots, dashes).
- **`OTHER_NOT_SENSITIVE_TYPES`:** AMOUNT and REWARDS_MEMBER_NO name nothing sensitive (design chat 20:03). They are skipped, as task 0195's list is.
- Any other unknown type still leaves the page incomplete, with the switch on or off.
- Map: `01-detection/04-ocr-vision.md`.

## Proof

**PoC** (recorded answers in 2,622 traces, every current key, no GPU):
- **Bar 1:** the 5 renamed items all lie over a key CVV place. **Passed.**
- **Bar 2:** 0 must-not places under them. **Passed.**
- **Bar 4:** 0 key values left open under AMOUNT/REWARDS. **Passed.**
- **Reported:** 7 pages' answers become complete, ts1w-39 ACH p1 among them. That page still holds by the AI loop (T30).

**Tests**, from `backend/`:
`mvn -o -Pdev-build -pl securedoc-api -am test "-Dtest=VisionModelAdapterTest,AiAnswerSchemaTest,OperationsLogLinesTest,TaskC3DetectionSettingsTest,TurnedCardCoversTest,Task0316*" -Dsurefire.failIfNoSpecifiedTests=false`: exit 0.
- VisionModelAdapterTest: 37, including the new `t41OtherNamesForAnAskedKindAndTwoNotSensitiveTypes`, which checks off as before, on, and every other name.
- C3: 2 (47 settings, `visionOtherNames=off`, flipped `on`).
- OperationsLogLines: 26. Task0316: 12. TurnedCardCovers: 18.

`python docs/architecture/maps/check-refs.py .`: 0 broken.

## After C's look (20:14)

C asked for one change: skipping AMOUNT and REWARDS_MEMBER_NO removed an "incomplete", so a card or account number the model names that way would have been dropped silently.
- **Fix:** these two types are skipped only when the item's characters hold **at most 8 digits** (`VisionModelAdapter.fewDigits`). Otherwise the item keeps today's path, and the page is read in part (to a person). A 13-19 digit run always has 9 or more digits, so the digit count also covers C's "no Luhn-valid 13-19 digit run" clause.
- **Tests added** (in `t41OtherNamesForAnAskedKindAndTwoNotSensitiveTypes`): REWARDS_MEMBER_NO with a Luhn-valid 16-digit text stays incomplete (C's test); AMOUNT with 9 digits stays incomplete; AMOUNT "$123,456.78" (8 digits) is skipped.
- **My own test value was wrong on the first run:** I first wrote "$1,234,567.89" as the 8-digit case. It has 9 digits, so the code rightly kept the page incomplete and the test failed. I changed the value, not the code.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=VisionModelAdapterTest,AiAnswerSchemaTest,OperationsLogLinesTest,TaskC3DetectionSettingsTest,Task0316*" -Dsurefire.failIfNoSpecifiedTests=false`: exit 0, 0 failures.

## After C's look (20:34), the "should" (design chat 20:43: a follow-up commit, not in a16)

- An AMOUNT or REWARDS_MEMBER_NO item with **no** characters (box only) used to count 0 digits and be skipped. It now keeps today's path (the page is read in part), because nothing shows what it holds.
- Test added: REWARDS_MEMBER_NO with a box and no `text` stays incomplete.
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=VisionModelAdapterTest,AiAnswerSchemaTest,OperationsLogLinesTest,TaskC3DetectionSettingsTest,Task0316*" -Dsurefire.failIfNoSpecifiedTests=false`: exit 0, 78 tests, 0 failures.

No other product's name or behaviour in code.
