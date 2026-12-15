# Report: every identity document's page goes to a person (owner 14 Dec 08:51, design chat 09:10)

Branch `fix/id-pages-to-person`, from main `e67ef5f6`.

**Why.** The owner decided that ID card pages go to a person for now. He believed they already did. A's read-only check (QUEUE-A 08:57, `queue/docs/id-page-poc/result.md`) showed they don't: there is no page-level hold since 0163 removed GROUP_INCOMPLETE, and in Lambda round 095529, 80 of 104 ID files were delivered with no person.

**Change.**
- **Switch:** `securedoc.detection.id-pages-to-person.enabled`, `DetectionSettings.ID_PAGES_TO_PERSON`, default **on**, wired in `AssistantConfig` (`withIdPagesToPerson`) and shown on STARTUP_SETTINGS as `idPagesToPerson=`. A service built directly in a test has it off, so existing tests act as before.
- **The hold:** at the end of the text search, each page whose reading shows an identity document's signs gets a page check. It is `UNREAD_PAGE` with detector `id-page-check` and reason `ID_PAGE_TO_PERSON`, and has no place, so the page is never delivered without a person. A page that already has a page check gets no second one.
- **Signs** (`IdPages.signs`):
  1. **A title.** Language pack `card-title`, plus the new `id-page-title` in en, es, pt, de and nl. At most 3 words before it, none of them a digit or another kind's own label. No value, "#", ":" or number word after it. A licence title misread in one word ("DRIBR LICENSE") also counts.
  2. **A machine-readable zone row.**
  3. **Two different ID card field codes.**
- **Guardrail 2:** a licence or passport number typed into an application is no title, because its label carries a value.
- **Logging:** `ID_PAGES_TO_PERSON document= pages= signs=`, with the kinds of sign only, and the trace entry `idPage.held`.
- **For C:** the setting's admin data and audit (design chat 09:10).

**Tests.**
- **`IdPagesTest` (5):** titles in several languages; the misread title; field labels with values, a table header and a number before the title are no title; zone rows; two field codes against one.
- **`IdPagesToPersonDetectionTest` (2):** through the detection service with a stub AI that finds nothing. With the switch on, the licence page and the passport page get the check (reason, detector, no place, DETECTED) and the application page does not. With it off, no ID page check.
- **`TaskC3DetectionSettingsTest`:** 16 settings; `idPagesToPerson=on` by default and `=off` when flipped.

**Bar (design chat 09:10), trace replay of every earlier round on this machine** (`IdPagesReplayTool`, 2472 pages from 18 rounds):
- **ID pages held: 354 of 360.** The 6 not held are all faxed "ID and payment verification" copies (ts1w: rounds 080028 ×1, 095529 ×4, 140901 ×1), listed in `queue/docs/id-page-poc/result.md`.
- **Other pages held: 0 of 2112.**
- **Next part of the bar:** 0 change to leaks or covers on non-ID pages (the hold adds a page check and changes no cover), then 2 runs of the 10 (B).

**Runs.**
- `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-api -am test` (on the final code): domain 238, application 1369, infrastructure 573 (132 skipped), api 1684 (229 skipped), **0 failures, 0 errors**. The skipped tests need a database container this machine does not have running; CI runs them.
- `IdPagesReplayTool` with `ID_REPLAY_DIR`: the bar replay above.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Replays.** The page-replay tool has `REPLAY_ID_PAGES` (`on` by default, as the app; `off` for a run without the hold). Tests: PageReplayToolSettingsTest 2, PageReplayToolKeepingTest 1, IdPagesToPersonDetectionTest 2, all green.

**Map.** `01-detection/03-orchestration.md`, step 6.12.

No other product's name or behaviour in code.
