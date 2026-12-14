# Local AI Setup

LexaVault reads every normalized document with its AI before the rule-based checks add their evidence.

## One connector, set at install

Since task 0139 LexaVault talks to its AI server through **one connector**, the OpenAI-compatible chat format
(`{link}/v1/chat/completions`, text and page images). The product names no model. The AI link and the two model
names (text and vision) are set at install in `lexavault-ai.properties` beside the app, or in `SECUREDOC_AI_*`
environment variables. The file's format and every setting are in the repository `README.md`, "AI settings".

If no link or no text model is set, the app still starts, the AI shows as "not configured", and the pages that need
the AI go to a person. A `securedoc.ai.provider` other than the connector (or `heuristic`, for tests and tools) is
refused at start.

## Local development

Put `lexavault-ai.properties` at the repository root (the repository ignores it; never commit it). The local
development models are named only there.

`Start-LexaVault-Local.ps1` and `Start-LexaVault-OIDC.ps1`:

- read the text and vision model names from the file (or from `-AiModel` / `SECUREDOC_AI_MODEL`), and refuse to start
  when no text model is named (use `-AiOff` to start without the AI);
- reuse the local AI server on port 11434 or start it, giving it a context length of 8192 and a keep-alive of 30m
  (`OLLAMA_CONTEXT_LENGTH` / `OLLAMA_KEEP_ALIVE` override these);
- warm the text model before the backend starts (skip with `-SkipAiWarmup` only when testing a cold start);
- pass the file to the app.

The chat format carries neither the context length nor how long a model stays loaded, so they are the AI server's own
settings. A production install sets the same, or its server's equivalent, on its AI server.

The completion log line (`AI_ANALYSIS_COMPLETED`) carries the number of AI calls, prompt and output token counts and
the duration, so speed can be measured without logging document text or sensitive values. See
`../testing/AI_PERFORMANCE_BENCHMARK.md`.

## Failure behavior

If the configured AI server is unavailable or returns an invalid answer, processing fails safely as a technical
dependency failure. The application does not quietly fall back to rule-based detection alone.

## Responsibility split

```text
Native PDF text/geometry or OCR text/geometry
               ↓
AI semantic discovery (primary)
               +
Deterministic recognizers/validators (supporting evidence)
               ↓
Merged findings + confidence
               ↓
Tenant policy: straight-through or focused review
               ↓
Permanent redaction
               ↓
Verification
               ↓
Delivery
```

AI identifies meaning. Native PDF extraction/OCR supplies trusted location. The deterministic redaction engine physically modifies the PDF.

For the server pool, per-tenant profiles, fail-closed routing and credential rules, see `AI_PROVIDER_CONFIGURATION.md`.
