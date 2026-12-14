# Requirement 5 — Local AI Performance Benchmark Protocol

Use this protocol before changing the V1 acceptance model. Speed is not accepted at the cost of detection quality.

## Reference and alternative benchmark models

Since task 0139 the product names no model: the models compared are the ones named in `lexavault-ai.properties` (README.md, "AI settings"), and a comparison changes only that file (or `-AiModel`). Requirement 5's original comparison (two local models on a ~6 GB laptop GPU) is kept in the git history of this file. No model is ever a silent fallback.

## Representative corpus

Use at minimum:

1. one approximately 5-page mortgage/real-estate PDF;
2. one approximately 10-page mortgage/real-estate PDF;
3. the existing larger regression package when practical;
4. at least one scanned/mixed PDF if OCR performance is being compared end-to-end.

Keep the exact same documents and tenant redaction policy across comparisons.

## Capture the machine profile

Before comparing runs, record the local hardware, AI server and model profile:

```powershell
.\scripts\Capture-LexaVault-AiEnvironment.ps1
```

This makes results interpretable when the same candidate is tested on another customer/server profile.

## Warm benchmark procedure

1. Build the accepted/candidate workspace.
2. Start with `Start-LexaVault-Local.ps1`; the launcher warms the text model named in `lexavault-ai.properties` unless `-SkipAiWarmup` is supplied. Use `-AiModel` only for a deliberate one-run override.
3. Confirm the configured model/profile in startup and `AI_ANALYSIS_STARTED` logs.
4. Process each representative package once as warm-up if storage/workflow state requires it.
5. Run at least three measured iterations for each representative document/profile.
6. Capture backend logs containing `PACKAGE_PROCESSING_FINISHED` and `AI_ANALYSIS_COMPLETED`.
7. Run:

```powershell
.\scripts\Summarize-LexaVault-AiBenchmark.ps1 -LogPath .\path\to\backend.log
```

## Metrics to compare

For AI:

- pages;
- batches;
- AI calls;
- calls/page;
- AI duration;
- model load time;
- prompt tokens and prompt-evaluation time;
- output tokens and output-evaluation time;
- output tokens/second;
- retry count.

For the full package:

- extraction/OCR duration;
- AI duration;
- permanent redaction/verification duration;
- total package-processing duration;
- final status / whether focused review was required.

## Quality gate

Do not accept a faster profile/model unless it preserves the required LexaVault behavior on the same corpus:

- expected SSN/DOB/credit-card/credit-score findings are not missed;
- known false-positive precision guardrails remain effective;
- exact matched text still maps to trusted PDF/OCR text;
- no fabricated values are accepted;
- malformed/truncated model output fails safely;
- tenant category policy remains enforced.

Record any finding delta explicitly. A material accuracy regression is a FAIL even if throughput improves.

## Tuning order

Change one dimension at a time where practical:

1. warm/keep-alive;
2. compact structured output / thinking disabled;
3. page batching and parallelism;
4. context/output token budgets;
5. only then evaluate another approved local model.

The application's defaults are in `application.yml` under `securedoc.ai` (page batch size 1, at most 14,000 characters per batch, parallelism 2, output tokens left to the server). The local start script gives the AI server a context length of 8,192 and a 30-minute keep-alive.


## Requirement 5 R2 model-fit decision (historical, before task 0139)

Gemma3:12b remains installed/configurable but was not performant on the benchmark laptop because the quantized model exceeded GPU VRAM and spilled heavily to CPU. The R2 comparison changes only the configured model to `qwen3.5:4b`; batching, structured output, page grounding, context/output budgets, retry, timeout, and parallelism remain unchanged. Acceptance still requires both throughput and finding-quality parity.
