# 0303 design: the trial-mode report (R7, plan §8.2) and the pilot install rehearsal plan (R6)

Design chat 2026-12-09 08:05. Design only: nothing is built or run in this task. Each part ends with questions for the design chat.

## Part 1. The trial-mode report

### 1.1 What it is for

A prospective customer's IT person installs LexaVault on their own machine, drops a few hundred of their own files, and within the hour gets **one report** a business reader understands without us:

- what was found;
- how we know nothing leaked;
- how many cases need a person;
- why each item was covered;
- how fast it ran, on what;
- what that means at their volume.

Nothing leaves their building.

**No new detection.** The report only reads what the product already records.

### 1.2 Where it comes from (reuse)

| Part of the report | Already recorded by | Notes |
|---|---|---|
| Documents in, cases, where each ended | the night kit's buckets (0299), ported into the product | delivered / in Review / stopped (LV code) / refused at intake (LV code) / still working; nothing unaccounted |
| Items found, per kind | `findings` (entity type, outcome) | counts only |
| Items found, **per document type** | **not recorded today**: `documents.document_type` is the file kind (PDF, IMAGE…) | per page type once A's page-type layer (0295) records one; until then the report says "by kind" only (question Q2) |
| Why each item was covered | the redaction record per document (0294): how found, placement, decided by (automatic + rule, or person + held reason) | the detail part lists each item without its value; delivered documents only |
| 0 leaks, proven how | the checks on each delivered file: `DOCUMENT_REDACTION_VERIFIED` (the delivered file is read again and each covered value must be gone), `DOCUMENT_FINAL_CHECK`, `DOCUMENT_SECOND_CHECK`, with their allow-listed counts (0294 already gathers them) | a document that fails a check is never delivered: the report counts those as stopped, with their code |
| True review / system review | `findings.held_reason` (0294): `PAGE_UNREADABLE` and the page check's unread page; everything else is system review | **true review** = a case held only on pages a person must look at because they cannot be read; **system review** = the rest. 0295 may refine the rule; the report takes it from one place (question Q3) |
| Time per 100 documents and pages | first intake to last delivery in the period (database clock); `CASE_FINISHED` stage times | as the morning report |
| Hardware it ran on | **not recorded** (0299 finding F4) | the trial records it once at start (1.4) |
| At their volume | the measured rate × the volume the customer types in | an estimate, said as one, never a promise |

### 1.3 The report (one page summary + detail)

**Page 1: summary**, in plain words, as a business reader sees it. Made-up figures:

> **Your trial: 312 documents in 41 cases, 9 Dec 2026, 10:02 to 10:58.**
>
> - **Found and covered: 1,204 items.** Social Security numbers 212, dates of birth 188, card numbers 96, … (one line per kind; never a value).
> - **Nothing readable was left behind.** Every delivered file was read again after covering, and each covered item was checked to be gone (296 files checked, 0 failed). A second, separate check looked for anything missed (296 files, 0 found). A file that fails a check is never delivered.
> - **Delivered without a person: 35 of 41 cases (85 %).**
> - **Waiting for a person: 6 cases.**
>   - **2 cases are pages no one can read** (a smudge, a faded copy): they would need a person anyway.
>   - **4 cases LexaVault could not decide alone (10 %)**: the reasons are listed on page 3.
> - **Stopped: 0. Refused at intake: 0. Unaccounted: 0.**
> - **Speed:** 100 documents in 18 minutes, on this server (8 processor cores, no graphics card; models: as installed).
> - **At your volume** (you said 20,000 documents a month): about 60 hours of machine time a month on this server, and about 380 cases a month for a person, 130 of them pages no one can read.

**Then the detail:**

- per kind: found, covered automatically, covered by a person, not covered after a person's look;
- the cases waiting for a person, each with its reasons in plain words (the Review reason codes, e.g. "the AI was not sure about a date of birth on page 3");
- stopped and refused, by LV code with the product's own "what to do";
- per delivered document: the 0294 record's items (page, kind, how found, why, decided by), as an appendix or a link to each record;
- how the checks work, in four sentences;
- what was not measured.

Every page carries: **"Contains no values, file names or names read from your documents."**

### 1.4 How the customer gets it

**Recommended: a variant of the existing compliance report.** It is already period-based, Business Admin, PDF with embedded fonts, audited, and per entity. The variant is called "Trial report".

**Steps:**

1. **Trial start (in the install kit).** The one-machine install (0285) and the plain install end with an optional step, "start a trial". It records the start time and a one-line hardware description: processor cores, memory, graphics card yes/no, gathered by the kit's own check. These go in an entity setting, so nothing is guessed later. It also asks for the documents per month, which can be changed on the report screen.
2. **Drop.** The customer drops files into the entity's watched folder, with or without a trigger file (0293).
3. **Report.** Reports › Compliance report › "Trial report" (Business Admin). The period runs from the trial start to now. The screen shows the documents-per-month field and a Download PDF button. The report waits until nothing is still working, or says "N still working" on page 1.

**Alternatives:**

- (b) A script in the install kit that reads the database and writes the PDF. It is quicker to build, but the customer's IT runs it, and it needs database rights a business reader does not have.
- (c) A new screen. Not wanted: the Case File screens are frozen, and Reports already has the place.

### 1.5 What is new code (when built, a later task)

- `TrialReportService` (application): the buckets (0299's rules, ported), counts per kind, true/system review, checks from the audit rows, timing. It reads only.
- `TrialReportPdf` (on the compliance report's PDF builder).
- An endpoint `POST /api/v1/compliance-reports/trial` (COMPLIANCE_REPORT_*, Business Admin), audited `TRIAL_REPORT_CREATED`.
- Entity settings for the trial start, the hardware line and the monthly volume. This may be a schema change (question Q4). The setting could instead live in the install kit's state file and be passed in.
- A Reports button and a dialog.
- Tests: made-up cases for each bucket; the review split; the no-value rule (the same check as 0294's PDF).

### 1.6 Questions (Part 1)

- **Q1. Where.** A variant of the compliance report on Reports (recommended), or (b) a script in the install kit?
- **Q2. Per document type.** Report by kind only until 0295 records a page type (recommended), or let the customer map file-name patterns to types (no: file names never enter a report)?
- **Q3. True review rule.** Every held item on the case is `PAGE_UNREADABLE` or an unread page (recommended), until 0295 defines it?
- **Q4. Trial settings.** Kept in the install kit's state file and sent with the report request (no schema change, recommended), or as entity settings (a schema change)?
- **Q5. Build when.** Plan week 3 says "trial-mode report". Build then (recommended), or earlier?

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
