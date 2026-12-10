#!/usr/bin/env node
// Task 0299: reconciles a night's drops against the test database and the watched folder.
//   node test-tools/night-kit/reconcile.mjs --drops <drops.json> --watched <watched folder> --container <throwaway db container> [--json out.json]
// Reads only (SELECT through docker exec psql, as owner-run does). Never run it against a protected container.
// Exit code 1 when any document is unaccounted or anything was taken in twice. Counts and codes only, never a value.
import { execFileSync } from 'node:child_process';
import { readFileSync, readdirSync, writeFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';
import { reconcile, BUCKETS } from './buckets.mjs';

// The kit's own refusal: these hold real development data and are never read by a test tool.
export const PROTECTED = ['securedoc-postgres', 'sdv-postgres', 'sdv-vault', 'lexa-keycloak', 'lexa-keycloak-db'];

export function parseArgs(argv) {
  const a = {};
  for (let i = 0; i < argv.length; i++) {
    if (!argv[i].startsWith('--')) throw new Error(`unknown argument: ${argv[i]}`);
    a[argv[i].slice(2)] = argv[i + 1];
    i++;
  }
  for (const k of ['drops', 'watched', 'container']) if (!a[k]) throw new Error(`--${k} is required`);
  if (PROTECTED.includes(a.container)) throw new Error(`refused: ${a.container} holds real development data`);
  return a;
}

const quote = (s) => `'${String(s).replace(/'/g, "''")}'`;
const list = (xs) => (xs.length ? xs.map(quote).join(',') : 'null');

/** Code and drop of each INTAKE_REJECTED / duplicate audit line: "code=LV-INT-038, ... drop=installed/abc". */
export function auditCodes(lines) {
  const out = new Map();
  for (const detail of lines) {
    const code = /code=(LV-[A-Z]+-\d+)/.exec(detail)?.[1];
    const ref = /drop=(\S+)/.exec(detail)?.[1];
    if (code && ref) out.set(ref.replace(/[,;]$/, ''), code);
  }
  return out;
}

export function readDatabase(container, references) {
  const sql = (q) => execFileSync('docker', ['exec', container, 'psql', '-U', 'securedoc', '-d', 'securedoc', '-tA', '-F', '\t', '-c', q],
    { encoding: 'utf8', maxBuffer: 256 * 1024 * 1024 }).trim();
  const rows = (q) => { const o = sql(q); return o ? o.split('\n').map((l) => l.split('\t')) : []; };
  const codes = auditCodes(rows(`select detail from audit_records where resource_type = 'WatchedFolderIntake' and detail like '%code=LV-%'`
    + ` and (${references.length ? references.map((r) => `detail like ${quote(`%drop=${r}%`)}`).join(' or ') : 'false'})`).map((r) => r[0]));
  const observations = rows(`select source_reference, status, coalesce(package_id::text, ''), coalesce(reason_code, '')
      from intake_observations where source_reference in (${list(references)})`)
    .map(([reference, status, packageId, reason]) => ({ reference, status, packageId: packageId || null, code: codes.get(reference) ?? (reason || null) }));
  const ids = [...new Set(observations.map((o) => o.packageId).filter(Boolean))];
  const where = `package_id in (${list(ids)})`;
  // Task 0307 (R12): a case's intake type (LIVE or MIGRATION) when the app records it; older apps: not known.
  const typed = Number(sql(`select count(*) from information_schema.columns where table_name = 'document_packages'
    and column_name = 'intake_type'`)) > 0;
  return {
    observations,
    packages: rows(`select id::text, status${typed ? ', intake_type' : ''} from document_packages where id in (${list(ids)})`)
      .map(([id, status, intakeType]) => ({ id, status, intakeType: intakeType || null })),
    // Task 0307: migration cases whose split routing left out live-only rules (audit, codes only).
    routingSkipped: Number(sql(`select count(distinct resource_id) from audit_records where action = 'ROUTING_SKIPPED_MIGRATION'
      and resource_id in (${list(ids)})`)),
    documents: rows(`select package_id::text, file_name from documents where ${where}`).map(([packageId, fileName]) => ({ packageId, fileName })),
    jobs: rows(`select package_id::text, status, coalesce(last_lv_code, ''), updated_at::text from pipeline_jobs where ${where}`)
      .map(([packageId, status, lvCode, updatedAt]) => ({ packageId, status, lvCode: lvCode || null, updatedAt })),
    // Task 0299 (F7): every job with a code: the document's file name, stage, job status and code (names and codes only).
    stopJobs: rows(`select j.package_id::text, coalesce(d.file_name, ''), j.stage, j.status, j.last_lv_code from pipeline_jobs j
        left join documents d on d.id = j.document_id where j.${where} and j.last_lv_code is not null order by 1, 2, 3`)
      .map(([packageId, fileName, stage, status, code]) => ({ packageId, fileName: fileName || null, stage, status, code })),
    exports: rows(`select package_id::text, cycle_number from package_export_records where ${where}`).map(([packageId, c]) => ({ packageId, cycle: Number(c) })),
    incidents: rows(`select package_id::text, reason_code from processing_incidents where ${where}`).map(([packageId, reason]) => ({ packageId, reason })),
    // As load-run: a reading, finding or covering job for the same document, stage and pages more than once.
    jobDoubles: Number(sql(`select count(*) from (select 1 from pipeline_jobs where ${where} and stage in ('TEXT', 'FIND', 'REDACT')
      group by document_id, stage, page_from having count(*) > 1) x`)),
    // For the morning report: pages taken in, and when the last stage job of these cases ended (database clock).
    timing: (([pages, lastJobDone]) => ({ pages: Number(pages ?? 0), lastJobDone: lastJobDone || null }))(
      rows(`select coalesce(sum(page_count), 0), coalesce((select max(updated_at)::text from pipeline_jobs where ${where}
        and status = 'DONE'), '') from documents where ${where}`)[0] ?? []),
  };
}

export function readFolders(watched) {
  const dirs = (p) => (existsSync(p) ? readdirSync(p, { withFileTypes: true }).filter((d) => d.isDirectory()).map((d) => d.name) : []);
  // A claimed folder keeps its name in _processing.
  return { processing: dirs(join(watched, '_processing')), incoming: dirs(watched).filter((n) => !n.startsWith('_')) };
}

export function printSummary(r, say = console.log) {
  say(`cases ${r.cases}, documents in ${r.documentsIn}`);
  say(BUCKETS.map((b) => `${b} ${r.totals[b]}`).join(', '));
  for (const c of r.byCode) say(`  ${c.bucket}: ${c.code}: ${c.cases} cases, ${c.documents} documents`);
  say(r.doubles.length ? `DOUBLES: ${r.doubles.map((d) => `${d.case}: ${d.what}`).join('; ')}` : 'doubles 0');
  say(r.ok ? 'RECONCILED: every document accounted for, nothing twice' : 'NOT RECONCILED');
}

if (process.argv[1]?.endsWith('reconcile.mjs')) {
  const a = parseArgs(process.argv.slice(2));
  const drops = JSON.parse(readFileSync(a.drops, 'utf8')).drops;
  const db = readDatabase(a.container, drops.map((d) => d.reference));
  const r = { ...reconcile(drops, db, readFolders(a.watched)), timing: db.timing };
  printSummary(r);
  if (a.json) writeFileSync(a.json, JSON.stringify(r, null, 2));
  process.exitCode = r.ok ? 0 : 1;
}
