# P1-A S5: every key under the customer key rewrapped after a rotation

Branch `p1/A-S5-rewrap-stored-files` from `next` (`f36583b3`).

- Design chat 08:32: "S5: yes (`--rewrap-stored-files`, resumable, guarded update, counts only, KEY_SERVICE.md steps)."
- Design chat 09:33: "the rewrap command must cover every envelope wrapped with the customer key (stored files and sensitive case field values, and any other you find; list them all in the report). Raising the minimum key version is refused while anything still sits under an older one."

## What was wrong

After the wrapping key was rotated, everything wrapped with it kept its old version. The older versions could never be switched off while documents and cases were kept. KEY_SERVICE.md said so and offered no way out.

## Everything wrapped with the customer key (the list asked for)

This was checked against LexaVault's code and against every platform-core 1.3.0 module that refers to the key service or a cipher (crypto, crypto-spring, fields, integration, erase-log, monitoring, setup).

| What | Where | Covered |
|---|---|---|
| Each stored file's data key: originals, copies, working files, case instructions, find results | `stored_files.wrapped_key` (`StreamCipher`) | yes, `StoredFileRewrap` |
| Each case-field record's data key; the sensitive values (`fld_value.sealed_value`) are sealed under it | `fld_record.envelope` (`RecordCipher`, platform-core fields) | yes, `CaseFieldRewrap` through platform-core's `FieldValues.rewrap` |
| Client certificates (platform-core `IntegrationCredentials`) | LexaVault gives it no value cipher (`ConnectionCertificates.java:83`); keystores are files | nothing sealed |

**Not wrapped, so not rewrapped:** the keyed fingerprints. These are case-field search and key fingerprints, findings' `value_fingerprint`, and the erase log's chain MAC. They are one-way HMACs under the separate **fingerprint** key. KEY_SERVICE.md says to keep that key's older versions.

## What changed

- `java -jar lexavault.jar --rewrap-keys` (`RewrapKeysCommand`), in the style of `--activate-first-entity`.
  - It uses the app's own settings and takes no work (`EraseLogWorkGate`).
  - The name was `--rewrap-stored-files` until the scope widened; renaming it is a PERMISSION to the design chat (20 Dec 09:4x).
- `StoredFileRewrap` takes, per customer, each `stored_files` record whose key version is below the newest, in batches of 500 by key:
  - `StreamCipher.rewrap` wraps the data key again; the file is never read or written.
  - One update, guarded by the old wrapped key. A record the app changed meanwhile is left as it is and counted.
- `CaseFieldRewrap` picks each `fld_record` whose envelope's version is below the newest, in batches of 500, and calls platform-core's `FieldValues.rewrap`. That call saves the record through platform-core's own store; LexaVault writes no platform-core table.
- Both are resumable: only what is still old is taken.
  - A record that can never be rewrapped is counted and passed: its version is switched off, its key is not valid, or it belongs to another customer or key service.
  - A key service that is down or refuses stops the run.
- One audit record per entity, `KEYS_REWRAPPED` (new audit action, with its words on the Audit screen). It holds counts only, for files and for case-field records.
- At the end the command prints `OLDEST_KEY_VERSION_IN_USE=` and `NEWEST_KEY_VERSION=`. Exit codes:
  - 0 `DONE`: every key is on the newest version.
  - 1 `STOPPED`: run it again.
  - 1 `NOT_ALL_REWRAPPED`: something is still older; it says how far the minimum may go.
  - 2 `REFUSED`: no key service.
- KEY_SERVICE.md "Rotation" now has the steps: rotate, run the command, raise the minimum only up to the oldest version in use.
- No schema change, no setting, no new dependency.

## "Raising the minimum is refused": not fully possible in LexaVault (QUESTION 20 Dec, open)

IT raises the minimum key version in the key service itself. Neither platform-core's key service interface nor its setup command has a "raise minimum" step, so LexaVault has no point where it could refuse.

- Built here: the oldest version in use, and the steps that say to raise only up to it.
- Proposed to the design chat: a daily and start check that tells IT at once when the minimum is above the oldest version in use. It waits for a yes.
- Proposed for platform-core: a "raise minimum" operation that asks each product for its oldest version in use and refuses above it. That would be the true refusal.

## Proof

- PostgreSQL tests on a throwaway container (`postgres:16-alpine`, port 55433, CI-only test credentials, stopped after):
  - `StoredFileRewrapPostgresTest` 2/2: every stored file of the entity moves to the newest key version and still reads back; a file changed meanwhile (simulated by a key service that changes the row during the call) is counted, not overwritten.
  - `CaseFieldRewrapPostgresTest` 1/1: sensitive case field values move to the newest version through platform-core and still read back; a second run finds nothing to do.
  - `RewrapKeysCommandTest` 4/4 (no key service refused; stopped; not all rewrapped; done) and `ProtectionRulesTest` 7/7 (`--rewrap-keys` takes no work).
- New code, so there is no run against old code.
- `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: domain 257, application 1763, infrastructure 744 (134 skipped), api 1831 (240 skipped), 0 failures.
- Frontend `auditRules.ts`: one new wording for the `KEYS_REWRAPPED` audit record; `node --experimental-strip-types --test src/studio/admin/auditRules.test.ts` 19/19.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Look fix: a value changed during the run, and any other failure

A case field record the app saved or erased while the run rewrapped it made platform-core refuse the save (`VALUES_CHANGED_MEANWHILE`, `VALUES_RECORD_UNKNOWN`), and the whole command ended before writing any audit record, also for the files already rewrapped.

- Those two answers now count as changed meanwhile; the app's write stands and the run goes on. The app's save keeps the record's data key, so that record stays on its old version until the next run takes it (the command then says NOT_ALL_REWRAPPED).
- Any other failure in either part ends the run with its counts kept (`Result.failedWith`, the failure's kind only). The audit records are written for what was done, then `FAILED: <kind>`, exit 1.
- Tests (throwaway PostgreSQL): `aRecordTheAppSavesMeanwhileIsCountedAndTheRunGoesOn` (1 rewrapped, 1 changed meanwhile; the next run takes the second), `anUnexpectedFailureKeepsTheCountsOfWhatWasDone`; CaseFieldRewrapPostgresTest 3/3, StoredFileRewrapPostgresTest 2/2. `aDatabaseFailureEndsTheRunWithExitOneAndOnlyItsKind`: RewrapKeysCommandTest 5/5.
- My first version of the new test expected the app's save to use the newest key version; it keeps the record's data key, so the assertion was wrong, not the code. Changed the test to say what happens, said here.
- api suite: domain 257, application 1763, infrastructure 744 (134 skipped), api 1834 (242 skipped), 0 failures. These tests can't run against the old code (they use the new `failedWith`).

## Maps

- 07: the command row, the tests, and the file sizes. The `EraseLogWorkGate` refs were shifted once in maps 07, 09, 16 and REGISTER.
- check-refs: 0 broken.

No other product's name or behaviour in code.
