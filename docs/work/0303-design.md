# 0303 design: the trial-mode report (R7, plan §8.2) and the pilot install rehearsal plan (R6)

First written 2026-12-09 (`ee9990db`). **Part 1 revised 2026-12-10** for the design chat (07:40: "the customer drops
a few hundred files and gets a report: what was found, 0 leaks, how many pages need a person, every item with its
reason"; design note first, build after the OK). Changes since the first version are marked **(new)**. Part 2 is
unchanged.

## Part 1. The trial-mode report

### 1.1 What it is for

A prospective customer's IT person installs LexaVault on their own machine, drops a few hundred of their own files,
and within the hour gets **one report** that a business reader understands without us:

- what was found;
- how we know nothing leaked;
- **how many pages need a person, and why** (new: counted in pages, not cases);
- every item with its reason;
- how fast it ran, and on what;
- what that means at their volume.

Nothing leaves their building. **No new detection**: the report only reads what the product already records.

### 1.2 Where each part comes from (reuse)

| Part of the report | Already recorded by | Notes |
|---|---|---|
| Documents in, cases, where each ended | the night kit's bucket rules (0299, `test-tools/night-kit/buckets.mjs`), **ported to Java** in the report service | delivered / waiting for a person / stopped (LV code) / refused at intake (LV code) / still working; unaccounted must be 0 |
| Items found, per kind | `findings` (entity type, status) | counts only |
| Per document type | not recorded (`documents.document_type` is the file kind) | by kind only until A's page-type layer (0295) records one (Q2) |
| **Every item with its reason** (new) | delivered documents: the redaction record (`document_redaction_records` and its items, 0294): page, kind, how found, placement, decided by, held reason. Documents waiting for a person: their waiting findings | the reason in the **product's own codes**, the same as Review and the `CASE_FINISHED` line: `CaseFinishedLine.reviewReasons` (FINAL_CHECK:kind, PAGE_CHECK:…, a placement's `person_reason`, VISION_SCORE, LOW_CONFIDENCE, FIELD_CHECK) is made reusable, not copied, and each code gets plain words from one table |
| **Pages that need a person** (new) | the waiting findings of cases in Review: distinct (document, page) | **unreadable pages**: a page whose waiting items are only `UNREAD_PAGE` or `PAGE_CHECK:*` (a person would be needed anyway), and **pages LexaVault could not decide alone**: the rest, by reason code (Q3) |
| 0 leaks, and how we know | per delivered file: `DOCUMENT_REDACTION_VERIFIED` (the delivered file read again, each covered value must be gone), `DOCUMENT_FINAL_CHECK`, `DOCUMENT_SECOND_CHECK` (0294 gathers them) | a file that fails a check is never delivered, so the report counts it as stopped, with its code (LV-RED-005 by name) |
| Time per 100 documents and pages | first intake to last delivery in the period (database clock) | as the morning report |
| Hardware | not recorded (0299 F4) | recorded once at the trial start (1.4) |
| At their volume | the measured rate × the volume the customer types in | an estimate, and said to be one |

### 1.3 The report: a one-page summary, then the detail

**Page 1** (made-up figures):

> **Your trial: 312 documents (1,840 pages) in 41 cases, 9 Dec 2026, 10:02 to 10:58.**
> - **Found and covered: 1,204 items.** Social Security numbers 212, dates of birth 188, card numbers 96, …
>   (one line per kind; never a value).
> - **Nothing readable was left behind.** Every delivered file was read again after covering, and each covered item
>   was checked to be gone (296 files, 0 failed). A separate check looked for anything missed (296 files, 0 found).
>   A file that fails a check is never delivered.
> - **Delivered without a person: 35 of 41 cases.**
> - **Pages that need a person: 14 of 1,840 (0.8 %).**
>   - **5 pages no one can read** (a smudge, a faded copy): these would need a person anyway.
>   - **9 pages LexaVault could not decide alone.** The reasons are on page 3, for example "not sure it is a date of
>     birth" (4) and "the second check found a card number" (2).
> - **Stopped: 0. Refused at intake: 0. Unaccounted: 0.**
> - **Speed:** 100 documents in 18 minutes on this server (8 processor cores, no graphics card).
> - **At your volume** (you said 20,000 documents a month): about 60 hours of machine time and about 900 pages for a
>   person a month (about 320 of them unreadable).

**The detail:**
- per kind: found, covered automatically, covered by a person, kept visible after a person's look;
- **every page that needs a person**: case number, document number in the case, page, kind and reason in plain words
  (no file name, no value);
- stopped and refused, by LV code, with the product's own "what to do";
- per delivered document: each item from its 0294 record (page, kind, how found, why, decided by);
- how the checks work, in four sentences;
- what was not measured.

Every page carries: **"Contains no values, file names or names read from your documents."** Cases and documents are
named by number only (new: 0299's stopped-file list is a test tool, and file names never enter this report).

### 1.4 How the customer gets it

**Recommended: a "Trial report" variant of the compliance report** (Reports, Business Admin). It reuses what that
report already has: period-based, a PDF with embedded fonts, audited, per entity.
1. **Trial start (in the install kit).** The one-machine install (0285) and the plain install end with an optional
   "start a trial" step. It records the start time, a one-line hardware description (cores, memory, graphics card yes
   or no, from the kit's own check) and the monthly volume, in the kit's state file.
2. **Drop.** Into the entity's watched folder, with or without a trigger file (0293).
3. **Report.** Reports › Compliance report › Trial report. The period runs from the trial start (prefilled from the
   kit, editable) to now. The monthly volume and the hardware line are editable fields. Download PDF. If something is
   still working, page 1 says "N still working".

Alternatives:
- (b) a script in the kit: quicker to build, but it needs database rights a business reader doesn't have;
- (c) a new screen: no. Case File is frozen, and Reports already has the place.

### 1.5 What is built (after the OK)

- **`TrialReportService` (application, reads only):**
  - the buckets (0299's rules in Java, with the same made-up test rows as `buckets.test.mjs`);
  - counts per kind;
  - pages needing a person and their reasons (via the shared reason function);
  - the checks from the audit rows;
  - timing.
- **`ReviewReasons`:** `CaseFinishedLine.reviewReasons` moved to a public place, used by both, unchanged in
  behaviour (its tests move with it), plus `ReviewReasonWords` (code to plain words).
- **The PDF:** `TrialReportPdf` on the compliance report's PDF builder, with the same no-value check as 0294's PDF.
- **Endpoint:** `POST /api/v1/compliance-reports/trial` (Business Admin), audited `TRIAL_REPORT_CREATED` (a new
  audit action, no table change).
- **Screen:** a Reports button and dialog (Reports is not one of the frozen Case File screens).
- **Kit:** the trial step in `Install-LexaVaultOneMachine.ps1` and the plain install. B runs `Test-LexaVault-OneMachine`
  in a round's verify, since my session can't start PowerShell.
- **Tests:**
  - made-up cases for each bucket;
  - the page count split (unreadable or not decided);
  - every reason code has words;
  - no value, file name or name in the PDF;
  - a report over a period with something still working.
- **Proof:** a trial on the laptop over 300 mig1 documents (stand-in AI, CPU), where the report's counts must equal
  the night kit's reconcile of the same run (unaccounted 0, doubles 0).

**No schema change** if Q4 is answered as recommended.

### 1.6 Questions (Part 1), each with a recommendation

- **Q1. Where:** the compliance report variant on Reports (**recommended**), or (b) a kit script?
- **Q2. Per document type:** by kind only until 0295 (**recommended**)?
- **Q3. Pages that need a person:** a page counts as "no one can read it" when all its waiting items are an
  unreadable page (`UNREAD_PAGE` / `PAGE_CHECK:*`), and as "not decided alone" otherwise (**recommended**). 0295 may
  refine this later in one place.
- **Q4. Trial settings:** in the kit's state file, passed with the report request (**recommended**, no schema
  change), or entity settings (a schema change)?
- **Q5. Size and order:** about 2 days with the proof. Start right after your OK, behind round 14's merge work
  (**recommended**)?

## Part 2. The pilot install rehearsal plan (R6, plan week 2)

### 2.1 What it proves

That we can install, use, patch, back up and remove LexaVault on a customer-like machine **from the package alone**, following our own docs, with no developer tools and nothing from this repository's working folders. It also gives the time each step takes, for the pilot's install day.

### 2.2 The machine

- **A spare laptop, or a clean Windows virtual machine** (not the development laptop; question Q6).
- Windows 11 or Server 2022, 8 or more cores, 32 GB; no Java, Node or Maven beforehand.
- PostgreSQL 16 installed by hand as the customer would, or in its own container on that machine.
- The login system: the customer's (a test realm on a throwaway login server), never `lexa-keycloak`.
- The AI: the customer's link. For the rehearsal that is the shared AI server over the network, or a CPU-only server on the machine, as measured in 0292.

### 2.3 Steps, each with its proof

| # | Step | Uses | Proven when |
|---|---|---|---|
| 1 | Unpack the release package; check its checksums and licence | `scripts/package/make-package.sh` output, `docs/install/INSTALL.md` | the kit's checks pass; nothing from the repository is used |
| 2 | Database and its two accounts; schema step (owner account) | INSTALL §1-2, `SCHEMA_STEP.md` | schema step log OK; the everyday account cannot change the schema |
| 3 | One-machine install, dry run then `-Apply` (3 API servers, reading service, 2 UI sites, nginx) | 0285 `Install-LexaVaultOneMachine.ps1` | `Test-LexaVaultOneMachine.ps1` all passed (first live run of the kit) |
| 4 | Sign-in with the test realm; first entity; roles | INSTALL §4, `SETUP.md` | each role sees its screens; the wrong realm is refused |
| 5 | Entity watched folder with an XML trigger file mapping | 0274, 0293 | the Test button shows the mapped fields; 10 made-up drops are taken in |
| 6 | **Trial run**: about 300 made-up documents (from `mig1`), real AI | 0299 night kit (`night.mjs` pointed at the installed app, a later option), morning report | unaccounted 0, doubles 0; time per 100 documents measured on this machine |
| 7 | **Rolling patch while drops flow**: replace the jar on each API server in turn | 0284 `Invoke-LexaVaultRollingPatch.ps1` | no case stopped by the patch (this is where 0301, F2, shows up); health check passed after |
| 8 | Backup, then restore on the same machine | `backup-and-restore.md`, 0093 rehearsal | the restored install reconciles the same counts |
| 9 | Removal | 0285 `Remove-LexaVaultOneMachine.ps1` | services and folders gone; database, login system and documents kept unless asked |

### 2.4 Machine time

| Step | Time (estimate) | Heavy? |
|---|---|---|
| 1 to 5 | about 2 h (mostly reading the docs as the customer would) | no |
| 6 | about 1 h on GPU for 300 documents; about 3 h on CPU only (from 0292's 4.6 pages/min with vision off) | yes: GPU slot, or CPU night |
| 7 | 30 min | medium |
| 8 to 9 | 1 h | light |

**In all: one working day, plus one GPU hour.** Every time measured goes into `sizing-guide.md`.

### 2.5 Questions (Part 2)

- **Q6. Which machine:** a spare laptop, or a virtual machine on this laptop (cheaper, but it shares the CPU with A and B)?
- **Q7. Login system:** a throwaway Keycloak test realm in its own container (recommended), never the protected `lexa-keycloak`?
- **Q8. AI:** the shared server over the network (the GPU slot), or CPU only on the machine (slower, but the customer's likely case)?
- **Q9. Slot:** plan week 2 (16 to 22 Dec), after 0301; C posts the slot request when the machine is chosen.
