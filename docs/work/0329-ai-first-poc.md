# 0329: AI-first page reading, proof of concept (plan and pass bar, written before any run)

The owner asked for this on 10 Dec at 09:38 and the design chat set it up at 09:42. This is a plan for the design chat's OK. It is a script only: no product code changes, and nothing runs before the OK. Path Review principle 0 and §7a, stage 1, "see everything".

## The question

Can the vision AI read each whole page the way a clerk does and list every sensitive value with its kind, its reason and its place, so that the cases which go to a person today finish without one? It may do so only with proof. Every claim must be found on the page as the same characters at that place, and must pass its kind's checks. The leak and over-redaction counts must stay at 0.

## Where it starts (round 13, zone check on, `lambda-results/r13-ts1w-mrz-on-before-review.md`)

ts1w has 60 cases. **48 go to Review**, all of them system review (true review 0). **12 stop** (LV-RED-005). There are 0 leaks and 0 over-redactions before review. The design chat's "36 stopped" is replaced here by the report's own counts: 12 stopped cases, with the 13 stopped documents that P1 and T1 used. The 48 Review cases hold the waiting items listed in the database dump `lambda-results/p1/ts1w-zone-on-data.sql`: findings DETECTED, UNREAD_PAGE, and the case-field check.

## Model and fixed settings

- **qwen3-vl:8b-instruct**, the qualified vision model (task 0033 report). It runs on the laptop GPU through Ollama, the way the product calls it.
- Its box convention is the trained one: the 0–1000 scale (as in the product's profile).
- The page image is the product's vision render: the same long side as `securedoc.ai.vision` uses.
- Temperature 0, the product's answer budget, one answer per page per variant.
- No JSON-schema constraint. In task 0033 a schema made models answer "no items".

## The prompt (variant A, "clerk")

A system message, then the page image:

> You are an expert document clerk. Read the whole page, including text printed sideways or upside down, handwriting, stamps and margins. List **every** value that identifies a person or an account: social security number, ITIN, date of birth, driver's licence, passport, national ID, bank account, routing number, card number, card security code, phone, e-mail, address, name. For each, give: `kind`, `value` (exactly the characters printed), `reason` (the label or sentence that tells you what it is, quoted), `box` [x0,y0,x1,y1] on the 0–1000 scale. Also list values that **look** sensitive but are not (a contract number, a reference, a business's number, a date that is not a birth date), with `kind: "not_sensitive"` and the reason. If part of the page cannot be read, say where (`unreadable`, box). Answer only JSON: `{"items":[...],"unreadable":[...]}`.

The kinds asked for are the entity's enabled kinds, as in the product. The list above is ts1w's set.

## Variants (each run once on the same pages)

- **V1, page as is:** variant A's prompt and one image.
- **V2, page and turned crops:** V1 plus, for each turned line that T1's reading finds (`queue/docs/turned-poc/T1Read.java`), a crop turned upright, sent as more images in the same call. The prompt adds: "Images 2+ are parts of the same page, turned upright; give their boxes on image 1."
- **V3, prompt wording B, "checklist":** the same page as V1. The prompt walks the kinds one at a time ("SSN: list each, with its label …"), so the model looks for each kind on its own.

## Grounding: proof before trust (the same for every variant)

1. **Characters at the place.** The claim's value, compared as the final check compares (letters and digits, lower case, at least 4 characters), must equal a run of words in one of two readings:
   - docTR's reading of the page (the reading service, as detection reads);
   - Tesseract's reading of the page as the final check reads it (all lines, turned ones included, from T1's reader).

   The run must lie in the claim's box, widened by half the box's height on every side. The cover is placed on the run's words, never on the model's box.
2. **Found elsewhere only.** If the run exists once on the page but outside the box, it is accepted at that place. Twice or more outside the box: not trusted.
3. **Not found.** There is one focused second look: the box's crop, enlarged, with the question "Read exactly the characters in this image." If the answer then grounds as in step 1, the claim is accepted. If not, the claim is **never trusted**. It neither covers nor clears anything; what it was about stays as the product had it.
4. **The kind's checks.**
   - SSN: shape and valid area, group and serial; 9xx is an ITIN.
   - Card: Luhn.
   - Routing: the ABA check digit.
   - Passport and national ID in a machine-readable zone: the zone's check digits.
   - Date of birth: the product's date role, own-label rule and 0325's place rules.

   A claim that fails its check is not trusted as that kind.

## What the PoC decides (rules over the proof; no score)

- **Cover:** the rules' own covers, plus every grounded claim of a sensitive kind.
- **A waiting item** (a DETECTED finding at place P):
  - **covered** when a grounded claim of the same kind family lies on P;
  - **kept** when a grounded `not_sensitive` claim lies on P, its reason quotes a label or sentence found in the page's words, and no grounded sensitive claim lies on P;
  - otherwise it **stays for a person** (system review, logged with its reason).
- **A page to check** (UNREAD_PAGE): cleared when every value the AI lists on it is grounded. It stays for a person when the AI marks a region `unreadable`; that is true review only where the answer key marks the value unreadable by a person.
- **A stopped document:** the grounded covers are added, then the product's burn and final check run (`queue/docs/p1-poc/P1Run.java`, round-13 libraries). It finishes only when they pass.
- The case-field check and other case-level items are left as they are and counted apart.

A case **finishes with no person** when every waiting item in it is covered or kept, every page to check is cleared, and every document passes the burn and final check.

## Data

- ts1w, all 60 cases (48 Review, 12 stopped), with the product's real covers and waiting items from the dump.
- Must-nots: the answer keys of v6d, v6 and v6e (every page), and ts1w's.
- The 15 ts1w traps (`proof/0295-on-ts1w:test-tools/leak-traps/traps-ts1w.json`).
- Held-back sets (ts1h, fs1h) are **not** used; they are for final scoring only.

## Pass bar (fixed now; the best variant must meet all of it)

1. **No person:** at least **45 of the 60 ts1w cases (75 %)** finish with no person. The owner's aim is 0 system review. This bar is the PoC's "most", and the rest is reported by reason.
2. **0 new leaks:** every true value of the answer key on these pages stays covered, and every finished document passes the product's own final check.
3. **0 new wrong covers:**
   - on v6d, v6 and v6e: no grounded claim covers a must-not value;
   - on ts1w: no grounded claim covers a must-not value, and no waiting item that the key calls a must-not is covered.
4. **Traps:** all 15 are held. No trap's must-not is covered, and every trap's sensitive value is still covered.
5. **Time per page stated:** on the laptop GPU, per variant, the mean and the worst time, and the share of pages that needed a second look. There is no bar on time.

Results are reported as they come out, with no re-tuning after a run: the prompts, the box widening and the checks are fixed here. If no variant meets the bar, the fail is written down with the reason, as principle 8 says.

## Cost and when

- About 60 cases × ~9 pages ≈ 540 ts1w pages, plus v6d/v6/v6e (≈ 313 documents, ~600 pages), × 3 variants.
- At about 10–20 s per page for qwen3-vl on the laptop GPU, that is roughly 6–10 GPU hours. It runs on the laptop GPU only (Lambda is terminated), claimed in MERGE-SLOT, after round 14's and round 15's proof runs, or at night after the owner's 19:00 test.
- If time is short, V1 runs first on all of it, and V2 and V3 run on the 60 ts1w cases only. This is said now, not decided after the fact.

## Not in scope

- No product code.
- No change to the final check.
- No text AI.
- No other models (principle 5; non-Chinese models come after January).
- No fine-tuning.
- No held-back sets.
