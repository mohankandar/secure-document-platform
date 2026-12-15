# Check 1 §8.3 (a): the business words live in the language pack (design chat 15 Dec 13:50)

## What changed
- `BusinessIdentifierLabels.WORDS` was a regex alternation in code. Its words now live in the language pack as `business-word` (`detection/labels/en.properties`), read through the new `LanguagePack.businessWords()`.
- `BusinessIdentifierLabels` builds the same alternation from the pack (each word quoted), and `ANYWHERE` and `OWNS_NEXT` are unchanged. `licen[cs]e` is written as the two words "licence" and "license".
- `WORDS` was public but used only inside its class, so it is now private.
- The pack's `business-identifier` phrases (another role) and `TAX_ID_WORDS` are untouched. One list for both roles is §8.3 (b), in box 3.
- Map: `01-detection/01-rules.md`, the business-label entry. check-refs: 7558 references, 0 broken.

## Tests
- New `BusinessIdentifierLabelsTest.theWordsFromThePackFindWhatTheCodesListFound`: the old literal list, kept in the test, and the pack's words give the same match spans (`ANYWHERE`) and the same owns-next result on 19 texts. These include "Licence #", "License No.", "Licensee", "Tel.", "accountant's", "Referenced" and "PERMIT NO.".
- Command: `mvn -o -q -Pdev-build test -pl securedoc-application -am -Dmaven.install.skip=true -Dtest='BusinessIdentifierLabelsTest,Task0317LabelTablesTest,Task0313*,SensitiveCandidatePlausibilityPolicyTest,*Business*Test,NamedKindQuote*Test' -Dsurefire.failIfNoSpecifiedTests=false`. Result: 8 classes, 66 tests, 0 failures. The full backend runs in CI.
- Replay (rules reader, all recorded pages, vs next 749a8f2a): 0 changes.

No other product's name or behaviour in code.
