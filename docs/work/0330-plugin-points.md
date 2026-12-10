# 0330: plug-in points for detection (design note, for the design chat's OK)

Asked for by the design chat on 10 Dec at 09:50, following Path Review §7a: "every technology pluggable". This is a design note only; no code changes. For each role it says: the contract, what exists today, what is missing, and the smallest change. B's 0331 builds the **qualification test** that every plug-in candidate must pass. This note defines what that test plugs into.

## One contract shape for every role

Every plug-in, whatever its role, offers the same four things.

1. **Input.** A page, or part of one, as the role needs it.
2. **Output with places and reasons.** Every item carries its page, its place as page fractions (top-left origin), and the reason it gives:
   - for a reader, its words;
   - for an AI, the quoted label or sentence;
   - for a check, the rule's code.

   No output is ever trusted without its place. A plug-in that cannot place what it says can only send to a person.
3. **Health check.** A cheap probe (`HEALTHY`, `UNHEALTHY` or `NOT_CONFIGURED`) shown on the platform page and logged at start. A plug-in that is unhealthy fails closed: its pages go to a person or wait (0270). It never passes unread.
4. **Settings and identity.** One setting chooses the plug-in. Its name, version or model digest is recorded on every decision it took part in (as `aiModels=` and `FindingOrigin` do today), and named on STARTUP_SETTINGS (the owner's standing rule).

**Qualification record.** A plug-in may be chosen only if its name and version appear in the qualification results (0331). An unqualified choice refuses to start, the way an unknown reading engine does today (`ReadingEngine.of`).

## The roles

| Role | Port today | Implementations | Places and reasons in output | Health | Chosen by | Missing (smallest change) |
|---|---|---|---|---|---|---|
| **Reader** (upright words) | `TextExtractionPort` (`OcrPort` below it) | PDF text + Tesseract (`HybridPdfTextExtractionAdapter`, `TesseractOcrAdapter`), docTR via the reading service (`ReadingEngine.PYTHON`) | words with boxes and confidence | OCR probe (`PlatformHealthService.ocrHealth`); the reading service has no item there | `securedoc.reading.engine` (STANDARD/PYTHON) | a health item for the reading service; the engine's model digest on STARTUP_SETTINGS |
| **Turned-line reader** | `TurnedLinesPort` (0328) | `TesseractTurnedLines` | words with boxes | none of its own (Tesseract's) | `securedoc.redaction.turned-line-copies.enabled` | name and version in the settings line once a second reader exists |
| **Clerk's eye** (vision AI) | `VisionModelPort` | `VisionModelAdapter` (profiles: qwen3-vl `box`, gemma `characters`, task 0283b) | kind and box; **no value and no reason** (detection map: "vision items are kind + box only") | the AI item covers the text model's link only | `securedoc.ai.vision.*` and the profile | **value and quoted reason in the answer** (0329 tests this); a vision health probe |
| **Text understanding** (text AI) | `SensitiveContentAnalysisPort` | the OpenAI-compatible adapter, a server pool, tenant routing, resilience, a heuristic fallback, "not configured" | value placed in the page text, with a label (`;label=OWN`) | `aiHealth` | `securedoc.ai.*` | the quoted reason as its own field (today it is a label flag) |
| **Labeller** (cheap first pass) | none (`securedoc.labeller.engine` named on STARTUP_SETTINGS since 0259, with no implementation; 0318's evidence slot is empty) | none | none | none | the setting, always OFF | **a port** `LabellerPort`: words in, (place, kind, probability) out; implementations come later |
| **Layout** | `PageRegionsPort` | `ReadingServicePageRegions` (Docling, 0295) | table cells with header flags, no text | none | `securedoc.detection.context-layer.regions` | a health item; the model's version on the record |
| **Checks** (proof) | `SensitiveDataValidationPort` and the own-label rule, zone check and date role in code | `LocalRuleBasedDetectionAdapter`, `OwnLabelRule`, `MrzZone` | rule code and reason code per value | not needed (code) | the language packs and the kinds list (0317) | nothing to plug in. Checks are ours (principle 1); new kinds arrive as data in the kinds list and the packs |
| **Safety** (burn and final check) | `PdfRedactionPort`, `RedactionVerificationPort`, `FinalPatternCheck` | PDFBox burn, Tesseract text layer | found value, form and place (LV-RED-005) | OCR probe | none | **not pluggable by design** (§7a: never removed). A reader swap here passes the same qualification, and the final check stays a different reader from Find's where possible |

## What exists and works

- Ports for the reader, vision, text AI, layout and the turned-line reader. Each is already a single seam.
- Identity on decisions: `FindingOrigin` models, `aiModels=` in the audit, and STARTUP_SETTINGS for every switch.
- Fail closed when unhealthy: reading outages wait (0270), and an AI that is down sends pages to a person (0139).

## Gaps, in order of what stage 1 and 2 need

1. **Vision output carries no value and no reason.** It is the main gap for "every decision carries its proof", and 0329 measures whether the model can give them.
2. **The labeller has no port.** One small interface, and no implementation until a candidate passes 0331.
3. **The health page misses three plug-ins:** the reading service, vision, and layout. Each needs one item using its existing link, with the same probe pattern as `ocrHealth`.
4. **No qualification lock.** A chosen plug-in is not yet checked against qualified names and versions. The smallest form: a file of qualified plug-ins (name, version or digest, date, the 0331 result's id) shipped in the release. At start, a configured plug-in not in it stops the app (production) or is named `UNQUALIFIED` on STARTUP_SETTINGS (development build).

## Smallest change, as tasks (for ordering by the design chat)

- **(a)** Health items for the reading service, vision and layout. Small; no schema.
- **(b)** A `LabellerPort` interface and the evidence slot wired to it. Small; no implementation yet.
- **(c)** A qualified-plug-ins file and the start check (production refuses, development warns). This needs 0331's result format first.
- **(d)** Vision answer with value and reason, after 0329's result, as a new profile version. The old one is kept for comparison.

None of these changes a detection decision by itself. Each sits behind the existing switches, or is shown only on the platform page.
