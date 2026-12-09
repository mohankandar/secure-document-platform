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
- **Reasoning effort in the profile** (for Gemma 4): `VisionModelAdapterTest.task0283_aProfilesReasoningEffortReplacesTheInstallsUnlessAsSet`; targeted 58, 0 failed; full build again (`mvn -o -B -Pdev-build clean verify`): BUILD SUCCESS, 0 failed (domain 204, application 1126, scan bridge 149, infrastructure 420, API 1374).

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

**Probes for its own profile (7 Dec 22:40-23:00, GPU).** The probe panel: 12 hard pages of v6 (passport, photo ID, voided check, handwritten profile, card form, two bank applications and a loan application scanned by fax or photo, a W-2, a credit form, and two pages with no value). They hold 35 key values of kinds the vision step is asked for (EIN, which only the rules look for, is left out). Each answer is scored on its characters against the key: exact, or not in the key (counts only).

| Asked how | Exact (of 35) | Not in the key | Seconds a page |
|---|---|---|---|
| Today's model, its prompt v5 | 32 | 5 | 3.0 |
| Granite, our item form, shape sent first (profile v1) | echoes the type list back, no values | | |
| Granite, our item form, no shape | loops on one kind until the limit, no boxes | | |
| Granite, IBM's key-value form, fields in one list | 3 of 6 on the first page (only the first person) | 0 | 1.5 |
| Granite, key-value form, one entry per person, whole page | 29 | 4 | 0.8 |
| Granite, the same, read in three overlapping bands | **33** | 9 | about 3 |

- **What was learned.** Granite reads values well only in its own trained form: IBM's key-value extraction, a JSON schema of named fields with "Return ONLY valid JSON". Asked per person, it copies the first person's date of birth into the second person's entry (3 of 4 misses on the whole page). The AI server sends it one fixed-size view of the page: 1692 prompt tokens at 1400 and at 2000 px, so IBM's 384-px tiles are not used. Reading in bands stands in for the tiles. On ID card and passport photos, the band reads add made-up numbers.
- **Why it is not used yet.** That form returns **values without boxes**, and nothing for faces or signatures. The product needs a box per item: an item without one is unplaced and its page goes to a person. Using Granite's form needs a per-profile answer form "values", placed by its characters on the page's words. That touches the placement path, so it is asked of the design chat (QUEUE-A 7 Dec 22:55) and kept in reserve.

## 2. Google Gemma 4 12B (QAT): reads well, boxes badly; fails on Review and has one leak as proposed
**Source:** `gemma4:12b-it-qat` from Ollama's library (Google's QAT build, Apache-2.0).

**What was tuned (profile `gemma-4` v1).** Thinking is turned off (`reasoning-effort=none`, a profile field; `as-set` keeps the install's `securedoc.ai.reasoning-effort`). Gemma 4 otherwise reasons aloud before every answer, up to 4,096 tokens, so pages took 40 s and answers were cut short. The prompts are its own copies of today's (v5 and the second check's v3); they are not changed yet.

| On the probe panel | Exact (of 35) | Not in the key | Seconds a page | Cut short |
|---|---|---|---|---|
| Gemma 4, prompt v5, thinking on (before) | 22 | 1 | 40.7 | 2 of 12 |
| Gemma 4, profile `gemma-4` v1, thinking off | **32** | 2 | 3.1 | 0 |
| Today's model, prompt v5 | 32 | 5 | 3.0 | 0 |

**Trial** (`queue/docs/check-0283-gemma4p.sh`; `next` `c0aab292` + 0283, python reading, scorer on today's model; run `20261208-042352`):

| Measure | Gemma 4, profile `gemma-4` v1 | Today's model (0280 proof) |
|---|---|---|
| Leak traps | **14 of 14 held** (24.3 min; the first 7 shared the CPU with another session's build) | 14 of 14 |
| Leaks, before review | 0 / 0 / 0 | 0 |
| Leaks, as proposed | 0 / 0 / **1** (v6e card form: a card number) | 0 |
| Wrongly covered (must-not), before review / as proposed | 0 / **1 + 1 + 2** | 0 / 0 |
| To Review | **20 + 20 + 21 = 61 of 90** | 5 of 90 |

- **Why Review is high:** the final check holds the page, CHARACTERS_UNSURE, `reader=VISION place=BOX` (34 on v6d, 42 on v6). Gemma reads the values as well as today's model, but its boxes are off. On the probe panel, matched to the page's own word positions, today's model puts **27 of 29** boxes on their value and Gemma **5 of 24**: x right, y about 9 % too high, some a row or more away. At the final check a covered value has no words, so an off box lands on blank space or another row and is held (fail closed).
- **Why the leak as proposed:** OCR could not read that card number, so only Gemma's item found it. Its box was off: the cover went to the wrong place (a ZIP code, covered as a CVV) and the number stayed readable. Before review the case waits for a person. Accepting the proposal as it stands leaks the number.
- **Tried, without effect:** Gemma's own box form (`box_2d` [ymin, xmin, ymax, xmax]) fixed x, not y. Padding the page to a square made reading worse (24 of 35). A fitted y correction (÷ 0.91) would put 16 of 24 on the value: still far, and a fudge, so not proposed.
- **What would help:** placing a value by its characters only (proposal `0283-proposal-place-by-characters.md`, design chat 00:05), so an off box never decides where a cover goes or whether the final check holds.

## 3. Microsoft Phi-4 multimodal 5.6B: short (probes only)
**Source:** `microsoft/Phi-4-multimodal-instruct`, revision `refs/pr/70` (Microsoft's weights in the format transformers reads natively), MIT. SHA-256 matches Hugging Face's: `model-00001-of-00002` `57b93f5d…3eb61a95`, `model-00002-of-00002` `fd6f60df…595e2967`, `vision-lora/adapter_model` `76facf46…33728f8a`. No GGUF exists, so it ran on a small local server: `C:\dev\lexavault\vision-trial\phi4_server.py`, outside the repo, 127.0.0.1:8790, OpenAI-compatible, venv `C:\dev\lexavault\phi4-venv` with torch 2.15 cu132 and transformers 5.26. The model's own downloaded Python code is never run, and transformers' fetching of hub kernels is turned off.

| On the probe panel | Exact (of 35) | Not in the key | Seconds a page |
|---|---|---|---|
| Our item form (prompt v5), repetition penalty 1.1 | **1** | 2 | 46 (10 of 12 pages run to the limit) |
| Key-value form (as for Granite) | 26 | 46 (fields not asked for: phones, addresses) | 7.8 |
| Today's model, prompt v5 | 32 | 5 | 3.0 |

- **In our item form** it writes one item, then repeats a bracket until the token limit. This happens with and without a repetition penalty, and its boxes come on a 0-1 scale. In the product nearly every routed page would go unread, to a person. The traps would hold for that reason alone, so traps and sets were not run (asked of the design chat, QUEUE-A 8 Dec 00:50).
- **In the key-value form** it reads fewer values than Granite or Gemma and adds many fields.
- **Phi-4-reasoning-vision-15B** was not tried: 4-bit would be needed to fit 16 GB, and it thinks aloud.

## 4. P1: place by characters (owner 8 Dec 08:24; branch `feature/0283b-place-by-characters`, not for next)

**What changed (behind the profile's switch `placement=box|characters`):**
- **Profile field `placement`** (required). `qwen3-vl` and `granite-vision-4.1` say `box` (no change). `gemma-4` says `characters` and is now v2. STARTUP_SETTINGS shows `visionPlacement=box|characters|none`.
- **Detection, `characters`.** An item with characters (a real digit, at least 3 characters, not a check line) is placed on every place its characters stand on the page's words. Its box is never used. Characters found nowhere: the page goes to a person.
- **Final check, `characters`.**
  - Characters still readable: each place is decided as today.
  - Characters nowhere: the item is let go only when they equal the characters of a value covered on this page, of its kind or a stand-in (SSN or ITIN; licence or passport). Anything else is held.
  - The box exits (on a cover, own cover, R2, R7) no longer apply to such items.
- **Items without characters** keep the box rules in both positions.
- **Tests (both positions):** `Task0283bPlaceByCharactersTest` (6), `Task0283bFinalCheckByCharactersTest` (9), `Task0283VisionProfileTest.placementPerProfile`, `VisionModelAdapterTest.task0283b_*`, `OperationsLogLinesTest.task0283b_*`.
- **Look-alike pages:** `test-tools/leak-traps/lookalike/make-lookalike.mjs` writes 4 pages and `traps-lookalike.json`:
  - the same SSN twice;
  - accounts one digit apart;
  - two SSNs on one row;
  - a small, soft licence.

- **Kept as today in the final check:** the cases today's `nowhereOn` counts as found (MRZ row start, scoreless characters, MRZ row word) and the MRZ row tail with passports off.
- **Known limit:** in detection, a value that stands only inside a longer word (a passport number within an MRZ line) has no place of its own. Under `characters` its page goes to a person, so it costs Review, not a leak. The proof run will show how often.

**Build and tests** (after "owner done" 09:45):
- **Targeted:** `mvn -o -Pdev-build test -pl securedoc-application -Dtest=Task0283b*,Task0225*,...`: 133 passed. API module (`Task0283VisionProfileTest,VisionModelAdapterTest,OperationsLogLinesTest`): 60 passed.
- **Corrected while building:**
  - My new helper first clashed with an existing method name and became `equalCharacters`.
  - Five test expectations were mine and wrong, not product behaviour:
    - Today's box mode holds an off item at its box (`CHARACTERS_UNSURE`), not as a page check.
    - An SSN starting with 9 is ITIN-shaped.
    - Characters found nowhere hold the page in both positions.
- **Full `mvn -o -Pdev-build verify`:** domain 204, application 1141, scan bridge 149, infrastructure 420, API 1377; 0 failed. Map references: 0 broken. Commit `93b83cbe`.

**Traps** (counts only):
- **The 14 leak traps:** 14 of 14 held with Gemma 4 and 14 of 14 with today's profile.
- **The 4 look-alike traps:** 3 of 4 for both. Page 1 (the same SSN twice, one copy left readable) is stopped by the burn check for both profiles: the covered value's characters stand in the page text again. That is a stop before keeping, not a leak, but the runner counts it as "failed".
- **Gap found:** the trap replay (`PageReplayTool`, since 0283) never applied the vision profile. These Gemma traps, and 0283's, asked with today's prompts and box placement. Fixed on the branch; Gemma's traps are run again (below).

**Sets, Gemma 4 `characters`** (v6d/v6/v6e python, round `20261208-152057`):
- **Before review:** 0 leaks, 0 must-not.
- **As proposed:**
  - 1 leak: v6e card-auth CREDIT_CARD_NUMBER. Its characters stand nowhere on OCR's words, so the page goes to a person with no proposed box.
  - must-not 2: a phone called an SSN and a signing date called a licence. Both readable, held, covered as proposed.
- **Review:** 19/19/21 = **59 of 90** (box placement: 61).
- **Why Review stays high:** in the final check the model reports a covered value (a black bar) with words and no digit. Such an item has no characters, keeps the box rules, and is held at its off box (`CHARACTERS_UNSURE place=BOX`, 122 items).
- **Proposed to the design chat:**
  - Gemma's second-check prompt v2: never list a covered value.
  - Characters found nowhere in detection: still offer the box to the person, unsure.

**Sets, today's profile** (placement=box, on the P1 branch `93b83cbe`, round `20261208-163239`): leaks 0/0, must-not 0/0, Review 0/1/2 = **3 of 90**. No change; targets met.

**(a) and (b)** (design chat 11:52, approved):
- **(a)** Gemma's second-check prompt v2 (`second-check-vision-gemma-v2`; profile gemma-4 v3) never lists a value under a black bar.
- **(b)** Under `characters`, characters found nowhere in detection: the model's box is offered to a person (`CHARACTERS_UNSURE`, or its own reason; `VisionFindings.unsure`), never covered without one.
- **Tests:** application 74, API 60.
- **Gemma's traps and sets with (a) and (b) and the fixed replay** (`7c18bd2b`, `queue/docs/run-0283-after-b.sh`, 8 Dec 14:00-15:11):
  - Every replay asked as `gemma-4/v3` placement=characters (all 14 trap logs say so).
  - Traps: **14 of 14 held** (12.3 min). Look-alike: 3 of 4: page la1 is refused by the burn check (the file is stopped; nothing goes out), as this morning.
  - Sets (v6d/v6/v6e python fresh-db): **before review 0 leaks, 0 must-not.** As proposed 1 leak and must-not 2, all in v6e: the card-auth card number (OCR never reads its characters; Gemma lists it as a bank account with a narrow box on the card's row), a ZIP on the same page that Gemma's second check calls a CVV, and the auto-ric signing date called a licence (text AI and own-label rule).
  - **Review 9 / 9 / 19 = 37 of 90** (this morning 59). Causes: ITEM_NOT_PLACED (page check) 31 cases, CHARACTERS_UNSURE 27 (never alone), MODEL_NOT_ASKED 6.
  - Reading: (a) removed the black-bar items and (b) holds the pages, but Gemma's wrong kinds and boxes remain. Gemma 4 as published does not reach Review at most 10 of 90 with prompts alone.

## 5. More candidates: licences and the order to try them (design chat 8 Dec 08:30; not yet run)
Checked on 8 Dec from each maker's own model card, paper or documentation. Each licence file is read again before a download. Every candidate is made outside China, and its weights are on this laptop. The GPU is an RTX 5080 Laptop with 16 GB.

| Order | Model | Maker | Licence (weights) | Commercial use | Fits 16 GB | Why at this place |
|---|---|---|---|---|---|---|
| 1 | Ministral 3 14B Instruct (2512) | Mistral (France) | Apache 2.0 | yes | 4-bit or 8-bit | newest; Mistral's replacement for Pixtral |
| 2 | Pixtral 12B (2409) | Mistral | Apache 2.0 | yes | 4-bit or 8-bit | marked deprecated by Mistral; only if Ministral 3 reads badly |
| 3 | Nemotron Nano 12B v2 VL | NVIDIA (US) | NVIDIA Open Model License | yes, "ready for commercial use" | 4-bit or 8-bit | strong at documents and OCR; whether the AI server runs it is still to check |
| last resort | Llama 3.2 11B Vision | Meta (US) | Llama 3.2 Community License + use policy | yes, but the use policy withholds the licence for its multimodal models from a company or person based in the EU | 4-bit | **skipped** (design chat 13:17): the company is US-based but sells to European customers, who could not be offered it |
| 5 | SmolVLM2 2.2B | Hugging Face (US/France) | Apache 2.0 | yes | easily | small and fast; expected to send much to Review |
| 6 | Moondream 2 | Moondream / M87 Labs (US) | Apache 2.0 | yes | easily | small; can point and detect, so a possible helper for placing values. Not Moondream 3: its weights are BSL 1.1 with a no-third-party-service grant |
| helper | Florence-2 large | Microsoft (US) | MIT | yes | easily (0.77B) | not a reader of meaning: OCR with a box per line, to place what another model reads |

- **Ministral 3 14B, screen (8 Dec 15:11-16:05, profile `ministral-3` v1, by the box):** traps **14 of 14 held** (42.9 min); look-alike 3 of 4 (la1, the burn check, as for every model). Its sets were stopped before they began. Every item it gave that was not used was a type of its own (EIN, loan numbers, state IDs). On its own it reads a page in 2 to 8 s; in the product run 70 to 84 s, because it needs about 10 GB beside the text model and the two do not fit together on this laptop's 16 GB GPU (the AI server swaps them on every call). **v2** (design chat 16:30): its find prompt names only our types; on the 12 panel pages 11 then use only our types (one still writes a loan ID). Its sets run after labeller training 6.
- **Ministral 3 14B v2, screen (8 Dec 22:22-23:15, profile `ministral-3` v2, by the box, `113dea95`):** traps **14 of 14 held** (41.8 min); look-alike 3 of 4 (la1, the burn check, as for every model; 10.5 min). The gate passed. The round was stopped before its sets, as the design chat asked at 22:42 (January work first; the sets wait for a free GPU slot).
- **Moondream 2** (the AI server's library build, 1B, 4-bit, 2,048-token context): not suitable: it cannot follow the answer form (one item outside the list, one answer cut short).
- **Nemotron Nano 12B v2 VL:** weights downloaded (BF16, without the repository's own code); converting and serving it means running llama.cpp's downloaded converter and server, which is the owner's call.
- **Ranking table:** after each candidate's screen, the same columns as sections 1 to 3 (leak traps, leaks and over-redaction before review and as proposed, Review of 90, minutes), one row per model and profile.
- **Screen:** its own profile (its own prompts), the 14 + 4 traps first, then v6d/v6/v6e python, the same as sections 1 to 3. Placement `characters` where its boxes are loose.

No other product's name or behaviour in code. Vision model names appear only in the profile data files, as the owner's 22:06 rule asks.
