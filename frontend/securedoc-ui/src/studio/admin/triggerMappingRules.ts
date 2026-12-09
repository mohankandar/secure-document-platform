/**
 * Task 0293: the rules behind a watched folder's "Trigger file" section. Pure, so they are tested without a browser.
 * Paths and words only: nothing here holds a document value except a Test result, which is never stored.
 */
import type { MappableField, TriggerFileFormat, TriggerMapping, TriggerMappingTestResult } from '../../types';

export const FORMATS: [TriggerFileFormat, string][] = [
  ['LEXAVAULT_JSON', 'LexaVault JSON (our own form)'],
  ['JSON', "The sender's own JSON"],
  ['XML', "The sender's own XML"],
  ['MARKER', 'Marker only (its content is not read)'],
];

export const FORMAT_HINTS: Record<TriggerFileFormat, string> = {
  LEXAVAULT_JSON: 'Read as today: businessIdentifiers, metadata, priority and files.',
  JSON: 'Each path is a JSON Pointer, for example /deal/id.',
  XML: 'Each path is an XPath, for example /Package/Contract/Number. A file with a DOCTYPE is refused.',
  MARKER: 'Every PDF in the drop is taken. The case gets no field values from the drop; its field check holds it.',
};

/** A format that reads paths. */
export const readsPaths = (format: TriggerFileFormat): boolean => format === 'JSON' || format === 'XML';

/**
 * Task 0293 (design chat 23:14, option a): a marker gives no case fields, so on an entity with a required or Primary
 * field every marker drop is refused (fail closed). The screen says so before it is saved; null when it does not apply.
 */
export function markerWarning(format: TriggerFileFormat, fields: readonly MappableField[]): string | null {
  if (format !== 'MARKER') return null;
  const required = fields.filter((f) => f.required).map((f) => f.label);
  if (!required.length) return null;
  return `This entity requires ${required.join(', ')}. A marker file gives no case fields, so every marker drop here `
    + 'will be refused. Use JSON or XML to read them from the trigger file.';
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
    filesPath: blank(d.filesPath), fileNamePath: blank(d.fileNamePath), documentIdPath: blank(d.documentIdPath), replacesPath: blank(d.replacesPath),
    priorityPath: blank(d.priorityPath), priorityWords: paths ? d.priorityWords : {},
    levelPath: blank(d.levelPath), levelWords: paths ? d.levelWords : {},
    entityCheckPath: blank(d.entityCheckPath), entityCheckValue: paths && d.entityCheckPath?.trim() ? (d.entityCheckValue ?? '').trim() : null,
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
export function testLines(result: TriggerMappingTestResult, fields: MappableField[]): string[] {
  if (result.refusalCode) return [`The drop would be refused: ${result.refusalCode}${result.refusedAt ? ` (at ${result.refusedAt})` : ''}.`];
  const label = (key: string) => fields.find((f) => f.key === key)?.label ?? key;
  const lines = result.fields.map((f) => !f.found ? `${label(f.key)}: not found; the case has no value from the file`
    : f.masked ? `${label(f.key)}: found (sensitive, not shown)` : `${label(f.key)}: ${f.value}`);
  lines.push(`Priority: ${result.priority ?? (result.notFound.includes('priority') ? 'not found; the folder’s default' : 'the folder’s default')}`);
  lines.push(`Level: ${result.level ?? 'the folder’s level'}`);
  lines.push(result.files.length ? `Files: ${result.files.join(', ')}` : 'Files: every PDF in the drop');
  return lines;
}
