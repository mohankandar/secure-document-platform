# Pin the Maven clean plugin (session C, 14 Dec 2026), PROPOSAL for main's PR

Asked by: the design chat, 21:52 ("pin the clean plugin's version in the build so the runner's default isn't fetched").

## Why

CI's `build-script` job runs `Build-LexaVault-All.sh`, which runs `mvn clean install` with the GitHub runner's own Maven,
3.10.2. That Maven's default clean plugin is 3.5.0, which is not in CI's cache, so every run fetches it from Maven Central.
On 14 Dec Central answered HTTP 429 (rate limit), and the job failed twice on run 49439410608 (a15), while every other job
was green. The machines run Maven 3.9.16, whose default clean plugin is 3.2.0.

## What changed

- `backend/pom.xml`, `pluginManagement`: `maven-clean-plugin` pinned to **3.2.0**, the version Maven 3.9.16 already uses.
  It is no new dependency and no upgrade: every local build already uses 3.2.0. Only the CI runner's newer Maven changes,
  back to the same version.
- Map 14 (build-script step 4) names the pin.

## Proof

| Command (from `backend/`) | Result |
|---|---|
| `mvn -o -B -q -Pdev-build clean install -DskipTests` | exit 0 |
| `mvn -o -B -Pdev-build clean -N` | `clean:3.2.0:clean (default-clean) @ securedoc-parent`, BUILD SUCCESS |
| The branch's CI (build-script job) | run id in QUEUE-C |

No tests were run: no code changed, and the plugin only empties `target/`.

No other product's name or behaviour in code.
