# 0273: the live 3-server check

Date: 2026-12-07. Queue B. From the owner, in B's session at 15:01: "run the live 3-server check now".
Branch: `test/0273-cluster-check`. It is a test branch, not for `next`.
Jar: the one the owner tested on `next` `930977ea` (`secure-document-platform/backend/securedoc-api/target`).

## Result

`Invoke-ClusterCheck.ps1`: **PASS, 17 of 17**. Run folder: `%TEMP%\lexavault-0273-cluster\20261207-153430`.

| Check | Result |
|---|---|
| Server names | `<host>-18181`, `-18182`, `-18183`: three different names; STARTUP_SETTINGS shows `watchedFolderCoordination=on runOnce=on stop=graceful/30s` |
| Readiness | UP on all three servers |
| One scanner | one watched-folder lease, held by the first server |
| Run-once, three servers | every server skipped the job while this script held its lock |
| Takeover | the lease holder was killed with no clean-up, with 10 of 24 drops taken. Another server took the lease 7 s later, fencing token 1 → 2 |
| Once each | 24 drops made 24 cases; no drop made two cases |
| Finished | all 24 cases ended, waiting in Review (see below), 306 s after the kill |
| Finished once | 24 cases finished across the servers; none finished twice |
| Run-once after the kill | both remaining servers skipped a held job |
| nginx | the sample config passes `nginx -t`. Through nginx, 12 GETs with one server dead gave 200 ×12, and `/actuator/health` gave 404 |

Both throwaway containers, `lexavault-0273-cluster-pg` and `lexavault-0273-cluster-nginx`, were removed. The AI was the stand-in, so no real value and no GPU were used.

## What changed: the check script only

The script had never run before this session. It had four faults:

1. **Node names.** The `local` profile names every server `LOCAL-APP-01` (`application-local.yml:27,99`). The script now passes both name settings blank, and the product treats blank as not set, so the check covers the shipped default (host-port).
2. **Lease owner.** The owner is stored as `<name>/<process instance>` (`WatchedFolderScheduler.java:295`). The script now compares only the name part.
3. **Run-once lock.** Windows PowerShell's `Start-Process` joins its arguments without quoting, so psql received the lock SQL in pieces, failed at once, and the lock was never held. The SQL is now quoted, and the check fails if the lock was not held for the full 15 s.
4. **openssl and `nginx -t`.** Both write to stderr even when they succeed, and under `Stop` that stopped the script. Their exit codes now decide.

**One expectation changed.** The script expected every case to end COMPLETED. With the stand-in AI, the final check's vision reading of the scanned page is "characters unsure", so it holds every case for a person (`CASE_FINISHED outcome=REVIEW reasons=FINAL_CHECK:SSN`). That is the product failing closed. COMPLETED and waiting in Review now both count as ended; a case still in processing does not. A new check confirms that each case finished exactly once across the servers' JSON logs. **Owner, 2026-12-08 08:24 (through the design chat):** yes, a case held in Review counts as finished; it is the correct end state.

## Runs

| Run | Result |
|---|---|
| 1 | stopped at the naming checks (fault 1) |
| 2 | stopped at the one-scanner check (fault 2) |
| 3 | names, readiness, one-scanner, takeover and once-each passed; run-once failed twice (fault 3), finished failed (the expectation); stopped at nginx (fault 4) |
| 4 | all 17 checks passed |

## Note (no change)

Two servers started with the `local` profile and no `SECUREDOC_NODE_ID` share one name. Customer installs do not use that profile, and the repo's cluster start scripts (`Start-LexaVault-PerformanceCluster*.ps1`) set each server's name.

No other product's name or behaviour in code.
