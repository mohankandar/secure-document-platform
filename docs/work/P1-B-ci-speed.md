# P1-B CI speed: fast run on fix branches, full run on batches, web scan in three parts

The design chat said yes on 20 Dec at 13:37: "CI-speed PROPOSAL: yes, option (a), all five parts". Branch
`p1/B-ci-speed`, from next `a6c5018e`. CI configuration and one test tool only; no product code.

## What changed

1. **Fast run and full run (parts 1 and 2).** A first job, `scope`, decides which run this is.
   - **Full run:** `next`, `main` and `merge/*` when started by hand, and every pull request or push. Every job runs,
     as today.
   - **Fast run:** any other branch started by hand (the fix branches). It runs:
     - `backend` without the PostgreSQL tests (`LEXAVAULT_TEST_PG_URL` is empty; every PostgreSQL test needs it to
       match `jdbc:postgresql:.*`) and without the data dictionary step;
     - `frontend` with two legs: auth/vocabulary/ui-framework/oidc-signin, and tablet;
     - `security-scans` with the scan-gate test, gitleaks, Semgrep and npm audit (Trivy and npm audit are now two
       steps);
     - `product-names`.
   - **Full run only:** `build-script`, `web-scan` and the a11y legs.
   - `ci-passed` lets `build-script` and `web-scan` be skipped in a fast run only. A skipped job in a full run fails it,
     and so does a `scope` job with no answer.
2. **Caches (part 3).**
   - Playwright's browsers were already cached, by the lock file's hash. My proposal said they were downloaded on
     every run, and that was wrong.
   - The ZAP image is now pulled in its own step, so the log shows how long the pull takes. It is not cached yet: I
     report the pull time from the first full run, and the design chat decides whether a cache is worth it.
   - **The 11-minute jar build was a cache scope, not a broken key.**
     - On 20 Dec, the batch run 50651941539 asked for the cache for its poms (`7f013c…`). It got a fallback instead:
       `573d8…`, saved on `main` on 14 Dec by run 49300233833.
     - GitHub lets a run restore only caches saved on its own branch or on the default branch, `main`. It was
       `merge/p1-batch1`'s first run, so the only caches it could see were `main`'s, and `main` has had no run since
       14 Dec.
     - Maven then downloaded what the poms had changed since 14 Dec, silently, because the step ran with `-q`.
     - Run 50641114886 on `p1/B-audit-written-with-action` built the same jars in 31 s: it restored the cache an
       earlier run on its own branch had saved.
     - The step now runs without `-q`, so the next time shows what is downloaded.
     - **Left as it is (design chat 14:07, option (d)).** A fresh cache on `main` would need `main` brought up to
       `next`, or `next` as the default branch (a run on `main` builds `main`'s own older poms, so it would not
       help). The design chat chose neither: a branch's first run already meets the 15-minute target (below), and
       its later runs reuse the branch's own cache.
3. **The web scan in three parts (part 4).**
   - The jobs run side by side: `web-scan (baseline)`, `web-scan (api-1of2)` and `web-scan (api-2of2)`.
   - `test-tools/web-scan/scan-parts.mjs` decides what each part does:
     - `WEB_SCAN_PART` picks the part;
     - an api part scans every second path of the API description, in name order, with the rest of the description
       kept;
     - an unknown part, or a description with no paths, is refused, so a typo can't scan nothing and pass.
   - ZAP's limit is 15 minutes a part (`WEB_SCAN_MAX_MINUTES`).
   - Run locally without `WEB_SCAN_PART`, `web-scan.mjs` does what it did before.
4. **Timeouts (part 5).** Every job stops at 30 minutes: backend was 45, web-scan 60. `scope`, `product-names` and
   `ci-passed` stop at 5.
5. Docs: `docs/install/ci.md` has a new section, "Fast run and full run", and an updated job table. Map 14 has Flow 3
   rewritten and the tools table updated.
   - Every `ci.yml` line reference in maps 09, 10, 13b, 14 and 15 and in CLEANUP is set to its real line. Many were
     already wrong on next, because `ci.yml` had grown since they were written.
   - The `web-scan.mjs` references in maps 10 and 14 and in REGISTER are shifted to the new lines.

## What was run

| Check | Result |
|---|---|
| `node --test test-tools/web-scan/scan-parts.test.mjs` | first without `scan-parts.mjs`: fails (no module). Then 7 pass, 0 fail |
| `node --check test-tools/web-scan/web-scan.mjs`; `WEB_SCAN_PART=api-3of2 node test-tools/web-scan/web-scan.mjs …` | syntax ok; the part is refused before anything starts (exit 2) |
| `ci.yml` parsed with SnakeYAML 2.7 (from the Maven cache): every job's `timeout-minutes`, `needs` and `if` printed | as intended: 30 or less everywhere |
| The `scope` script run with bash for 7 cases | fast on a hand-started `p1/…` or `fix/…` branch (2 legs); full on `merge/…`, `next`, `main`, a pull request and a push to `main` (4 legs); the matrix is valid JSON with `build` as a boolean |
| The `ci-passed` script run with bash for 7 cases | passes: a fast run with the full-run jobs skipped; a full run all green. Fails: a full run with a job skipped; a fast run with web-scan failed or backend skipped; scope failed; web-scan cancelled |
| Every `@EnabledIfEnvironmentVariable` in `backend/` | 85 use `jdbc:postgresql:.*`; the others name other variables; an empty value matches none |
| `python docs/architecture/maps/check-refs.py .` | 7676 references, 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean (3031 files) |

The fast run on this branch, its first run (50665876437 on `f3c591d8`): green in 10 min 21 s. Jobs: scope 2 s,
product-names 6 s, security-scans 1.3 min, tablet 5.7 min, backend without the PostgreSQL tests 6.7 min, the
auth/vocabulary/ui-framework/oidc-signin leg 10.1 min (now the longest); `ci-passed` green with `build-script` and
`web-scan` skipped.

## After the looks

A looked at 14:30 (`a6c5018e..b4601aaf`) and C at 15:30 (`origin/next...5715047f`, agreeing with A).
- **Must (A): a fast run's green could stand in for the full run.** The required check is the name `ci-passed`, and
  required checks go by commit and name. A batch reaches `next` by fast-forward, so `next`'s head is often a fix
  branch's commit with a green fast run, and the round pull request would show the required check green before its
  own full run ended. **Fixed:** the last job is named `ci-passed` only in a full run, `ci-passed-fast` in a fast run
  or when `scope` gives no answer (then the required check stays missing). Said in `docs/install/ci.md` and map 14.
- **Should (A): CI never ran `scan-parts.test.mjs`.** **Fixed:** each web-scan part runs it before the scan.
- **Note (A):** a ZAP scan that reaches its time limit still passes, as before. The full run's report gives each API
  part's scan time; a part at 15 minutes means paths were left unscanned.
- **Note (C), not from this change:** `ReviewFoundTextReaderTest.afterTheStoredTextIsGoneTheQueueShowsTypeAndPageOnly`
  is flaky: it checks that the item's text holds no `0193`, and the text's random UUIDs hold those digits now and
  then (fast run 50675494740 met it). Fixed on its own branch.

## Maven Central's 429s (design chat 16:07: yes, CI config only)

The fast run on `ba58ce62` (50676704626) took 18.5 minutes, 15:35:25-15:53:55 ET. Its backend's `mvn verify` waited
7 minutes between "Scanning for projects" and the first module, with nothing downloaded.
- **What happened:** Maven Central answered 429 to two requests, `.meta/prefixes.txt` and a HEAD for platform-core's
  `platform-bom-1.3.0.pom`. Each went through the 6 retries.
- **Diagnostic run:** 50680804895, on the scratch branch `scratch/B-maven-diag`, which is never merged.
  - The runners' Maven is **3.10.2**. Its resolver 2 prefix filter, on by default, fetches Central's prefix file.
  - After denying a path, the filter "verifies" the denial with a request. The log reads: "Verification of denied
    path com/documentplatform/platform/platform-bom/1.3.0/... against central ... failed (404)", from
    `PrefixesRemoteRepositoryFilterSource.remoteRepositoryServesPath` (resolver setting
    `aether.remoteRepositoryFilter.prefixes.verifyDenied`, default on).
  - Locally, Maven 3.9.16 makes none of these requests.
- **Fix:** CI settings only, no dependency change.
  - `-Daether.remoteRepositoryFilter.prefixes=false`: no prefix file fetched and no denial verified, as on Maven
    3.9.
  - A groupId filter lets the platform-core repository serve only `com.documentplatform.platform` and
    `com.documentplatform.identity`. The filter file is `.github/maven-filters/groupId-github-platform-core.txt`.
  - Locally: a first try with `com.documentplatform` broke the BOM import, because the filter matches exact groups.
    With the two exact groups, `mvn -B validate` and a full build without tests
    (`mvn -B -q -Pdev-build -DskipTests install` with the same flags) succeed (exit 0).

- **A's look (16:46): passed, one should, one note.** Should: the groupId filter cannot keep Central from serving
  platform-core's groups. Taken: a backend step reads each platform-core file's recorded origin
  (`_remote.repositories`) and fails on any other repository, or when none was resolved. Proved on a throwaway folder
  before commit: two files from `github-platform-core` pass (exit 0); one more line `>central=` fails (exit 1,
  naming the file); no files at all fail (exit 1). Note taken: ci.md now says only a renamed group would need adding.
  The first fast run with the step (50684915158 on `6c6acf51`) failed it: Maven 3.10 on the runners records the
  origin as `github-platform-core-8e0afa53...` (the name plus a 40-hex hash of the address), all 50 files. The step
  now accepts the name with or without that hash; proved on the folder again: the plain and hashed names pass,
  `central=` and `github-platform-core-evil=` fail. Fast run 50687139070 on `567a2172`: green, the step checked 26
  folders.
- **D's look (17:55, for A): passed, one should, two notes; all three taken.** Should: accept only this address's
  hash, not any 40 hex (a repository declared with the same id and another address would record another hash). The
  hash is the SHA-1 of the repository address (`8e0afa53...` = SHA-1 of the address in `backend/pom.xml`, checked),
  so the check computes it from the pom's one platform-core address. Note 1: a version folder holding a jar or pom
  with no record now fails. Note 2: the check is now one script, `scripts/ci/check-platform-core-origin.sh`, run in
  the backend job and in `security-scans` after its jar build (full run). Tests first, as `scan-gates.test.sh`:
  `check-platform-core-origin.test.sh`, 10 cases (plain and hashed names pass; another address's hash, one other
  hex digit, `central`, a look-alike name, a local install, a folder with no record, no files, a pom with no or two
  platform-core addresses all fail). Before the script existed: 0 passed, 10 failed. First version: 9 passed, the
  two-address case passed because the address pattern stopped at `/platform-core`; reading whole addresses fixed
  it: 10 passed, 0 failed.
- **Map 14's job ranges** (Flow 3, `(`:N-M`)` with no file named) were left at their `663a88f3` lines by the two
  commits before this one: the ref shifter leaves such bare refs alone, and check-refs only checks that the lines
  exist. Set again by mapping each from `663a88f3` to the same line now; every `ci.yml` ref in maps 09, 10, 13b, 14,
  15 and CLEANUP checked by printing the line it names.

Still to show, in this order:
1. A fast run with the filters: its backend builds the first module right after "Scanning for projects" (done:
   50683129052 on `663a88f3`, 16:36:01-16:46:27 ET, 10 min 26 s; 0.2 s from "Scanning for projects" to the first
   module; no 429 in the backend log).
2. A fast run on the fix commit reports only `ci-passed-fast` (done: 50676704626).
3. A full run on a `merge/*` commit with this change reports `ci-passed` and shows the three web-scan parts, the a11y legs, `build-script`,
   Trivy and the PostgreSQL tests all green (done: 50695462353 on `merge/p1-batch2` `591bcbbf`, below).
4. Then into next (done: next `591bcbbf`, 20 Dec 18:58).

## Proof 2, and the web scan's time limit

- **Full run 50695462353** on `591bcbbf`: green, 18:34:45-18:55:03 ET (20.3 min; the TLS branch's full run on the old
  setup took 44.5 min). The check is `ci-passed`. Backend 4833 tests, 0 failed, 10 skipped (the PostgreSQL tests
  ran); data dictionary step ran; Trivy 0 High or Critical on the three jars and the lock file; the origin step in both
  jobs, "26 folders, all from github-platform-core"; ZAP image pulls 15-40 s.
- **The two api parts ran about 18 minutes each against a 15-minute limit.** ZAP's own end of scan does not say
  whether the limit cut it, and the script printed only the alert table, so the parts most likely left rules unrun
  without failing.
- **Design chat 18:58 (b):** a part whose API scan did not run every rule to the end fails, and three api parts.
  - Proof of concept first, on the pinned ZAP image, against a throwaway target (a small node server and its own
    OpenAPI), with a hook (`zap_pre_shutdown`) saving `zap.ascan.scans` and each scan's rule progress:
    60 paths, limit 10 minutes: 31 s, progress 100, 21 of 21 rules `Complete`. 1500 slow paths, limit 1 minute:
    150 s, the scan still `FINISHED`, but progress 14 and 18 of 21 rules `Skipped`. So a cut scan is told by its
    progress and its rules, never by its state.
  - `scan-parts.mjs`: `ZAP_STATE_HOOK` (the hook's text) and `scanCompleteness(state)` (complete only at progress 100
    with every rule `Complete`; no saved state, no scan or no rule is refused). Tests first: 7 new in
    `scan-parts.test.mjs`, which failed before the code (the module had no such export); after, 14 pass. Both
    proof-of-concept cases run again with the committed hook and judge: `complete: true` (21 rules) and
    `complete: false` (progress 14, 18 not run).
  - `web-scan.mjs`: writes the hook beside the description, passes `--hook` to the API scan, prints each scan's
    minutes and whether the API scan ran every rule to the end, and fails the part when it did not, or when no state
    was saved.
  - `ci.yml`: `part: [baseline, api-1of3, api-2of3, api-3of3]`; the limit stays 15 minutes a part.
  - Map 10's bare `(:105-133)` (already past the end of `web-scan.mjs`, 121 lines, in next) is now
    `web-scan.mjs:105-136`.
- **C's look (19:24): no musts, one should, two notes; all taken.** Should: the out folder is reused, so a second
  local run could be judged on an earlier run's "complete" state. `clearEarlierResults` removes `baseline.json`,
  `api.json` and `ascan-state.json` before the scans; its test (red before: no such export) passes, 15/15. Note 1:
  ci.md said "three jobs"; now four. Note 2, when to add API parts: each part prints its minutes; when an api part
  takes more than about 12 of its 15 minutes, or one fails "NOT complete", go to `api-1of4`... (the split takes any
  n; one more line in the `ci.yml` matrix).
- **Full run on `34892f8c` (50700832587): every api part cut** (14-19% in 15 min). Design chat 19:53 (a): measure first;
  the finding is **D-047** (the API scan has never run whole).
- **Measured (scratch `merge/diag-B-web-scan`, never merged; run 50703970270, 6 jobs):** 72-95 requests in 15 min a part
  at 2 threads per host, 112-151 at 8; 3-4 of 21 rules started, each stopped at its own 3-minute limit; ~9-18 s a
  request. Threads were not the limit.
- **Cause, reproduced locally** (one api part, the documented Windows way, a throwaway PostgreSQL container of my own,
  removed after): 117 requests in 5 min, 4%. Thread dumps: ZAP's scanner waited in its Analyser for the app's
  response header; every request thread of the app was parked on logback's console lock, and the holder was blocked
  writing to stdout (each 404 logs a line). `web-scan.mjs` piped the app's output into the script and drained it from
  its event loop, and ran ZAP under `spawnSync`, which stops that loop for the whole scan: the pipe filled, and every
  request that logs waited until ZAP gave up. Not a product defect; every web scan since task 0051 ran this way.
- **Fix:** the app writes straight into `app.log` (`stdio` on a file handle). Local rerun, same jars, 15-min limit:
  `api 1 of 3: 0.8 min, every rule ran to the end (21 rules)`; ZAP's saved state: 7083 requests, progress 100, 21 of
  21 rules Complete, 69 paths; the app logged 6264 lines.
- Still to show: a full run on a `merge/*` commit with four parts, each api part "every rule ran to the end", or a
  part that fails and says how far it came (then more parts).

No other product's name or behaviour in code.
