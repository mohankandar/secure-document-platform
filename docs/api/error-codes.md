# LexaVault error codes: customer guide

**Reviewed by the design chat, 2026-11-21.** The "Support tells the customer" lines were added by task 0082 and wait for review.

Every refusal, stop or warning in LexaVault has a code like `LV-INT-001`: `LV`, then the area (for example `INT` for intake), then a number.
You see the code in the API error body as `code` (next to the older `errorCode`), and on screens as "Title · LV-XXX-NNN"; when you ask IT for help, give them the code and the reference number (correlation id) shown with it.

**How to read each entry.** The heading gives the code and the title people see. **Means** says what happened. **Kind** says what state things are in: Refused (nothing taken in), Warning (taken in, something to know), Waiting (not a failure yet), Stopped (taken in, processing stopped), Export failed, Not allowed (a person or client was refused), Set-up (a setting is wrong) or System (LexaVault or something it depends on). **Who acts** is the person or system that can fix it. **HTTP status** is the status an API call gets ("—" when the code is not an API answer). **Support tells the customer** is what support says to the person who reports the code. **What to do** lists the steps for the person who acts.

The codes are listed by area: INT intake, SCN scanner and Scan Bridge, PRC processing, AI AI model, RED redaction, REV review and approval, DLV export, AUT sign-in and access, LIC licence, CFG settings, SYS system.

## INT: intake

### LV-INT-001 Request couldn't be read

- **Means:** The request body isn't valid JSON or a field has the wrong type.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** LexaVault couldn't read the request your system sent. Please have the team that runs that system correct the format and send it again.

**What to do:**

1. Check that the request body is valid JSON.
2. Check that each field has the type the API expects (text, number, list or object).
3. Fix the request and send it again. Nothing was taken in.

### LV-INT-002 Required header or part missing

- **Means:** A required header (Idempotency-Key, X-Content-SHA256) or the file part is missing or badly formed.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** The upload came without a header or file part that LexaVault needs. Please have the team that runs the source system add it and send the upload again.

**What to do:**

1. Send the Idempotency-Key and X-Content-SHA256 headers with every document upload.
2. Make sure X-Content-SHA256 is the SHA-256 of the file: 64 hexadecimal characters.
3. Send the PDF in the multipart file part, then send the upload again.

### LV-INT-003 Required field missing

- **Means:** A required field (package id, revision, document id, documents) is missing, blank or too long.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** A required field was missing, blank or too long. The message names the field; please have it corrected and the request sent again.

**What to do:**

1. Read the message: it names the field.
2. Fill in the field, and keep it within the allowed length (255 characters for ids and names).
3. Make sure the case lists at least one document, then send it again.

### LV-INT-004 File too large

- **Means:** The file is larger than the limit for this source.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** The file is larger than the limit set for this source. Please send a smaller file or split it, or ask your IT Admin about the limit.

**What to do:**

1. Check the file's size against the limit for this source. Your IT Admin can see it under Integrations.
2. Make the file smaller, or split it into several documents.
3. If documents of this size are normal for you, ask your IT Admin whether the limit can be raised.
4. Send the file again.

### LV-INT-005 Unknown sensitivity level, taken as Standard

- **Means:** The level sent isn't one of Standard, Confidential, Highly Confidential, so the case or document was taken in as Standard.
- **Kind:** Warning
- **Who acts:** Source system
- **HTTP status:** 201
- **Support tells the customer:** The sensitivity level sent wasn't one LexaVault knows, so it was taken in as Standard. If a higher level is needed, please tell the person responsible for the case before it is exported.

**What to do:**

1. Nothing was lost: the case is being processed at Standard.
2. If it needs a higher level, tell the person responsible for the case before it is exported.
3. Change your system to send exactly one of Standard, Confidential or Highly Confidential, spelled and capitalised like that.

### LV-INT-006 File is empty

- **Means:** The file has no content.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** The file that arrived has no content. Please create or export it again and send it once more.

**What to do:**

1. Check that the file has content before you send it.
2. Create or export the file again from where it came from.
3. Send it again.

### LV-INT-007 Not a PDF

- **Means:** The file isn't a PDF. Only PDFs are taken in.
- **Kind:** Refused
- **Who acts:** Source system, person uploading
- **HTTP status:** 400
- **Support tells the customer:** LexaVault takes in PDFs only, and this file isn't one. Please save the document as a PDF and send or upload it again.

**What to do:**

1. Save or convert the document as a PDF.
2. If you upload in the browser, choose the PDF file, not another kind of file.
3. If the file already is a PDF, it may be damaged: save it again as a PDF.
4. Send or upload it again.

### LV-INT-008 PDF can't be opened

- **Means:** The PDF is damaged and can't be read.
- **Kind:** Refused
- **Who acts:** Source system, IT Admin
- **HTTP status:** 400
- **Support tells the customer:** The PDF couldn't be opened because it is damaged. Please check that it opens in a normal PDF reader.

**What to do:**

1. If it is damaged, create it again from the original document.
2. Check that it opens in a normal PDF reader, then send it again.

### LV-INT-009 Too many pages

- **Means:** The PDF has more pages than the limit for this source.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** The PDF has more pages than the limit set for this source. Please split it into smaller documents, or ask your IT Admin about the limit.

**What to do:**

1. Check the page count against the limit for this source. Your IT Admin can see it under Integrations.
2. Split the PDF into smaller documents and list each one in the case.
3. If documents of this size are normal for you, ask your IT Admin whether the limit can be raised, then send again.

### LV-INT-010 Too many documents

- **Means:** The case lists more documents than the limit for this source.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** The case lists more documents than the limit set for this source. Please split it into several cases, or ask your IT Admin about the limit.

**What to do:**

1. Check the number of documents against the limit for this source. Your IT Admin can see it under Integrations.
2. Send fewer documents per case, for example by splitting the case into several cases.
3. If cases of this size are normal for you, ask your IT Admin whether the limit can be raised, then send again.

### LV-INT-011 Checksum doesn't match the manifest

- **Means:** The checksum sent with the file differs from the one in the case's manifest.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 409
- **Support tells the customer:** The checksum sent with the file isn't the one listed for it in the case. Please have the team that runs the source system check it and send the document again.

**What to do:**

1. Work out the SHA-256 of the exact file you upload.
2. Make sure the same value is in the case's manifest and in the X-Content-SHA256 header.
3. If the file changed after you created the case, send the case again as a new revision.

### LV-INT-012 File changed on the way

- **Means:** The file received doesn't match its checksum; it was damaged in transfer. Send it again.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 409
- **Support tells the customer:** The file received doesn't match its checksum, so it changed on the way. Please send the same file again; if it repeats, ask your IT team to check the network.

**What to do:**

1. Send the same file again with the same headers.
2. Make sure the checksum is worked out over the exact bytes you send.
3. If it keeps happening, check the network between your system and LexaVault (for example a proxy that changes uploads).

### LV-INT-013 Required case field missing

- **Means:** A required or Primary case field (for example the loan number) is missing.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** A case field that is required is missing. The message names it; please send the case again with that field filled in.

**What to do:**

1. Read the message: it names the case field.
2. Send the case again with that field filled in.
3. If you don't know which case fields are required, ask your Business Admin (Case fields).

### LV-INT-014 Unknown case field

- **Means:** A case field was sent that isn't set up for this entity.
- **Kind:** Refused
- **Who acts:** Source system, Business Admin
- **HTTP status:** 400
- **Support tells the customer:** A case field was sent that isn't set up for this entity. Either the source system corrects the field, or your Business Admin adds it.

**What to do:**

1. Compare the field's name with the case fields set up for this entity.
2. Source system: if the name is wrong, correct it or stop sending the field.
3. Business Admin: if the field should exist, add it under Case fields.
4. Send the case again.

### LV-INT-015 Case field value not valid

- **Means:** A case field value breaks its rule (length, pattern, allowed values).
- **Kind:** Refused
- **Who acts:** Source system, person
- **HTTP status:** 400
- **Support tells the customer:** The value of a case field breaks the rule set for it. The message names the field and the rule; please correct the value and send or save the case again.

**What to do:**

1. Read the message: it names the field and the rule.
2. Correct the value so it fits the rule.
3. Send or save the case again.
4. If the rule itself is wrong, ask your Business Admin to change it under Case fields.

### LV-INT-016 Case fields conflict with an existing case

- **Means:** The case fields match an existing case but disagree with it.
- **Kind:** Refused
- **Who acts:** Source system, Business Admin
- **HTTP status:** 400
- **Support tells the customer:** The case fields sent match an existing case but don't agree with it. Please compare the two and correct the one that is wrong.

**What to do:**

1. Compare the case fields you sent with the existing case that has the same Primary field.
2. Source system: if your values are wrong, correct them and send again.
3. Business Admin: if the existing case's values are wrong, check them with the team that owns the case.

### LV-INT-017 Already received

- **Means:** The same content was already taken in; nothing new was created.
- **Kind:** Refused
- **Who acts:** Nobody
- **HTTP status:** 400
- **Support tells the customer:** LexaVault already has this content, so nothing new was created. No action is needed unless you meant to send something new.

**What to do:**

1. Nothing to do: the content is already in LexaVault.
2. Find the earlier case if you need to follow it.
3. If you meant to send new content, send it as a new revision or a new case.

### LV-INT-018 Same revision sent with different content

- **Means:** This package and revision were sent before with a different manifest or fields. Send a new revision.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 409
- **Support tells the customer:** This revision was sent before with different content. Please send the changed content as a new revision.

**What to do:**

1. If the content changed, send it again with a new revision number.
2. If you meant to repeat the same request, send exactly the same manifest, fields and sensitivity level as before.

### LV-INT-019 Document id reused with different content

- **Means:** This document was already received with different content.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 409
- **Support tells the customer:** This document id was already used for different content. Please have the source system use its own id for each document, or send the change as a new revision.

**What to do:**

1. Give every different document its own document id.
2. To replace a document that was already received, send the case again as a new revision.
3. To repeat an upload, send exactly the same file as before.

### LV-INT-020 Document not in the manifest

- **Means:** The document isn't listed in the case's manifest, or is listed twice.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** The document isn't in the case's list, or is in it twice. Please have the source system correct the list and send the case as a new revision.

**What to do:**

1. Upload only documents that the case's manifest lists.
2. Check that each document id appears only once in the manifest.
3. If the manifest was wrong, send the case again as a new revision with the right list.

### LV-INT-021 Idempotency key already used

- **Means:** The key was already used for another document.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 409
- **Support tells the customer:** The source system used the same idempotency key for two different documents. Please have it use a new key for each document and send the upload again.

**What to do:**

1. Use a new, unique Idempotency-Key for each document.
2. Reuse a key only when you repeat the upload of the same document.
3. Send the upload again.

### LV-INT-022 Intake already complete

- **Means:** All documents for this case were already received.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 409
- **Support tells the customer:** All documents of this case were already received, so it can't take more. New or changed documents need a new revision.

**What to do:**

1. Nothing more is needed for this case: it is already being processed.
2. Read the case's status through the API to follow it.
3. If you have new or changed documents, send them as a new revision.

### LV-INT-023 Intake expired

- **Means:** Not all documents arrived before the deadline. Send the case again with retry.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 410
- **Support tells the customer:** Not all documents of the case arrived before the deadline. Please have the case sent again with retry switched on.

**What to do:**

1. Send the case again with the same package id and revision, and with retry switched on.
2. Upload every document before the new deadline.
3. If the content changed, use a new revision instead.

### LV-INT-024 Nothing to retry

- **Means:** A retry was asked for, but there is no earlier attempt.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 409
- **Support tells the customer:** A retry was asked for, but there is no earlier attempt to retry. Please check the package id and revision, or send the case without retry.

**What to do:**

1. Check that the package id and revision are the same as in the earlier attempt.
2. If this is the first time you send the case, send it without retry.

### LV-INT-025 Case not found

- **Means:** No case with this id exists in this entity.
- **Kind:** Refused
- **Who acts:** Source system, person
- **HTTP status:** 404
- **Support tells the customer:** There is no case with this id in the entity you are working in. Please check the id and the entity; if the case should exist, send us the reference number.

**What to do:**

1. Check the case id.
2. Check that you are working in the right entity.
3. If the case should exist, give IT the reference number shown.

### LV-INT-026 Case can't take documents now

- **Means:** The case was already submitted, or has no documents to submit.
- **Kind:** Refused
- **Who acts:** Person
- **HTTP status:** 409
- **Support tells the customer:** The case can't take documents: it was already submitted, or it has none to submit. Please open the case to see which, or start a new case for more documents.

**What to do:**

1. If the case was already submitted, you don't need to do anything more: open it to follow its progress.
2. If it has no documents, add at least one PDF, then submit.
3. To add documents to a case that was already submitted, create a new case.

### LV-INT-027 Busy, try again later

- **Means:** LexaVault is full for now; nothing was lost. Send again after the time given.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 429
- **Support tells the customer:** LexaVault couldn't take this in because it was full at that moment; nothing was lost. The source system can send the same request again after the time given in the answer.

**What to do:**

1. Wait for the time given in the answer (Retry-After).
2. Send the same request again, with the same Idempotency-Key. Nothing was lost.
3. If it happens often, tell your IT Admin.

### LV-INT-028 Too many pages in one file

- **Means:** A PDF in a case can have up to 500 pages. Nothing was taken in from this file.
- **Kind:** Refused
- **Who acts:** Person, source system
- **HTTP status:** 400
- **Support tells the customer:** A PDF can have up to 500 pages, and nothing was taken in from this file. Please split it and send the parts as separate documents.

**What to do:**

1. Split the PDF into files of 500 pages or fewer.
2. Add the parts to the case as separate files. A case can hold up to 50 files.
3. A source system sends the parts as separate documents of the case. The source's own page limit may be lower; your IT Admin can see it under Integrations.

### LV-INT-029 Too many files in one case

- **Means:** A case can hold up to 50 files. Nothing more was taken in.
- **Kind:** Refused
- **Who acts:** Person, source system
- **HTTP status:** 400
- **Support tells the customer:** A case can hold up to 50 files, and nothing more was taken in. Please split the files over several cases.

**What to do:**

1. Send the case with 50 files or fewer.
2. If more files belong together, split them over several cases.
3. Files already in the case stay as they are; nothing in them was changed.

### LV-INT-030 Waiting for the trigger file

- **Means:** The folder drop has no trigger file yet, so it isn't taken in.
- **Kind:** Waiting
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** The folder drop is waiting for its trigger file, so it hasn't been taken in. Please check that the source system writes the trigger file into the same drop.

**What to do:**

1. Write the trigger file once all documents of the drop are in place.
2. LexaVault takes the drop in on its next check.
3. If a drop keeps waiting, check that the trigger file was written into the same drop.

### LV-INT-031 Trigger file can't be read

- **Means:** The trigger file isn't in the expected format, or names a file outside the folder.
- **Kind:** Refused
- **Who acts:** Source system, IT Admin
- **HTTP status:** —
- **Support tells the customer:** The trigger file isn't in the expected format or points outside its folder. Please have the source system correct it and send a new drop.

**What to do:**

1. Check that the trigger file is in the agreed format.
2. Check that it lists only documents inside the same drop.
3. Send the drop again as a new drop.
4. IT Admin: the refused drop was moved aside; check it there if the source can't find the cause.

### LV-INT-032 File named in the trigger file is missing

- **Means:** The trigger file lists a document that isn't in the folder.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** The trigger file lists a document that isn't in the drop. Please have the source system copy every document first, write the trigger file last, and send the drop again.

**What to do:**

1. Check that every document the trigger file names is in the drop, with the same name.
2. Write the trigger file last, after all documents are copied.
3. Send the drop again.

### LV-INT-033 Folder drop has no documents

- **Means:** The drop has a trigger file but no PDFs.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** The folder drop has a trigger file but no PDFs. Please copy the PDFs in before the trigger file and send the drop again.

**What to do:**

1. Copy the PDFs into the drop before you write the trigger file.
2. Send the drop again.

### LV-INT-034 Watched folder can't be read or written

- **Means:** LexaVault can't list, read or move files in the watched folder.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** LexaVault can't work with files in the watched folder. Please have your IT Admin check that the folder can be reached, its access rights and its free space.

**What to do:**

1. Check that the watched folder can be reached from the LexaVault server.
2. Check that LexaVault's account can read, write and move files there, and that there is free space.
3. After the fix, LexaVault picks the drops up again on its next check.

### LV-INT-035 Folder drop no longer matches its case

- **Means:** A resumed folder drop no longer matches the case it started.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** The files in this drop are no longer the ones LexaVault started with. Please send the complete drop again as a new drop.

**What to do:**

1. Check whether the files in the drop were changed, added or removed after LexaVault started taking it in.
2. Put the complete, unchanged drop in the watched folder again as a new drop, with its trigger file.
3. If it happens again, give IT the reference number from the watched-folder view.

### LV-INT-036 Password not accepted

- **Means:** The password sent with the PDF doesn't open it. Nothing was taken in.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** The password sent with the PDF doesn't open it, and nothing was taken in. Please check the password with the person who protected the file and send it again.

**What to do:**

1. Check the password with the person who protected the PDF.
2. Send the same document again with the right password.

### LV-INT-037 Password sent the wrong way

- **Means:** A PDF password is taken only in the request body, over HTTPS. Nothing was taken in.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 400
- **Support tells the customer:** The password was sent in a way LexaVault doesn't accept, and nothing was taken in. Please have the source system's team correct it; if the password was in the address, it should be changed. Never send us the password.

**What to do:**

1. Send the password in the body part named password, not in the address.
2. Use HTTPS. Behind a proxy, let the proxy say so (X-Forwarded-Proto: https).
3. If the password was in the address, change it: addresses are kept in logs.

### LV-INT-038 Folder drop has a PDF its trigger file doesn't name

- **Means:** The folder's trigger file lists its documents, and the drop holds a PDF the list doesn't name. Nothing was taken in.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** The folder drop held a PDF its trigger file doesn't list, so nothing was taken in. Please have the source system send the drop again with every PDF listed, or without the extra PDF.

**What to do:**

1. Compare the PDFs in the drop with the files the trigger file lists.
2. Send the drop again with every PDF listed, or without the extra PDF.

### LV-INT-039 Trigger file is for another entity

- **Means:** The trigger file's entity check doesn't match this folder. Nothing was taken in or sent elsewhere.
- **Kind:** Refused
- **Who acts:** Source system, IT Admin
- **HTTP status:** —
- **Support tells the customer:** The trigger file says the drop belongs to another part of your organisation, so this folder didn't take it in. Please have the source system put the drop in the right folder.

**What to do:**

1. Check which entity the drop is meant for.
2. Put the drop in that entity's watched folder.
3. If it is meant for this folder, ask your IT Admin to check the folder's entity check under Integrations.

### LV-INT-040 Source system can't be reached

- **Means:** Polling couldn't connect to the source, or it timed out.
- **Kind:** Refused
- **Who acts:** IT Admin, source system
- **HTTP status:** —
- **Support tells the customer:** LexaVault couldn't reach your source system. Please check that it is running, and have your IT Admin check the network and the connection's address.

**What to do:**

1. Check that the source system is running.
2. Check that LexaVault can reach it (network, firewall) and that its address under Integrations is right.
3. Run the connection test. Polling tries again at the next interval.

### LV-INT-041 Source system answered with an error

- **Means:** The source answered polling with an error status.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** Your source system answered LexaVault with an error. Please have the team that runs it check its own logs for that time.

**What to do:**

1. Look at the status in the polling run history.
2. Check your system's own logs for that time.
3. Fix the cause. Polling tries again at the next interval.

### LV-INT-042 Source system's answer not understood

- **Means:** The source's list of cases or a document wasn't in the expected form.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** LexaVault couldn't understand the answer of your source system. Please have the team that runs it check the agreed polling format.

**What to do:**

1. Check that your list of cases follows the agreed polling format.
2. Check that each document is sent as a PDF.
3. Fix the answer. Polling tries again at the next interval.

### LV-INT-043 Couldn't confirm receipt to the source

- **Means:** The case was taken in, but telling the source failed. It may send the case again.
- **Kind:** Warning
- **Who acts:** IT Admin, source system
- **HTTP status:** —
- **Support tells the customer:** The case was taken in, but LexaVault couldn't confirm that to your source system, which may send it again. Please have your IT Admin check the source's receipt address.

**What to do:**

1. Nothing was lost: the case was taken in.
2. Check that the source's receipt address is reachable and accepts the confirmation.
3. LexaVault sends the confirmation again on the next run. If the source sends the case again, LexaVault recognises it.

### LV-INT-044 Polling already running

- **Means:** A polling run for this source is already in progress.
- **Kind:** Refused
- **Who acts:** Nobody
- **HTTP status:** 409
- **Support tells the customer:** A collection from this source was already running, so a second one wasn't started. Please look at the run history for its result.

**What to do:**

1. Wait for the current run to finish.
2. Look at the run history for its result.
3. Start a new run if you still need one.

### LV-INT-045 Source system's answer too large

- **Means:** The source's answer is larger than LexaVault takes, so it was not read. Nothing was stored.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** The source system's answer was larger than LexaVault takes, so it was not read and nothing was stored. Please have the source system send smaller answers (fewer cases per answer).

**What to do:**

1. Ask the source system's team to send fewer cases per answer.
2. If the answers are expected to be this large, have the IT Admin raise the polling answer limit.
3. Start a new run.

### LV-INT-046 Contract not found at the source

- **Means:** The migration source has no documents for this work-list row's contract number. Nothing was taken in.
- **Kind:** Warning
- **Who acts:** IT Admin, source system
- **HTTP status:** —
- **Support tells the customer:** The old system answered that it has no such contract, so nothing was taken in for this row. Please check the contract number in the work list.

**What to do:**

1. Check the contract number in the work list against the old system.
2. If it was mistyped, upload a list with the right number.

### LV-INT-047 Work-list row is for another entity

- **Means:** The row's entity ID is not this entity's, so its contract is not fetched. Nothing was taken in or sent elsewhere.
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The row names another entity, so LexaVault did not fetch it. Each entity uploads its own work list.

**What to do:**

1. Take the row out of this entity's list.
2. Have the other entity's IT Admin upload it in their own list.

### LV-INT-048 Contract already migrated

- **Means:** This contract already has a migration case, so it was skipped and not fetched again.
- **Kind:** Warning
- **Who acts:** Nobody
- **HTTP status:** —
- **Support tells the customer:** The contract was migrated before, so it was skipped. Nothing more is needed.

**What to do:**

1. Nothing is needed.
2. To fetch it again anyway, upload it in a list with 'Fetch again even if migrated' ticked.

### LV-INT-049 Work-list row has no contract number

- **Means:** The row has no contract number where the list's setting says it is, so nothing was fetched for it.
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The row has no contract number, so nothing was fetched for it. Please fill it in.

**What to do:**

1. Fill in the contract number in the work list.
2. Upload the corrected rows as a new list.

### LV-INT-050 Work list can't be read

- **Means:** The uploaded work list isn't in the chosen format, is over 1 MiB or 50,000 rows, or the setting names no contract number or entity ID.
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** 400
- **Support tells the customer:** The work list could not be read with its settings, so nothing was saved. Please check the format and the two fields.

**What to do:**

1. Check the format and where the contract number and entity ID are.
2. Split a list over 1 MiB or 50,000 rows into smaller lists.
3. Upload it again.

### LV-INT-051 PDF has a password

- **Means:** The PDF needs a password to open and none was sent. Only the API takes a PDF with its password.
- **Kind:** Refused
- **Who acts:** Source system, person uploading
- **HTTP status:** 400
- **Support tells the customer:** The PDF needs a password to open and none came with it, so nothing was taken in. Please send it through the API with its password, or save a copy without the password and send that.

**What to do:**

1. Send it through the API with its password.
2. Or save a copy without the password, then send or upload that copy.

## SCN: scanner and Scan Bridge

### LV-INT-052 Virus found in the file

- **Means:** The antivirus found a virus in the file, so it was not taken in and nothing of it was stored.
- **Kind:** Refused
- **Who acts:** Source system, person uploading, IT Admin
- **HTTP status:** 400
- **Support tells the customer:** Our antivirus found a virus in this file, so it was refused and nothing of it was kept. Please check the file where it came from, and send a clean copy.

**What to do:**

1. Do not open the file. Get a clean copy from where it came from, then send or upload that copy.
2. IT Admin: the audit log line "Refused a file: the antivirus found a virus" names what the antivirus found (never the file).

### LV-INT-053 File already delivered

- **Means:** The same file was already delivered in another case of this entity, so it was not taken in. To process it again, reprocess that case.
- **Kind:** Refused
- **Who acts:** Source system, person uploading
- **HTTP status:** 409
- **Support tells the customer:** This exact file was already processed and delivered in an earlier case, so it was not taken in again. The message names that case.

**What to do:**

1. Open the case the message names. If the file has to be processed again, reprocess that case.
2. If it is a different document, check that the right file was sent.

### LV-INT-054 Form type can't be read

- **Means:** The PDF is a form made for one PDF viewer (XFA), which LexaVault can't read, so it was not taken in.
- **Kind:** Refused
- **Who acts:** Source system, person uploading
- **HTTP status:** 400
- **Support tells the customer:** This PDF is a form that only one kind of PDF viewer can show, and its values are on no page LexaVault can read, so it was not taken in.

**What to do:**

1. Open the form in the viewer it was made for and print it to a new PDF, or save it as an ordinary (flattened) PDF.
2. Send or upload that copy.

### LV-SCN-001 Scan must be one document

- **Means:** A scan sends exactly one PDF per case.
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** 400
- **Support tells the customer:** A scan has to be sent as exactly one PDF. Please have your IT Admin check the Scan Bridge; if it repeats, send us the reference number.

**What to do:**

1. Check that the Scan Bridge sends one PDF per case.
2. Check that the Scan Bridge version matches your LexaVault version.
3. If it happens again, give support the reference number.

### LV-SCN-002 Scanned file size doesn't match

- **Means:** The PDF received isn't the size the scanner announced.
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** 409
- **Support tells the customer:** The scanned file received isn't the size the scanner announced. Please scan again; if it repeats, have your IT Admin check the workstation and its network.

**What to do:**

1. Ask the operator to scan the document again.
2. If it happens again, check the workstation's disk and its network connection to LexaVault.
3. If it still happens, give support the reference number.

### LV-SCN-003 Scanner details missing

- **Means:** Required scanner details (site, scanner, capture mode) are missing or not valid.
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** 400
- **Support tells the customer:** The scan came without the scanner details LexaVault needs. Please have your IT Admin check the Scan Bridge settings on that workstation.

**What to do:**

1. Check the Scan Bridge settings on the workstation: site, scanner and capture mode must be filled in.
2. Restart the Scan Bridge.
3. Ask the operator to scan again.

### LV-SCN-004 Empty scan or not a PDF

- **Means:** The scan produced no pages, or the file isn't a PDF.
- **Kind:** Refused
- **Who acts:** Operator
- **HTTP status:** 400
- **Support tells the customer:** The scan had no pages or wasn't a PDF. Please check the paper and the scanner, and scan again.

**What to do:**

1. Check that paper is loaded the right way and that the scanner shows no error.
2. Scan again.
3. If it happens again, tell your IT Admin.

### LV-SCN-005 Scan too large or disk full

- **Means:** The scan is over the size limit, or the workstation is low on disk space.
- **Kind:** Refused
- **Who acts:** Operator, IT Admin
- **HTTP status:** 503
- **Support tells the customer:** The scan is over the size limit, or the workstation is low on disk space. Please scan fewer pages at a time and have your IT Admin check the disk.

**What to do:**

1. Operator: scan fewer pages at a time, as separate cases.
2. IT Admin: free disk space on the workstation.
3. Scan again.

### LV-SCN-006 Scanner busy

- **Means:** A scan is already waiting, or the scan inbox isn't empty.
- **Kind:** Refused
- **Who acts:** Operator
- **HTTP status:** 409
- **Support tells the customer:** Another scan is still waiting on this workstation. Please finish or cancel it, then scan again.

**What to do:**

1. Finish or cancel the scan that is already waiting.
2. Start the new scan.
3. If the scanner still shows as busy, tell your IT Admin.

### LV-SCN-007 Scan Bridge switched off or in the wrong mode

- **Means:** The bridge is disabled, or set to the simulator instead of the scanner (or the reverse).
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** The Scan Bridge on this workstation is switched off or in the wrong mode. Please have your IT Admin check its settings.

**What to do:**

1. Check that the Scan Bridge is switched on.
2. Check its mode: scanner for real scanning, simulator only for testing.
3. Restart the Scan Bridge after changing the setting.

### LV-SCN-008 Scanner not found

- **Means:** No supported scanner is connected or set up on this workstation.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** The Scan Bridge can't find a supported scanner. Please check that it is connected and switched on, and have your IT Admin check the scanner setting.

**What to do:**

1. Check that the scanner is connected, switched on and visible to the workstation.
2. Check the scanner setting in the Scan Bridge.
3. Restart the Scan Bridge and try again.

### LV-SCN-009 Scan didn't finish

- **Means:** The scan timed out, was cancelled, hit the page limit, or produced no pages.
- **Kind:** Stopped
- **Who acts:** Operator
- **HTTP status:** 504
- **Support tells the customer:** The scan stopped before it finished. Please check the scanner for a paper jam or an error, and scan again in smaller parts if the stack is large.

**What to do:**

1. Check the scanner for a paper jam or an error message.
2. For a large stack, scan it in smaller parts.
3. Scan again. If it keeps stopping, tell your IT Admin.

### LV-SCN-010 Scan session not found or not ready

- **Means:** The scan session ended, or the scan isn't ready to send.
- **Kind:** Refused
- **Who acts:** Operator
- **HTTP status:** 409
- **Support tells the customer:** The scan session ended, or the scan wasn't ready to send. Please wait until it shows as ready, or reload the page and scan again.

**What to do:**

1. Wait until the scan shows as ready before you send it.
2. If the session ended, reload the page and scan again.
3. If it happens again, tell your IT Admin.

### LV-SCN-011 Scan Bridge not running

- **Means:** The browser can't reach the Scan Bridge on this workstation.
- **Kind:** System
- **Who acts:** Operator, IT Admin
- **HTTP status:** —
- **Support tells the customer:** The browser can't reach the Scan Bridge on this workstation. Please start it or restart the workstation; if that doesn't help, ask your IT Admin.

**What to do:**

1. Operator: start the Scan Bridge, or restart the workstation.
2. Reload the page.
3. IT Admin: check that the Scan Bridge is installed and running, and that the browser doesn't block calls to it.

### LV-SCN-012 Scan Bridge refused the request

- **Means:** The request came from a page or session the bridge doesn't trust. Reload the page.
- **Kind:** Not allowed
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** The Scan Bridge didn't accept a request from this page. Please reload the page; if it repeats, have your IT Admin check the Scan Bridge's allowed addresses.

**What to do:**

1. Reload the page. This is often enough after the Scan Bridge was restarted.
2. If it still happens, check that LexaVault's web address is in the Scan Bridge's list of allowed addresses.
3. Restart the Scan Bridge after changing that list.

### LV-SCN-013 Scan Bridge can't save its state

- **Means:** The bridge can't read or write its working files.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** The Scan Bridge can't read or write its working files. Please have your IT Admin check them, and contact us before deleting anything.

**What to do:**

1. Check that the Scan Bridge's working location exists, has free space and can be written by the bridge.
2. Restart the Scan Bridge.
3. If it reports damaged state, contact support with the reference number before you delete anything.

### LV-SCN-014 Scan Bridge can't start

- **Means:** The bridge stopped at start (address, another bridge running, missing settings).
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The Scan Bridge couldn't start. Please have your IT Admin read its start-up log, which names the problem.

**What to do:**

1. Read the Scan Bridge's start-up log: it names the problem.
2. Check that only one Scan Bridge runs on the workstation, that it listens only on the workstation itself, and that LexaVault's address is set.
3. Fix the setting and start the Scan Bridge again.

### LV-SCN-015 LexaVault can't be reached from the scanner

- **Means:** The bridge can't send the scan to LexaVault.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The Scan Bridge can't reach LexaVault; the scan is kept on the workstation. Please have your IT Admin check the network and the bridge's settings.

**What to do:**

1. Check that the workstation can reach LexaVault (network, firewall, proxy).
2. Check LexaVault's address and the bridge's sign-in to LexaVault in the Scan Bridge settings.
3. The scan is kept on the workstation; send it again once LexaVault can be reached.

### LV-SCN-016 LexaVault refused the scan

- **Means:** LexaVault refused the scan; its own code says why.
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** LexaVault refused the scan and gave its own code for the reason. Please send us that code, or look it up in this guide.

**What to do:**

1. Open the scan's details: LexaVault's own code is there.
2. Look that code up in this guide and follow its steps.
3. Send the scan again from the Scan Bridge once the cause is fixed.

### LV-SCN-017 Scan waiting too long for LexaVault

- **Means:** LexaVault hasn't accepted the scan within the time limit.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** LexaVault hasn't accepted the scan within the time limit. Please have your IT Admin check that LexaVault is running and whether the case arrived before it is sent again.

**What to do:**

1. Check that LexaVault is running and taking in work (run the health checks).
2. Look in Support for the case, in case it arrived after all.
3. If it didn't arrive, send the scan again from the Scan Bridge.

### LV-SCN-018 Scan couldn't be sent

- **Means:** Sending failed after 3 tries.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The scan couldn't be sent after 3 tries; it is kept on the workstation. Please have your IT Admin check the network and send it again.

**What to do:**

1. Check the network between the workstation and LexaVault, and that LexaVault is running.
2. Send the scan again from the Scan Bridge. The scan is kept on the workstation.
3. If it fails again, give support the reference number.
### LV-SCN-019 Scan can't be cancelled now

- **Means:** The scan is already being sent, or needs attention first.
- **Kind:** Refused
- **Who acts:** Operator
- **HTTP status:** 409
- **Support tells the customer:** The scan can't be cancelled because it is being sent or needs attention first. Please wait, or ask your IT Admin to look at it before scanning the case again.

**What to do:**

1. Wait for the scan to finish sending; it then shows as sent or as needing attention.
2. If it needs attention, ask your IT Admin to look at it before you scan the case again.

### LV-SCN-020 Scan resumed after a restart

- **Means:** The Scan Bridge restarted and picked up the scan where it left off.
- **Kind:** Warning
- **Who acts:** Nobody
- **HTTP status:** —
- **Support tells the customer:** The Scan Bridge restarted and picked the scan up where it left off. No action is needed; LexaVault takes the scan in only once.

**What to do:**

1. Nothing: the scan is being sent again and LexaVault takes it in only once.
2. If the Scan Bridge restarts often, ask IT to check the workstation.

### LV-SCN-021 Waiting for LexaVault to accept the scan

- **Means:** The scan was sent; LexaVault hasn't confirmed it yet.
- **Kind:** Waiting
- **Who acts:** Nobody
- **HTTP status:** —
- **Support tells the customer:** The scan was sent and LexaVault hasn't confirmed it yet. Please wait; the Scan Bridge checks again by itself.

**What to do:**

1. Wait: the Scan Bridge checks again by itself.
2. If it waits longer than the time limit, it shows LV-SCN-017; then ask your IT Admin.

### LV-SCN-022 Scan needs its sensitive fields again

- **Means:** The Scan Bridge restarted; it never writes sensitive case fields to its disk, so this scan can't be sent.
- **Kind:** Stopped
- **Who acts:** Person
- **HTTP status:** —
- **Support tells the customer:** After a restart, the Scan Bridge no longer has the sensitive case fields, so this scan can't be sent. Please cancel it, fill in the fields again in a new case and scan once more.

**What to do:**

1. Cancel this scan in the Scan screen.
2. Start New case again, fill in the case fields and scan the document once more. Nothing was sent.

## PRC: processing

### LV-PRC-001 PDF can't be opened

- **Means:** The PDF is damaged or protected with a password.
- **Kind:** Stopped
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** The PDF couldn't be opened because it is damaged or has a password. Please make a copy that opens without a password and send it as a new case or revision.

**What to do:**

1. If the PDF has a password, save a copy without it.
2. If it is damaged, create it again from the original document.
3. Send it again as a new case or a new revision.

### LV-PRC-002 No readable text

- **Means:** No text could be read from the document.
- **Kind:** Stopped
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** No text could be read in the document. Please check that it isn't blank, and send a clearer scan or the original electronic PDF.

**What to do:**

1. Check that the document isn't blank and that its pages show the text clearly.
2. Scan it again at a better quality, or send the original electronic PDF.
3. Send it again.

### LV-PRC-003 Page too poor to read

- **Means:** A page's scan quality is too low to read reliably.
- **Kind:** Stopped
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** A page's scan quality is too low to read reliably. Please scan it again with better quality and send the document again.

**What to do:**

1. Scan the page again: higher resolution, straight, clean, good contrast.
2. Send the document again.
3. If good scans keep failing, ask your IT Admin to check the minimum quality setting.

### LV-PRC-004 Text reading timed out

- **Means:** Reading text from a page took too long.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** Reading the text of a page took too long, so processing stopped. Your IT Admin can retry it from Support.

**What to do:**

1. Retry processing from Support.
2. If it happens again, check the server's load and the text reader's time limit.
3. Very large or dense pages may need a longer time limit or more capacity.

### LV-PRC-005 Text reader not available

- **Means:** The text reader (OCR) is missing or not set up.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The text reader isn't available on the LexaVault server. Please have your IT Admin check it, then retry processing.

**What to do:**

1. Check that the text reader is installed, with its language data, and that LexaVault can run it.
2. Run the health checks.
3. Retry processing from Support.

### LV-PRC-006 Page couldn't be prepared

- **Means:** A page couldn't be turned into an image for reading.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** A page couldn't be prepared for reading. Your IT Admin can retry it; if a good PDF keeps failing, please send us the reference number.

**What to do:**

1. Retry processing from Support.
2. If it fails again, the PDF may be damaged: ask the source to send it again.
3. If a good PDF keeps failing, give support the reference number.

### LV-PRC-007 Original document missing

- **Means:** The original file isn't in storage.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The original file isn't in storage. Please have your IT Admin check the storage first, and send us the reference number so we can help find out why.

**What to do:**

1. Check that document storage is available (run the health checks).
2. If storage is fine, the original is gone: ask the source to send the document again.
3. Give support the reference number so they can find out why it was missing.

### LV-PRC-008 Processing stopped after repeated failures

- **Means:** Processing failed 3 times, so it stopped.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** Processing failed 3 times, so it stopped. Please have your IT Admin look up the earlier failure on the case's Problem page and fix that first.

**What to do:**

1. Open the case's Problem page and look under Technical details for the earlier failure.
2. Fix that cause (look its code up in this guide).
3. Retry processing from Support.

### LV-PRC-009 Document already being processed

- **Means:** Another process is working on this document.
- **Kind:** Stopped
- **Who acts:** Nobody
- **HTTP status:** —
- **Support tells the customer:** The document is already being processed. Please wait and refresh; if it stays stuck, tell your IT Admin.

**What to do:**

1. Nothing to do: the document is being processed already.
2. Wait a few minutes and refresh.
3. If the case stays stuck, tell your IT Admin.

### LV-PRC-010 Form type can't be read

- **Means:** The document is a form made for one PDF viewer (XFA), which LexaVault can't read. It was not processed.
- **Kind:** Stopped
- **Who acts:** Processor
- **HTTP status:** —
- **Support tells the customer:** This kind of form can't be read by LexaVault, so it was not processed. Please ask the sender for the form printed to an ordinary PDF.

**What to do:**

1. Ask the sender for the form printed to an ordinary PDF.
2. Open a new case with that file.
3. If it stops again, give your IT Admin the reference number.

### LV-PRC-011 Processing stopped: nothing was planned

- **Means:** A document waited for redaction with no next step planned, so the case stopped. Nothing was delivered.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The case stopped because no next step was planned for one of its documents. Nothing was delivered. Please have your IT Admin retry processing and send us the reference number.

**What to do:**

1. Nothing was delivered: the case stopped before its final check could pass.
2. Retry processing from Support.
3. Give support the reference number: a case should never stop this way.

### LV-PRC-012 Text reader too busy

- **Means:** The text reader did not answer in time, even after waiting. Nothing was skipped: the document stopped. Run it again when the machine is less busy.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The text reader on the LexaVault server was too busy to read a page, even after waiting, so the document stopped. Nothing was skipped. Please have your IT Admin retry processing when the server is less busy.

**What to do:**

1. Nothing was skipped: the document stopped before any of it went on unread.
2. Retry processing from Support when the server is less busy (for example after a large batch).
3. If it happens often, give the server more processor time for the text reader, or run large batches at a quieter time.

## AI: AI model

### LV-AI-001 AI model not available

- **Means:** The AI model couldn't be reached on any server.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** LexaVault couldn't reach its AI model on any server. Please have your IT Admin check the AI servers, then retry processing.

**What to do:**

1. Check that the AI model servers are running and can be reached from LexaVault.
2. Run the health checks.
3. Retry processing from Support once a server is back.

### LV-AI-002 AI model timed out

- **Means:** The AI model took too long to answer.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The AI model took too long to answer. Your IT Admin can retry processing, and check the AI servers' load if it repeats.

**What to do:**

1. Retry processing from Support.
2. If it happens often, check the AI servers' load.
3. Add capacity or raise the AI time limit.

### LV-AI-003 AI model busy

- **Means:** The AI model asked LexaVault to slow down.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The AI model was too busy to answer. Please have your IT Admin retry after a few minutes.

**What to do:**

1. Wait a few minutes, then retry processing from Support.
2. If it happens often, add AI capacity or lower how much work LexaVault sends at once.

### LV-AI-004 AI model refused the request

- **Means:** The model isn't installed, or the key or settings are wrong.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The AI model didn't accept the request: it isn't installed, or its key or settings are wrong. Please have your IT Admin check the AI settings.

**What to do:**

1. Check that the model named in the AI settings is installed on every AI server.
2. Check the key and the other AI settings.
3. Retry processing from Support.

### LV-AI-005 AI answer couldn't be used

- **Means:** The model's answer was empty, cut short or not in the expected form.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The AI model's answer couldn't be used. Your IT Admin can retry processing, or a reviewer can continue the case by hand.

**What to do:**

1. Retry processing from Support. A second answer is often fine.
2. If it happens again, check the model and its output limit in the AI settings.
3. If the case is urgent, a reviewer can continue it by hand.

### LV-AI-006 AI model not set up for this entity

- **Means:** This entity has no AI settings.
- **Kind:** Set-up
- **Who acts:** Platform Ops
- **HTTP status:** —
- **Support tells the customer:** No AI settings exist for this entity yet. The platform operations team has to set them up before processing is retried.

**What to do:**

1. Set up the AI settings for this entity.
2. Ask the IT Admin to retry processing from Support.

### LV-AI-007 AI model couldn't be loaded

- **Means:** Loading the AI model at start failed.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The AI model couldn't be loaded when LexaVault started. Please have your IT Admin check the model's name and the AI servers.

**What to do:**

1. Check the model name and that the AI servers can be reached.
2. Check that the model is installed on those servers.
3. Start LexaVault again after the fix.

### LV-AI-008 AI model isn't the approved one

- **Means:** The installed AI model isn't the version approved for LexaVault, so it wasn't used.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The installed AI model isn't the version approved for LexaVault, so it wasn't used. Please have your IT Admin install the approved version.

**What to do:**

1. Install the approved version of the model on the AI server (its digest is in LexaVault's settings).
2. To change the model, have the new one approved first, then set its name and digest in LexaVault's settings.
3. Pages that needed the model are in Review meanwhile; a person decides them.

## RED: redaction

### LV-RED-001 A finding has no location

- **Means:** A confirmed finding has no box on the page, so it can't be blacked out.
- **Kind:** Stopped
- **Who acts:** Reviewer
- **HTTP status:** —
- **Support tells the customer:** One finding has no box on the page, so it can't be blacked out. Please have a reviewer draw its box or dismiss it, then submit the review again.

**What to do:**

1. Open the case's review.
2. For that finding, draw its box on the page, or dismiss it if it is not sensitive.
3. Submit the review again.

### LV-RED-002 Redacted copy failed the safety check

- **Means:** The redacted copy didn't pass verification (for example readable text left under a box). It was not exported.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The redacted copy didn't pass LexaVault's safety check, so it was not exported. Please don't send the document another way; have your IT Admin retry, and send us the reference number if it repeats.

**What to do:**

1. Nothing unsafe left LexaVault: the copy was not exported.
2. Retry processing from Support.
3. If it fails again, give support the reference number. Don't export the document another way.

### LV-RED-003 Redaction couldn't be applied

- **Means:** The PDF engine couldn't apply the redactions.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The redactions couldn't be applied to this PDF. Your IT Admin can retry; if it repeats, please send us the reference number.

**What to do:**

1. Retry processing from Support.
2. If it fails again, the PDF may be damaged: ask the source to send it again.
3. If a good PDF keeps failing, give support the reference number.

### LV-RED-004 Redacted copy couldn't be stored

- **Means:** Storing the redacted copy failed.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The redacted copy couldn't be stored. Please have your IT Admin check the document storage, then retry processing.

**What to do:**

1. Check that document storage is available and has free space (run the health checks).
2. Retry processing from Support.

### LV-RED-005 A redacted value is in the output text

- **Means:** The final check found a value that was redacted in the text of the redacted copy (for example in the searchable text layer). It was not exported.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The final check found a redacted value in the text of the redacted copy, so it was not exported. Please have your IT Admin follow the steps in this guide, and never send us the value.

**What to do:**

1. Nothing about the value is recorded; open the case in Support to see which document stopped.
2. Look at the redacted pages: a box may not fully cover the value, or the value may also be printed elsewhere on an untouched page. Add or enlarge the redaction in review and process again.
3. If the searchable text layer is the cause, turn off "Searchable redacted pages" for the entity (Admin › Policy) and retry: redacted pages are then images only.

### LV-RED-006 The test mark couldn't be checked

- **Means:** Under a licence for tests, the mark stamped on the finished copy changed more than the mark itself. It was not exported.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** Under your licence for tests, the test mark on the finished copy could not be confirmed as only a mark, so the copy was not exported. Please retry; if it stops again, give us the reference number.

**What to do:**

1. Retry processing from Support: the mark is stamped again on the same finished copy.
2. If it stops again, give Support the reference number (correlation id). Nothing about the document's content is recorded.

## REV: review and approval

### LV-REV-001 Someone else already decided this

- **Means:** Another person decided this finding or case first.
- **Kind:** Refused
- **Who acts:** Nobody
- **HTTP status:** 409
- **Support tells the customer:** Another person decided this first. Please refresh the page to see the decision.

**What to do:**

1. Refresh the page to see the decision that was made.
2. If you think the decision is wrong, talk to your supervisor.

### LV-REV-002 Case is no longer in review

- **Means:** The case moved on (approved, resumed, stopped) before this action.
- **Kind:** Refused
- **Who acts:** Nobody
- **HTTP status:** 409
- **Support tells the customer:** The case moved on before this action. Please refresh the page to see where it is now.

**What to do:**

1. Refresh the page to see where the case is now.
2. You don't need to do anything more on this step.

### LV-REV-003 Findings still open

- **Means:** Decide every finding before continuing.
- **Kind:** Refused
- **Who acts:** Reviewer
- **HTTP status:** 400
- **Support tells the customer:** Some findings haven't been decided yet. Please confirm or dismiss each one, then continue.

**What to do:**

1. Go through the findings and confirm or dismiss each open one.
2. Make sure every confirmed finding has a box.
3. Continue again.

### LV-REV-004 Confirmation needed

- **Means:** Tick the confirmation before you submit.
- **Kind:** Refused
- **Who acts:** Reviewer
- **HTTP status:** 400
- **Support tells the customer:** The confirmation wasn't ticked. Please read it, tick it and submit again.

**What to do:**

1. Read the confirmation and tick it.
2. Submit again.

### LV-REV-005 Only the assigned reviewer can do this

- **Means:** This review is assigned to someone else.
- **Kind:** Not allowed
- **Who acts:** Reviewer
- **HTTP status:** 403
- **Support tells the customer:** This review is assigned to someone else. If you should do it, please ask your supervisor to assign it to you.

**What to do:**

1. Check who the review is assigned to.
2. If you should do it, ask your supervisor to assign it to you.

### LV-REV-006 Box not valid

- **Means:** The box is outside the page or has no size.
- **Kind:** Refused
- **Who acts:** Reviewer
- **HTTP status:** 400
- **Support tells the customer:** The box is outside the page or has no size. Please draw it again and save.

**What to do:**

1. Draw the box again inside the page, with a width and a height.
2. Save again.

### LV-REV-007 Can't process again

- **Means:** The original is no longer kept, or the case reached its limit of runs.
- **Kind:** Refused
- **Who acts:** Nobody
- **HTTP status:** 400
- **Support tells the customer:** This case can't be processed again in LexaVault. If it is still needed, please ask for the document to be sent as a new case.

**What to do:**

1. This case can't be processed again in LexaVault.
2. If it must be processed again, ask the source to send the document as a new case.

### LV-REV-008 Can't continue by hand

- **Means:** This case can't be continued by hand: the document itself can't be opened (missing, damaged, password-protected or no pages).
- **Kind:** Refused
- **Who acts:** Reviewer
- **HTTP status:** 400
- **Support tells the customer:** This case can't be continued by hand because the document file itself can't be opened. Please send the document again, or ask your IT Admin to look at it.

**What to do:**

1. Read the reason on the case panel: the file is missing, damaged, password-protected or has no pages, or a step on the case is still running.
2. If a step is still running, wait until the case has stopped, then continue it by hand.
3. Otherwise send the document again as a readable PDF without a password, or ask your IT Admin to look at it (IT has the case's reference).
### LV-REV-009 Page doesn't exist

- **Means:** The page asked for isn't in the document.
- **Kind:** Refused
- **Who acts:** Nobody
- **HTTP status:** 400
- **Support tells the customer:** The page asked for isn't in the document. Please reload the review page; if it repeats, send us the reference number.

**What to do:**

1. Reload the review page; it then shows only the document's own pages.
2. If it happens again, give IT the reference number shown.

### LV-REV-010 Rejected: wrong document

- **Means:** A person rejected the case: it holds the wrong document.
- **Kind:** Stopped
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** A person rejected the case because it holds the wrong document. Please send a new case with the right one.

**What to do:**

1. Check which document the case should hold.
2. Send a new case with the right document.

### LV-REV-011 Rejected: unreadable

- **Means:** A person rejected the case: its document is unreadable.
- **Kind:** Stopped
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** A person rejected the case because its document couldn't be read. Please send a new case with a better copy.

**What to do:**

1. Make a better copy of the document.
2. Send a new case with it.

### LV-REV-012 Rejected: out of scope

- **Means:** A person rejected the case: it is out of scope.
- **Kind:** Stopped
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** A person rejected the case because it doesn't belong here. Please ask the reviewer's team what should be sent.

**What to do:**

1. Check with the reviewer's team what should be sent.
2. Send a new case only if it belongs here.

### LV-REV-013 Rejected: duplicate

- **Means:** A person rejected the case: it is a duplicate.
- **Kind:** Stopped
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** A person rejected the case as a duplicate. Please use the other case for the same document; nothing more needs to be sent.

**What to do:**

1. Find the other case for the same document.
2. Send nothing more for this one.

### LV-REV-014 Rejected: other (see ticket)

- **Means:** A person rejected the case for another reason, written in a ticket.
- **Kind:** Stopped
- **Who acts:** Source system
- **HTTP status:** —
- **Support tells the customer:** A person rejected the case and wrote the reason in a ticket. Please read the ticket, and send a new case if it says so.

**What to do:**

1. Read the ticket.
2. Send a new case if the ticket says so.

### LV-REV-015 You reviewed this case yourself

- **Means:** In a bulk approval, nobody approves a case they reviewed themselves.
- **Kind:** Refused
- **Who acts:** Another supervisor
- **HTTP status:** 400
- **Support tells the customer:** In a bulk approval nobody can approve a case they reviewed themselves. Please ask another supervisor to approve it.

**What to do:**

1. Ask another supervisor to approve this case.
2. Continue with the other cases yourself.

## DLV: export

### LV-DLV-001 Destination can't be reached

- **Means:** LexaVault couldn't connect to the destination.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** LexaVault couldn't connect to the destination. Please have your IT Admin check the destination and the network, then retry the export.

**What to do:**

1. Check that the destination is running and that LexaVault can reach it (network, firewall).
2. Run the connection test under Integrations.
3. Retry the export from Support.

### LV-DLV-002 Destination busy or down

- **Means:** The destination answered "busy" or with a server error.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The destination said it was busy or had an error. Please have your IT Admin retry after a few minutes, and contact the destination's team if it repeats.

**What to do:**

1. Wait a few minutes, then retry the export from Support.
2. If it keeps failing, contact the destination's team with the time and the reference number.

### LV-DLV-003 Destination refused the sensitivity level

- **Means:** The destination doesn't accept the case's or a document's sensitivity level.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The destination doesn't accept the sensitivity level of the case or of a document. Please have your IT Admin settle this with the destination's team.

**What to do:**

1. Look under Technical details for the destination's own code and the level it refused.
2. Ask the destination's team whether it should accept that level, and change its set-up if so.
3. After the fix, choose **Retry processing** in Support.

### LV-DLV-004 Destination refused the file

- **Means:** The destination refused the case or a document. Its own code is in the details.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The destination refused the case or a document and gave its own code. Please have your IT Admin ask the destination's team what that code means.

**What to do:**

1. Look under Technical details for the destination's own code.
2. Look that code up in the destination's own documentation, or ask its team.
3. Fix the cause, then send the case again from Support.

### LV-DLV-005 Sign-in to the destination failed

- **Means:** The destination refused LexaVault's credentials, or the credential can't be found.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** LexaVault couldn't sign in to the destination. Please have your IT Admin check the stored credential with the destination's team, and never send us the credential.

**What to do:**

1. Check that the credential is stored where the connection's settings say it is.
2. Check with the destination's team that the credential is still valid and has the right access.
3. Run the connection test under Integrations, then retry the export from Support.

### LV-DLV-006 Destination not set up or switched off

- **Means:** There is no enabled destination, or its address isn't valid.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** This entity has no enabled destination, or its address isn't valid. Please have your IT Admin check it under Integrations.

**What to do:**

1. Under Integrations, check that this entity has an enabled destination.
2. Check that its profile is chosen and that its address is a valid web address (http or https). The code under Technical details says what is wrong.
3. Switch it on or correct it, then retry the export from Support.

### LV-DLV-007 Destination's answer not understood

- **Means:** The destination's answer was missing information or not in the expected form.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** LexaVault couldn't understand the destination's answer. Please have your IT Admin check with the destination's team that its version is supported.

**What to do:**

1. Check that the destination runs a version LexaVault supports.
2. Contact the destination's team with the time and the reference number.
3. Retry the export from Support after the fix.

### LV-DLV-008 Not every document was confirmed

- **Means:** The destination didn't confirm all documents of the case.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The destination didn't confirm every document of the case. Please have your IT Admin check which ones arrived, then retry the export.

**What to do:**

1. Check in the destination which documents of the case arrived.
2. Retry the export from Support.
3. If it happens again, contact the destination's team with the reference number.

### LV-DLV-009 Already received by the destination

- **Means:** The destination already has this case. Counted as exported.
- **Kind:** Warning
- **Who acts:** Nobody
- **HTTP status:** —
- **Support tells the customer:** The destination already has this case, so it counts as exported. No action is needed unless you expected a newer version there.

**What to do:**

1. Nothing to do: the case counts as exported.
2. If you expected a newer version to arrive, check in the destination which version it holds.

### LV-DLV-010 Export folder already exists

- **Means:** A folder for this case run is already in the export location.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** A folder for this case run is already in the export location. Please have your IT Admin check it before removing or moving it, then send the case again.

**What to do:**

1. Look in the export location for the folder of this case run, left by an earlier attempt.
2. Check whether it is complete, then remove or move it.
3. Send the case again from Support.

### LV-DLV-011 Nothing ready to export

- **Means:** A document isn't finished, or its redacted copy is missing.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The case has nothing ready to export: a document isn't finished, or its redacted copy is missing. Please have your IT Admin check the case.

**What to do:**

1. Check in the case panel that every document finished processing.
2. If a redacted copy is missing, retry processing from Support.
3. Then retry the export.

### LV-DLV-012 Split rule matched more than once

- **Means:** A page matched more than one split rule.
- **Kind:** Set-up
- **Who acts:** Business Admin
- **HTTP status:** —
- **Support tells the customer:** A page matched more than one split rule. Please have your Business Admin make the rules more specific.

**What to do:**

1. Look at the split rules: one page matched more than one of them.
2. Make the rules more specific, so each page matches only one.
3. Ask your IT Admin to retry the export.

### LV-DLV-013 Split document couldn't be made

- **Means:** Finding the split pages or building the split PDF failed.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The split document couldn't be made. Your IT Admin can retry it; if it repeats, please send us the reference number.

**What to do:**

1. Retry from Support.
2. If it fails again, check that document storage is available and that the split rules are complete.
3. If it still fails, give support the reference number.

### LV-DLV-014 Can't retry this failure

- **Means:** This failure needs a fix first; retrying won't help.
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** 400
- **Support tells the customer:** Retrying can't help with this failure until its cause is fixed. Please have your IT Admin look up the original code under Technical details.

**What to do:**

1. Look under Technical details for the code of the original failure.
2. Fix that cause (look its code up in this guide).
3. After the fix, choose **Retry processing** in Support.

### LV-DLV-015 Resend failed

- **Means:** A person's resend failed, so the case went to the IT error queue.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** A resend failed, so the case is now with your IT team. Please have your IT Admin look up the original code under Technical details.

**What to do:**

1. Open the case in the IT error queue.
2. Look under Technical details for the code of the failure, and follow its steps in this guide.
3. Send the case again once the cause is fixed.

### LV-DLV-016 Delivery begun with another set-up

- **Means:** Part of this case was sent by an earlier release, or with another connection, address or profile.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** Part of this case went to the destination with an earlier set-up, so LexaVault stopped instead of sending it twice. Please have your IT Admin look in the destination whether the case is complete there.

**What to do:**

1. Look in the destination whether the case is there and complete, by its time and case number. Nothing is sent until this is clear, so it can't arrive twice.
2. If the connection, address or profile was changed, put the earlier one back and send the case again from the IT error queue.
3. Otherwise ask support, with the code and the reference number.

### LV-DLV-017 Maybe received: check by hand

- **Means:** A document was sent, but no clear answer came back, so it may have arrived.
- **Kind:** Export failed
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** A document may already be at its destination. LexaVault does not send it again on its own, because every page sent costs you. Please have your IT Admin check the destination.

**What to do:**

1. Look in the destination for the document by its id (shown with the delivery or the export job), its case and its time.
2. A routed document: if it is there, choose Reconciled and "The destination has it". If it is not there, send it by hand from the document store, then choose Reconciled and "Sent by hand".
3. A case's document: once you have checked, retry the export from the IT error queue. It goes again with the same delivery key and ids, so a destination that already has it answers "already received" and nothing is taken twice.

### LV-DLV-018 Held: deliveries on hold

- **Means:** A split document was not sent because deliveries are on hold (set by your IT Admin or LexaVault Operations).
- **Kind:** Waiting
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** Your IT Admin or LexaVault Operations have put deliveries on hold, for example while a problem is checked, so a split document of this case was not sent. It goes out when the hold is lifted and your IT Admin retries it.

**What to do:**

1. Nothing to fix here: deliveries are on hold for now (set by your IT Admin or LexaVault Operations, for example while a problem is checked).
2. Once the hold is lifted, retry the job from the IT error queue. It is sent then, once.
3. If it is still held after the hold was lifted, ask support, with the code and the reference number.

## AUT: sign-in and access

### LV-AUT-001 Please sign in again

- **Means:** The session ended or the sign-in can't be checked.
- **Kind:** Not allowed
- **Who acts:** Person
- **HTTP status:** 401
- **Support tells the customer:** Your session ended or couldn't be checked. Please sign in again; if it keeps happening, tell your IT Admin.

**What to do:**

1. Sign in again.
2. If it keeps asking, close all LexaVault tabs and sign in once more.
3. If it still happens, tell your IT Admin and give the reference number.

### LV-AUT-002 No access to LexaVault

- **Means:** You're signed in, but not given a LexaVault role.
- **Kind:** Not allowed
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** You are signed in but have no LexaVault role. Please ask your IT Admin for access.

**What to do:**

1. Check the person's groups in the login system.
2. Check under Sign-in that one of those groups gives a LexaVault role, and add the person to the right group.
3. Ask the person to sign out and sign in again.

### LV-AUT-003 No access to this entity

- **Means:** You can't open this entity, or it was removed from your access.
- **Kind:** Not allowed
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** Your account can't open this entity. Please ask your IT Admin to check your access.

**What to do:**

1. Check that the person's groups give access to this entity.
2. Check that the entity is switched on.
3. Ask the person to sign out and sign in again.

### LV-AUT-004 Choose an entity

- **Means:** You have access to more than one entity; choose one.
- **Kind:** Refused
- **Who acts:** Person
- **HTTP status:** 403
- **Support tells the customer:** You have access to more than one entity. Please choose the one you want to work in.

**What to do:**

1. Choose the entity you want to work in from the list.
2. You can switch entity later with the entity switch at the top right.

### LV-AUT-005 Entity not active

- **Means:** This entity is switched off or not set up yet.
- **Kind:** Not allowed
- **Who acts:** Platform Ops
- **HTTP status:** 403
- **Support tells the customer:** This entity is switched off or not set up yet. Please ask the platform operations team about it.

**What to do:**

1. Check the entity's status.
2. Finish its set-up or switch it on, if it should be in use.
3. Tell its users once it is active.

### LV-AUT-006 Not allowed

- **Means:** Your role doesn't allow this action.
- **Kind:** Not allowed
- **Who acts:** Business Admin, IT Admin
- **HTTP status:** 403
- **Support tells the customer:** Your role doesn't allow this action. If you should be able to do it, please ask your Business Admin or IT Admin.

**What to do:**

1. Check which role the person has and which role the action needs.
2. If the person should be able to do it, give them that role.
3. Ask the person to sign out and sign in again.

### LV-AUT-007 Sign-in isn't working right now

- **Means:** The login system's settings don't match LexaVault's, or it can't be reached. The IT Admin has the details.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** Sign-in isn't working because LexaVault and the login system don't match or can't reach each other. Please give your IT Admin the reference number.

**What to do:**

1. Find the reference number in LexaVault's log: it gives the exact reason.
2. Compare the login system's settings with LexaVault's under Sign-in (issuer, audience, groups).
3. Check that LexaVault can reach the login system, then ask the person to sign in again.

### LV-AUT-008 Integration client not allowed

- **Means:** The source system's client isn't linked to an enabled connection for this entity, or is using another connection's case.
- **Kind:** Not allowed
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** The source system isn't allowed to work on this entity or this case. Please have your IT Admin check its connection under Integrations.

**What to do:**

1. Under Integrations, check that the source system's client is linked to an enabled connection for this entity.
2. Check that the source only works on cases its own connection created.
3. Ask the source to send again.

### LV-AUT-009 Sign-in didn't complete

- **Means:** The browser's sign-in with the login system failed part way.
- **Kind:** Not allowed
- **Who acts:** Person, IT Admin
- **HTTP status:** —
- **Support tells the customer:** The sign-in stopped part way. Please go back to the LexaVault start page and sign in again; if it repeats, tell your IT Admin.

**What to do:**

1. Person: go back to the LexaVault start page and sign in again.
2. If it fails again, close all LexaVault tabs and try once more.
3. IT Admin: if it keeps failing, check LexaVault's settings in the login system and under Sign-in.

### LV-AUT-010 Feature not switched on

- **Means:** This feature isn't switched on for your entity.
- **Kind:** Set-up
- **Who acts:** Platform Ops
- **HTTP status:** 403
- **Support tells the customer:** This feature isn't switched on for your entity. Please ask the platform operations team whether it should be.

**What to do:**

1. Check whether this entity should have the feature.
2. If so, switch it on for the entity.
3. If not, tell the person it isn't available for their entity.

### LV-AUT-011 Certificate came from an unknown address

- **Means:** A sender certificate was passed on by an address that isn't one of the configured proxies, so the request was refused.
- **Kind:** Not allowed
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** Your system's request came through an address LexaVault doesn't take certificates from, so it was refused. Please have your IT Admin check how your system reaches LexaVault.

**What to do:**

1. Check that the sender reaches LexaVault only through the front end (proxy), not directly.
2. Check that the proxy's address is in LexaVault's trusted proxy setting.
3. Send the request again.

### LV-AUT-012 Sender certificate not accepted

- **Means:** This connection needs the sender's certificate as well as its sign-in, and none came, or it isn't on the connection's list, or it has expired.
- **Kind:** Not allowed
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** Your system's request was refused because its certificate wasn't accepted for this connection. Please check that your system sends the certificate agreed with the IT Admin and that it hasn't expired.

**What to do:**

1. Check that the sender sends its client certificate.
2. Check that the certificate is the one added to the connection and that it hasn't expired.
3. If the sender has a new certificate, add it to the connection and switch to it.

## LIC: licence

### LV-LIC-001 No licence installed

- **Means:** No licence is stored for this installation.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** No licence is stored for this installation. Please have your IT team store the licence file you received.

**What to do:**

1. Ask your IT team to store the licence file you received, with the licence command (install guide: Setup).
2. Ask sources to send again any cases that were refused meanwhile.

### LV-LIC-002 Licence expired

- **Means:** The licence has expired, its grace period is over, or it hasn't started yet. No new cases are taken in; cases already in LexaVault are finished.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** The licence isn't in force, so no new cases are taken in; cases already in LexaVault are finished. Please have your IT Admin check its dates and get a renewed licence if needed.

**What to do:**

1. See the licence's dates under Admin, Licensing.
2. Get a renewed licence from your supplier and ask your IT team to store it with the licence command. No restart is needed.
3. Ask sources to send again any cases that were refused meanwhile. Watched folders and polling go on by themselves.

### LV-LIC-003 Licence not valid

- **Means:** The licence can't be read or trusted, or it doesn't cover this entity.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** The licence can't be read or trusted, or doesn't cover this entity. Please have your IT team store the original licence file again and send us the licence's own code if it is still refused.

**What to do:**

1. Ask your IT team to read the licence's own code in Support, Status.
2. Store the original licence file again with the licence command. If the entity isn't in it, ask your supplier for a licence that lists the entity.
3. If it is still refused, get a new licence file from your supplier.

### LV-LIC-004 Licence doesn't include this

- **Means:** The licence doesn't cover LexaVault.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** The stored licence doesn't cover LexaVault. Please have your IT Admin check what it covers and ask your supplier for one that does.

**What to do:**

1. See what the licence covers under Admin, Licensing.
2. Ask your supplier for a licence that covers LexaVault, and ask your IT team to store it with the licence command.

## CFG: settings

### LV-CFG-001 Setting not valid

- **Means:** A value breaks its rule; the message names the field and the allowed range.
- **Kind:** Refused
- **Who acts:** Admin who saved it
- **HTTP status:** 400
- **Support tells the customer:** A setting wasn't saved because its value isn't allowed. The message names the field and the allowed range.

**What to do:**

1. Read the message: it names the field and the allowed range.
2. Correct the value.
3. Save again.

### LV-CFG-002 Case fields not set up

- **Means:** The entity needs active case fields with exactly one Primary.
- **Kind:** Set-up
- **Who acts:** Business Admin
- **HTTP status:** 400
- **Support tells the customer:** This entity's case fields aren't set up completely. Please have your Business Admin make sure exactly one active field is Primary.

**What to do:**

1. Open Case fields.
2. Make sure at least one case field is active and exactly one is marked Primary.
3. Save, then ask sources to send again any cases that were refused.

### LV-CFG-003 Connection settings not valid

- **Means:** A connection's settings are missing, duplicated or not allowed (for example a private address).
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** 400
- **Support tells the customer:** The connection's settings are missing, duplicated or not allowed. The message says which one; please have your IT Admin correct it.

**What to do:**

1. Read the message: it says which setting is wrong.
2. Fill in what is missing, use a name and client that no other connection uses, and use an address LexaVault is allowed to call.
3. Save again.

### LV-CFG-004 Connection test failed

- **Means:** Testing the connection failed; the details say at which step.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The connection test failed. Please have your IT Admin read the details, which say at which step, and fix that step.

**What to do:**

1. Read the details: they say at which step the test failed.
2. Fix that step (address, sign-in, network, or the other system itself).
3. Run the test again.

### LV-CFG-005 More than one main export destination

- **Means:** Only one enabled main export destination is allowed per entity.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 409
- **Support tells the customer:** Only one main export destination can be switched on for each entity. Please have your IT Admin choose one.

**What to do:**

1. Under Integrations, decide which connection is this entity's main export destination.
2. Switch the other one off.
3. Save again.

### LV-CFG-006 Split rule not valid

- **Means:** A split rule is incomplete, duplicated or points to a missing destination.
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** 400
- **Support tells the customer:** A split rule is incomplete, repeats another or points to a missing destination. Please have your IT Admin correct it.

**What to do:**

1. Fill in every field of the rule, and remove any rule that repeats another.
2. Point the rule to a destination that exists, is switched on and sends out.
3. Save again.

### LV-CFG-007 Watched folder not set up for this entity

- **Means:** The watched folder belongs to another entity or isn't set up.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** The watched folder belongs to another entity or isn't set up. Please have your IT Admin check which entity it is for.

**What to do:**

1. Check which entity the watched folder is set up for.
2. If it should be this entity, set it up for this entity.
3. Otherwise, work with the watched folder from the entity it belongs to.

### LV-CFG-008 Login system settings not valid

- **Means:** The draft login settings are incomplete or failed their test.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 400
- **Support tells the customer:** The draft login settings are incomplete or failed their test. Please have your IT Admin complete them and run the test again.

**What to do:**

1. Under Sign-in, complete the draft login settings.
2. Run the test and fix what it reports (for example the issuer address).
3. Activate the draft once the test passes.

### LV-CFG-009 Scanner settings not valid

- **Means:** A scanner setting is out of range.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 500
- **Support tells the customer:** A scanner setting is outside its allowed range. Please have your IT Admin correct it in the Scan Bridge.

**What to do:**

1. Check the scanner settings in the Scan Bridge (source, resolution, page limit, time limit) against their allowed ranges.
2. Correct the value that is out of range.
3. Restart the Scan Bridge.

### LV-CFG-010 Connection switched off

- **Means:** The connection is disabled or not of the right kind.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 403
- **Support tells the customer:** The connection is switched off or isn't the right kind for this action. Please have your IT Admin check it under Integrations.

**What to do:**

1. Under Integrations, check that the connection is switched on.
2. Check that it is the right kind of connection for this action (for example a polling source).
3. Try again.
### LV-CFG-011 Support action not possible now

- **Means:** The case or incident isn't in a state that allows this action (for example the incident is closed).
- **Kind:** Refused
- **Who acts:** IT Admin
- **HTTP status:** 409
- **Support tells the customer:** The case or incident can't take this action in its current state. Please reload the page to see its state.

**What to do:**

1. Reload the page to see the case's or incident's current state.
2. Holds and restarts are only for cases that stopped and were never exported; a closed incident allows no more actions.
3. If the case needs work again, open it from Support while it still shows a problem.

### LV-CFG-012 Sensitive field needs the key service

- **Means:** A sensitive case field is kept only encrypted, and no key service is set up here.
- **Kind:** Set-up
- **Who acts:** Business Admin, IT Admin
- **HTTP status:** 400
- **Support tells the customer:** A sensitive case field can't be used until the key service is set up. Please save the field without Sensitive, or ask your IT team to set up the key service.

**What to do:**

1. Save the field without **Sensitive**, or ask your IT team to set up the key service first (`docs/install/KEY_SERVICE.md`).
2. Nothing was saved.

### LV-CFG-013 Can't be a case field

- **Means:** A locked item (Social Security Number, card number, CVV, PIN) is never kept as a case field.
- **Kind:** Refused
- **Who acts:** Business Admin
- **HTTP status:** 400
- **Support tells the customer:** This item is always removed from documents and can't be kept as a case field. Please have your Business Admin remove it from the list.

**What to do:**

1. Remove the field from the list. Locked items are always removed from documents and never kept beside them.
2. If the field is something else, give it a name that says so.

### LV-CFG-014 Case field or redaction item, not both

- **Means:** The same item is redacted in this entity and named as a case field.
- **Kind:** Refused
- **Who acts:** Business Admin
- **HTTP status:** 400
- **Support tells the customer:** An item can be redacted or kept as a case field, not both. Please have your Business Admin decide which for this entity.

**What to do:**

1. Decide for this entity: either the item is redacted, or it is kept as a case field.
2. To keep it as a case field, switch the item off under Safe policy first. To redact it, remove the case field first.
3. Save again.

### LV-CFG-015 Case field can't change any more

- **Means:** The case field has values, so its type, Sensitive, Primary and several-values settings stay as they are.
- **Kind:** Refused
- **Who acts:** Business Admin
- **HTTP status:** 400
- **Support tells the customer:** The field already has values, so these settings can't change any more. Please have your Business Admin add a new field instead.

**What to do:**

1. Leave these settings as they were, or add a new field with the new settings and switch the old one off.
2. Existing values stay with the old field.

### LV-CFG-016 Client certificate can't be used

- **Means:** The connection's client certificate is missing, expired, not valid yet, or its keystore can't be read (file, password or alias).
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** 400
- **Support tells the customer:** LexaVault has no client certificate it can use for this connection. Please have your IT Admin check the connection's client certificates.

**What to do:**

1. Open the connection's Client certificates and check the dates of the certificate in use.
2. Check that the keystore file is in the secret folder, and that the password reference and alias are right.
3. If it has ended, add the renewed certificate as the next one and switch to it.

### LV-CFG-017 Client certificate refused

- **Means:** The far end refused the connection's client certificate during the secure connection.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** The system LexaVault connects to didn't accept its client certificate. Please have your IT Admin check with that system's team.

**What to do:**

1. Ask the other side's team whether they trust this certificate and its issuer (compare the fingerprint).
2. If you have just switched, add the earlier certificate again as the next one and switch back while it is still valid.
3. Use Test next to check a certificate before switching to it.

## SYS: system

### LV-SYS-001 Something went wrong

- **Means:** An unexpected error. Give IT the reference number shown.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** 500
- **Support tells the customer:** An unexpected error happened. Please send us the reference number and the time, and tell us what you were doing, without any document content.

**What to do:**

1. If you are not IT: try once more, and if it fails again, give IT the reference number and the time.
2. IT Admin: find the reference number in LexaVault's log to see what failed.
3. If the log doesn't explain it, give support the reference number.

### LV-SYS-002 Storage not available

- **Means:** LexaVault can't read or write its document storage.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** LexaVault can't read or write its document storage. Please have your IT Admin check the storage, then retry the failed work.

**What to do:**

1. Check that the document storage is reachable, has free space and can be written by LexaVault.
2. Run the health checks.
3. Retry the failed work from Support, and ask sources to send again anything that was refused.

### LV-SYS-003 Database not available

- **Means:** LexaVault can't reach its database.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** LexaVault can't reach its database. Please have your IT Admin check that it is running and can be reached.

**What to do:**

1. Check that the database is running and can be reached from LexaVault.
2. Run the health checks once it is back.
3. Retry the failed work from Support.

### LV-SYS-004 Too much work queued

- **Means:** LexaVault couldn't take more work just now.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** LexaVault couldn't take more work at that moment. Please try again after a few minutes.

**What to do:**

1. Wait a few minutes, then try again.
2. If it happens often, check the server's load and add capacity.

### LV-SYS-005 Start-up setting wrong

- **Means:** LexaVault stopped at start because a setting is wrong; the log names it.
- **Kind:** Set-up
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** LexaVault didn't start because a setting is wrong. Please have your IT Admin read the start-up log, which names it.

**What to do:**

1. Read LexaVault's start-up log: it names the setting.
2. Correct the setting.
3. Start LexaVault again.

### LV-SYS-006 Health check failed

- **Means:** A part LexaVault needs (AI model, text reader, database, storage, destination) failed its check.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** A part LexaVault depends on failed its health check. Please have your IT Admin see which part it is and follow the steps for it.

**What to do:**

1. See which part failed its check.
2. Follow the steps for that part: AI model LV-AI-001, text reader LV-PRC-005, database LV-SYS-003, storage LV-SYS-002, destination LV-DLV-001.
3. Run the health checks again.

### LV-SYS-007 Temporary file left behind

- **Means:** A temporary file couldn't be deleted after a failure; IT should remove it.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** A temporary file couldn't be deleted after a failure and may hold document content. Please have your IT Admin find and delete it safely, and don't send it to us.

**What to do:**

1. Find the reference number in LexaVault's log: it gives the temporary file's id. The file is in LexaVault's temporary folder.
2. Delete the file safely. It may hold document content.
3. Check why it couldn't be deleted (access rights, a file still in use).

### LV-SYS-008 Item not found

- **Means:** The item asked for (a rule, a connection, a file) doesn't exist in this entity.
- **Kind:** Refused
- **Who acts:** Person, IT Admin
- **HTTP status:** 404
- **Support tells the customer:** The item asked for doesn't exist in this entity. Please reload the page and check the entity; if it should be there, send us the reference number.

**What to do:**

1. Reload the page: the item may have been removed by someone else.
2. Check that you are working in the right entity.
3. If the item should be there, give IT the reference number shown.

### LV-SYS-009 Unknown request

- **Means:** The address or method isn't one LexaVault offers.
- **Kind:** Refused
- **Who acts:** Source system
- **HTTP status:** 404 / 405
- **Support tells the customer:** The source system called an address or method that LexaVault doesn't offer. Please have its team check the call against the API documentation.

**What to do:**

1. Check the address and HTTP method against LexaVault's API documentation.
2. Fix the call in the source system and send it again. Nothing was taken in.

### LV-SYS-010 Key service not available

- **Means:** LexaVault can't reach its key service, so it can't open or store documents.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** LexaVault can't reach its key service, so it can't open or store documents. Please have your IT Admin check the key service, then retry the failed work.

**What to do:**

1. Check that the key service is running, unsealed and can be reached from LexaVault. The Support status page names the key service's own code.
2. Nothing is lost: retry the failed work from Support once it is back, and ask sources to send again anything that was refused.

### LV-SYS-011 Key service refused

- **Means:** The key service refused LexaVault, or the customer's keys are missing or switched off.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** The key service refused LexaVault, or the customer's keys are missing or switched off. Please have your IT Admin check it, and tell us first if this is part of a customer exit.

**What to do:**

1. Check LexaVault's login and policy in the key service, and that setup created the customer's keys (docs/install/KEY_SERVICE.md). The Support status page names the key service's own code.
2. After a customer exit this is expected: do not create the keys again.
3. Otherwise retry the failed work from Support.

### LV-SYS-012 Stored file not opened

- **Means:** A stored file has no record of how it is protected, or it was changed, so it was not opened.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** 502
- **Support tells the customer:** LexaVault didn't open a stored file because its protection couldn't be confirmed. Please don't retry; have your IT Admin find out what changed in the storage.

**What to do:**

1. Don't retry. Find out who or what changed the document storage or its records, for example a partial restore.
2. Restore the file from a backup that belongs to the same database, or ask the source to send the document again.

### LV-SYS-013 Waiting for the erase replay

- **Means:** The database was restored from a backup: no work is taken until the erase replay has run.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** The database was restored from a backup, so LexaVault takes no work until the erase replay has run. Please have your IT Admin run it.

**What to do:**

1. Check that the erase log location is mounted.
2. Run the erase replay once (docs/install/ERASE_LOG.md), then start LexaVault again.

### LV-SYS-014 Erase log not available

- **Means:** LexaVault can't use its erase log, so nothing is erased and no work is taken.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** LexaVault can't use its erase log, so nothing is erased and no work is taken. Please have your IT Admin check the erase log's location.

**What to do:**

1. Check that the erase log location is mounted and can be written by LexaVault. The Support status page names the erase log's own code (docs/install/ERASE_LOG.md).
2. Erasures that were waiting are done by themselves once it is back.

### LV-SYS-015 Request too large

- **Means:** The request's data (not a file) is larger than LexaVault takes, so it was not read.
- **Kind:** Refused
- **Who acts:** Source system, IT Admin
- **HTTP status:** 413
- **Support tells the customer:** The request's data is larger than LexaVault takes, so it was not read. Please send less at a time, or have your IT Admin check the limit.

**What to do:**

1. Send less in one request, for example fewer values or a smaller logo.
2. If the request is right, ask IT to raise securedoc.api.max-request-body.

### LV-SYS-016 Server just started

- **Means:** A LexaVault server started or stopped a moment ago, so documents are not stored for a few seconds.
- **Kind:** Waiting
- **Who acts:** Nobody
- **HTTP status:** 503
- **Support tells the customer:** A LexaVault server was started or stopped a moment ago, so documents are not stored for a few seconds. Please try again shortly; systems that send documents try again by themselves.

**What to do:**

1. Wait a few seconds and send again. Systems that send documents, and the watched folder, try again by themselves.
2. If it lasts longer than a minute, IT checks that only one LexaVault server uses a local-folder processing storage.

### LV-SYS-017 Saving the work failed

- **Means:** The database refused to save part of the work. This is a LexaVault fault, not an outage. IT has the details.
- **Kind:** Stopped
- **Who acts:** IT Admin
- **HTTP status:** 500
- **Support tells the customer:** LexaVault could not save part of the work for this case, so it stopped. Nothing was sent. Your IT Admin has the details and can retry it after the fix.

**What to do:**

1. Find the failure line in the log by the reference shown: it names the error type, the database's SQLSTATE and, when the database gives it, the table (for example type=JpaSystemException sqlState=22001 table=findings). It never holds the values.
2. Report it to LexaVault support with the reference and that line: a value too long (22001) or a refused rule (class 23) is a LexaVault fault, not a database outage.
3. After the fix, retry the case from Support (IT Admin). It is not retried automatically, because it would fail the same way.

### LV-SYS-018 Work waiting, nobody taking it

- **Means:** A processing stage has had work waiting for some minutes and no server is working on it. Cases wait at that stage. The log and Support › Status name the stage.
- **Kind:** System
- **Who acts:** IT Admin
- **HTTP status:** —
- **Support tells the customer:** Processing of this case is waiting on a step that isn't running. IT has been told and the case goes on by itself once it runs again.

**What to do:**

1. Look in Support › Status (Processing stages) or for the STAGE_NOT_TAKING_WORK line in the log: it names the stage, how long its work has waited and this server's live workers against the number set.
2. If a server shows fewer live workers than set, restart that server. Its waiting cases go on by themselves.
3. If no server runs that stage, start one, or set the stage's workers above 0 (Admin › Health, capacity).
4. Report the log line to LexaVault support. Nothing is lost: the work waits until a worker takes it.

### LV-SYS-019 Antivirus not answering

- **Means:** The antivirus didn't answer or couldn't scan the file, so the file was not taken in. It waits to be sent again; nothing is taken in unscanned.
- **Kind:** Waiting
- **Who acts:** IT Admin
- **HTTP status:** 503
- **Support tells the customer:** The file couldn't be checked for viruses just now, so it was not taken in yet. IT has been told; send it again in a while, or wait: a watched folder takes it by itself once the antivirus answers.

**What to do:**

1. Check that the antivirus named in securedoc.intake.antivirus (clamd or ICAP) is running and that LexaVault can reach its address.
2. Look for the ANTIVIRUS_SCAN_FAILED line in the log: it names the antivirus kind and why the scan failed.
3. Once the antivirus answers, files from a watched folder are taken in by themselves; a file sent through the API or the upload screen has to be sent again.
