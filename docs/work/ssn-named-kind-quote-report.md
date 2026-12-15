# A held SSN-shaped value let go on a checked quote naming a business number (w10)

Order: owner decision 14 Dec 14:30 (relayed by the design chat), after the first quote PoC failed (13:31: the model
said "not an SSN" for 31 of 36 true SSNs, and a quote that only holds the value proves nothing). The new design, its
bar written before the run, and the PoC that passed it (14:39-14:55), then this build.

## PoC (scripted, as it came out)

- Set 1: the 14 Dec SSN/ITIN items held for a person, 36 true + 104 must-not. Set 2 (not looked at before): every
  SSN-shaped item in the fs1w and v6 traces, 139 true + 35 must-not.
- **True SSNs released: 0 of 36 and 0 of 139** (the hard bar). Must-not released: 47 of 104 and 0 of 35 (under the 80%
  help target, which was no requirement). 2.6-2.7 s an item. Counts only; case hashes kept with the script.

## Change

Switch `securedoc.detection.ssn-named-kind-quote.enabled` (default off; STARTUP_SETTINGS `ssnNamedKindQuote=`).

- `SensitiveContentAnalysisPort.AnalysisPolicy.Ask.NAMED_KIND`: each "page" is one held value (first line) and its page.
  The adapter sends one request each, with the PoC's prompt word for word (`named-kind-v1.txt`) and the answer schema
  {what: SSN|OTHER|UNSURE, quote}; the parser gives one finding (the answer as type, the quote as text) or none.
- `SensitiveDataDetectionService.namedKindReleased`, right after the context layer: only SSN/ITIN items held for want of
  their own label (`CONTEXT_DECIDES`: STRONG_SHAPE_NO_LABEL, NO_OWN_LABEL, OTHER_LABEL_CLAIMS) with 9 digits are asked.
- `NamedKindQuote.releases`: let go only when the answer is OTHER and the quote (spaces folded, case ignored) is on the
  page, holds the value's 9 digits, names a business identifier of the language pack (`business-identifier`) and holds
  no SSN or ITIN label phrase (`kind.SSN.words-for`, `kind.ITIN.words-for`) and no tax-ID word (new pack list
  `tax-id-word`). A failure, no answer, or any other answer keeps every hold (a person, as today).
- Logs (design chat 15:23): `SSN_NAMED_KIND_RELEASED` per release with the business-identifier phrase it matched
  (the longest, `LanguagePack.businessIdentifierIn`), the quote's length and its place (page, offset), never the
  quote's words; the quote itself, every digit masked, goes only to the test trace (`DebugTrace` step `ssnNamedKind`,
  test builds only);
  `SSN_NAMED_KIND_ASKED` (counts); `SSN_NAMED_KIND_FAILED` (the failure's type; holds kept).

## Proof

- `SsnNamedKindQuoteTest` (application, 9): the quote check (releases on a statement reference; holds on SSN/UNSURE,
  a quote not on the page, without the value, without a business kind, with a tax-ID or SSN word, empty); the product log names only the
  phrase; the traced quote has no digit; the step lets go only the proven value, never asks a covered value or another hold reason, and
  keeps every hold on a failure, no answer or an SSN answer.
- `NamedKindAnswerTest` (API, 4): the question as sent (page in its tags, a page's own "</PAGE" defused as before, then
  the value), the answer read, an unknown answer or an empty quote gives no finding, the prompt is the PoC's.
  (One expectation of my own was wrong at first: the existing `pageText` turns "</PAGE" into "[/PAGE" and keeps the
  ">"; the test now expects that. The code did not change.)
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=SsnNamedKindQuoteTest,NamedKindAnswerTest,TaskC3DetectionSettingsTest,LanguagePack*Test,*LanguagePack*Test,SensitiveContentResponseParser*Test,*PromptBuilder*Test,*Prompt*Test,OpenAiCompatible*Test,BusinessLabel*Test,Task0295*Test,*ContextLayer*Test" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 31, infrastructure 3, API 21, 0 failures. `TaskC3DetectionSettingsTest` counts 41 settings.
- Known difference from the PoC: the PoC matched the pack's phrases on its own word split; the build uses the pack's
  `words()`. The run on B's set is the proof of the built check.

## C's look (15:05): the quote at this value's place

`releases` checked only that the quote stood somewhere on the page. With the same 9 digits twice on a page (a sentence
and a "Reference No." row), a quote about the row's copy could release the sentence's copy too. Now the quote is found
in the page with any run of spaces matching any other, case ignored, and one place of it must hold this value's span.
`SsnNamedKindQuoteTest` 8 (one more: the sentence's copy holds, the row's copy is released).
Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=SsnNamedKindQuoteTest,NamedKindAnswerTest,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`, 0 failures.

No other product's name or behaviour in code.
