-- 0346 part 2: fills a THROWAWAY database (all migrations of next already run) with a realistic volume of cases so
-- the hot paths can be EXPLAINed. Never run it on a database that holds real data: it refuses unless the database
-- name starts with lv_0346_. No document value: every text is made up (case-<n>, LN<n>).
--
-- psql -v cases=1000000 -f fill-core.sql
-- Per case: 4 documents (10 pages each), 3 staged jobs per document + 1 export job, 12 findings per document,
-- 4 artifacts per document, 25 audit rows, 1 lifecycle, 1 export record, a review task for 1 case in 5, an
-- incident for 1 case in 200, one case-field record with its loan number (platform-core fld_record/fld_value).
-- 5 entities; the last 0.5% of cases are still open (PROCESSING / IN_REVIEW, jobs READY or RUNNING).

\set ON_ERROR_STOP on
do $$ begin
    if current_database() not like 'lv_0346_%' then
        raise exception 'fill-core.sql runs only on a throwaway database named lv_0346_*, not %', current_database();
    end if;
end $$;

\if :{?cases}
\else
\set cases 100000
\endif

select set_config('fill.cases', :'cases', false);

-- the five entities
insert into tenants (id, name, slug, status, created_at, updated_at, version)
select ('00000000-0000-0000-0000-00000000000' || g)::uuid, 'Entity ' || g, 'entity-' || g, 'ACTIVE',
       now() - interval '400 days', now(), 0
  from generate_series(1, 5) g
on conflict do nothing;

create temporary table fill_case as
select n,
       md5('case' || n)::uuid as id,
       ('00000000-0000-0000-0000-00000000000' || (1 + n % 5))::uuid as tenant_id,
       now() - make_interval(secs => (current_setting('fill.cases')::bigint - n) * 30) as created_at,
       n > current_setting('fill.cases')::bigint * 995 / 1000 as open
  from generate_series(1, :cases) n;

-- The reporting triggers (changelog 025) run per row and stay on, so the reporting tables are filled by the real
-- triggers. Their plans are made when a table is still empty, so one big insert would scan a growing table for
-- every row: the cases go in chunks, and each chunk ends with ANALYZE of the tables it filled.
create function pg_temp.fill_chunk(lo bigint, hi bigint) returns void language plpgsql as $fill$
begin
insert into document_packages (id, tenant_id, package_type, status, created_by, created_at, updated_at, version,
                               sensitivity_level, intake_type, business_record_id)
select id, tenant_id, 'STANDARD',
       case when not open then (array['COMPLETED','VAULTED','COMPLETED','FAILED'])[1 + (n % 40 = 0)::int * 3 + (n % 2)::int]
            when n % 2 = 0 then 'PROCESSING' else 'IN_REVIEW' end,
       md5('actor')::uuid, created_at, created_at + interval '20 minutes', 1, 'STANDARD', 'LIVE', md5('rec' || n)::uuid
  from (select * from fill_case where n between lo and hi) fc;

insert into documents (id, tenant_id, package_id, document_type, status, file_name, mime_type, size_bytes,
                       checksum_algorithm, checksum_value, page_count, created_at, updated_at, version, version_number,
                       reading_fallback_pages, sensitivity_level, lineage_id)
select md5('doc' || c.n || '-' || d)::uuid, c.tenant_id, c.id, 'GENERAL',
       case when c.open then 'DETECTING' else 'PROCESSED' end,
       'document-' || d || '.pdf', 'application/pdf', 250000, 'SHA-256', md5('sum' || c.n || '-' || d), 10,
       c.created_at, c.created_at + interval '15 minutes', 1, 1, 0, 'STANDARD', md5('lin' || c.n || '-' || d)::uuid
  from (select * from fill_case where n between lo and hi) c, generate_series(1, 4) d;

insert into pipeline_jobs (id, tenant_id, stage, package_id, document_id, export_cycle, priority, status, attempts,
                           next_attempt_at, claim_token, created_at, updated_at, resend, rebuilt, claim_expiries,
                           claim_owner, claim_until)
select md5('job' || c.n || '-' || d || '-' || s)::uuid, c.tenant_id, s, c.id, md5('doc' || c.n || '-' || d)::uuid, 1,
       'NORMAL',
       case when not c.open then 'DONE' when s = 'TEXT' then 'DONE' when s = 'FIND' then
           (array['READY','RUNNING'])[1 + (c.n % 2)] else 'READY' end,
       1, c.created_at, 1, c.created_at, c.created_at + interval '5 minutes', false, false, 0,
       -- a RUNNING job holds a live claim, as the app's own claim writes it (the 'running' queries read claim_until)
       case when c.open and s = 'FIND' and c.n % 2 = 1 then 'fill-worker' end,
       case when c.open and s = 'FIND' and c.n % 2 = 1 then now() + interval '10 minutes' end
  from (select * from fill_case where n between lo and hi) c, generate_series(1, 4) d, unnest(array['TEXT','FIND','REDACT']) s;

insert into pipeline_jobs (id, tenant_id, stage, package_id, export_cycle, priority, status, attempts,
                           next_attempt_at, claim_token, created_at, updated_at, resend, rebuilt, claim_expiries)
select md5('exp' || c.n)::uuid, c.tenant_id, 'EXPORT', c.id, 1, 'NORMAL', case when c.open then 'READY' else 'DONE' end,
       1, c.created_at, 1, c.created_at, c.created_at + interval '20 minutes', false, false, 0
  from (select * from fill_case where n between lo and hi) c where not c.open or c.n % 3 = 0;

insert into findings (id, document_id, entity_type, page_number, start_offset, end_offset, confidence, detector_name,
                      status, detected_at, updated_at, version, tenant_id)
select md5('fnd' || c.n || '-' || d || '-' || f)::uuid, md5('doc' || c.n || '-' || d)::uuid,
       (array['SSN','ACCOUNT_NUMBER','DATE_OF_BIRTH','PERSON_NAME','ADDRESS','PHONE'])[1 + f % 6], 1 + f % 10,
       f * 40, f * 40 + 11, 0.9, 'RULES', case when c.open then 'DETECTED' else 'REDACTED' end,
       c.created_at, c.created_at, 1, c.tenant_id
  from (select * from fill_case where n between lo and hi) c, generate_series(1, 4) d, generate_series(1, 12) f;

insert into artifacts (id, tenant_id, document_id, artifact_type, status, mime_type, size_bytes, checksum_algorithm,
                       checksum_value, created_at, updated_at, version)
select md5('art' || c.n || '-' || d || '-' || a)::uuid, c.tenant_id, md5('doc' || c.n || '-' || d)::uuid,
       (array['ORIGINAL','EXTRACTED_TEXT','FINDINGS_BATCH','REDACTED'])[a], 'AVAILABLE', 'application/octet-stream',
       100000, 'SHA-256', md5('a' || c.n || d || a), c.created_at, c.created_at, 1
  from (select * from fill_case where n between lo and hi) c, generate_series(1, 4) d, generate_series(1, 4) a;

insert into audit_records (id, tenant_id, actor_id, action, resource_type, resource_id, outcome, correlation_id,
                           occurred_at, created_at)
select md5('aud' || c.n || '-' || k)::uuid, c.tenant_id, md5('actor')::uuid,
       (array['PACKAGE_CREATED','DOCUMENT_UPLOADED','DOCUMENT_PROCESSING_STARTED','DOCUMENT_PROCESSING_COMPLETED',
              'FINDING_REVIEWED','PACKAGE_EXPORTED'])[1 + k % 6],
       'DocumentPackage', c.id::text, 'SUCCESS', md5('cor' || c.n)::uuid,
       c.created_at + make_interval(secs => k * 20), c.created_at + make_interval(secs => k * 20)
  from (select * from fill_case where n between lo and hi) c, generate_series(1, 25) k;

insert into package_lifecycles (package_id, tenant_id, successful_export_cycles, final_approval_granted, updated_at, version)
select id, tenant_id, case when open then 0 else 1 end, false, created_at, 1 from (select * from fill_case where n between lo and hi) fc;

insert into package_export_records (id, tenant_id, package_id, cycle_number, destination_type, exported_at, correlation_id)
select md5('per' || n)::uuid, tenant_id, id, 1, 'FOLDER', created_at + interval '25 minutes', md5('cor' || n)::uuid
  from (select * from fill_case where n between lo and hi) fc where not open;

insert into review_tasks (id, tenant_id, package_id, status, created_at, updated_at, version)
select md5('rev' || n)::uuid, tenant_id, id, case when open then 'OPEN' else 'COMPLETED' end, created_at, created_at, 1
  from (select * from fill_case where n between lo and hi) fc where n % 5 = 0;

insert into processing_incidents (id, tenant_id, package_id, stage, component, failure_category, reason_code, retryable,
                                  attempt_count, correlation_id, status, business_continuity_used, safe_summary,
                                  processing_fingerprint, safe_metadata, first_observed_at, last_observed_at)
select md5('inc' || n)::uuid, tenant_id, id, 'FIND', 'AI', 'TECHNICAL', 'AI_TIMEOUT', true, 1, md5('cor' || n)::uuid,
       case when open then 'OPEN' else 'RESOLVED' end, false, 'filled', '{}'::jsonb, '{}'::jsonb, created_at, created_at
  from (select * from fill_case where n between lo and hi) fc where n % 200 = 0;

-- case fields: one record per case with its loan number (platform-core)
insert into fld_record (record_uuid, customer_id, entity_uuid, product_code, record_type, record_id, version,
                        created_at, updated_at)
select md5('fr' || n)::uuid, md5('customer')::uuid, tenant_id, 'LEXAVAULT', 'business-record', md5('rec' || n)::uuid::text,
       1, created_at, created_at
  from (select * from fill_case where n between lo and hi) fc;

insert into fld_value (record_uuid, customer_id, entity_uuid, product_code, record_type, field_key, position, sensitive,
                       display_value, normalised_value, search_value)
select md5('fr' || n)::uuid, md5('customer')::uuid, tenant_id, 'LEXAVAULT', 'business-record', 'loan_number', 0, false,
       'LN' || lpad(n::text, 9, '0'), 'LN' || lpad(n::text, 9, '0'), lower('LN' || lpad(n::text, 9, '0'))
  from (select * from fill_case where n between lo and hi) fc;
end
$fill$;

select format('select pg_temp.fill_chunk(%s, %s)', lo, least(lo + 4999, :cases)),
       'analyze document_packages, documents, pipeline_jobs, findings, artifacts, audit_records, review_tasks, '
       || 'package_export_records, reporting_package_facts, package_lifecycles'
  from generate_series(1, :cases, 5000) lo \gexec

analyze;
select 'filled' as done, (select count(*) from document_packages) as cases, (select count(*) from documents) as documents,
       (select count(*) from pipeline_jobs) as jobs, (select count(*) from findings) as findings,
       (select count(*) from audit_records) as audit_rows;
