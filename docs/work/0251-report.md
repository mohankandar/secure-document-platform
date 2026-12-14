# Report 0251: "Social Socurity #" before a strong SSN is its label (P-C2)

Date: 2026-12-06
Branch: `feature/0251-ssn-caption-near-miss`, from `4766db21` (B's next tip: 0249 + A's 0240). Worktree `lv-c-base`. Not merged (owner 23:17: nothing into `next` tonight).
Source: A's 03:12 request to C (v6e-05 `04-ts-purchase` p1, live replay 03:11); B's round `093016` (still `STRONG_SHAPE_NO_LABEL`); design chat 6 Dec 05:42: P-C2 yes.

## Cause
- OCR read the row as `Owner <name> Social Socurity # | ###-##-####`: one letter off "Social Security", then the value.
- 0244 part 2 (the generic one-letter-off label) leaves SSN and ITIN to 0236, and 0236's near miss knew only "social security number". So the strong SSN went to a person.

## Change (covers more)
- `OwnLabelRule`: 0236's near miss takes "social security" as well as "social security number" (`SSN_CAPTIONS`), as the end of the words before the value on its row or of the caption above. Everything else as 0236: only a dashed 3-2-4 value with a strong (issuable) SSN shape, never an ITIN (a 9xx value), never a near miss alone (0229).

## Tests
- `Task0251SsnCaptionNearMissTest` (5): v6e-05's row, a letter missing or changed → covered; the caption above → covered; undashed, not issuable, or a 9xx value → as before; "Social Socurity Office" or two letters off → a person, as before; another kind is not touched. **Red on the old code**: 2 failed (`v6e05SocialSocurityBeforeAStrongSsnIsCovered`, `theCaptionAboveCountsToo`), the rest green both ways (the old file put back from git, run, the new one copied back).
- Unchanged and green: `Task0236SsnCaptionNearMissTest` 6, `Task0236LabelFullStopsTest` 3, `OneLetterOffLabel0244Test` 11, `LabelAfterInBrackets0244Test` 5.
- Module run: see the 0252 report (one full module run on the stacked tip).

**Maps:** `01-detection/01-rules.md` (0236 line), `REGISTER.md` LV-311 (renumbered from LV-310 in the 0252 commit: A's 0250 has LV-310). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
