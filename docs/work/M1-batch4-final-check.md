# M1 batch 4: the final-check fixes (merge/m1-final-check)

**What:** the four final-check fixes that were never batched, on next `e3909b03`, each with its switch on by default.

| Fix | Branch | Switch (now default on) |
|---|---|---|
| D-018: a readable zone birth date is held at its row's box, so a yes covers it | `r26/M1-D018-mrz-hold-box` | `securedoc.redaction.mrz-hold-box.enabled` |
| D-020: a field's caption with no value read beside or under it goes to a person | `r26/M1-D020-caption-value-not-read` | `securedoc.detection.caption-value-not-read.enabled` |
| R26-A9: an ID number of an unknown format, read alike by two readers, goes to a person | `r26/R26-A9-unknown-format-ids` | `securedoc.detection.id-two-readers.enabled` |
| R26-A11: the final check lets go a picture birth date under another date's label | `r26/R26-A11-final-check-other-date` | `securedoc.detection.final-check-other-date.enabled` |

**Merges:** one merge commit per fix. The conflicts were all lines that both sides added (settings, setters, start-up line, maps); both sides were kept. After each merge, every line removed against next was checked to be one the branch removes itself or a count/list updated on purpose. One mistake was caught before pushing: the D-020 parameter in `AssistantConfig` lost its own `@Value(` line in the union (the shared line above the conflict belongs to the first side's parameter); the merge commit was amended with it, and the later merges add the line on their own.

**Pins (one commit):** the four defaults are `true`; the three static switches start at their default (`IdTwoReaders`, `OcrSensitiveFieldSafetyPolicy.captionValueNotRead`, `VisionFindings.finalCheckOtherDate`); their tests start off (or on, as before) and reset to the default afterwards; the start-up line test expects them on, its flipped list off; settings count 64. The replay sets all four as the app does: `ReplaySwitches` the three search switches, `PageReplayTool` the final check's zone hold (`REPLAY_MRZ_HOLD_BOX`, the app's default unless set; listed in `KEEPING_SWITCHES_SET`). Maps 01-rules, 04-ocr-vision and 05-redaction say "default on".

**Tests (lv-a66, the app's defaults):**
- `mvn -o -Pdev-build -pl securedoc-api -am install -Dmaven.test.failure.ignore=true`: domain 257, application 1670, infrastructure 744 (0 failures); api 1816 with 2 failures, both the replay's switch guards (`ReplaySwitchesTest`: the three search switches; `PageReplayToolKeepingTest`: the zone hold). Fixed in the pins commit.
- After the fix: `-pl securedoc-api test -Dtest=PageReplayTool*Test,ReplaySwitchesTest,StartupSettingsLineTest,OperationsLogLinesTest`: 44, 0 failures.
- `python docs/architecture/maps/check-refs.py .`: see the commit.

No other product's name or behaviour in code.
