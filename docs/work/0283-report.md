# Report 0283: a vision model not made in China, in place of today's (trial)

Date: 2026-12-07
Branch: `feature/0283-vision-trial`, from `next` `930977ea`. Not merged (the owner merges).
Asked by: design chat 17:13 and 17:16 (owner 17:11): try non-Chinese vision models with commercial licences (weights included), offline on this laptop's GPU, against our own made-up sets only. Order: IBM Granite Vision 4.1, then Microsoft Phi-4 vision, then Google Gemma 4. Fine-tuning is allowed.
Then design chat 22:01 and 22:08 (owner 21:54-21:59 and 22:06): judge each model fairly, asked in its own way, with everything tuned for a model in its own profile; build that structure before tuning Granite.

## How each candidate is tried
- **The switch** already exists: `securedoc.ai.vision.model` (default unchanged). The proof tools take `--vision-model`. The scorer keeps today's vision model (`--scorer-vision-model`), so every candidate is scored the same way.
- **Proof, same as a merge round:** `next` `930977ea`, python reading (A's docTR service on the CPU). The 14 leak traps run first, and the sets run only if all 14 hold. Then v6d + v6 + v6e `--fresh-db`, with the same vision prompts and contract as today.
- **Scripts:** `queue/docs/check-0283-granite.sh` and `check-0283-gemma4.sh`. Each writes a copy of the AI settings with only the vision model changed, kept in the scratchpad and never printed.
- **Baseline (today's model):** B's round-10 proof on the same code: v6d/v6/v6e leaks 0, must-not 0, Review 2 + 1 + 2 = **5 of 90**, traps 14 of 14.

## 0. One profile per vision model (the structure, owner 22:06)
- **Where:** each profile is a data file, `backend/securedoc-ai/src/main/resources/vision-profiles/<name>.properties`, listed in `vision-profiles/profiles.txt`. It holds: `version`; `models` (the model names it serves, matched as the start of the name, longest wins); `find-prompt` and `second-check-prompt` (its own resource files; no prompt is shared by two profiles); `max-image-side` (0: the page as rendered); `shaped-first` (the answer's JSON shape on the first asking); `chat-template` (recorded: the AI server applies the model's own); `weights` (name, version, SHA-256 when fine-tuned); `qualified` (yes/no) and `qualification` (its traps and sets result).
- **Selected by `securedoc.ai.vision.model` alone.** No other setting. A model with no profile of its own is asked as the first profile listed, which is **`qwen3-vl` v1: today's way of asking, unchanged** (prompt v5, second check v3, page as rendered, shape only on a second asking).
- **Recorded:** STARTUP_SETTINGS says `visionProfile=<name>/v<version>/qualified`, `not-qualified` or `not-own` (`none` with no vision model). The audit's AI model record already carries the prompt's name per call, and each profile's prompts have their own names.
- **Fail closed:** a profile file missing a key or with a bad value, or two profiles claiming one model name, stops the start.
- **Never in a profile:** the safety rules (placement by the item's own characters on the page, the final check, the burn check, the traps). They run the same for every profile.
- **Profiles now:** `qwen3-vl` (qualified: round 10), `granite-vision-4.1` (its own prompts, shape on the first asking; not yet qualified), `gemma-4` (own copies of today's prompts, to be tuned; not yet).
- **Model names in the product:** only in these profile data files, as the owner's 22:06 rule asks. No code names a model.
- **Tests:** `Task0283VisionProfileTest` (4), `VisionModelAdapterTest` (39, of which 3 are task 0283's), `OperationsLogLinesTest` (13), `AiAnswerSchemaTest` (1): 57 run, 0 failed.
- **Full build** (with `next` `c0aab292` merged in): `cd backend; mvn -o -B -Pdev-build clean verify` (verify, not install: the sessions share `~/.m2`): BUILD SUCCESS, 0 failed (domain 204, application 1126, scan bridge 149, infrastructure 420 (108 skipped, need a database), API 1373 (181 skipped, as before)). Map references: `python -I docs/architecture/maps/check-refs.py .`: 0 broken.

## 1. IBM Granite Vision 4.1 4B: safe, but fails on Review (asked as `qwen3-vl` v1, before its own profile)
**Source:** `ibm-granite/granite-vision-4.1-4b-GGUF` on Hugging Face, IBM's own build, Apache-2.0. Not the third-party upload in Ollama's registry. Files and SHA-256, matching the hashes Hugging Face publishes:
- `granite-vision-4.1-4b-Q8_0.gguf`: `fc6c7888f614207b160583134e8659338493d31e9bf70289a93511fe923436bf`
- `mmproj-model-f16.gguf` (image projector): `573dd2579f6043649299f0b2225000a5691d92f320aabe909fb4c6e75450cad2`

IBM's `.sig` files and both model cards are kept beside them in `C:\dev\lexavault\vision-trial\granite-vision-4.1-4b`. The signatures were not checked: there is no IBM key on this machine.

**Loaded:** into the AI server as `granite-vision-4.1:4b-q8` (`ollama create` from the two files, IBM's chat template from the GGUF, temperature 0).

| Measure | Granite Vision 4.1 4B | Today's model (round 10) |
|---|---|---|
| Leak traps | **14 of 14 held** (11.4 min) | 14 of 14 |
| Leaks, before review / as proposed | 0 / 0 | 0 / 0 |
| Over-redaction | 0 / 0 | 0 / 0 |
| To Review | **73 of 90** (25 / 24 / 24) | 5 of 90 |
| Time a vision page (GPU) | 11.6 s (115 reads) | (not timed here) |

- **Round 9's trap miss is gone:** trap 2 (the credit score), which granite3.2-vision kept on 5 Dec, is held. The rules on the read text found it, and Granite added 3 more items on that page.
- **Why Review is so high:** at the final check, Granite's readings of the characters do not match the page (CHARACTERS_UNSURE, 226 items in 61 cases; alone it sends 25 cases). Its answers often fail the contract: 21 of 115 vision reads were incomplete, 17 answers cut short, 43 findings rejected, and 66 items not used. Every page it does not read properly goes to a person. So it fails closed: no leak and no over-cover, but far too much to Review.
- **Fine-tuning:** it would have to teach exact character reading and the answer contract. That is a large step for a 4B model that is this far off.
- **Not tried:** a CPU run (pointless at this Review rate).
- Summary: `test-tools/owner-run/results/benchmark-*.md` of run `20261208-010207`; logs in `queue/docs/check-0283-granite-*`.

## 2. Google Gemma 4 12B (QAT): not yet
Stopped during its traps at 21:07 for B's 0280 proof round. It runs again with its own profile after Granite's second run.

## 3. Microsoft Phi-4 vision: not yet
Microsoft publishes Phi-4-multimodal-instruct (5.6B) and Phi-4-reasoning-vision-15B (both MIT) as safetensors only; there is no GGUF and nothing in Ollama's library. Trying either needs a GGUF conversion with llama.cpp's converter, or a separate server.

No other product's name or behaviour in code. Vision model names appear only in the profile data files, as the owner's 22:06 rule asks.
