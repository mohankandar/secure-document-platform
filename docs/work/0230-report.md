# Report 0230: the Python reading is the platform's reading by default

Date: 2026-12-05
Branch: `feature/0230-python-default`, from `next` `27dd2e7d`. **Not merged**: merged only if the overnight benchmark is clean and the owner says so.
Asked by: the design chat, QUEUE-A 22:25 (owner: code-and-keep tonight).

## What changed
- `application.yml`: `securedoc.reading.engine` defaults to **PYTHON** (was STANDARD), and `securedoc.reading.python.url` to **`http://127.0.0.1:8765`**, the reading service's own address on this machine (was blank).
  - The standard reading stays the fallback: a page the service does not read (not running, busy) is read the standard way and logged `READING_FALLBACK`, as since 0218. So LexaVault still works without the service, with the standard reading only.
  - `SECUREDOC_READING_ENGINE=STANDARD` turns it off.
  - The Java `@Value` defaults stay STANDARD; `application.yml` always ships and decides.
- **Start-up line:** unchanged from 0218, it already names the engine and the service: `READING_ENGINE engine=PYTHON service=http://127.0.0.1:8765`.
- **Install note** `docs/install/READING-SERVICE.md` §3: the service is used by default; set the two variables only to change that. **Contract** `READING-SERVICE-CONTRACT.md`: the new defaults.
- **Tools:** `owner-run.mjs` sets the engine and address itself on every round (`--reading standard|python`, default standard), so rounds are unchanged.
- **Tests:** the API tests load no `application.yml` (no Spring context), so the default doesn't change any suite.
- **Map:** `01-detection/04-ocr-vision.md` (0218 entry).

## Tests
- New `Task0230ReadingDefaultTest` (3):
  - `application.yml`'s defaults are PYTHON and `http://127.0.0.1:8765`; red on `next` `27dd2e7d` (its defaults are STANDARD and blank);
  - the default starts and the start-up line names the engine and the service;
  - STANDARD still turns it off.
- `Task0218ReadingSettingTest.logged` is now package-visible so the new test can use it. No assertion changed.

## Commands run (CPU at below-normal priority, no AI server, no slot)
- From `backend`: `mvn -o -B -Pdev-build -pl securedoc-api -am test -Dtest=Task0230ReadingDefaultTest,Task0218ReadingSettingTest,Task0218ReadingScopeTest -Dsurefire.failIfNoSpecifiedTests=false`: 3 + 3 + 4 run, 0 failed.
  - The first run did not compile: a regex lost its backslashes in my shell; fixed in the test.
- `python -I docs/architecture/maps/check-refs.py .`: 7038 references, 0 broken.
- Not run: the full build (owner 22:25: no full builds tonight).

## Checks
- No schema change, no new dependency.
- No other product's name or behaviour in code.
