# P1-B: enterprise sweep of security scans (read-only)

Phase 1, session B. This is B's last area in BUILD-PLAN's sweep list, taken after the three sweeps the design chat
named, "unless the design chat says otherwise" (QUEUE-B 03:12). It is read-only: nothing was changed, built or run.
Base: next `f36583b3`. C gives the second look. Fixes come only after the design chat's yes.

**Checklist**, where it applies: crash, retry, timeout, wrong setting, malicious input, expired credential; does it
fail closed; can the owner see why.

**Method.** One reviewer read the workflows and the scan settings. B checked both "must" findings against
`.github/workflows/ci.yml` at the lines named. A **must** lets a scan pass when it should fail. A **should** is a gap to
close in Phase 1. A **note** is a fact with no action yet.

No other product's name or behaviour in code: this report changes no code.

## Summary

| Scan | State | Musts |
|---|---|---|
| Secrets (gitleaks, whole history) | built: pinned binary checked by SHA-256, fails closed | 0 |
| Code (Semgrep: Java, TypeScript, React, secrets) | partly: rule packs not pinned, scanner errors ignored | 1 |
| Dependencies (Trivy on 3 jars and the lock file, npm audit) | partly: Python not scanned, no schedule | 1 |
| Running app (ZAP baseline and API scan) | built, LOCAL mode only (map 10:243) | 0 |
| Licence scan | missing from CI (`licence_list.py` is a release-time tool) | 0 |
| SBOM | missing | 0 |
| Workflows, PowerShell, Python code, compose files | not scanned | 0 |
| Penetration test | planned ("before the first customer; then yearly", `docs/work/test-strategy.md:28,51`), not done | 0 |
| Virus test signature in the repo | clean: no file holds the EICAR start string | 0 |

**When the scans run:** on every PR into `feature/lexavault-r1b-tenant-identity` or `main`, on a push to `main`, and on
manual dispatch (`ci.yml:4-13`). There is no run on `next`, by design (task 0123), and no schedule or tag run.

**What blocks the build:**
- gitleaks: any finding.
- Semgrep: any result.
- Trivy: High or Critical.
- npm audit: High or Critical in production dependencies only.
- ZAP: High alerts only.

Every gate fails on all findings, not only on new ones. `ci-passed` needs both scan jobs (`ci.yml:395-403`).

## Musts

1. **Semgrep passes when the scan itself fails.** The run ends with `> /dev/null 2>&1 || true`, and only `.results` is
   counted (`ci.yml:246-253`). `.errors` is never read. A rule pack that fails to download, or files that fail to parse,
   can give an empty or partial result that counts as zero and passes. A missing output file does fail, because `jq`
   errors under `bash -e`. *Crash, wrong setting: fails open.*
2. **npm audit can pass when the audit fails.** The `security-scans` job sets no `shell:`, so GitHub's default
   `bash -e` runs without pipefail. `npm audit --json 2>/dev/null | jq ...` (`ci.yml:312-313`) therefore keeps jq's
   result even when npm audit fails. If the registry answers with an error object, `.vulnerabilities[]?` is empty, the
   count is 0, and the gate `[ "$prod" = 0 ]` passes. Empty output does fail closed (the count is then not "0"). *Crash:
   fails open on a registry error.*

## Shoulds

- **Semgrep rule packs are not pinned.** The image is pinned by digest (`ci.yml:222`), but
  `--config p/java p/typescript p/react p/secrets` fetches the current registry rules on every run, so results drift and
  depend on the network.
- **Python is not scanned.** The reading service's pinned packages (torch, opencv, docling in `reading-service/requirements-*.txt`)
  get no Trivy or pip-audit scan, and there are no Python code rules. The pins have no hashes either (install sweep).
- **No scheduled CVE scan.** `ci.yml` has no `schedule:`, and `install-proof.yml` (tags, monthly) runs no scanner. A new
  CVE in a shipped jar goes unseen until a PR touches the repo.
- **Nothing guards the scan settings themselves.** There is no CODEOWNERS file. A PR can edit `ci.yml`,
  `.trivyignore` or `.gitleaksignore`, or add `// nosemgrep`, and the `pull_request` run uses the PR's own workflow.
  The owner's review of every merge is the only guard. Branch protection cannot be checked from the repo. *Malicious
  input.*
- **The owner cannot see why a scan failed.** Nothing is uploaded: no SARIF, no artifact (`ci.yml:212-213`, by design).
  Semgrep, Trivy, npm audit and ZAP print counts only, so a failure has to be reproduced locally. gitleaks does print
  rule, file, line and commit (`ci.yml:241`), which `docs/install/ci.md:16` contradicts.
- **No SBOM and no licence gate in CI.** The SBOM gap is the same as the install sweep's must 5.
- **Suppressions have no enforced reason.**
  - `nosemgrep` is used 14 times inline, mostly with a "Hardening (task 0051)" line above it, but nothing enforces the
    reason.
  - `.gitleaksignore` has 6 entries, each with a reason but no expiry.
  - `.trivyignore` is in good order: it has 0 entries, and an entry without `exp:` fails the job.

## Notes

- There is no actionlint or zizmor check of the workflows, and no configuration scan. Trivy runs with `--scanners vuln`
  only. The 83 tracked `.ps1` and compose files get no analysis.
- Downloads:
  - gitleaks and Trivy use `curl --retry 3` and are checked by SHA-256, failing closed on a mismatch.
  - The Semgrep and ZAP images and the Trivy database have no retry; a failure there fails closed.
  - The Trivy database is fetched fresh on each run, so it is never stale.
  - The jobs time out at 30 and 60 minutes. ZAP has a 20-minute scan limit and a 3-minute rule limit.
- The only token is `PLATFORM_CORE_READ_TOKEN`. It is checked as non-empty and stops the job if missing
  (`ci.yml:265`). The scanners need no tokens.
- `Test-Security-Deps.ps1` ignores npm audit's exit code. It is a manual helper, not a gate. SECURITY-DEPS.md says
  backend transitive coverage is "partial".
- The maps cite stale line numbers: map 14:56 says `ci.yml:192-291` and map 10:95 says `:192-280`. The job is now at
  `ci.yml:214-320`.

## Proposed fix order (for the design chat's yes)

1. Musts 1 and 2 in one small CI change:
   - set `shell: bash` (pipefail) on the scan job;
   - stop the npm audit gate when npm audit fails or returns no `vulnerabilities` object;
   - read Semgrep's exit code and `.errors`, and fail on scanner errors;
   - test each gate by making it fail on purpose.
2. Shoulds:
   - pin Semgrep's rules, either as a rules file in the repo or as a versioned pack;
   - run pip-audit or Trivy on the reading service's requirements;
   - a weekly scheduled scan of next and of the latest tag;
   - a CODEOWNERS entry for `.github/`, `.trivyignore`, `.gitleaksignore` and `.semgrepignore`;
   - SARIF uploaded privately, or a redacted findings artifact, as an owner decision;
   - actionlint or zizmor on the workflows;
   - fix the map line numbers and ci.md:16.
3. Book the outside penetration test. It is on the "before the first customer" list.
