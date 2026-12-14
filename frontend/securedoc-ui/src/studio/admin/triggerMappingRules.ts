/**
 * Task 0293: the rules behind a watched folder's "Trigger file" section. Pure, so they are tested without a browser.
 * Paths and words only: nothing here holds a document value except a Test result, which is never stored.
 */
import type {
  FoundTriggerField, MappableField, TriggerDiscovery, TriggerFileFormat, TriggerLayout, TriggerMapping,
  TriggerMappingTestResult, TriggerReadiness, TriggerReadinessMode, TriggerRows,
} from '../../types';

export const FORMATS: [TriggerFileFormat, string][] = [
  ['LEXAVAULT_JSON', 'LexaVault JSON (our own form)'],
  ['JSON', "The sender's own JSON"],
  ['XML', "The sender's own XML"],
  ['DELIMITED', 'CSV, TSV or another delimiter'],
  ['KEY_VALUE', 'Text of name = value lines'],
  ['FIXED_WIDTH', 'Fixed-width text (columns by position)'],
  ['XLSX', 'Excel workbook (.xlsx, first sheet)'],
  ['MARKER', 'Marker only (its content is not read)'],
];

export const FORMAT_HINTS: Record<TriggerFileFormat, string> = {
  LEXAVAULT_JSON: 'Read as today: businessIdentifiers, metadata, priority and files.',
  JSON: 'Each path is a JSON Pointer, for example /deal/id.',
  XML: 'Each path is an XPath, for example /Package/Contract/Number. A file with a DOCTYPE is refused.',
  DELIMITED: 'Each path is a column: its header, or "column 3" without a header. Quotes as in RFC 4180.',
  KEY_VALUE: 'Each path is a name. A line is name = value or name: value; # starts a comment.',
  FIXED_WIDTH: 'Each path is a span of characters, for example "characters 1-10".',
  XLSX: 'Each path is a column of the first sheet: its header, or "column C". Formulas are never worked out; a workbook with macros is refused.',
  MARKER: 'Every PDF in the drop is taken. The case gets no field values from the drop; its field check holds it.',
};

/** A format that reads paths (task 0304: every structured format). */
export const readsPaths = (format: TriggerFileFormat): boolean => format !== 'LEXAVAULT_JSON' && format !== 'MARKER';

/** A format read as rows: a header or not, one row per document or one for the case. */
export const readsRows = (format: TriggerFileFormat): boolean => format === 'DELIMITED' || format === 'FIXED_WIDTH' || format === 'XLSX';

/** JSON and XML only: a list entry may hold the file name below it. */
export const hasEntries = (format: TriggerFileFormat): boolean => format === 'JSON' || format === 'XML';

export const DELIMITERS: [string, string][] = [[',', 'Comma ,'], [';', 'Semicolon ;'], ['\t', 'Tab'], ['|', 'Bar |']];
export const ROWS: [TriggerRows, string][] = [
  ['PER_DOCUMENT', 'One row per document (the rows agree on the case’s fields)'],
  ['ONE_ROW', 'One row for the case (the file list in one cell)'],
];
export const READINESS: [TriggerReadinessMode, string][] = [
  ['TRIGGER', 'When the trigger file is there'],
  ['MANIFEST_AND_MARKER', 'When the trigger file and a completion marker are both there'],
  ['LOCK_WHILE_WRITING', 'When no lock file is left and nothing has changed for the settle time'],
];
export const READINESS_HINTS: Record<TriggerReadinessMode, string> = {
  TRIGGER: 'As before. A settle time is optional.',
  MANIFEST_AND_MARKER: 'For example batch.xml with batch.xml.done or batch.ok. The marker is never a document.',
  LOCK_WHILE_WRITING: 'The sender makes the lock (for example *.lck) while it copies and removes it when done. A lock is never a document; one left 24 hours is reported.',
};

export const DEFAULT_LAYOUT: Required<TriggerLayout> = { delimiter: ',', header: true, rows: 'PER_DOCUMENT', listSeparator: ';' };
export const DEFAULT_READINESS: TriggerReadiness = { mode: 'TRIGGER', pattern: null, settleSeconds: 0 };

/** The layout as sent for a format: only what the format uses. */
export function layoutFor(format: TriggerFileFormat, layout: TriggerLayout | null | undefined): TriggerLayout | null {
  if (!readsRows(format) && format !== 'KEY_VALUE') return null;
  const l = { ...DEFAULT_LAYOUT, ...(layout ?? {}) };
  const separator = (l.listSeparator ?? '').length ? l.listSeparator : ';';
  if (format === 'KEY_VALUE') return { delimiter: null, header: false, rows: 'PER_DOCUMENT', listSeparator: separator };
  return {
    delimiter: format === 'DELIMITED' ? l.delimiter || ',' : null,
    header: !!l.header, rows: l.rows ?? 'PER_DOCUMENT', listSeparator: separator,
  };
}

/** The readiness as sent: no pattern for TRIGGER; a lock always has a settle time. */
export function readinessFor(readiness: TriggerReadiness | null | undefined): TriggerReadiness {
  const r = { ...DEFAULT_READINESS, ...(readiness ?? {}) };
  const settle = Number.isFinite(r.settleSeconds) ? Math.max(0, Math.round(r.settleSeconds ?? 0)) : 0;
  return {
    mode: r.mode,
    pattern: r.mode === 'TRIGGER' ? null : (r.pattern ?? '').trim() || null,
    settleSeconds: r.mode === 'LOCK_WHILE_WRITING' && settle === 0 ? 60 : settle,
  };
}

/**
 * Task 0293 (design chat 23:14, option a): a marker gives no case fields, so on an entity with a required or Primary
 * field every marker drop is refused (fail closed). The screen says so before it is saved; null when it does not apply.
 */
export function markerWarning(format: TriggerFileFormat, fields: readonly MappableField[]): string | null {
  if (format !== 'MARKER') return null;
  const required = fields.filter((f) => f.required).map((f) => f.label);
  if (!required.length) return null;
  return `This entity requires ${required.join(', ')}. A marker file gives no case fields, so every marker drop here `
    + 'will be refused. Use a format that holds them (start from an example).';
}

/** "RUSH = URGENT" per line, to a table. A line without "=" is ignored; the last of two same words wins. */
export function parseWords(text: string): Record<string, string> {
  const out: Record<string, string> = {};
  for (const line of text.split(/\r?\n/)) {
    const at = line.indexOf('=');
    if (at < 0) continue;
    const theirs = line.slice(0, at).trim();
    const ours = line.slice(at + 1).trim().toUpperCase();
    if (theirs && ours) out[theirs] = ours;
  }
  return out;
}

export function formatWords(words: Record<string, string> | undefined | null): string {
  return Object.entries(words ?? {}).map(([theirs, ours]) => `${theirs} = ${ours}`).join('\n');
}

/** The draft as sent: blank paths dropped, and paths left out where the format reads none. */
export function toSend(d: TriggerMapping): TriggerMapping {
  const paths = readsPaths(d.format);
  const blank = (v?: string | null) => (paths && v && v.trim() ? v.trim() : null);
  const fields: Record<string, string> = {};
  if (paths) for (const [k, v] of Object.entries(d.fields)) if (v.trim()) fields[k] = v.trim();
  return {
    format: d.format, pattern: d.pattern.trim(), fields,
    filesPath: blank(d.filesPath), fileNamePath: hasEntries(d.format) ? blank(d.fileNamePath) : null, documentIdPath: blank(d.documentIdPath), replacesPath: blank(d.replacesPath),
    priorityPath: blank(d.priorityPath), priorityWords: paths ? d.priorityWords : {},
    levelPath: blank(d.levelPath), levelWords: paths ? d.levelWords : {},
    entityCheckPath: blank(d.entityCheckPath), entityCheckValue: paths && d.entityCheckPath?.trim() ? (d.entityCheckValue ?? '').trim() : null,
    layout: layoutFor(d.format, d.layout), readiness: readinessFor(d.readiness),
  };
}

/** True when the draft would save something different from the saved one. */
export function changed(saved: TriggerMapping, draft: TriggerMapping): boolean {
  return JSON.stringify(toSend(saved)) !== JSON.stringify(toSend(draft));
}

/** The line for a version in the list. */
export function versionLine(v: TriggerMapping): string {
  const name = FORMATS.find(([f]) => f === v.format)?.[1] ?? v.format;
  const back = v.restoredFrom ? ` (back to version ${v.restoredFrom})` : '';
  return `Version ${v.version}: ${name}, ${v.pattern}${back}`;
}

/** One line per field for a Test: the value, or why the folder's setting is used. A sensitive value is never shown. */
/** Task 0304: the names typed for "Names in a drop", one per line or separated by commas. */
export function dropNames(text: string): string[] {
  return text.split(/[\r\n,]+/).map((n) => n.trim()).filter(Boolean);
}

/** Task 0304 (design 2a): whether a drop with the names given would be taken now, or would wait and why. */
export function dropLine(drop: TriggerMappingTestResult['drop']): string | null {
  if (!drop) return null;
  switch (drop.waiting) {
    case null: return drop.settleSeconds > 0
      ? `A drop with these names would be taken once nothing in it has changed for ${drop.settleSeconds} seconds.`
      : 'A drop with these names would be taken now.';
    case 'trigger': return 'A drop with these names would wait: no file matches the trigger file name.';
    case 'marker': return 'A drop with these names would wait: the completion marker is not there.';
    case 'lock': return 'A drop with these names would wait: a lock file is still there.';
    case 'two-triggers': return 'A drop with these names would be refused: two files match the trigger file name.';
    default: return 'A drop with these names would wait.';
  }
}

export function testLines(result: TriggerMappingTestResult, fields: MappableField[]): string[] {
  const drop = dropLine(result.drop);
  const read = readLines(result, fields);
  return drop ? [drop, ...read] : read;
}

function readLines(result: TriggerMappingTestResult, fields: MappableField[]): string[] {
  if (result.refusalCode) return [`The drop would be refused: ${result.refusalCode}${result.refusedAt ? ` (at ${result.refusedAt})` : ''}.`];
  const label = (key: string) => fields.find((f) => f.key === key)?.label ?? key;
  const lines = result.fields.map((f) => !f.found ? `${label(f.key)}: not found; the case has no value from the file`
    : f.masked ? `${label(f.key)}: found (sensitive, not shown)` : `${label(f.key)}: ${f.value}`);
  lines.push(`Priority: ${result.priority ?? (result.notFound.includes('priority') ? 'not found; the folder’s default' : 'the folder’s default')}`);
  lines.push(`Level: ${result.level ?? 'the folder’s level'}`);
  lines.push(result.files.length ? `Files: ${result.files.join(', ')}` : 'Files: every PDF in the drop');
  return lines;
}

// ---- Task 0304: start from an example ----

/** A name compared ignoring case, _, -, spaces and dots; number, no, num and nbr are one word, as are id and identifier. */
export function nameKey(name: string): string {
  return name.replace(/([a-z])([A-Z])/g, '$1 $2').toLowerCase().split(/[^a-z0-9]+/).filter(Boolean)
    .map((w) => (['number', 'num', 'nbr', 'no', 'nr'].includes(w) ? 'no' : w === 'identifier' ? 'id' : w)).join('');
}

/** The fields a case field may be filled from: one value for the case (not inside a repeated list). */
export const caseFieldChoices = (d: TriggerDiscovery): FoundTriggerField[] => d.fields.filter((f) => f.group === null && !(f.shape.startsWith('a list of')));

/**
 * For each case field, the found field whose name matches it best, only when the best is clear: the same name (3), or
 * one name inside the other (2). A found field is suggested once at most. Never saved by itself.
 */
export function suggestFields(d: TriggerDiscovery, caseFields: readonly MappableField[]): Record<string, string> {
  const choices = caseFieldChoices(d);
  const taken = new Set<string>();
  const out: Record<string, string> = {};
  for (const f of caseFields) {
    const wanted = [nameKey(f.key), nameKey(f.label)].filter((w) => w.length >= 2);
    const scored = choices.filter((c) => !taken.has(c.path)).map((c) => {
      const k = nameKey(c.name);
      const score = wanted.some((w) => w === k) ? 3 : wanted.some((w) => k.length >= 3 && (k.includes(w) || w.includes(k))) ? 2 : 0;
      return { c, score };
    }).filter((x) => x.score > 0).sort((a, b) => b.score - a.score);
    if (!scored.length || (scored.length > 1 && scored[1].score === scored[0].score)) continue;
    out[f.key] = scored[0].c.path;
    taken.add(scored[0].c.path);
  }
  return out;
}

/** What a found field shows: its name and its sample, or only its shape (always only the shape for a sensitive case field). */
export function foundLabel(f: FoundTriggerField, sensitive = false): string {
  const shown = !sensitive && f.sample !== null ? `“${f.sample}”` : f.shape;
  return `${f.name} (${shown})`;
}

/** The dropdown for one case field: none, then the fields found. */
export function fieldOptions(d: TriggerDiscovery, sensitive: boolean): [string, string][] {
  return [['', '— not in the file —'], ...caseFieldChoices(d).map((f): [string, string] => [f.path, foundLabel(f, sensitive)])];
}

/** The file list: a repeated list (JSON, XML, a repeated name) or any column (rows). */
export function fileListOptions(d: TriggerDiscovery): [string, string][] {
  const lists = readsRows(d.format) ? d.fields : d.fields.filter((f) => f.group === null && f.repeated);
  return [['', '— none: every PDF in the drop —'], ...lists.map((f): [string, string] => [f.path, foundLabel(f)])];
}

/** Within one entry of the list: the file name (JSON and XML). */
export function fileNameOptions(d: TriggerDiscovery, filesPath: string | null | undefined): [string, string][] {
  const inside = d.fields.filter((f) => filesPath && f.group === filesPath);
  return [['', '— the entry itself —'], ...inside.map((f): [string, string] => [f.path, foundLabel(f)])];
}

/** The pattern a new connection starts with (the watched folder's built-in trigger file name). */
export const DEFAULT_PATTERN = 'manifest.json';

/**
 * Task 0326 (F3): the pattern an example suggests, from its own file name: `*.xml` for `TS-425566.xml`. None for a name
 * without an extension or a PDF (a trigger file is never a PDF).
 */
export function suggestedPattern(exampleName: string | null | undefined): string | null {
  const m = /\.([A-Za-z0-9]{1,10})$/.exec((exampleName ?? '').trim());
  if (!m || m[1].toLowerCase() === 'pdf') return null;
  return `*.${m[1].toLowerCase()}`;
}

/**
 * The draft after an example: its format, layout, file list and the clear suggestions; words and readiness kept. The
 * pattern is kept unless it is still blank or the built-in one, when the example's own extension is suggested (0326).
 */
export function applyDiscovery(draft: TriggerMapping, d: TriggerDiscovery, caseFields: readonly MappableField[], exampleName?: string): TriggerMapping {
  const untouched = !draft.pattern?.trim() || draft.pattern.trim() === DEFAULT_PATTERN;
  const suggested = suggestedPattern(exampleName);
  return {
    ...draft,
    pattern: untouched && suggested ? suggested : draft.pattern,
    format: d.format,
    layout: layoutFor(d.format, d.layout),
    fields: readsPaths(d.format) ? suggestFields(d, caseFields) : {},
    filesPath: d.filesPath, fileNamePath: d.fileNamePath, documentIdPath: null, replacesPath: null,
    priorityPath: null, levelPath: null, entityCheckPath: null, entityCheckValue: null,
  };
}

/** A file's bytes as base64 (the example and a Test file are sent as they are). */
export function toBase64(bytes: Uint8Array): string {
  let binary = '';
  for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(binary);
}

/** The line that says what the example was found to be. */
export function discoveryLine(d: TriggerDiscovery): string {
  if (d.format === 'MARKER') return 'This file has no fields we can read: it is used as a marker (its arrival is the trigger).';
  const name = FORMATS.find(([f]) => f === d.format)?.[1] ?? d.format;
  const rows = readsRows(d.format) ? `, ${d.rows} row${d.rows === 1 ? '' : 's'}` : '';
  return `Found: ${name}${rows}, ${d.fields.length} field${d.fields.length === 1 ? '' : 's'}. Values that look sensitive show only their shape.`;
}
