# Owner questions

These are decisions only the owner can make. They came out of the code maps. Each points to the map with the evidence. Nothing has been changed for any of them.

## A. Rules the code breaks today

1. **Models vs "no Chinese models for LexaVault or Vero, not even for demos."** The product's defaults are all Qwen models:
   - Text model `qwen3.5:9b` and vision model `qwen3-vl:8b-instruct` (`application.yml` lines 138 and 149 before task 0139).
   - Local profile `qwen3.5:4b` (`application-local.yml` line 47 before task 0139, `application-local-qwen.yml`).
   - Java fallback `qwen2.5:7b` (`AiRuntimeProperties.java` line 17 before task 0139).
   - Changelog 023 stores `qwen3.5:4b` in a live table.

   Which models replace them? A change of model needs the 24-contract benchmark run again. (Maps 01, 09, 12, 14)

   **Owner answer (29 Nov 19:04):** Qwen on Ollama is used only for local development. Remove all Qwen wording everywhere. LexaVault is independent of any AI model: the customer chooses the AI and provides its link, and the installation configuration connects to it. Other models will be tried locally too.

2. **The 7-day cap is not reached everywhere.** Files can stay longer than 7 days in these cases:
   - Cases waiting in Review or Approval have no delete date. (07)
   - Exports that go straight to IT, wait for a person, or wait on a paused destination or a network problem never start the 7-day clock. Files are also kept while any export job is open. (03, 06)
   - Held intake files for a blocked contract have no expiry. (02)
   - Files with no case record can be kept up to 8,760 h. (09)
   - The retention code clamps hold times to 72–168 h and some text says "3 to 7 days". (06, 07)

   Confirm: is it 7 days with no exceptions, Review and Approval included?

   **Owner answer (29 Nov 19:06):** The 7-day cap is for copies after export. Once a case is exported, the Business Admin's keep time applies to both the original and the redacted copy. The default is 24 hours, and it can never be more than 7 days. A case that is not exported is not under the cap: it stays until the IT Admin deals with it. **Decided 29 Nov 19:18 (option 1, replaces the 27 Nov rule):** an undelivered case is never deleted automatically. It waits for the IT Admin, and the IT e-mails stay as reminders. Task 0115's automatic deletion at 7 days is removed.

3. **Manual "New case" never joins the contract's open case.** This goes against the one-case-per-contract rule. Should it join the open case, or refuse? (02, 04)

   **Owner answer (29 Nov 19:12):** It joins. While a case is open, new documents for the same contract join it as the same version, from any source and including manual New case. Example: a case with 3 documents is in progress and 2 more are scanned an hour later; all 5 are V1. Only once the case has been exported do new documents start a new version, V2.

   **Superseded by the owner decision of 29 Nov 19:17 (also answers Q7, Q9 and Q10):** Every scan or upload is its own case. Cases are independent, and any number may share a contract number or member number. LexaVault never joins, holds or versions cases; the destination decides how to group them. The only rule: an identical document (same whole-file fingerprint) is refused if one was already delivered or is still in progress in the same entity. After a failed, rejected or cancelled case, the same file is accepted again. A refused duplicate is reported as "duplicate, refused" and is not billed. The batch, holding-case and version code from tasks 0104 and 0124 becomes a removal task, done only with the owner's OK.

## B. Public repository

4. Which of these traces may stay in the public repo? Fixing the changelog author needs a planned migration, not an edit. (10, 12, 13b, 14)
   - `author="openai"` on 17 change sets in 9 changelog files.
   - The old product abbreviation in the file name `017-sdv-delivery.xml`.
   - "SecureDoc Platform" as the browser tab title.
   - Outside product names on screens: the Microsoft 365 / Exchange mail option, and PostgreSQL, Tesseract, Ollama and vLLM.
   - Keycloak in the CI and dev scripts.
   - A code comment that names another company (`index.css:108`).
   - `demo-okta` in `install/demo/signin-demo.json`.
   - "Northwind" used as a fake company name in test data.

   **Owner answer (29 Nov 19:29–19:34):**
   - The README rule is approved.
   - The code is written by a person for NexZenAI. All `author="openai"` marks become `nexzenai`, and the files are edited directly, because nothing is in production. The local database's change history needs one owner-run command or a rebuild.
   - Other companies' names, "Northwind" included, are removed.
   - The brand is not decided yet. The visible product name comes from one setting (tab title, e-mails, report, screens). Internal package and module names stay until the brand is final. New files and comments use plain words, not a brand.
   - Outside tools are named only where a customer chooses them in settings; elsewhere generic words are used.
   - No "Co-Authored-By: Claude" or similar attribution lines in commits or PRs, from now on.

   ~~**Owner answer (29 Nov 19:32):** The code is written by Mohan for NEXZENAI. Every author mark becomes one neutral company name, `nexzenai`, instead of `openai`. Remove every mention of another company, the old names "SDV" and "SecureDoc Platform" included. Third-party tools customers choose or install (Microsoft 365, PostgreSQL, Tesseract, Ollama, Keycloak) may keep their names. The fake demo names `demo-okta` and "Northwind" stay.~~
   _Replaced (owner, 20:52): `demo-okta` and "Northwind" are removed from the repo. Outside tool names follow the 19:29–19:34 answer: named only where a customer chooses them in settings, generic words elsewhere. This record kept the line struck through, not deleted, so the change can be traced._

   **Owner answer (29 Nov 20:52), Northwind and demo-okta:** these are for local testing only and must not be anywhere permanent in the code. Remove them from the repo; only local testing brings them in.

## C. Safety

5. **The acceptance test helpers use the protected database by default.** `Common-Config.ps1:81` and `Invoke-TestDbQuery.ps1:46` default to `securedoc-postgres`, and the helpers delete rows. Should the default change to a throwaway container, like `test-tools/compliance-report` already uses? (14)

   **Owner answer (29 Nov 19:10):** Option 1. Default to a throwaway container, and refuse to run against `securedoc-postgres` or the other protected containers, the same way `test-tools/compliance-report` does.

## D. Behaviour to confirm

6. **Waiting after a restart.** If storage refuses right after a restart, documents fail; only an AI outage waits and resumes. Should storage outages wait too? (03)

   **Owner answer (29 Nov 19:19):** Yes. A storage outage waits and resumes, the same as an AI outage.
7. **A contract can stay blocked.** A contract only takes a next batch if its case is Completed. If the case is Failed or Approved, the contract stays blocked. What should a later batch do then? (02)

   **Answered by the owner decision of 29 Nov 19:17 (see Q3):** every arrival is its own case, so this no longer applies. Nothing blocks a contract any more.
8. **Scanner simulator.** The scanner bridge starts in simulator mode by default, and the server accepts simulated scans. Should simulator mode be removed from product builds? (02)

   **Owner answer (29 Nov 19:21):** The bridge mode is `real` by default; simulator mode is used only when someone asks for it. (Corrected 19:21: earlier text said a required setting with no default.) Only the local profile accepts simulated scans; the production, dev and test profiles refuse them. The product build ships no simulator, and its server refuses simulated scans. The local build allows both, because the owner will also test with a real scanner. Every scan is marked real or simulated, and in the local build simulated cases show a visible "Simulated scan" tag.
9. **Re-sent documents.** Re-sending a source revision or document id is refused with 409. The design recommends turning it into a new batch or version instead. (02)

   **Answered by the owner decision of 29 Nov 19:17 (see Q3):** every arrival is its own case, so this no longer applies. A re-send becomes a new case, not a 409 refusal.
10. **"Link as new version" vs "no operator pick" (29 Nov).** Comments still talk about the scan operator's pick. Confirm "Link as new version" stays. (02, 04)

   **Answered by the owner decision of 29 Nov 19:17 (see Q3):** every arrival is its own case, so this no longer applies. "Link as new version" is removed.
11. **Export outcomes.** (06)
    - Refused documents go to "Waiting for you", not Review.
    - When one of several destinations pauses, IT gets only an audit row, no alert.
    - Unknown failures go to the IT queue instead of being stopped.

    Confirm all three.

    **Owner answer (29 Nov 19:22):** Refused documents stay in "Waiting for you". When a destination pauses, IT gets a notification as well as the audit row; this is new. Unknown failures stay in the IT queue.
12. **Undelivered-case e-mails.** They repeat once a day, then every 12 hours near the end. Earlier wording said "day 1 and 24 h before". Which is right? (11)

    **Owner answer (29 Nov 19:25):** Neither; alerts are grouped by problem, not sent per case:
    - One immediate alert per problem, e.g. "Export to Destination A is failing; 12 cases are waiting".
    - One daily summary of everything still stuck (count, oldest, reason), sent only when something is stuck.
    - No "resolved" e-mails.
    - E-mails carry only counts and a link; the Support screen holds the full list.
    - "Stuck case" is an event in the shared notifications design. The customer can change its frequency but cannot turn it off.
13. **Rejected cases in the compliance report.** The report still hides them (`SHOW_REJECTED_ROWS=false`). Show them now that reject exists? (11)

    **Owner answer (29 Nov 19:26):** Yes. Rejected cases show in the compliance report, with the reason.
14. **Who owns routing rules.** Split-by-barcode routing rules sit under a Business Admin path but need an IT Admin permission. Who should own them? (06)

    **Owner answer (29 Nov 19:26):** There are two parts. The IT Admin sets up destinations (connections, e.g. the South Carolina title company, the Georgia title company), and business never touches connection settings. The Business Admin owns routing rules (which barcode goes to which destination), choosing only from active connections IT has set up. Fix: routing rules need a Business Admin permission instead of IT, the picker lists only active connections, and rules that use a switched-off destination are flagged to the Business Admin.

## E. From the independent reviews (29 Nov 20:52)

15. **AI start check (IR-10):** the "local and pinned" check becomes an installation option, off by default. Installation asks for the AI link, usually a load-balancer URL with any number of models behind it, and the IT Admin can change it later. One AI connection serves both text and vision: one link, plus a text model name and a vision model name. A separate vision link is optional.
16. **Resending a case that waits for IT (IR-20):** business comes first. The sender may resend and the resend is processed; it is not refused as a duplicate. The risk of a double delivery is handled in V2.
17. **Keep times (IR-25):** both the original and the redacted copy get the same maximum of 7 days. The business chooses any value up to 7 days and cannot go beyond it.

18. **AI standard (owner 20:57, task after round 5):**
    - One AI connector, speaking the common OpenAI-compatible chat format (text and images). It replaces the Ollama-only code.
    - No model-specific code. Every AI answer is checked against the expected shape, and a bad answer sends the page to a person.
    - A second format only when a real customer needs one; customers would normally put a gateway in front.
    - When a customer connects their AI, installation runs a short accuracy check on test documents before going live.

## F. Deletion clock and alerts (30 Nov 2026)

19. **Deletion clock and alerts, corrections to 0141 (owner 30 Nov 13:27-13:48, 16:58, 17:44; built in task 0154).** Supersedes the 7-day rule for closed cases in Q2/Q17 and the per-problem alert in Q12.
    - Anything waiting for IT is never deleted automatically: undelivered cases (including processing failures), and scans in ATTENTION_REQUIRED that never became a case.
    - Every finished case follows one rule. Finished means delivered, rejected (in Review or Approval), or closed by IT in Support (Resolve without reprocess, Superseded, Duplicate). Each file follows its own Business Admin keep setting (original; redacted copy; default 24 h, at most 7 days), counted from the delivery, rejection or close. A cancelled case is closed like a rejected one (design chat for the owner, task 0154).
    - This changes only the deletion clock: screens, reports and the compliance report keep the real status.
    - IT has no Reject action. "Preserve for investigation" and "Release hold" stay removed.
    - Outages mail IT at once, using the existing events (destination paused or needing IT, all destinations unreachable, storage stopped, source unreachable, repeated failures).
    - The per-problem mail is removed.
    - Individual stuck cases and ATTENTION_REQUIRED scans go only into the daily summary. It is sent to the IT Admins once a day at 8:00 in the entity's time zone (the server's if none is set); the time can be changed in the notification settings. It holds counts, the oldest wait and a link, and no names. It is sent only while something waits, never says "recovered", and can't be switched off.
    - "Waiting for you" (review, approval) is not IT's.
    - The operational report gets a "Waiting for IT" line: undelivered cases and ATTENTION_REQUIRED scans, the count and the oldest wait.
    - **To confirm (design chat 1 Dec, built in 0154):** each Scan Bridge reports its scan count to the backend, which can't call the bridge. It reports at start, on a change and every 15 minutes, at 0 too; the 0 case is task 0154's change, so that 0 doesn't turn into "not known". No report, or one older than an hour, shows "scans not known". Open: a bridge that is uninstalled keeps "scans not known" until the backend restarts. Accept that, or drop the report when its scanner source is disabled?
