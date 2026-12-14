# Test every way a document can come in

One command tries all the ways LexaVault takes documents in, and prints what happened to each.

## Run it

1. Docker Desktop is running.
2. Double-click `Run-IntakePaths.cmd`, or from the repository root:

```
node test-tools\intake-paths\intake-paths.mjs
```

It takes about 5 minutes. The last line before "Details" is the answer: **ALL PASS**, or how many failed.

It does not touch your local LexaVault, its database or its folders. It starts its own database, app and Scan Bridge, uses made-up documents, and stops them all at the end.

### Before the first run

Build once, from the repository root: `.\Build-LexaVault-All.ps1` (again after each code change). If you forget, the run says "not built yet" and stops. Node 22, Java 21 and Docker are needed; they are already on this machine.

## What it tries

| Way in | How |
|---|---|
| Manual upload | as the New case screen does |
| Watched folder, with trigger | a folder with a PDF and its `manifest.json` |
| Watched folder, no trigger | the same without `manifest.json`: LexaVault must wait; the file comes later |
| File polling | LexaVault fetches from a small test source system |
| Migration work list (task 0308) | a list of contracts on a polling source marked Migration: LexaVault asks the test source for each one; a found contract becomes a migration case, an unknown one is "not found", a row for another entity is refused, a busy or cut answer waits and is tried again; a second list skips a contract already migrated |
| Scanner bridge (simulated) | the Scan Bridge with its simulator, no scanner needed |
| API | another system sends the document, with and without a password |

## What it checks for each

| Check | A PASS means |
|---|---|
| Accepted | a good PDF is taken in |
| Processed | it is redacted and exported (COMPLETED) |
| Names the entity | the case is stored under the demo entity, and another entity can't open it |
| Wrong type | a text file, and a text file called `.pdf`, are refused |
| Too big | a file over the limit, or with too many pages, is refused |
| Password-protected | refused everywhere except the API with the right password |
| Unknown entity | refused, or left where it is; no case is made |
| Server full | the safety stop: "busy, try again later"; folders wait and are taken later |

Each refusal shows its `LV-` code. The meaning of a code is in `docs\api\error-codes.md`.

At the end it also checks that no redacted value and no password is in the database, the logs, the answers, the audit export or the printed result.

The made-up documents don't print the made-up case numbers. Since task 0156 the case-field check holds a case only on a clear difference, so a number that is not printed holds nothing. The line "Case field check (0107, 0156)" passes when the check ran for every exported case and held none. If one is held all the same, a stand-in reviewer keeps it as entered, with a reason, and the case goes on.

"Accept duplicate documents" (task 0223) is on by default: every arrival is its own new case, also a second scan or drop for the same contract, and a drop of copies is taken in again. The run checks that, then turns the setting off for the "One case per contract (duplicates off)" lines (task 0104: a later drop joins the case as its next batch, a drop of copies only is refused as already received, LV-INT-017, an API revision joins the same case), and turns it back on.

The app is started with standard reading (`SECUREDOC_READING_ENGINE=STANDARD`): the run starts no reading service, and it tests the ways in, not reading.

## If something fails

Send the printed result and the folder named after "Details" (it holds made-up test values only). If it says the container `lexavault-0077-pg` exists already, another run is going, or the last one was closed half-way: wait, or run `docker rm -f lexavault-0077-pg`.
