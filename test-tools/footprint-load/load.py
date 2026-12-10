"""Task 0311, design 5.2: the case footprint's load test, made-up rows only, on a throwaway PostgreSQL.

Run by run.sh, which starts the database, applies the real schema (SchemaStep, changelog 114) and runs this in a
python container. Steps (each prints its numbers, never a value; every value is made up):

  1. load   CASES made-up cases with 8 to 20 events each over MONTHS months, spread over ENTITIES entities. Rows go in
            set by set with the chain trigger switched off (as the schema owner): the chain columns are filled with
            made-up hashes of the right length, so verify (step 4) is timed on real work, not checked for meaning.
  2. lookup LOOKUPS contracts that exist and MISSES that do not, one at a time as Cases > History would ask: the
            contract lookup row first, then its events with those times as values (only those months are read). p50, p95, p99, and
            EXPLAIN (ANALYZE, BUFFERS) of the slowest.
  3. insert the chain trigger's cost: INSERTS single-row inserts, each its own transaction (as the app writes), for one
            entity; then the same number spread over 10 entities on 10 connections at once.
  4. verify one pass over the whole chain: every row's hash worked out again and each row's prev_hash against the row
            before it in its entity. Time only (the nightly job's budget is 1 hour).

Settings (environment): PG (connection string, schema owner), CASES (5000000), MONTHS (96), ENTITIES (10),
LOOKUPS (10000), MISSES (1000), INSERTS (1000000), STEPS (load,lookup,insert,verify).
"""
import os, random, statistics, sys, threading, time, uuid

import psycopg

PG = os.environ['PG']
CASES = int(os.environ.get('CASES', 5_000_000))
MONTHS = int(os.environ.get('MONTHS', 96))
ENTITIES = int(os.environ.get('ENTITIES', 10))
LOOKUPS = int(os.environ.get('LOOKUPS', 10_000))
MISSES = int(os.environ.get('MISSES', 1_000))
INSERTS = int(os.environ.get('INSERTS', 1_000_000))
STEPS = os.environ.get('STEPS', 'load,lookup,insert,verify').split(',')
CHUNK = 100_000  # cases per insert statement
TENANTS = [str(uuid.UUID(int=0x0311_0000_0000_0000_0000_0000_0000 + k)) for k in range(ENTITIES)]
R = random.Random(311)

# The trigger's hash, as in changelog 114-04 (verify works it out again the same way).
HASH = ("encode(sha256(convert_to(concat_ws('|', prev_hash, tenant_id::text, chain_seq::text, "
        "to_char(occurred_at at time zone 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"'), kind, id::text, package_id::text, "
        "coalesce(identifier_key, ''), coalesce(identifier_shown, ''), about::text), 'UTF8')), 'hex')")


def say(*a):
    print(*a, flush=True)


def months_back(c):
    """Partitions for the months the made-up rows fall in (the schema owner may make past months; the app may not).
    The schema step has made this month and the next 23."""
    import datetime as dt
    with c.cursor() as cur:
        cur.execute("select date_trunc('month', now() at time zone 'UTC')::date")
        first = cur.fetchone()[0]
        made = 0
        for _ in range(MONTHS + 2):
            end = first
            first = (first - dt.timedelta(days=1)).replace(day=1)
            name = f'case_footprint_events_y{first:%Y}m{first:%m}'
            cur.execute('select to_regclass(%s)', (name,))
            if cur.fetchone()[0] is None:
                cur.execute(f"create table {name} partition of case_footprint_events "
                            f"for values from ('{first}T00:00:00Z') to ('{end}T00:00:00Z')")
                made += 1
        c.commit()
        return made


def load():
    with psycopg.connect(PG) as c:
        t0 = time.time()
        made = months_back(c)
        say(f'load: {made} past month partitions made by the owner')
        with c.cursor() as cur:
            cur.execute('alter table case_footprint_events disable trigger case_footprint_chain')
            c.commit()
            tenants = '{' + ','.join(TENANTS) + '}'
            for lo in range(0, CASES, CHUNK):
                hi = min(CASES, lo + CHUNK) - 1
                cur.execute(f"""
                    insert into case_footprint_events (id, tenant_id, occurred_at, package_id, kind, identifier_key,
                        identifier_shown, about, chain_seq, prev_hash, row_hash)
                    select gen_random_uuid(), (%s::uuid[])[1 + c %% {ENTITIES}],
                           least(now() - interval '1 hour', start + e * interval '2 days'),
                           md5('case' || c)::uuid,
                           (array['INTAKE','PROCESSED','REVIEW_DECIDED','DELIVERED','SPLIT_DELIVERED','DELIVERY_UNCONFIRMED',
                                  'DELIVERY_FAILED','FILES_ERASED','CASE_FIELDS_ERASED'])[1 + (e - 1) %% 9],
                           encode(sha256(('contract' || c)::bytea), 'hex'), null,
                           jsonb_build_object('documents', 1 + c %% 7, 'pages', 1 + c %% 40),
                           c::bigint * 32 + e, encode(sha256(('p' || c || '-' || e)::bytea), 'hex'),
                           encode(sha256(('r' || c || '-' || e)::bytea), 'hex')
                      from (select c, now() - (random() * interval '{MONTHS} months') - interval '40 days' as start
                              from generate_series(%s::bigint, %s::bigint) c) cases,
                           generate_series(1, 8 + (c %% 13)::int) e""", (tenants, lo, hi))
                c.commit()
                if (lo // CHUNK) % 10 == 0:
                    say(f'load: {hi + 1:,} cases in {time.time() - t0:,.0f} s')
            cur.execute("""
                insert into case_footprint_identifiers (tenant_id, identifier_key, identifier_shown, first_at, last_at, cases)
                select tenant_id, identifier_key, null, min(occurred_at), max(occurred_at), count(*) filter (where kind = 'INTAKE')
                  from case_footprint_events group by tenant_id, identifier_key""")
            cur.execute('alter table case_footprint_events enable trigger case_footprint_chain')
            c.commit()
            cur.execute('analyze case_footprint_events')
            cur.execute('analyze case_footprint_identifiers')
            c.commit()
            cur.execute('select count(*) from case_footprint_events')
            rows = cur.fetchone()[0]
            cur.execute("select pg_size_pretty(sum(pg_total_relation_size(c.oid))) from pg_class c "
                        "where c.relname like 'case_footprint_events%%' and c.relkind = 'r'")
            size = cur.fetchone()[0]
        say(f'load: {CASES:,} cases, {rows:,} events in {time.time() - t0:,.0f} s; tables and indexes {size}')


# Cases > History asks in two steps, as the design says (5.1): the contract's lookup row first, then its events with the
# first and last times as values, so PostgreSQL reads only the months between them (pruned when the query is planned).
# One joined query would plan every month, as the months are known only while it runs.
FIRST_SQL = "select first_at, last_at from case_footprint_identifiers where tenant_id = %s and identifier_key = %s"
EVENTS_SQL = """
    select occurred_at, kind, package_id, about from case_footprint_events
     where tenant_id = %s and identifier_key = %s and occurred_at between %s and %s
     order by occurred_at"""


def ask(cur, tenant, key, explain=False):
    cur.execute(FIRST_SQL, (tenant, key))
    row = cur.fetchone()
    if not row:
        return []
    cur.execute(('explain (analyze, buffers) ' if explain else '') + EVENTS_SQL, (tenant, key, row[0], row[1]))
    return cur.fetchall()


def pct(xs, p):
    xs = sorted(xs)
    return xs[min(len(xs) - 1, int(round(p / 100 * (len(xs) - 1))))]


def lookup():
    with psycopg.connect(PG, autocommit=True) as c, c.cursor() as cur:
        ks = sorted(R.sample(range(CASES), min(LOOKUPS, CASES)))
        asks = [(TENANTS[k % ENTITIES], f'contract{k}', True) for k in ks] + \
               [(TENANTS[R.randrange(ENTITIES)], f'missing{k}', False) for k in range(MISSES)]
        R.shuffle(asks)
        times, slowest = {True: [], False: []}, (0, None)
        for tenant, raw, exists in asks:
            cur.execute("select encode(sha256(%s::bytea), 'hex')", (raw.encode(),))
            key = cur.fetchone()[0]
            t = time.perf_counter()
            n = len(ask(cur, tenant, key))
            ms = (time.perf_counter() - t) * 1000
            times[exists].append(ms)
            if exists and n == 0:
                say(f'lookup: a contract that exists returned no rows (made-up contract {raw})')
            if ms > slowest[0]:
                slowest = (ms, (tenant, key))
        for exists, name in ((True, 'existing'), (False, 'missing')):
            xs = times[exists]
            say(f'lookup {name}: {len(xs):,} asks, p50 {pct(xs, 50):.1f} ms, p95 {pct(xs, 95):.1f} ms, '
                f'p99 {pct(xs, 99):.1f} ms, max {max(xs):.1f} ms')
        say('lookup: the slowest ask again, EXPLAIN (ANALYZE, BUFFERS) of its events step:')
        for (line,) in ask(cur, *slowest[1], explain=True):
            say('   ', line)


def insert_some(tenants, n, out):
    with psycopg.connect(PG, autocommit=True) as c, c.cursor() as cur:
        t0 = time.perf_counter()
        for k in range(n):
            cur.execute("insert into case_footprint_events (id, tenant_id, occurred_at, package_id, kind, identifier_key, about) "
                        "values (gen_random_uuid(), %s, now(), gen_random_uuid(), 'PROCESSED', %s, '{\"covered\": 3}'::jsonb)",
                        (tenants[k % len(tenants)], f'load-insert-{k % 5000}'))
        out.append((n, time.perf_counter() - t0))


def insert():
    out = []
    insert_some([TENANTS[0]], INSERTS, out)
    n, s = out[0]
    say(f'insert one entity: {n:,} single-row inserts in {s:,.0f} s, {s / n * 1000:.2f} ms each')
    out, threads = [], []
    for k in range(10):
        th = threading.Thread(target=insert_some, args=([TENANTS[k % ENTITIES]], INSERTS // 10, out))
        threads.append(th)
        th.start()
    t0 = time.perf_counter()
    for th in threads:
        th.join()
    wall = time.perf_counter() - t0
    each = statistics.mean(s / n for n, s in out) * 1000
    say(f'insert 10 entities at once: {INSERTS // 10 * 10:,} inserts on 10 connections in {wall:,.0f} s '
        f'({INSERTS / wall:,.0f} a second), {each:.2f} ms each on average')


def verify():
    with psycopg.connect(PG, autocommit=True) as c, c.cursor() as cur:
        cur.execute("set work_mem = '256MB'")
        t0 = time.perf_counter()
        cur.execute(f"""
            select count(*) filter (where row_hash <> {HASH}),
                   count(*) filter (where prev_hash <> coalesce(prev_row, repeat('0', 64))),
                   count(*)
              from (select *, lag(row_hash) over (partition by tenant_id order by chain_seq) as prev_row
                      from case_footprint_events) r""")
        bad_hash, bad_link, rows = cur.fetchone()
        s = time.perf_counter() - t0
        say(f'verify: {rows:,} rows in {s:,.0f} s ({rows / max(s, 0.001):,.0f} rows a second); timing only: the loaded '
            f'rows carry made-up hashes, so {bad_hash:,} hash and {bad_link:,} link differences are expected')


if __name__ == '__main__':
    say(f'footprint load test: cases {CASES:,}, months {MONTHS}, entities {ENTITIES}, steps {",".join(STEPS)}')
    for step in STEPS:
        globals()[step]()
