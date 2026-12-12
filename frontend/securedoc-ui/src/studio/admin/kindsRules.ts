/**
 * Task 0322: the "What is redacted" part of the Sensitive data card, drawn from the kinds list (task 0317,
 * GET /business-admin/kinds). Every kind, group and preset comes from the list, so a kind added as data appears
 * with its switch and our suggestion without a change here. Pure functions, tested without a browser.
 */
import type { KindEntry, KindPreset, KindsList } from '../../types';

/** The values of the policy this part changes. */
export interface KindValues {
  enabledEntityTypes: string[];
  enabledPacks?: string[];
  keepLastFourKinds?: string[];
}

export const KINDS_WORDS = {
  presetsHeading: 'Presets',
  presetsHint: 'A preset turns its kinds on. You can then turn single kinds on or off below. Turning a preset off leaves its kinds as they are. A preset helps with a rule; it does not make a document compliant by itself.',
  coming: 'Coming',
  reworked: 'In use; being reworked',
  notCovered: 'Not covered:',
  turnedOffByYou: 'Turned off by you:',
  suggestedWith: 'Suggested with this preset, off until you turn it on below:',
  kindsHeading: 'Kinds of values',
  suggestOn: 'We suggest: on',
  suggestOff: 'We suggest: off',
  differs: 'differs',
  person: 'A person’s value',
  company: 'A company’s value',
  useSuggestions: 'Use our suggestions',
  useSuggestionsHint: 'Sets every kind to our suggestion. Nothing changes until you save.',
  reviewNotice: 'These are our suggestions. Review them: you choose what is redacted.',
  saveFirst: 'Save my choices',
  listVersion: (v: string) => `Kinds list ${v}`,
  unknown: (names: string) => `${names}: not in the kinds list, so not looked for. Turn it off to keep the settings accurate.`,
  responsibilityTitle: 'Leave these values visible?',
  responsibility: (name: string) => `${name} will be left visible on finished documents. We suggest keeping it on. You are responsible for this choice.`,
  responsibilityConfirm: 'Turn it off',
  styleRemove: 'Remove fully',
  styleLastFour: 'Keep the last 4',
} as const;

/** Presets shown, by key. The names the customer sees for today's packs; other presets keep the list's name. */
const PRESET_NAMES: Record<string, string> = { PCI_DSS: 'Card (PCI DSS)', GLBA: 'Financial (GLBA)', HIPAA: 'Health' };
/** A preset's name by key, for places that have no list at hand (the redaction record). */
export function presetName(key: string): string {
  return PRESET_NAMES[key] ?? key.replace(/_/g, ' ');
}
/** Not ready yet: shown greyed. An entity that already uses one keeps its switch. */
const COMING = new Set(['HIPAA']);
/** Not offered to an entity that does not use it. */
const HIDDEN = new Set(['FRCP_5_2']);
/** Planned presets that are not in the list yet. */
const PLANNED = [{ key: 'EUROPE', name: 'Europe' }];

export type PresetRow =
  | { kind: 'switch'; preset: KindPreset; name: string; on: boolean; reworked: boolean; turnedOff: string[]; suggested: string[] }
  | { kind: 'coming'; key: string; name: string };

export function presetRows(list: KindsList, values: KindValues): PresetRow[] {
  const packs = values.enabledPacks ?? [];
  const rows: PresetRow[] = [];
  for (const preset of list.presets) {
    const on = packs.includes(preset.key);
    const name = PRESET_NAMES[preset.key] ?? preset.name;
    if (!on && COMING.has(preset.key)) { rows.push({ kind: 'coming', key: preset.key, name }); continue; }
    if (!on && HIDDEN.has(preset.key)) continue;
    rows.push({ kind: 'switch', preset, name, on, reworked: on && (COMING.has(preset.key) || HIDDEN.has(preset.key)),
      turnedOff: on ? turnedOff(list, values, preset) : [],
      // Task 0072: kinds that fit the preset's rule but stay off until the customer turns them on.
      suggested: on ? (preset.suggestedKinds ?? []).filter((k) => !isOn(list, values, k)).map((k) => nameOf(list, k)) : [] });
  }
  for (const p of PLANNED) if (!rows.some((r) => (r.kind === 'coming' ? r.key : r.preset.key) === p.key)) rows.push({ kind: 'coming', ...p });
  return rows;
}

/** The names of a preset's kinds that are off although the preset is on. */
export function turnedOff(list: KindsList, values: KindValues, preset: KindPreset): string[] {
  return preset.kinds.filter((k) => !isOn(list, values, k)).map((k) => nameOf(list, k));
}

/** Turning a preset on turns its kinds on; turning it off leaves them as they are. */
export function setPreset<T extends KindValues>(values: T, preset: KindPreset, on: boolean): T {
  const packs = values.enabledPacks ?? [];
  const enabledPacks = on ? [...new Set([...packs, preset.key])] : packs.filter((k) => k !== preset.key);
  if (!on) return { ...values, enabledPacks };
  return { ...values, enabledPacks, enabledEntityTypes: [...new Set([...values.enabledEntityTypes, ...preset.kinds])] };
}

export function isOn(list: KindsList, values: KindValues, key: string): boolean {
  const kind = list.kinds.find((k) => k.key === key);
  return !!kind?.locked || values.enabledEntityTypes.includes(key);
}

export const nameOf = (list: KindsList, key: string) => list.kinds.find((k) => k.key === key)?.name ?? key;

export interface KindRow { kind: KindEntry; on: boolean; differs: boolean; keepLastFour: boolean }

/** The kinds in the list's groups and order. A kind whose group is not named still shows, under its own key. */
export function kindGroups(list: KindsList, values: KindValues): { key: string; name: string; rows: KindRow[] }[] {
  const groups = [...list.groups];
  for (const k of list.kinds) if (!groups.some((g) => g.key === k.group)) groups.push({ key: k.group, name: k.group });
  return groups.map((g) => ({
    ...g,
    rows: list.kinds.filter((k) => k.group === g.key).map((kind) => {
      const on = isOn(list, values, kind.key);
      return { kind, on, differs: on !== kind.suggested, keepLastFour: (values.keepLastFourKinds ?? []).includes(kind.key) };
    }),
  })).filter((g) => g.rows.length > 0);
}

/** Turning a kind on or off; turning it off also drops its "keep the last 4". A locked kind does not change. */
export function setKind<T extends KindValues>(list: KindsList, values: T, key: string, on: boolean): T {
  if (list.kinds.find((k) => k.key === key)?.locked) return values;
  const enabledEntityTypes = on ? [...new Set([...values.enabledEntityTypes, key])] : values.enabledEntityTypes.filter((k) => k !== key);
  const keepLastFourKinds = on ? values.keepLastFourKinds : (values.keepLastFourKinds ?? []).filter((k) => k !== key);
  return { ...values, enabledEntityTypes, ...(keepLastFourKinds ? { keepLastFourKinds } : {}) };
}

export function setLastFour<T extends KindValues>(values: T, key: string, keep: boolean): T {
  const now = values.keepLastFourKinds ?? [];
  return { ...values, keepLastFourKinds: keep ? [...new Set([...now, key])] : now.filter((k) => k !== key) };
}

/** Turning off a kind we suggest on asks once: the customer is responsible for leaving it visible. */
export const needsResponsibility = (kind: KindEntry, turningOn: boolean) => !turningOn && kind.suggested && !kind.locked;

/** Every kind of the list to our suggestion; a "keep the last 4" stays only for kinds that stay on. Presets unchanged. */
export function toSuggestions<T extends KindValues>(list: KindsList, values: T): T {
  const enabledEntityTypes = list.kinds.filter((k) => k.suggested || k.locked).map((k) => k.key);
  return { ...values, enabledEntityTypes,
    keepLastFourKinds: (values.keepLastFourKinds ?? []).filter((k) => enabledEntityTypes.includes(k)) };
}

/** Whether every kind of the list is at our suggestion. */
export const atSuggestions = (list: KindsList, values: KindValues) =>
  list.kinds.every((k) => isOn(list, values, k.key) === (k.suggested || k.locked));

/** Keys that are on but are not in the list: never looked for. */
export const unknownKinds = (list: KindsList, values: KindValues) =>
  values.enabledEntityTypes.filter((k) => !list.kinds.some((x) => x.key === k));

export const whoseText = (whose: string) => whose === 'person' ? KINDS_WORDS.person : whose === 'company' ? KINDS_WORDS.company : '';
export const lastFourAllowed = (kind: KindEntry) => kind.styles.includes('last-four');
