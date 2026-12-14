/**
 * Task 0351: Admin › Platform operations › Engine settings in plain words. Only the swappable parts are here, never a
 * trial switch; the safety checks (burn check, the manager's checklist, the ID code-line check) are always on and not
 * shown. Pure functions, so the words are tested without a browser.
 */
import type { EngineSettings } from '../../types';

export type EngineRow = EngineSettings['choices'][number];

/** Each choice's name and its one plain sentence, by the API's stable name, in the page's order. */
export const ENGINE_CHOICES: Record<string, { name: string; sentence: string }> = {
  'scan-reader': { name: 'Scan text reader', sentence: 'Reads the words on scanned pages.' },
  'sideways-reader': { name: 'Sideways text reader', sentence: 'Reads lines printed sideways or upside down.' },
  'picture-ai-model': { name: 'Picture AI model', sentence: 'Looks at page pictures for values the text readers miss.' },
  'text-ai-model': { name: 'Text AI model', sentence: "Reads each page's text for sensitive values." },
  docling: { name: 'Docling page understanding', sentence: 'Finds table cells so a value is matched with its own label.' },
  clerk: { name: 'The clerk', sentence: 'Settles simple held items before a person sees them; anything unsure stays with a person.' },
  'manager-reread': { name: "The manager's picture re-read", sentence: 'Reads the finished file again with the picture AI model before it leaves.' },
};

const VALUE_WORDS: Record<string, string> = {
  on: 'On',
  off: 'Off',
  'full-read': 'Full read',
  'flagged-items': 'Flagged items',
  doctr: 'docTR',
  tesseract: 'Tesseract',
};

export const choiceName = (key: string): string => ENGINE_CHOICES[key]?.name ?? key;
export const choiceSentence = (key: string): string => ENGINE_CHOICES[key]?.sentence ?? '';

/** A value in words; a model keeps its own name; none: "Not set". */
export const valueText = (value: string | null | undefined): string =>
  !value ? 'Not set' : VALUE_WORDS[value] ?? value;

/** The rows in the page's order (an unknown name last, as the server sent it). */
export function orderedRows(rows: EngineRow[]): EngineRow[] {
  const order = Object.keys(ENGINE_CHOICES);
  const at = (r: EngineRow) => (order.indexOf(r.name) === -1 ? order.length : order.indexOf(r.name));
  return [...rows].sort((a, b) => at(a) - at(b));
}

/** Only what was changed, by name; an empty map when nothing was. */
export function engineChanges(rows: EngineRow[], edits: Record<string, string>): Record<string, string> {
  const out: Record<string, string> = {};
  for (const r of rows) {
    const v = edits[r.name];
    if (r.changeable && v !== undefined && v !== r.value) out[r.name] = v;
  }
  return out;
}

/** Who saved the settings in force: the first were written from the install; the audit names the person. */
export function savedByText(savedBy: string): string {
  return savedBy === 'install-settings' ? "the install's settings" : 'a Platform Operations administrator';
}

/** The sentence shown with a change: what it reaches. */
export const REACHES = 'A change reaches new cases only. Cases already running finish with the settings they started with.';

/** "12 Dec 2026 (round r17)"; no proof: "Not proven". The date is a release fact shipped with the build. */
export function lastProvenText(p: EngineRow['lastProven']): string {
  if (!p) return 'Not proven';
  const d = new Date(`${p.date}T00:00:00Z`);
  if (Number.isNaN(d.getTime())) return 'Not proven';
  const day = d.toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' });
  return `${day} (round ${p.round})`;
}
