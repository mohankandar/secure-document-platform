# Third-party licence list (task 0231)

Lists every third-party package LexaVault ships (backend jar, frontend production packages, the reading service's
Python packages, the docTR model files) with its version, licence and source, into
`docs/release/THIRD-PARTY-LICENCES.md` and `.csv`, and flags what a person checks before a release: no licence,
copyleft (GPL, AGPL, LGPL, SSPL) unless another licence may be chosen, non-commercial, or made by a company or
organisation based in China. Offline: it reads only what is on the machine.

Run on the release build (from the repository root):

    python test-tools/licence-list/licence_list.py --jar backend/securedoc-api/target/securedoc-api-0.1.0-SNAPSHOT.jar --venv <reading service virtual environment>

- `--venv`: the environment the reading service runs in (`requirements-doctr.txt` installed). A CPU and a GPU install
  differ (the GPU one adds NVIDIA packages); list the one you ship.
- `--base-model`: the word labeller's pinned base model record (default `test-tools/labeller-train/base-model.json`,
  task 0256); one `model` row when the file is there, none when it is not; a record without name, maker, licence,
  revision or source refuses.
- `--downloads`: what the customer downloads at install time and LexaVault does not ship (default
  `install/windows-service/downloads.json`, task 0278: procrun); one `download` row each; an entry without name, maker,
  licence, version or source refuses.
- Pre-release versions (R27-C2b): a milestone, alpha, beta or release-candidate version is listed again under
  "Pre-release versions" with its note from `PRE_RELEASE_NOTES` (FileUpload 2.0.0-M5: "milestone, move to 2.0.0 final
  when released"); one without a note says "no note: ask why it is shipped". Not a flag: the design chat allowed it.
- `--m2`: the local Maven repository (default `~/.m2/repository`), for libraries whose jar carries no pom.
- Exit 0: the list is written (flags are for a person, not a failure). Exit 2: a source is missing or unreadable,
  nothing is written.

Not covered (not packages we ship from these sources): the Java runtime, Python itself, Tesseract, PostgreSQL, the
operating-system packages of any container image, and the AI models (the customer's own AI link).

Tests: `python -m unittest -v` in this folder (standard library only).
