# Report 0229: a date of birth under a misread caption was dropped and delivered (the owner's v6e-16 leak)

Date: 2026-12-05
Branch: `feature/0229-label-near-miss`, from `next` `12824429`, with C's `feature/0225b-bar-words` `87646563` merged in (design chat, QUEUE-A 19:08).
Asked by: the design chat, QUEUE-A 19:04 (round 9 hotfix, (a)+(b)), after A's scoring of the owner's v6e run and its replay (QUEUE-A 18:41, 18:44).

## What was found
The owner's v6e run on `next` `fbc50f62` (Python reading + Qwen) delivered one date of birth readable, with no Review: v6e-16 `580889611070-01-auto-ric.pdf` page 1.
- The page is a faxed contract with two columns of captions over values. OCR (Tesseract and docTR alike) read the caption "Date of Birth (mm/dd/yyyy)" as "Dare of Hirth".
- So the date had no own label, and "VIN", the caption below it, claimed it: `OTHER_LABEL`, dropped.
- The AI's proposal (shape valid) and the vision item were dropped the same way. The vision model had read "Date of Birth" as its label, but the model's own words only lift a `LABEL_NOT_RECOGNISED` decision (0184), never an `OTHER_LABEL` drop.
- The final check's rules dropped it too, and its vision model returned no item for the page.
- The replay reproduced it with both readings, so it is not caused by the Python reading.

## What changed
- **(a) A near miss of the kind's own label at the value's own label place sends a valid value to a person, never a drop** (`OwnLabelRule.nearMiss`, `nearMissOwnLabel`).
  - Used in `evaluate`, `evaluateProposal` and the rule reader's `decide`: the rules, the AI and vision proposals, and the final check alike.
  - Reason `LABEL_NOT_RECOGNISED`, with the words as read ("Dare of Hirth"). The design chat's "LABEL_UNSURE" is this existing code, so nothing changes in the Review screen or the data.
  - **The places:** the words right before the value on its row, and, only where the value starts its own cell, the cell of the row directly above (at most 3 value heights up).
  - **A near miss:**
    - the same number of words;
    - each word within 1 edit (4–7 letters) or 2 (8 or more); words of 3 letters or fewer exactly;
    - a one-word label needs 6 letters or more, so "dob", "ssn" and "born" are never guessed;
    - at least one word misread;
    - never inside a longer label of something else, as printed or misread ("Account Owner").
  - These limits are tighter than the "≤2 edits per word" asked. Two existing tests showed the first version was too wide: `OwnLabelRuleEvaluateTest.phrasesNotSubstrings` ("account" inside "Account Owner") and `OptInPatternDetectorTest.ordinaryBusinessTextHasNoNewKindFindings` ("accounts;" on the row above a value labelled "Loan number"). Both now pass unchanged.
  - Never covered on a near miss alone; the vision lift (0184) may still cover it on the model's own label.
- **(b) The vision model's own label over the page's label of something else sends the item to a person** (`VisionFindings.ownLabelOverAnother`, in `decide` and in the final check's `decideModelBox`). It applies when all of these hold:
  - the page's words drop the item as `OTHER_LABEL`;
  - the model's label words with its characters are the kind's own label and a valid value;
  - the page's characters in the box are the model's.
  - Reason `TWO_LABELS_CLAIM` with the page's other label ("Two labels claim this value: VIN and a date of birth label").
  - Not where both readers drop it (0195), on a check line, for a picture, or for a date beside an issue or expiry word (0147).
- **Maps:** `01-detection/01-rules.md`, `01-detection/04-ocr-vision.md`; REGISTER **LV-298**.

## Tests
New `Task0229LabelNearMissTest` (application module, 13 tests). The word places come from the replay of v6e-16 page 1; the values are made up.
- v6e-16's date under "Dare of Hirth" goes to a person, as a proposal and in the rules.
- **Red side:** the same date under a real label of something else ("Contract Date", "Date of Hire", "Date of Death", "Delivery date") is still dropped; with a caption that is no near miss, the drop stands; under "Date of Birth" it is covered.
- The near-miss limits, one by one, and a caption above that does not label a value labelled on its own row.
- (b): the model's "Date of Birth" over "VIN" goes to a person in detection and in the final check. Without the model's label, with the model's label of something else, or with other characters in the box: dropped as before.
- With both rules switched off in place, 4 of the 13 fail: the v6e-16 proposal, the v6e-16 vision item, and (b) in detection and in the final check.
- No existing test changed.

## Commands run (in `C:\dev\lexavault\lv-a-0229\backend`)
- `mvn -o -q -B -Pdev-build -pl securedoc-application -am test -Dtest='Task0229LabelNearMissTest' -Dsurefire.failIfNoSpecifiedTests=false`: 11 run, 1 failed, my own test's mistake ("Birht" is two edits, a swapped pair; the expectation now says not near). Then 11 run, 0 failed.
- The same with both rules switched off in place (the code restored after): 4 of 11 failed, as expected.
- `mvn -o -B -Pdev-build -pl securedoc-application -am test`: 937 run, 1 failed (`OwnLabelRuleEvaluateTest.phrasesNotSubstrings`, the first version's "Account Owner"). Fixed in the code.
- `mvn -o -B -Pdev-build -pl securedoc-infrastructure -am test -Dtest='com.securedoc.platform.application.**.*Test,com.securedoc.platform.infrastructure.detection.**.*Test' -Dsurefire.failIfNoSpecifiedTests=false`: first 122 run, 1 failed (`OptInPatternDetectorTest`, "accounts;" above "Loan number"), fixed in the code. Then application **939 run, 0 failed**; infrastructure detection **122 run, 0 failed**.
- `python -I docs/architecture/maps/check-refs.py .`: 7037 references, 0 broken.
- **Full verify** (5 Dec 19:28-19:46, below-normal priority, CPU only, beside B's Mistral run on Lambda): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0229-pg`, removed after): **BUILD SUCCESS** in 17 min 45 s.
  - Domain 176, application 939, scan bridge 149, infrastructure 370 (2 skipped), API 1267 (10 skipped); 0 failed.

## Replays (on the slot, 5 Dec 19:20, live Qwen, the owner's 8 kinds; `PageReplayTool`)
- **v6e-16 `580889611070-01-auto-ric.pdf` p1, with each reading (python and standard):** the date of birth is now **covered** and the page is kept with nothing held, on both readings.
  - The rules and the AI's proposal now give `LABEL_NOT_RECOGNISED` with "Dare of Hirth" (a).
  - The vision model's own "Date of Birth" lifts its item to covered (0184), and the merge covers the date.
  - Before 0229, the same replay dropped it on every path.
- **The 6 pages held as `ITEMS_NOT_PLACED`** (v6-05, v6-09, v6d-01, v6d-05, v6d-06, v6d-09 handwritten profiles and purchase), python reading, with 0225b (C's bar words) in: **all 6 kept, nothing held**. Before 0225b each was held (A's replay, QUEUE-A 18:49).
- Whether everything on those pages is covered is for the scorer: B's overnight benchmark runs on `next` after this merge.

## Checks
- No schema change, no new dependency, no new reason code.
- No other product's name or behaviour in code.
