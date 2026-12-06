# Report 0231: third-party licence list per release

Date: 2026-12-05
Branch: `feature/0231-licence-list` from `next` `27dd2e7d`. Built and tested in worktree `lv-c-base`. Not merged (design chat 22:25: code and keep tonight).
Source: design chat 22:25 (Business-Readiness-Checklist 6.4). Test tools and docs only; no product code, no dependency added.

## Change
- `test-tools/licence-list/licence_list.py` (standard library only, offline): lists every third-party package we ship with name, version, licence and source URL into `docs/release/THIRD-PARTY-LICENCES.md` and `.csv`.
  - **Backend:** the built jar's `BOOT-INF/lib`. Coordinates from each library's own `pom.properties`, else by file name from the local Maven repository; licence from its pom (and parents), else the jar's `Bundle-License`; one known entry for `spring-boot-jarmode-tools` (added by the build, in no repository here). Our code (`com.securedoc`) and platform-core (`com.documentplatform`) are first-party and left out.
  - **Frontend:** `package-lock.json` (v2+), production packages only (dev and dev-optional left out).
  - **Reading service:** the packages a given virtual environment holds, followed from `requirements-doctr.txt` (torch, torchvision, python-doctr and what they need); a requirement for another platform only is skipped; one the requirements need but the environment lacks refuses the run.
  - **Model files:** the pinned docTR files in `reading_service.py` (Apache-2.0, Mindee, France).
- **Flags** (a person checks each; exit stays 0): NO_LICENCE (none, UNKNOWN, UNLICENSED, SEE LICENSE IN, NOASSERTION); COPYLEFT (GPL, AGPL, LGPL, SSPL, incl. a classpath exception, which it names) unless another licence may be chosen; NON_COMMERCIAL (CC-BY-NC, Commons Clause, PolyForm Noncommercial); CHINA_ORIGIN (made by a company or organisation based in China, from a listed table with the reason; individuals are never classed by nationality). A separate section lists packages where copyleft is only one choice, so a person can confirm it is one.
- Fail closed: a missing or unreadable source exits 2 and writes nothing.

## Result (jar built 5 Dec 15:26, after the last pom change 1 Dec; the CPU reading-service environment)
- **177 packages:** Maven 119, npm 15, pip 41, model 2. **Flagged: 0.**
- **Copyleft only as one choice (12, not flagged):** Eclipse Angus mail (6), jakarta.mail-api, jakarta.annotation-api, jakarta.transaction-api (EPL-2.0 or GPL-2.0 with classpath exception, some also EDL), jaxb-api 2.3.1 (CDDL or GPL-2.0 with classpath exception), logback-classic and logback-core (EPL-2.0 or LGPL-2.1). All are published dual-licensed.
- **CHINA_ORIGIN:** none of the 177. The models LexaVault ships are docTR's (Mindee, France); the AI models are the customer's own link and not shipped.
- Licence mix: Apache-2.0 most, then MIT, BSD, EPL-2.0 choices, MPL-2.0 (tqdm), OFL-1.1 (the IBM Plex fonts), PSF-2.0, ISC, MIT-CMU (pillow).
- Not covered (named in the tool's README): the Java runtime, Python, Tesseract, PostgreSQL, container OS packages, the AI models. A GPU install of the reading service adds NVIDIA packages: list the environment you ship.

## Tests
- `python -m unittest -v` in `test-tools/licence-list`: **14 run, 0 failed**. Flag rules both ways: each flag set and not set (copyleft as a choice, permissive, attribution-only, other origins, a `cn`-like name that isn't `cn.*`); the readers (a made-up boot jar: own pom, Bundle-License, known jar, an unknown jar flagged, first-party left out; npm dev left out, an old lock refused; pip follows requirements, skips platform-only and extras, classifier over a copyright line, a missing requirement refuses; model pins); the output and the refusal with no partial list.
- Broken on purpose, then restored: copyleft on any choice instead of all (1 test fails); no origin check (2 fail).
- No build, no AI server, CPU at low priority (design chat 22:25).

**Maps:** `14-build-ci-tools.md` (the tool's row). `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Addition, 6 Dec (A's request 09:52, task 0256)
- `pinned_models`: the word labeller's base model, pinned by A in `test-tools/labeller-train/base-model.json` (0256), is one `model` row (name and maker, revision, licence, source) when that file is there; none when it is not (so this branch's list is unchanged until 0256 and 0231 meet). A record without name, maker, licence, revision or source, or not valid JSON, refuses (exit 2, no partial list). `--base-model` names another record.
- A's record read through it (from `feature/0256-labeller-train` `32aa0a3b`): one row, ModernBERT-base (Answer.AI (US) and LightOn (France)), revision `8949b909ec90…`, Apache-2.0, no flag.
- Tests: `python -m unittest -v` in `test-tools/licence-list`: **16 run, 0 failed** (+2: the record's row and each missing field refusing; a model named like a China-made one is flagged). The two new tests against the branch's previous `licence_list.py`: 2 errors (no `pinned_models`).
- `docs/release/THIRD-PARTY-LICENCES.*` not regenerated here (the record is not on this branch); regenerate on the release build once both are merged.

No other product's name or behaviour in code.
