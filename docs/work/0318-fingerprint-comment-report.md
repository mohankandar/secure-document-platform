# 0318 follow-up: findings.value_fingerprint's comment states its new meaning

Design chat 04:08 and 04:09: a small, expand-only changelog that rewords the database comment on
`findings.value_fingerprint`. Task 0318 changed what the column means: it now holds every text
finding's keyed fingerprint, not only SSN and ITIN. The branch is taken from A's
`feature/0318-evidence-record` `696237b2` and goes with that fix into round 14.

## What changed

- `db/changelog/123-finding-value-fingerprint-comment.xml`, change set
  `123-01-finding-value-fingerprint-comment`, label `expand`. It is a `setColumnRemarks` call and
  changes no data. Its roll-back restores the remark from 113.
- `db.changelog-master.xml` includes 123 after 120. That block sits before 014, so no roll-back
  counts in other tests change.
- `docs/data/DATA-DICTIONARY.md` is regenerated. Besides the new comment, it now lists the
  `kinds_list_version`, `value_fingerprint` and `evidence` columns from 113, 119 and 120, which the
  dictionary on A's branch was missing (1222 to 1225 columns).
- Map `docs/architecture/maps/12-database.md` points to CL/123.

## Proof

| Command | Result |
|---|---|
| `mvn -o -B -Pdev-build package -DskipTests -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api` | BUILD SUCCESS |
| `bash scripts/Update-LexaVault-DataDictionary.sh` (on its own throwaway postgres:16) | dictionary regenerated |
| `mvn -o -B -Pdev-build test -pl <the same five modules> "-Dtest=*Postgres*Test"` (throwaway `lexavault-0307-pg`) | infrastructure 106/106, API 201/201, BUILD SUCCESS. This includes `DataDictionaryPostgresTest` 3/3 and `Task0318EvidencePostgresTest` |
| `git add -N . && python docs/architecture/maps/check-refs.py .` | 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |

Not run: the full `verify`, because the change is one remark plus the dictionary. The Postgres
tests above cover the changelog and the dictionary. Round 14's verify runs everything.

No other product's name or behaviour in code.
