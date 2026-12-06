# Our own trained word labeller (task 0226, design)

Status: **design for the design chat's word; no code yet.** Build in round 10.
Asked by: the owner, 5 Dec 08:22 and 08:26–08:28 (`queue\0226-task.md`).
Goal: 0 leaks, 0 over-redaction, and **about 1 case in 100 to Review**.

## 1. In one paragraph

A small model that **we train ourselves** reads every word on a page, with its position, and gives each word one label: "SSN value", "SSN label", "date of birth value", …, or "not sensitive". It becomes the **main reader** in the Find step:
- It works the same way every time, and takes a fraction of a second per page.
- It never sends page text outside the machine.

Everything that keeps us safe today stays:
- the hard checks (Luhn, SSN ranges, MRZ check digits, ABA);
- the own-label rule;
- the final check;
- Review.

The general AI model becomes a **second opinion**. Where the labeller is unsure, or the two readers disagree, a person decides.

## 2. Why this can reach 1 in 100

In the quick check, 8 of 60 cases went to Review (`preview/round9`, 5 Dec 06:44). They go there for three kinds of reason:
- the AI reader proposes a value it cannot tie to a label (`STRONG_SHAPE_NO_LABEL`);
- the rules don't know a label spelling (`LABEL_NOT_RECOGNISED`);
- the final check reads a character unsurely (`CHARACTERS_UNSURE`, `READ_IN_PART`).

The first two are about **which words are the label and which are the value**. Today that is spread over hand-written label lists, layout rules and a general model asked in free text.

A model trained on thousands of labelled pages learns the label spellings, layouts and positions directly. It answers the exact question the own-label rule asks ("is this the value's own label?"), with a measurable certainty. The third reason, unsure characters in the final check, is a reading question: the reading service (0218, 0224) answers that, not the labeller.

## 3. Labels

One label per word, in the BIO style (B = first word, I = following words of the same span), from these classes:

| Class | Covers | Value / label |
|---|---|---|
| `SSN` | SSN | both |
| `ITIN` | ITIN (its own class: the owner's 3 Dec rule, ITIN follows only its own switch) | both |
| `EIN` | EIN | both |
| `DOB` | date of birth | both |
| `CARD` | card number | both |
| `CVV` | CVV | both |
| `PIN` | PIN | both |
| `ROUTING` | bank routing | both |
| `ACCOUNT` | bank account | both |
| `DL` | driver's licence number | both |
| `PASSPORT` | passport number (and its MRZ line) | both |
| `SCORE` | credit score | both |
| `OTHER_ID` | look-alikes that must stay: loan, case, member, policy, servicing and form numbers, and the case's own field values | value only |
| `OTHER_DATE` | dates that are not a birth: issue, expiry, signing, closing | value only |
| `O` | everything else | |

So a page gets tags such as `B-SSN-LABEL I-SSN-LABEL B-SSN-VALUE O O B-OTHER_ID-VALUE`.

**Why `OTHER_ID` and `OTHER_DATE`:** over-redaction comes from look-alikes. Training the model to say "this is a loan number" or "this is an expiry date" teaches it the difference, instead of only "not an SSN".

**Not labelled by this model:**
- names, addresses, phones and emails: rules and the AI stay for these in round 10;
- signatures and face photos: the vision model.

## 4. Base model and licence

The base must be **not Chinese-made**, and commercial use must be allowed.

| Candidate | Maker | Licence | Size | Context | Choice |
|---|---|---|---|---|---|
| **ModernBERT-base** | Answer.AI and LightOn (US / France) | Apache-2.0 | 149 M parameters | 8,192 tokens | **Recommended** |
| DeBERTa-v3-base | Microsoft (US) | MIT | 184 M parameters | 512 tokens | Fallback |
| LayoutLMv3 | Microsoft | CC BY-NC-SA (non-commercial) | | | **Not allowed** |
| LiLT | | | | | **Not allowed** (task) |

**Why ModernBERT:** a whole page fits in one pass (8,192 tokens), so no page is cut into windows that split a label from its value. It is also the faster of the two on CPU. DeBERTa-v3 is the fallback if ModernBERT trains worse on our pages; the code is the same for both.

**Provenance check before use:** the model files are fetched once, pinned by size and SHA-256, and loaded offline, as C did for docTR (0224). The model card and licence file are kept beside the model, with the name of the person who checked them.

## 5. What the model sees (features)

Each word gives the model:
1. **Its text**, as read (PDF text layer or OCR), split into tokens by the base model's tokenizer.
2. **Its box**, as six numbers scaled to 0–1000:
   - left, top, right and bottom;
   - its line's index on the page;
   - its position within the line.

   These are added to the token embeddings by a small layer of our own (2D position embeddings, the idea LayoutLM uses, but trained by us from scratch on top of an Apache/MIT base). This is our code, not LayoutLM's weights.
3. **Its reading confidence**, in buckets: an unsure OCR word should make the model less sure.
4. **The reading order**: words go in line by line, top to bottom and left to right, with a line-break token between lines.

Output: one label per word (from its first token) and **the probability of that label**.

## 6. Training data

### 6.1 Demo data (owner 08:26, accepted)
Real **blank public forms**, filled with **made-up** data:

| Form | Source | Licence | Notes |
|---|---|---|---|
| URLA / Form 1003 | Fannie Mae / Freddie Mac, public download | free to use as a form; check the terms page | the most important loan form |
| Closing Disclosure, Loan Estimate | CFPB, public | US government, public domain | |
| W-2, 1040, 4506-C, 1099 | IRS, public | US government, public domain | |
| SSA-89, SSA-3288 | SSA, public | public domain | SSN and DOB labels |
| Paystubs, bank statements, checks (with MICR) | **generated** in many layouts | ours | no single public blank exists |
| Driver's licences, passports | **generated look-alikes**, never a copy of a real state or national design | ours | MRZ with real check digits (`values.mjs`) |
| Timeshare contracts, deeds, notes | county and public sample forms, and generated ones | check each county's terms; generated ones are ours | |

**How a page is made:**
1. The generator fills a blank with values from a recorded seed (issuable SSNs, valid ABA and Luhn numbers, as `values.mjs` and `v6bgen.py` already make).
2. It records **every word's label and box**: values *and* their labels. Today's generators record the values' boxes only; recording the label words is the main extension.
3. Some pages go through **paper mess**: printed and scanned, or photographed with a phone, by the owner (about 100 pages; see §11). Most go through simulated mess (blur, noise, skew up to 4°, JPEG, fax texture, low contrast), as `v6bgen.py`'s `VARY=on` does.
4. Every page is then **read the way the product reads it** (PDF text, or OCR / the reading service). The labels are moved onto the words *as read*, by box overlap. This matters: the model must learn on OCR's mistakes, not on the clean text.

**Size:** about **6,000 training pages** (about 40 form types × 150 fills), plus **1,000 checking pages** used only to pick when to stop training. That is about 3 million labelled words.

### 6.2 Held out, never trained on
- v6e, and the owner's outside documents.
- The quick check's v6 and v6d pages, and the 14 leak-trap pages.

The training tool hashes every page. It **refuses to train** if a training page's hash or seed matches a held-out page, so a mix-up fails closed.

### 6.3 Customer data
**Never** in our training. Customer pages are used only by the customer's own pilot training (§9), on their servers.

## 7. How it plugs in

```
TEXT  (reading: PDF text, or OCR / the reading service)
  └─ FIND
       1. labeller        → value spans + label spans, each with its probability   (new, main reader)
       2. rule readers    → as today, and they also get the labeller's label spans
       3. AI reader       → second opinion (as today, but no longer the main reader)
       4. merge + own-label rule + hard checks → covered / a person / nothing
  └─ VISION, REDACT, final check, Review   (unchanged)
```

- **Where it runs:** in the Python reading service, beside the reading, as a new endpoint `POST /v1/label`. It takes the page's words and boxes and answers a label and a probability per word (contract version 2, still words in and out, no page text logged).
- **Switch:** an internal, platform-wide setting `securedoc.labeller.engine`, like the reading: `OFF` by default until the owner signs it off; then `ON`.
- **Failing closed:** if the service is down, the page is read exactly as today (rules + AI), logged as `LABELLER_FALLBACK`, and the scorecard counts fallbacks, as B's reading-fallback count does.
- **How a labeller span becomes a finding:**
  - The value span and its label span go through **the own-label rule** and the kind's **hard check**.
    - Own label, valid shape, and probability ≥ the cover line (proposed 0.98): **covered automatically**.
    - Own label and valid shape, but probability below the line: **a person decides**, reason `LABELLER_UNSURE`.
    - The hard check fails (bad Luhn, never-issued SSN in an SSN field): **a person decides**, as today.
  - `OTHER_ID` / `OTHER_DATE` with high probability where a rule or the AI saw a sensitive kind: **a person decides** (`READERS_DISAGREE`). Never dropped silently, never covered silently.
  - A value the AI or the rules found that the labeller called `O` with high probability: **a person decides** (`READERS_DISAGREE`). Once the measured disagreement rate is low, this is what gets Review down to about 1 in 100 without losing the second opinion.
- **Uncertainty to a person:** the probability is stored with the finding (`labeller_probability`, a new column, a schema change for the owner's approval). Review shows "the labeller was unsure" as its own sentence.

## 8. How we prove it

In order; each step must pass before the next:

1. **Per-word scores on the checking pages:** precision and recall per class; recall on every value class ≥ 99.9%.
2. **Replay on the 14 leak traps:** held 14 of 14 with the labeller on.
3. **`--quick` with the labeller on:**
   - 0 leaks and 0 over-redaction, before review and as proposed, on v6d and v6;
   - traps 14 of 14;
   - Review compared with labeller off;
   - 0 `LABELLER_FALLBACK`.
4. **Full benchmark, six sets,** overnight.
5. **v6e and the owner's outside documents:** never trained on. 0 leaks and 0 over-redaction is the owner's sign-off for turning it on.

**Same answer every time:** CPU inference with fixed settings gives identical labels for an identical page; a test checks it. The model file is pinned by SHA-256 and named on the scorecard.

## 9. Pilot: training on the customer's own samples (owner 08:27, accepted)

- **A training tool in the product,** run by the customer's IT on their own servers, where their samples are. **Their documents never leave, and we keep nothing.** The tool writes only a model file on their machine.
- **Labels come from Review:** the customer processes their samples in LexaVault as usual. Each confirmed value, dismissed value and placed box is a word label. Nobody labels by hand beyond normal review.
- **Their sign-off set:** the tool keeps part of the samples aside (proposed 20%, chosen at random and recorded), never trains on them, and reports leaks and over-redaction on them. **0 and 0 is their sign-off** (business checklist 1.3).
- **It starts from our model and fine-tunes it,** so a few hundred pages are enough.
- **Fails closed:** the new model is used only after its sign-off set passes. Otherwise the previous model stays, and the report says why.
- The final check and Review stay on as safety nets, always.

## 10. Time on the owner's machine (16 GB GPU)

Estimates, to be measured on the first run:

| Step | Time | Uses |
|---|---|---|
| Make 7,000 pages, with simulated mess | about 1 h | CPU |
| Read them as the product does (OCR) | about 1–1.5 h | CPU (8 at once) |
| Train ModernBERT-base: 3 passes, mixed precision | about 1.5–2 h | GPU (about 8–10 GB of the 16 GB) |
| Label one page | under 0.1 s on GPU, about 0.3–0.5 s on CPU | |
| Pilot fine-tune, 500 pages | about 10–15 min on GPU, about 2–3 h on CPU | customer's server |

Training runs **overnight or outside the owner's test times** (12:00–13:00, 19:00–20:30), and not beside the AI server's models on the GPU.

## 11. What the owner must install or do

| What | Why | Size | When |
|---|---|---|---|
| `transformers`, `safetensors`, `accelerate` (Hugging Face, Apache-2.0) in the Python service's venv | training and running the model | about 0.5 GB | before the build starts (round 10) |
| `onnxruntime` (Microsoft, MIT) | fast CPU labelling in the product | about 0.1 GB | same |
| The ModernBERT-base model files (fetched once, pinned) | the base | about 0.6 GB | same |
| torch (already approved 08:01) | | already in C's venv | |
| Disk for the training pages and readings | | about 15–20 GB | before page making |
| **Print and scan about 50 pages, and photograph about 50 with a phone** (the print pack, §12) | real paper mess | about 2.5 h of the owner's time | when round 10 asks; the pages come from the generator |
| Check the terms of the URLA and any county forms we use | licence | | before the first page making |

These are new dependencies (`transformers`, `safetensors`, `accelerate`, `onnxruntime`) and a schema change (`labeller_probability`): each needs the owner's yes.
**Owner 08:57: the four dependencies are approved for round 10.** The schema column is still open.

## 12. The print pack (for the owner, when round 10 asks)

About 100 real-paper pages: 50 printed and scanned, 50 printed and photographed with a phone. They teach the model what real paper does to words, which simulated mess can only imitate. The design chat tells the owner when the pack is ready.

### 12.1 What A prepares
- **One PDF to print**, `print-pack-1.pdf`: 100 pages, every value made up, from the generator's recorded seed.
- **Every page carries two marks:**
  - **A page code** in its bottom right corner, e.g. `LVP1-037`, printed small but clearly. After scanning, it ties each picture back to the page's known labels, so nobody has to sort or name anything.
  - **A footer line**, "Test document: made-up data. Not a real person or account.", so a page can never be taken for a real one.
- **The answer key** (each word's label and box) stays on the computer, beside the PDF. It is never printed.

### 12.2 Which pages

| Form | Scan | Photograph | Why |
|---|---|---|---|
| URLA / 1003 (borrower and co-borrower pages) | 8 | 6 | the most common loan document; many labels |
| Closing Disclosure / Loan Estimate | 5 | 4 | dense tables, many numbers that must stay |
| W-2, 1040 first page, 4506-C | 6 | 5 | SSN and EIN side by side (the ITIN/EIN look-alikes) |
| Paystubs | 5 | 6 | small print; often photographed in real life |
| Bank statements and voided checks (MICR line) | 6 | 6 | routing and account; check lines |
| Driver's licence and passport look-alikes (one per page, card size) | 6 | 10 | IDs are usually photographed; MRZ |
| Timeshare contracts, deeds, notes | 6 | 4 | long text, signatures, notary blocks |
| Handwritten fill-ins (printed blank, filled **by hand** with values from a printed sheet) | 8 | 9 | handwriting is the hardest reading |
| **Total** | **50** | **50** | |

### 12.3 How to scan (50 pages)
- Use the office scanner or printer's scan button, saving PDF or PNG.
- Mix the settings on purpose (about a third each):
  - 300 dpi in colour;
  - 300 dpi in black and white;
  - 200 dpi in grayscale.
- A few pages a little crooked (just place them by hand), and a few photocopied first, then scanned.
- One file per page, or one file for all: the page codes sort them.

### 12.4 How to photograph (50 pages)
- Use any phone camera, normal settings, no scanning app (we want the real photo).
- Mix:
  - on a desk and in hand;
  - straight and at an angle (up to about 30°);
  - daylight and lamp light, a few with a shadow across the page;
  - a few pages folded once and unfolded;
  - ID cards at their real size, filling most of the photo.
- Every page needs its page code visible. If a photo cuts off the code, take it again.

### 12.5 Where to put the files
Drop the scans and photos into one folder, `C:\dev\lexavault\test-pdfs\print-pack-1\returned\`, and post "print pack done" to the design chat.

### 12.6 Rules
The pack holds made-up values only.
- It is **never** mixed with real documents.
- It is **never** sent outside the owner's machine.
- It is a **training** set: never used as a held-out or sign-off set.

### 12.7 Time
About 1 hour to print, 30 minutes to scan, 30 minutes to photograph, and 30 minutes for the handwritten fill-ins.

## 13. Build order (round 10, after the word)

1. Generators record label words and boxes; page maker with mess; the print pack (§12); reading as the product does; held-out guard. Tests.
2. The trainer (Python, in `reading-service/labeller/`); training on the owner's machine; per-word scores (§8.1).
3. `POST /v1/label` in the service; the Java seam in FIND behind `securedoc.labeller.engine` (off); fallback and count; the own-label rule's input from labeller spans.
4. Proof §8.2–8.5; the owner's sign-off; then on by default.
5. The pilot training tool (§9).

## 14. Questions for the design chat

1. **Base model:** ModernBERT-base (recommended), with DeBERTa-v3-base as the fallback?
2. **Labels:** the 12 kinds plus `OTHER_ID` / `OTHER_DATE`, value and label (§3)? Names and addresses stay with the rules and the AI in round 10?
3. **Where it sits:** the main reader in FIND, with the AI as the second opinion and disagreement sent to a person (§7)?
4. **New dependencies** for the owner: `transformers`, `safetensors`, `accelerate`, `onnxruntime` (§11).
5. **Schema:** a `labeller_probability` column on findings (§7)?
6. **Cover line:** 0.98 to start, tuned only on the checking pages, never on held-out sets?
