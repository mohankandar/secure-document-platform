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
   Trivy and the PostgreSQL tests all green.
4. Then into next.

No other product's name or behaviour in code.
