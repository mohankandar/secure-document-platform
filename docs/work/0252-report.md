# Report 0252: a credit-score item without a possible score is an item without characters (P4)

Date: 2026-12-06
Branch: `feature/0251-ssn-caption-near-miss` (0251 and 0252 stacked), from `4766db21` (B's next tip: 0249 + A's 0240). Worktree `lv-c-base`. Not merged (owner 23:17: nothing into `next` tonight).
Source: A's P4 (live replay of v6e-20's credit authorisation, 6 Dec 03:09); design chat 6 Dec 05:42: P4 yes, C takes it.

## Cause
- v6e-20's score was covered. The final check's model gave "Model FICO 8" as its characters. OCR reads "Model" and "FICO 8" on two rows, so the characters stood nowhere on the page; the box was on the score's cover, whose value they share no run with (0225 (c)): the page was held `ITEMS_NOT_PLACED`.

## Change (holds less: full proof needed)
- `SecondCheck.readItems`: a CREDIT_SCORE item whose characters hold no run of three digits is taken as an item without characters (`withoutScorelessCharacters`) and decided as those are: on its own covered value, no hold (0197/0242/0246 as before); on blank space or a readable value, held where it is, as before. Any other kind, or characters with a three-digit run: unchanged.

## Tests
- `Task0252ScorelessCharactersTest` (4): v6e-20's characters on the cover → no hold; on blank space → held as a credit score, not "nowhere"; "FICO 734" on the cover → still `ITEMS_NOT_PLACED`; only a credit score without a three-digit run is changed. **Red on the old behaviour** (the call replaced by the item as given): 1 failed (`v6e20ScorelessCharactersOnTheCoverAreNoHold`); the other three green both ways. Code put back.
- First run of the new test: `aThreeDigitRunNowhereIsStillNotPlaced` failed: my test put "FICO 734" on blank space, where the old code already held it `CHARACTERS_UNSURE` (not "nowhere"). The test was changed to put it on the cover, where "nowhere" applies. No code change.
- Unchanged and green: `Task0249PlaceholderLoopTest` 12, `Task0196FinalCheckVisionTest` 4, `Task0205FinalCheckTest` 17, `Task0210PageCheckCauseTest` 6, `Task0242OwnCoverReadTest` 3, `Task0217FinalCheckCvvTest` 5, `FinalPatternCheckVisionTest` 8.
- Full module run on the merged tip `462977a5` (0249 + 0240 + 0250 + 0251 + 0252; `mvn -o -B -Pdev-build test -pl securedoc-api -am`, below-normal priority): domain 176, application 1052, infrastructure 393 (107 skipped: database tests without a Postgres), API 1266 (168 skipped), 0 failed.

**Maps:** `01-detection/05-redaction.md` (0252 line before 0210), `REGISTER.md` LV-312 (and 0251's entry renumbered LV-311: A's 0250 has LV-310). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
