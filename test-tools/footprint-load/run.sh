#!/usr/bin/env bash
# Task 0311 (design 5.2): the case footprint's load test on a throwaway PostgreSQL 16. Made-up rows only.
# Starts its own container (lexavault-0311-load, a free local port, a random password never printed), applies the real
# schema with the backend jar's schema step (changelog 114 and everything before it), runs load.py in a throwaway python
# container on the same Docker network, and removes both containers and the network at the end. It never touches any
# other database or container.
#
# Usage (Git Bash, from the repository root, after cd backend && mvn -Pdev-build clean install):
#   bash test-tools/footprint-load/run.sh [results file]
# Settings: CASES, MONTHS, ENTITIES, LOOKUPS, MISSES, INSERTS, STEPS (see load.py), PG_MEMORY (shared_buffers, 1GB).
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
jar="${LEXAVAULT_JAR:-$repo/backend/securedoc-api/target/securedoc-api-0.1.0-SNAPSHOT.jar}"
out="${1:-$here/results-$(date +%Y%m%d-%H%M).txt}"
[[ -f "$jar" ]] || { echo "Backend jar not found: $jar" >&2; exit 2; }
name=lexavault-0311-load
net=lexavault-0311-load-net
password="$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')"
cleanup() { docker rm -f "$name" "$name-py" >/dev/null 2>&1 || true; docker network rm "$net" >/dev/null 2>&1 || true; }
trap cleanup EXIT
cleanup
docker network create "$net" >/dev/null
docker run -d --name "$name" --network "$net" -e POSTGRES_USER=lvowner -e POSTGRES_PASSWORD="$password" -e POSTGRES_DB=lvload \
  -p 127.0.0.1::5432 postgres:16-alpine -c shared_buffers="${PG_MEMORY:-1GB}" -c max_wal_size=8GB -c checkpoint_timeout=30min >/dev/null
for _ in $(seq 1 60); do
  docker exec "$name" psql -h 127.0.0.1 -U lvowner -d lvload -Atc 'select 1' >/dev/null 2>&1 && break
  sleep 1
done
port="$(docker port "$name" 5432/tcp | head -n 1 | sed 's/.*://')"
LEXAVAULT_SCHEMA_DB_URL="jdbc:postgresql://127.0.0.1:${port}/lvload" LEXAVAULT_SCHEMA_DB_USER=lvowner LEXAVAULT_SCHEMA_DB_PASSWORD="$password" \
  java -cp "$jar" -Dloader.main=com.securedoc.install.SchemaStep org.springframework.boot.loader.launch.PropertiesLauncher apply >/dev/null 2>&1
echo "schema applied (changelog 114 included)" | tee "$out"
MSYS_NO_PATHCONV=1 docker run --rm --name "$name-py" --network "$net" -v "$here:/load:ro" \
  -e PG="host=$name dbname=lvload user=lvowner password=$password" \
  -e CASES -e MONTHS -e ENTITIES -e LOOKUPS -e MISSES -e INSERTS -e STEPS \
  python:3.13-slim sh -c 'pip install -q --root-user-action=ignore "psycopg[binary]" >/dev/null 2>&1 && python3 -B /load/load.py' | tee -a "$out"
echo "results: $out"
