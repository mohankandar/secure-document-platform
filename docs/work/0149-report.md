# Report 0149: the AI connector can turn the model's thinking off (fixes a 0139 regression)

Date: 2026-11-30
Branch: `feature/0149-reasoning-effort`, from `next` at `80079c53` (round 6)
Outcome: **DONE** (the code). The benchmark follows on the branch with the owner-run v4 set (its own report).

## Plan check (also in QUEUE-B.md)
- The text connector sends `max_tokens` only when it is set, and has no thinking switch. That covers every prompt kind: text, second check, summary and names.
- The vision adapter sends a fixed `max_tokens` and no thinking switch. The warm-up does the same.
- The pool builds one text connector per server.
- Before 0139, the Ollama adapter sent `think: false` by default.

## The value (task step 3, done first)
- **Ollama's documentation** (docs.ollama.com/api/openai-compatibility):
  - `/v1/chat/completions` supports `reasoning_effort`.
  - "Boolean-only models that support enabling thinking map recognized compatibility efforts to `true`, while `"none"` requests `false`."
  - GPT-OSS can't turn thinking off ("none" uses "low").
- **A real request to the local server** (Ollama 0.40.18, `qwen3.5:9b`, `max_tokens` 400, asked for `{"ok": true}`):

| `reasoning_effort` | seconds | thinking | answer tokens | finish | answer |
|---|---|---|---|---|---|
| not sent | 6.8 | 1,559 characters | 387 | stop | `{"ok": true}` |
| `none` | 2.2 | none | 6 | stop | `{"ok": true}` |
| `low` | 6.6 | 1,730 characters | 400 | length | empty (the benchmark's failure) |

So the value is **`none`**.

## What changed
- **`securedoc.ai.reasoning-effort`** (`AiRuntimeProperties`; `SECUREDOC_AI_REASONING_EFFORT`; `lexavault-ai.properties`):
  - Empty by default in `application.yml`; `none` in `application-local.yml`.
  - When set, it is sent as the standard `reasoning_effort` on every AI request: the text connector (also through the pool, to each server's connector), vision (both prompts), and the warm-up.
  - When empty, nothing is sent, so an AI that doesn't think is unchanged.
- **Local runs** use `none` unless the file or the variable says otherwise:
  - `Start-LexaVault-Local.ps1` and `.sh` pass it.
  - The OIDC start script uses the `local` profile.
  - owner-run passes it to the app, sends it on its own vision-scoring calls, and the scorecard's first line names it (shared reader `test-tools/lib/ai-settings.mjs`).
- **A clear sign:** an answer cut short (`finish_reason=length`) logs one line, `AI_ANSWER_CUT_SHORT`.
  - It gives the model, the pages (numbers), whether there was content, the answer cap, the setting, and a hint naming `securedoc.ai.reasoning-effort` and `securedoc.ai.max-output-tokens`.
  - The vision adapter logs the same line. Never page text.
- **README** "AI settings": the setting, what `none` does, that local runs use it, and the larger answer cap for a server that can't turn thinking off.

## Proof
- `OpenAiCompatibleAnalysisAdapterTest` (stub AI server): 5/5. Two are new:
  - the setting is sent when set, and not sent when empty or blank;
  - a stub that "thinks" (empty content, `reasoning` text, `finish_reason=length`) gives `AI_ANSWER_CUT_SHORT` naming both settings, with `reasoningEffort=not set` and `hasContent=false`, and no log line holds the page's text.
- `VisionModelAdapterTest`: 13/13. Two are new: the setting is sent or not; a cut-short vision answer gives the line (page 3, the setting named).
- `AiModelWarmupTest`: 4/4.
- Backend, whole build: `mvn -o -Pdev-build clean verify`: domain 139, application 496, scan bridge 145, infrastructure 275 (2 skipped), API 1117 (8 skipped); 0 failed.
- Product-name guard: clean. `Start-LexaVault-Local.ps1` parses (0 errors); `bash -n Start-LexaVault-Local.sh` ok; `node --check` on owner-run and the settings reader ok.
- No frontend change.

## Maps
- 01-detection/02-ai-reader: settings, the new `reasoning-effort` entry, noted as a 0139 regression.
- 01-detection/04-ocr-vision: the model call.
- REGISTER: new **LV-242**, FIXED (0149), high; counts recounted from the rows (FIXED 39; 242 in all).
- References to the changed files moved. check-refs: 0 broken.

No other product's name or behaviour in code: the setting is the standard OpenAI field; Ollama is named only in the README and the maps, as an example of a server.
