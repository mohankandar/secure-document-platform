/**
 * Task 0308 (R11): migration work lists, as the Integrations area shows and sends them. Pure rules: no React, no calls.
 * Contract numbers are shown to IT only (this area); the screen never logs them.
 */
import type { TriggerDiscovery, TriggerFileFormat, WorkList, WorkListCheck, WorkListCounts, WorkListState, WorkListUpload } from '../../types';

/** The largest list read, as the server's limit (1 MiB). */
export const MAX_LIST_BYTES = 1024 * 1024;

export const WORK_LIST_FORMATS: [TriggerFileFormat, string][] = [
  ['DELIMITED', 'CSV or other delimited text'], ['FIXED_WIDTH', 'Fixed width'], ['XLSX', 'Excel (.xlsx)'], ['JSON', 'JSON'], ['XML', 'XML'],
];

const STATE_WORDS: Record<WorkListState, string> = { RUNNING: 'Running', PAUSED: 'Paused', CANCELLED: 'Cancelled', DONE: 'Done' };

export function stateWord(state: WorkListState): string {
  return STATE_WORDS[state] ?? state;
}

/** "2 fetched · 1 not found · 0 skipped · 1 refused · 0 failed · 3 left", repeated rows only when there are some. */
export function countsLine(c: WorkListCounts): string {
  const parts = [`${c.fetched} fetched`, `${c.notFound} not found`, `${c.skipped} skipped`, `${c.refused} refused`, `${c.failed} failed`, `${c.left} left`];
  if (c.duplicates > 0) parts.push(`${c.duplicates} repeated row${c.duplicates === 1 ? '' : 's'} kept once`);
  return parts.join(' · ');
}

/** Rows with a final state, as a whole percent of the list (100 for an empty list). */
export function progress(c: WorkListCounts): number {
  if (c.rows <= 0) return 100;
  return Math.floor(((c.rows - c.left) * 100) / c.rows);
}

/** "2 at a time, 20:00 to 06:00 entity time; an answer over 10 s is slow". */
export function paceLine(l: Pick<WorkList, 'atATime' | 'windowStart' | 'windowEnd' | 'slowSeconds'>): string {
  const when = l.windowStart === l.windowEnd ? 'all day' : `${l.windowStart} to ${l.windowEnd} entity time`;
  return `${l.atATime} at a time, ${when}; an answer over ${l.slowSeconds} s is slow`;
}

/** What may be done with a list now. */
export function actionsOf(state: WorkListState): ('pause' | 'resume' | 'cancel')[] {
  if (state === 'RUNNING') return ['pause', 'cancel'];
  if (state === 'PAUSED') return ['resume', 'cancel'];
  return [];
}

/** "6 rows: 4 to fetch · 1 for another entity (refused) · 1 without a contract number (refused) · 1 repeated (kept once)". */
export function checkLine(r: WorkListCheck): string {
  const parts = [`${r.toFetch} to fetch`];
  if (r.otherEntity) parts.push(`${r.otherEntity} for another entity (refused)`);
  if (r.noContractNumber) parts.push(`${r.noContractNumber} without a contract number (refused)`);
  if (r.duplicates) parts.push(`${r.duplicates} repeated (kept once)`);
  return `${r.rows} row${r.rows === 1 ? '' : 's'}: ${parts.join(' · ')}`;
}

/** The upload being set up. */
export interface WorkListDraft {
  name: string;
  fileBase64: string | null;
  format: TriggerFileFormat;
  delimiter: string;
  header: boolean;
  rowsPath: string;
  contractNumber: string;
  entityId: string;
  atATime: number;
  windowStart: string;
  windowEnd: string;
  slowSeconds: number;
  fetchAgainEvenIfMigrated: boolean;
}

export const emptyDraft = (): WorkListDraft => ({
  name: '', fileBase64: null, format: 'DELIMITED', delimiter: ',', header: true, rowsPath: '', contractNumber: '', entityId: '',
  atATime: 2, windowStart: '20:00', windowEnd: '06:00', slowSeconds: 10, fetchAgainEvenIfMigrated: false,
});

const readsRows = (f: TriggerFileFormat) => f === 'DELIMITED' || f === 'FIXED_WIDTH' || f === 'XLSX';
export const readsItems = (f: TriggerFileFormat) => f === 'JSON' || f === 'XML';

/** After "Start from the file": its format and layout; the two fields are picked next. */
export function applyDiscovery(d: WorkListDraft, found: TriggerDiscovery): WorkListDraft {
  const supported = WORK_LIST_FORMATS.some(([f]) => f === found.format);
  return {
    ...d, format: supported ? found.format : d.format,
    delimiter: found.layout?.delimiter ?? d.delimiter, header: found.layout?.header ?? d.header,
    rowsPath: '', contractNumber: '', entityId: '',
  };
}

/** A field to pick: its path, and in JSON and XML the repeated item it is read within. */
export interface FieldChoice { value: string; label: string; rowsPath: string | null }

/** The fields the file holds that can be a contract number or an entity ID. A value is shown only when it is not sensitive-looking. */
export function fieldChoices(found: TriggerDiscovery | null, format: TriggerFileFormat): FieldChoice[] {
  if (!found) return [];
  const items = readsItems(format);
  return found.fields
    .filter((f) => (items ? f.group !== null : f.group === null))
    .map((f) => ({
      value: items ? `${f.group} ${f.path}` : f.path,
      label: `${f.name}${items ? ` (in ${f.group})` : ''}: ${f.sample ?? f.shape}`,
      rowsPath: items ? f.group : null,
    }));
}

const HH_MM = /^([01]\d|2[0-3]):[0-5]\d$/;

/** Why the draft can't be sent yet; empty when it can. */
export function uploadProblems(d: WorkListDraft): string[] {
  const out: string[] = [];
  if (!d.fileBase64) out.push('Choose the work list file.');
  if (!WORK_LIST_FORMATS.some(([f]) => f === d.format)) out.push('Choose a format.');
  if (!d.contractNumber.trim()) out.push('Say where the contract number is.');
  if (!d.entityId.trim()) out.push('Say where the entity ID is.');
  if (readsItems(d.format) && !d.rowsPath.trim()) out.push('Say which repeated item is one contract.');
  if (d.format === 'DELIMITED' && d.delimiter.length !== 1 && d.delimiter !== '\\t') out.push('The delimiter is one character.');
  if (!(Number.isInteger(d.atATime) && d.atATime >= 1 && d.atATime <= 10)) out.push('At a time is 1 to 10.');
  if (!HH_MM.test(d.windowStart) || !HH_MM.test(d.windowEnd)) out.push('The window is two times, HH:MM.');
  if (!(Number.isInteger(d.slowSeconds) && d.slowSeconds >= 1 && d.slowSeconds <= 300)) out.push('Slow is 1 to 300 seconds.');
  return out;
}

/** What is sent; call only when {@link uploadProblems} is empty. */
export function toUpload(d: WorkListDraft): WorkListUpload {
  return {
    name: d.name.trim() || 'Work list', fileBase64: d.fileBase64 ?? '', format: d.format,
    layout: readsRows(d.format) ? { delimiter: d.format === 'DELIMITED' ? d.delimiter : null, header: d.header } : null,
    rowsPath: readsItems(d.format) ? d.rowsPath.trim() : null,
    contractNumber: d.contractNumber.trim(), entityId: d.entityId.trim(),
    atATime: d.atATime, windowStart: d.windowStart, windowEnd: d.windowEnd, slowSeconds: d.slowSeconds,
    fetchAgainEvenIfMigrated: d.fetchAgainEvenIfMigrated,
  };
}

/** A picked field: in JSON and XML it also sets the repeated item (both fields must be read within the same one). */
export function pickField(d: WorkListDraft, which: 'contractNumber' | 'entityId', choice: FieldChoice): WorkListDraft {
  const path = choice.rowsPath ? choice.value.slice(choice.rowsPath.length + 1) : choice.value;
  return { ...d, [which]: path, rowsPath: choice.rowsPath ?? d.rowsPath };
}
