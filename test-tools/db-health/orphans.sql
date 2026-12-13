-- 0346 part 2: rows whose parent is gone, for each relation in section D with no foreign key (read-only: counts only,
-- no values). For the owner's database: psql -f orphans.sql. A count above 0 says the missing foreign key let rows
-- outlive their parent; whether that is wanted (a record kept on purpose) is decided per relation in the report.
select 'documents.batch_id -> case_batches' as relation, count(*) as orphans
  from documents x where x.batch_id is not null and not exists (select 1 from case_batches p where p.id = x.batch_id)
union all
select 'documents.replaces_document_id -> documents', count(*)
  from documents x where x.replaces_document_id is not null and not exists (select 1 from documents p where p.id = x.replaces_document_id)
union all
select 'case_batch_files.package_id -> document_packages', count(*)
  from case_batch_files x where x.package_id is not null and not exists (select 1 from document_packages p where p.id = x.package_id)
union all
select 'case_batch_files.batch_id -> case_batches', count(*)
  from case_batch_files x where x.batch_id is not null and not exists (select 1 from case_batches p where p.id = x.batch_id)
union all
select 'case_batch_files.document_id -> documents', count(*)
  from case_batch_files x where x.document_id is not null and not exists (select 1 from documents p where p.id = x.document_id)
union all
select 'case_batches.package_id -> document_packages', count(*)
  from case_batches x where x.package_id is not null and not exists (select 1 from document_packages p where p.id = x.package_id)
union all
select 'processing_incidents.package_id -> document_packages', count(*)
  from processing_incidents x where x.package_id is not null and not exists (select 1 from document_packages p where p.id = x.package_id)
union all
select 'processing_incidents.document_id -> documents', count(*)
  from processing_incidents x where x.document_id is not null and not exists (select 1 from documents p where p.id = x.document_id)
union all
select 'pipeline_jobs.document_id -> documents', count(*)
  from pipeline_jobs x where x.document_id is not null and not exists (select 1 from documents p where p.id = x.document_id)
union all
select 'delivery_submission_documents.package_id -> document_packages', count(*)
  from delivery_submission_documents x where x.package_id is not null and not exists (select 1 from document_packages p where p.id = x.package_id)
union all
select 'document_export_records.package_id -> document_packages', count(*)
  from document_export_records x where x.package_id is not null and not exists (select 1 from document_packages p where p.id = x.package_id)
union all
select 'licence_metered_documents.package_id -> document_packages', count(*)
  from licence_metered_documents x where x.package_id is not null and not exists (select 1 from document_packages p where p.id = x.package_id)
union all
select 'migration_list_items.package_id -> document_packages', count(*)
  from migration_list_items x where x.package_id is not null and not exists (select 1 from document_packages p where p.id = x.package_id)
union all
select 'intake_observations.package_id -> document_packages', count(*)
  from intake_observations x where x.package_id is not null and not exists (select 1 from document_packages p where p.id = x.package_id)
union all
select 'reporting_package_events.package_id -> document_packages', count(*)
  from reporting_package_events x where x.package_id is not null and not exists (select 1 from document_packages p where p.id = x.package_id);
