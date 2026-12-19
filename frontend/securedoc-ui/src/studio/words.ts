/**
 * One name for everything people see in the Case File design (docs/work/ui/SPEC.md, "Vocabulary").
 * Screens take their words from here; they do not spell names of stages, places or sensitive types themselves.
 * Plain TypeScript whose only import is the LV code registry (task 0025), so node's test runner can check it directly.
 */
import { hasLvCode, isLvCode, lvCodeFor, lvEntry, lvLabel } from './lvCodes.ts';

/** The brand link's accessible name. Branding without a name reads "LexaVault home", never "undefined home". */
export function brandHomeName(applicationName: string | null | undefined): string {
  const name = typeof applicationName === 'string' ? applicationName.trim() : '';
  return `${name || 'LexaVault'} home`;
}

/* ---------- Places in the app (routes stay as they are) ---------- */

export const NAV = {
  cases: 'Cases',
  newCase: 'New case',
  review: 'Review',
  /** Task 0029: the cases a destination refused (EXPORT_RESEND). */
  waiting: 'Waiting for you',
  reports: 'Reports',
  admin: 'Admin',
  support: 'Support',
} as const;

/**
 * U026 (WCAG 2.4.2 Page titled): the browser tab names the screen first, then the product, for example
 * "Review · LexaVault". The admin area comes from the address (/admin/<area>).
 */
const ADMIN_TITLES: Record<string, string> = {
  policy: 'Redaction & retention', fields: 'Case fields', integrations: 'Integrations', identity: 'Sign-in', health: 'Platform operations', audit: 'Audit trail', notifications: 'Notifications',
};
export function screenTitle(pathname: string, product: string): string {
  const [first, second, third] = pathname.split('/').filter(Boolean);
  let screen: string;
  if (!first) screen = NAV.cases;
  else if (first === 'case') screen = `Case · ${NAV.cases}`;
  else if (first === 'intake') screen = NAV.newCase;
  else if (first === 'review') screen = NAV.review;
  else if (first === 'waiting') screen = NAV.waiting;
  else if (first === 'reports') screen = NAV.reports;
  else if (first === 'admin') screen = second && ADMIN_TITLES[second] ? `${ADMIN_TITLES[second]} · ${NAV.admin}` : NAV.admin;
  else if (first === 'support') screen = second === 'incidents' && third ? `Problem · ${NAV.support}` : second === 'export' ? `Export · ${NAV.support}` : NAV.support;
  else if (first === 'help') screen = 'Error codes · Help';
  else if (first === 'approvals') screen = 'Delivery approval';
  else if (first === 'technical-exceptions') screen = `Problem · ${NAV.support}`;
  else if (first === 'packages' && third === 'manual-processing') screen = 'Continue manually';
  else screen = '';
  return screen ? `${screen} · ${product}` : product;
}

/* ---------- Stages ---------- */

export type StageWordKey = 'intake' | 'redacting' | 'review' | 'approval' | 'exporting' | 'delivered' | 'stopped' | 'unknown';

export const STAGE_NAMES: Record<StageWordKey, string> = {
  intake: 'New',
  redacting: 'Redacting',
  review: 'Review',
  approval: 'Approval',
  exporting: 'Exporting',
  delivered: 'Exported',
  stopped: 'Stopped',
  unknown: 'Unrecognized',
};

/** Task 0048: the processing step a case is at (case panel chip). Same words in the inline and staged pipelines. */
export const PROCESSING_STEP_WORDS = {
  text: 'Text',
  find: 'Find',
  review: 'Review',
  redact: 'Redact',
  exporting: 'Exporting',
} as const;

/** Task 0048: the line that holds the step chip, and what it means for someone who hovers it. */
export const PROCESSING_STEP_LINE = {
  label: 'Now at',
  hint: 'Text: reading the documents. Find: looking for sensitive data. Review: a person decides. Redact: blacking out and checking. Exporting: sending.',
} as const;

/** The groups on the Cases page. */
export const CASE_GROUPS = {
  needsYou: 'Needs you',
  /** Task 0258 (U1): the one line Needs you shows when nothing waits. */
  needsYouClear: 'Needs you: 0, all clear',
  inProgress: 'In progress',
  inProgressNote: 'LexaVault or a colleague has these',
  stopped: STAGE_NAMES.stopped,
  delivered: STAGE_NAMES.delivered,
  /** Task 0111: the button under a group that has more cases than it shows. */
  showMore: (next: number, left: number) => `Show ${next} more (${left.toLocaleString()} not shown)`,
  /** Task 0108: only today's exported cases are listed; older ones are in Find and Reports. */
  deliveredToday: `${STAGE_NAMES.delivered} today`,
  deliveredTodayNote: 'Older cases: Find, or Reports',
  /** Task 0108: a collapsed group's line ends in "Show"; an open one in "Hide". */
  show: 'Show',
  hide: 'Hide',
  /** Task 0108: the floating pill; new cases never jump into the list. */
  newCases: (n: number) => `${n.toLocaleString()} new ${n === 1 ? 'case' : 'cases'} · Show`,
  showAll: 'Show all',
} as const;

/**
 * Task 0108 (approved "Cases at volume"): the plain sentence for each stage box, shown on hover and in the heading row
 * when the box is chosen. Stopped cases are worked by IT in Support (owner 2026-11-27 22:00).
 */
export const STAGE_HELP: Record<'intake' | 'redacting' | 'review' | 'approval' | 'delivered' | 'stopped', string> = {
  intake: 'Received, waiting for LexaVault to start.',
  redacting: 'LexaVault is finding and blacking out sensitive data.',
  review: 'A person checks what LexaVault could not decide.',
  approval: 'Redaction is done; a supervisor signs off before sending.',
  delivered: 'Sent to its destination today, or being sent now.',
  stopped: 'Processing stopped; IT works on these in Support.',
};

/** Task 0108: the small tags after a case's name, and the case panel's line for a stopped case. */
/** Task 0124: newVersion, the case's latest batch brought a new version of a document (as the case panel's History). */
export const CASE_TAGS = { urgent: 'Urgent', sendFailed: 'Send failed', withIt: 'With IT', newVersion: 'New version' } as const;

/* ---------- Sensitive types ---------- */

export interface SensitiveType {
  /** The policy and detection key, as the server sends it. */
  key: string;
  /** The one name people see, in Review, Policy, the case panel and Continue manually. */
  name: string;
  /** The plural, for counts such as "2 more Dates of birth". */
  plural: string;
  /** What the detection finds, for the policy screen. */
  detects: string;
}

/**
 * The types the detection acts on (SensitiveContentPromptBuilder and the heuristic adapters). Each finds an exact
 * text span and redacts only that span; none redacts a whole page, image or document.
 */
export const SENSITIVE_TYPES: readonly SensitiveType[] = [
  { key: 'SSN', name: 'Social Security Number', plural: 'Social Security Numbers', detects: 'Full Social Security Numbers in text, including clearly labeled test values. Form, reference and case numbers are excluded.' },
  { key: 'DATE_OF_BIRTH', name: 'Date of birth', plural: 'Dates of birth', detects: 'A person’s birth date only. Signature, payment, effective and other dates are excluded.' },
  { key: 'CREDIT_CARD_NUMBER', name: 'Credit card number', plural: 'Credit card numbers', detects: 'Full 13–19 digit payment card numbers. Masked or last-four displays and account numbers are excluded.' },
  { key: 'CREDIT_SCORE', name: 'Credit score', plural: 'Credit scores', detects: 'A consumer credit or FICO score tied to a person or report. Bare three-digit numbers are excluded.' },
  // Task 0043: pattern kinds that are off for every entity until a Business Admin switches them on.
  { key: 'BANK_ROUTING_NUMBER', name: 'Bank routing number', plural: 'Bank routing numbers', detects: 'A 9-digit ABA routing number with a valid checksum, next to a routing label or on a check’s bottom line. Off by default.' },
  { key: 'BANK_ACCOUNT_NUMBER', name: 'Bank account number', plural: 'Bank account numbers', detects: 'A 4–17 digit number next to an account label, or the account field on a check’s bottom line. Phone numbers, dates and amounts are excluded. Off by default.' },
  { key: 'ITIN', name: 'ITIN', plural: 'ITINs', detects: 'An Individual Taxpayer Identification Number (9NN-NN-NNNN) next to an ITIN label. Kept apart from SSNs. Off by default.' },
  { key: 'EIN', name: 'EIN', plural: 'EINs', detects: 'A business’s Employer Identification Number (NN-NNNNNNN) next to an EIN or tax ID label. Off by default.' },
  { key: 'DRIVERS_LICENSE_NUMBER', name: 'Driver’s license number', plural: 'Driver’s license numbers', detects: 'A driver’s license number, only next to a driver’s license or DL label. Off by default.' },
  { key: 'PASSPORT_NUMBER', name: 'Passport number', plural: 'Passport numbers', detects: 'A passport number, only next to a passport label. Off by default.' },
  { key: 'NATIONAL_ID_NUMBER', name: 'National ID number', plural: 'National ID numbers', detects: 'A foreign national ID card number, next to its label or in the card\'s machine-readable lines. On by default.' },
  // Task 0072: found by the AI; a person always decides.
  { key: 'PERSON_NAME', name: 'Person name', plural: 'Person names', detects: 'A person’s name, found by the AI in the text. Every one is shown in Review; none is redacted without a person. Off by default.' },
  // Task 0064: found on the page image, not in its text.
  { key: 'SIGNATURE', name: 'Signature or initials', plural: 'Signatures and initials', detects: 'A handwritten signature or initials next to a signature or initials label, and any the vision model finds. Off by default.' },
  { key: 'FACE_PHOTO', name: 'Face photo', plural: 'Face photos', detects: 'A photo of a person’s face, for example on an ID copy. Found by the vision model only. Off by default.' },
  // Task 0062: locked items with the credit card number: always on, always removed in full.
  { key: 'CVV', name: 'Card security code (CVV)', plural: 'Card security codes', detects: 'A 3 or 4 digit card security code (CVV, CVC), only next to its label. Always on.' },
  { key: 'PIN', name: 'PIN', plural: 'PINs', detects: 'A 4 to 6 digit PIN, only next to a PIN label. Always on.' },
];

/** Task 0064: not a type to switch on: a page LexaVault could not read and a person must look at. */
export const UNREAD_PAGE = 'UNREAD_PAGE';
/**
 * Task 0317: kinds of the kinds list with no code constant, found only with the kinds-list switch on. Named here so a
 * finding of one reads well on every screen; not offered as a switch on today's policy card (C's 0322 settings screen
 * draws them from GET /business-admin/kinds).
 */
const LIST_ONLY: readonly SensitiveType[] = [
  { key: 'CARD_EXPIRY', name: 'Card expiry date', plural: 'Card expiry dates', detects: 'The expiry date printed with a payment card number (MM/YY), only next to its label on a page that names a card number. Off by default.' },
];
const NOT_CONFIGURABLE: readonly SensitiveType[] = [
  { key: UNREAD_PAGE, name: 'Page to check', plural: 'Pages to check', detects: 'A page the vision model could not read.' },
];

/** Other spellings the server or older data use for the same types. */
const SENSITIVE_ALIASES: Record<string, string> = {
  US_SSN: 'SSN',
  SOCIAL_SECURITY_NUMBER: 'SSN',
  DOB: 'DATE_OF_BIRTH',
  BIRTH_DATE: 'DATE_OF_BIRTH',
  CARD_NUMBER: 'CREDIT_CARD_NUMBER',
  PAYMENT_CARD_NUMBER: 'CREDIT_CARD_NUMBER',
};

function normalizeTypeKey(raw: string): string {
  const key = raw.trim().replace(/[\s-]+/g, '_').toUpperCase();
  return SENSITIVE_ALIASES[key] ?? key;
}

export function findSensitiveType(raw: string | null | undefined): SensitiveType | undefined {
  if (!raw) return undefined;
  const key = normalizeTypeKey(raw);
  return SENSITIVE_TYPES.find((t) => t.key === key) ?? LIST_ONLY.find((t) => t.key === key)
    ?? NOT_CONFIGURABLE.find((t) => t.key === key);
}

/** The name for a sensitive type. An unknown type is shown in sentence case, never as a raw code. */
export function sensitiveTypeName(raw: string | null | undefined): string {
  if (!raw) return 'Sensitive value';
  return findSensitiveType(raw)?.name ?? sentenceCase(raw);
}

/** The plural for counts. An unknown type becomes "<Name> findings" rather than a guessed plural. */
export function sensitiveTypePlural(raw: string | null | undefined): string {
  if (!raw) return 'Sensitive values';
  return findSensitiveType(raw)?.plural ?? `${sentenceCase(raw)} findings`;
}

/** One key per type, so aliases (US_SSN, SSN) count as the same type. */
export function sensitiveTypeKey(raw: string | null | undefined): string {
  return raw ? normalizeTypeKey(raw) : '';
}

/* ---------- Review ---------- */

export const REVIEW_WORDS = {
  placeNotFound: 'place not found',
  textFound: 'Text found',
} as const;

/** Task 0064: which path found an item, in words. Null when the server sent nothing usable (older findings). */
const FOUND_BY: Record<string, string> = {
  TEXT: 'Page text',
  SIGNATURE: 'Signature detector',
  VISION: 'Vision model',
  PAGE_CHECK: 'Page check',
};
export function foundByText(foundBy: readonly string[] | null | undefined): string | null {
  if (!Array.isArray(foundBy)) return null;
  const names = foundBy.map((path) => FOUND_BY[path]).filter((name): name is string => Boolean(name));
  return names.length > 0 ? names.join(' and ') : null;
}

/** Task 0064: what a person is asked about a page the vision model did not read. */
export const UNREAD_PAGE_WORDS = {
  why: 'This page needs the vision model, and it could not be read that way. Nothing on it was passed unread: look over the whole page.',
  label: 'Unreadable: check by hand',
  hint: 'Drag across the page to mark each thing to redact, as many as needed. Then tick the box below. If the page holds nothing to redact, tick it without a mark.',
  reviewed: 'I have reviewed this page',
  remove: 'Remove mark',
  done: (boxes: number) => (boxes === 0 ? 'Done, nothing to redact' : `Redact ${boxes} ${boxes === 1 ? 'mark' : 'marks'}`),
  needsTick: 'Tick “I have reviewed this page” first.',
} as const;

/**
 * Task 0131 (D10): each reason a page check holds a page has its own plain sentence and label; the vision model's
 * error codes (LV-AI-…, LV-PRC-006) and VISION_OFF share the "could not be read" words.
 */
export const PAGE_CHECK_WORDS: Record<string, { label: string; why: string }> = {
  GROUP_INCOMPLETE: {
    label: 'Check for a Social Security number',
    why: 'A date of birth was found but no Social Security number: check the page for one. Mark it if it is there.',
  },
  TEXT_NOT_READABLE: {
    label: 'Text not readable: check by hand',
    why: 'The text on this page could not be read (a poor scan or handwriting). The vision model read it, but its reading alone is not enough: look over the whole page and mark anything sensitive.',
  },
  // The reviewer is told the place is unknown rather than shown a cover on a field the model only guessed.
  ITEM_NOT_PLACED: {
    label: 'Place unknown: check by hand',
    why: 'The vision model saw something sensitive on this page, but its place is unknown. Look over the whole page and mark it.',
  },
  // The vision model's box stands on a label or on stray letters, not on the value it read: the cover may miss it.
  BOX_ON_LETTERS: {
    label: 'Value not under its box: check by hand',
    why: 'The vision model saw a value on this page, but its box sits on a label or on letters, not on the value. Look over the whole page and mark it.',
  },
  // Task 0190: the vision model's answer stopped before the end of the page; what it gave is listed.
  READ_IN_PART: {
    label: 'Read in part: check by hand',
    why: 'The vision model stopped before it had read the whole page. What it found is listed; look over the whole page and mark anything else.',
  },
  // ID pages: the page looks like an ID card, so a person checks all of it.
  ID_PAGE_TO_PERSON: {
    label: 'ID page: check by hand',
    why: 'This page looks like an ID card. Please check it: look over the whole page and mark anything sensitive.',
  },
  // Slanted text (a stamp, a value written across the page) is read in pieces, so a person checks the page.
  SLANTED_TEXT_TO_PERSON: {
    label: 'Slanted text: check by hand',
    why: 'This page has text set at a slant, such as a stamp or a number written across it. Look over the whole page and mark anything sensitive.',
  },
  // A page read with low confidence (stripes, smudges, a faint scan): the rules' silence on it is no proof.
  READING_DOUBTFUL: {
    label: 'Poor reading: check by hand',
    why: 'This page was read too poorly to trust, for example a striped or smudged scan. Look over the whole page and mark anything sensitive.',
  },
  VISION_OFF: {
    label: 'Not read: check by hand',
    why: 'This page needs the vision model, and the vision model is switched off for your entity. Nothing on it was passed unread: look over the whole page.',
  },
};

/** The label of a page check by its reason; the general words for any other reason. */
export function pageCheckLabel(reason: string | null | undefined): string {
  return (reason && PAGE_CHECK_WORDS[reason]?.label) || UNREAD_PAGE_WORDS.label;
}

/** Why a page check holds the page, by its reason; the general words for an AI error code or no reason. */
export function pageCheckWhy(reason: string | null | undefined): string {
  return (reason && PAGE_CHECK_WORDS[reason]?.why) || UNREAD_PAGE_WORDS.why;
}

/** Task 0083: the kinds the second check names. Kinds only: it never sends a value. */
const SECOND_CHECK_KINDS: Record<string, string> = {
  SSN: 'SSN',
  DOB: 'date of birth',
  CARD: 'card number',
  SCORE: 'credit score',
  ACCOUNT: 'bank account number',
  ROUTING: 'bank routing number',
  ID: 'ID number',
  FACE: 'face photo',
  CVV: 'card security code',
  PIN: 'PIN',
};
export const SECOND_CHECK_WORDS = {
  foundBy: 'Second check',
  toggle: 'Check the finished file a second time',
  toggleHint: 'After redaction, the AI reads the finished file again with other instructions and looks for anything that was missed. It never redacts: a page with something on it goes to Review. It adds a few seconds a page and can be wrong. With the vision model off, only text is checked.',
  label: (page: number) => `Second check found something on page ${page}`,
  unread: (page: number) => `Second check could not read page ${page}`,
  why: 'The finished file was read a second time. Look over the whole page for anything that is still to be redacted. What was already redacted stays redacted.',
} as const;

/** Task 0099: the final check of the finished file (always on). Its kinds come after the marker FINAL. */
export const FINAL_CHECK_WORDS = {
  foundBy: 'Final check',
  label: (page: number) => `Still readable in the finished file on page ${page}`,
  why: 'The finished file was searched again before delivery and something that must be redacted can still be read on this page. It is not delivered until a person decides. Mark what is still to be redacted. What was already redacted stays redacted.',
  /* Task 0119 (owner test): the final check could not read the page; nothing was found on it. */
  unreadLabel: (page: number) => `The final check could not read page ${page}`,
  unreadWhy: 'The final check could not read this page (handwriting or a poor scan). Please confirm it is clean. Mark anything that is still to be redacted. What was already redacted stays redacted.',
  reason: 'Reason code',
  rereadToggle: 'Final check: read picture pages again',
  rereadHint: 'Before a file is delivered, scanned, photographed and handwritten pages that no person looked at in the case are read again (text reading and the vision model) to find anything still readable. Pages a person finished are never read again. The quick search of every page’s text always runs. Turning this off saves time on scanned files but checks picture pages less.',
} as const;

/** Task 0099: whether a page was sent by the final check rather than the second check. */
export function isFinalCheck(kinds: readonly string[] | null | undefined): boolean {
  return Array.isArray(kinds) && kinds[0] === 'FINAL';
}

/**
 * Task 0119: why the final check held a page: FOUND (a value is still readable) or UNREAD (it could not read the page
 * and found nothing); null for any other item.
 */
export function finalCheckReason(kinds: readonly string[] | null | undefined): 'FOUND' | 'UNREAD' | null {
  if (!isFinalCheck(kinds) || !Array.isArray(kinds)) return null;
  const named = kinds.some((k) => Boolean(SECOND_CHECK_KINDS[k]));
  return !named && kinds.includes('UNREAD') ? 'UNREAD' : 'FOUND';
}

/** Task 0119: the explanation of a page the final check held, by its reason. */
export function finalCheckWhy(kinds: readonly string[] | null | undefined): string {
  return finalCheckReason(kinds) === 'UNREAD' ? FINAL_CHECK_WORDS.unreadWhy : FINAL_CHECK_WORDS.why;
}

/** Task 0065. */
export const CASE_INSTRUCTIONS_SETTING_WORDS = {
  toggle: 'Case instructions',
  toggleHint: 'New case and the case panel get a box for instructions about the case, kept with it for the people who work on it. The search does not read them.',
} as const;
export const CASE_INSTRUCTIONS = {
  label: 'Instructions',
  hint: 'What the people who work on this case should know. Never write a value from a document here.',
  caseHint: 'What the people who work on this case should know. Never write a value from a document here.',
  max: 2000,
  save: 'Save instructions',
  saved: 'Instructions saved.',
  notSaved: "The instructions couldn't be saved.",
} as const;

/** The banner of a page the second check or the final check sent, or null for any other item. */
export function secondCheckBanner(kinds: readonly string[] | null | undefined, page: number): string | null {
  if (!Array.isArray(kinds)) return null;
  const names = kinds.map((k) => SECOND_CHECK_KINDS[k]).filter((name): name is string => Boolean(name));
  if (isFinalCheck(kinds)) {
    if (finalCheckReason(kinds) === 'UNREAD') return FINAL_CHECK_WORDS.unreadLabel(page);
    return names.length === 0 ? FINAL_CHECK_WORDS.label(page) : `${FINAL_CHECK_WORDS.label(page)}: ${names.join(', ')}`;
  }
  if (names.length === 0) return kinds.includes('UNREAD') ? SECOND_CHECK_WORDS.unread(page) : SECOND_CHECK_WORDS.label(page);
  return `${SECOND_CHECK_WORDS.label(page)}: ${names.join(', ')}`;
}

/* ---------- Continue manually ---------- */

/** The owner's U021 wording: on a tablet, marking by hand is possible but not the aim. Shown only on a touch device. */
export const MANUAL_WORDS = {
  touchNote: 'Marking values by hand works best on a computer.',
} as const;

/* ---------- Why a person is asked (task 0186) ---------- */

/** The parts of a Review item the reason is built from: codes, kinds and the label words. Never a value. */
export interface ReasonSource {
  entityType: string;
  reason?: string | null;
  reasonCode?: string | null;
  labelWords?: string | null;
  pageCheck?: string | null;
  secondCheck?: readonly string[] | null;
}

/** The label phrase as printed, in quotes; null when there is none (never a value: the server sends label words only). */
function quoted(labelWords: string | null | undefined): string | null {
  const words = typeof labelWords === 'string' ? labelWords.replace(/\s+/g, ' ').trim() : '';
  return words ? `“${words.length > 40 ? `${words.slice(0, 39)}…` : words}”` : null;
}

/** The kinds a second or final check names, in words; empty when it names none. */
function checkKinds(kinds: readonly string[] | null | undefined): string[] {
  return Array.isArray(kinds) ? kinds.map((k) => SECOND_CHECK_KINDS[k]).filter((n): n is string => Boolean(n)) : [];
}

/**
 * Task 0186 (owner 1 Dec 14:19): every reason pinpoints the issue, from the reason code the detection stored and the
 * label words printed beside the value. One short sentence (at most three lines in the panel); no percentage.
 */
const REASONS: Record<string, (kind: string, label: string | null) => string> = {
  NO_OWN_LABEL: (k, l) => (l ? `Has the ${k} form, but the label beside it, ${l}, is not a ${k} label.` : `Has the ${k} form, but no ${k} label is beside it.`),
  STRONG_SHAPE_NO_LABEL: (k, l) => (l ? `Has the ${k} format, but no ${k} label is beside it; the nearest label is ${l}.` : `Has the ${k} format, but no label is beside it.`),
  SHAPE_NOT_VALID: (k, l) => `${l ? `Printed under ${l}, but the` : 'The'} value is not a real ${k}: check the characters.`,
  OTHER_LABEL_CLAIMS: (k, l) => `Has the ${k} format, but its label ${l ?? 'names something else'}${l ? ' is for something else' : ''}.`,
  TWO_LABELS_CLAIM: (k, l) => (l ? `Two labels claim this value: ${l} and a ${k} label.` : `Two labels claim this value: a ${k} label and another one.`),
  CHARACTERS_UNSURE: (k, l) => `${l ? `Printed under ${l}, but` : `A ${k}, but`} some of its characters were hard to read.`,
  UNREADABLE_AFTER_LABEL: (k, l) => `The marks after ${l ?? `a ${k} label`} could not be read.`,
  KINDS_DISAGREE: (k) => `One reading says ${k}; another reads the same spot as something else.`,
  BOX_WORDS_NOT_KIND: (k) => `The photo reading says ${k}, but the page text in its box holds no ${k}.`,
  KIND_UNSURE: (k) => `The photo reading named a kind your entity doesn’t redact; it may be a ${k}.`,
  LEFT_READABLE: (k, l) => `Still readable in the finished file${l ? `, under ${l}` : ''}: a ${k}.`,
  SHAPE_NEAR_KIND_WORD: (k, l) => `Still readable in the finished file: the ${k} format next to ${l ?? `the word ${k}`}.`,
  LABEL_NOT_RECOGNISED: (k, l) => (l ? `The label ${l} is not one LexaVault knows for a ${k}.` : `Its label is not one LexaVault knows for a ${k}.`),
  LABELS_NOT_RECOGNISED_ON_PAGE: (k, l) => `Several labels on this page are not known for a ${k}${l ? `, ${l} among them` : ''}.`,
  NO_PLACE_FOUND: (k) => `A ${k} was found in the text, but not where it is on the page.`,
  LABEL_WITHOUT_VALUE: (k, l) => `${l ? `The label ${l}` : `A ${k} label`} is there, but no value was found beside it.`,
  TURNED_DIGITS_UNREAD: () => 'Sideways line with a long number not recognised; check it.',
  MODEL_BOX_IMPLAUSIBLE: (k) => `The photo reading’s box for this ${k} does not fit the page: check where it is.`,
};

/** Task 0186: a page check's reason, short; by its code, else by the check that sent it. */
const PAGE_CHECK_REASONS: Record<string, string> = {
  GROUP_INCOMPLETE: 'A date of birth was found but no Social Security Number: check the page for one.',
  TEXT_NOT_READABLE: 'The text on this page could not be read; the photo reading alone is not enough.',
  ITEM_NOT_PLACED: 'The photo reading saw something sensitive here; its place is unknown.',
  BOX_ON_LETTERS: 'The photo reading saw a value here, but its box is on a label, not on the value. Please check it.',
  READ_IN_PART: 'The photo reading stopped part-way through this page; look over all of it.',
  VISION_OFF: 'This page needs the photo reading, which is off for your entity.',
  ID_PAGE_TO_PERSON: 'This page looks like an ID card. Please check it.',
  SLANTED_TEXT_TO_PERSON: 'This page has text set at a slant. Please check it.',
  READING_DOUBTFUL: 'This page was read too poorly to trust. Please check it.',
};

/** A kind's name inside a sentence: "date of birth", but "Social Security Number" and "ITIN" as they are. */
function kindInSentence(name: string): string {
  const [first, ...rest] = name.split(' ');
  const proper = rest.some((w) => /^[A-Z]/.test(w)) || (first.length > 1 && first === first.toUpperCase());
  return proper ? name : name.charAt(0).toLowerCase() + name.slice(1);
}

const loggedUnknown = new Set<string>();

/** A code this screen does not know: a plain sentence, and the code (never a value) once in the browser's log. */
function unknownReason(code: string, kind: string): string {
  if (!loggedUnknown.has(code)) {
    loggedUnknown.add(code);
    console.warn(`REVIEW_REASON_UNKNOWN code=${code.replace(/[^A-Za-z0-9_-]/g, '').slice(0, 48)}`);
  }
  return `A person needs to look at this ${kind}.`;
}

/** Task 0186: why a person is asked about this item, in one sentence that names what went wrong. */
export function reviewReason(item: ReasonSource): string {
  if (item.entityType === UNREAD_PAGE) {
    const named = checkKinds(item.secondCheck);
    if (isFinalCheck(item.secondCheck)) {
      return finalCheckReason(item.secondCheck) === 'UNREAD' ? 'The final check could not read this page: confirm it is clean.'
        : `The final check can still read ${named.length > 0 ? named.join(', ') : 'something sensitive'} on this page.`;
    }
    if (Array.isArray(item.secondCheck)) {
      return named.length > 0 ? `The second check found ${named.join(', ')} on this page.` : 'The second check could not read this page.';
    }
    if (item.pageCheck && PAGE_CHECK_REASONS[item.pageCheck]) return PAGE_CHECK_REASONS[item.pageCheck];
    return 'The photo reading could not read this page.';
  }
  const kind = kindInSentence(sensitiveTypeName(item.entityType));
  const code = item.reasonCode?.trim();
  if (code) {
    const sentence = REASONS[code];
    return sentence ? sentence(kind, quoted(item.labelWords)) : unknownReason(code, kind);
  }
  // Findings saved before the reason codes (task 0163): what the stored state still tells, without a percentage.
  if (item.reason === 'LOCATION_UNCERTAIN') return REASONS.NO_PLACE_FOUND(kind, null);
  if (item.reason === 'LOW_CONFIDENCE') return `LexaVault is not sure this is a ${kind}.`;
  return `Your policy asks a person to confirm each ${kind}.`;
}

/** Task 0186: how the value was read, for the panel's "Found" line; null when not known. */
export function foundSource(reader: string | null | undefined): string | null {
  switch (reader) {
    case 'PDF_TEXT': case 'FORM_FIELD': return 'typed';
    case 'OCR': return 'scan';
    case 'VISION': return 'photo';
    case 'SIGNATURE': return 'signature';
    default: return null;
  }
}

/* ---------- Search ---------- */

export interface FieldLabel {
  label: string;
  primary?: boolean;
  searchable?: boolean;
}

/** The case filter's placeholder when no field is configured, or when the field names don't fit the box (U019). */
export const CASE_SEARCH_FALLBACK = 'Filter cases';

/**
 * The placeholder for case search, built from the configured case fields (for example "Filter by loan number or
 * borrower name"). Field names inside a sentence are lower case (fieldNameInSentence). Two names that end in the same
 * word say it once: "contract or member number" (U019). Falls back to "case" words when no field is configured;
 * never a hard-coded name.
 */
export function caseSearchPlaceholder(fields: readonly FieldLabel[] | undefined, withActions = false): string {
  const list = fields ?? [];
  const primary = list.find((f) => f.primary);
  const searchable = list.filter((f) => f.searchable && f !== primary);
  const labels = [primary, ...searchable].filter((f): f is FieldLabel => Boolean(f && f.label.trim()))
    .slice(0, 2)
    .map((f) => fieldNameInSentence(f.label));
  if (!labels.length) return withActions ? 'A case or an action…' : CASE_SEARCH_FALLBACK;
  const subject = joinFieldNames(labels);
  return withActions ? `${capitalizeFirst(subject)}, or an action…` : `Filter by ${subject}`;
}

/** "contract number" + "member number" → "contract or member number"; any other pair → "a or b". */
function joinFieldNames(names: readonly string[]): string {
  if (names.length !== 2) return names.join(' or ');
  const first = names[0].split(/\s+/);
  const second = names[1].split(/\s+/);
  const shared = first.length > 1 && second.length > 1 && first[first.length - 1] === second[second.length - 1];
  return shared ? `${first.slice(0, -1).join(' ')} or ${names[1]}` : names.join(' or ');
}

/**
 * The case filter's placeholders, longest first, for the box to try in order (owner's U019 answer 1): the full
 * wording ("Filter by loan number or borrower name"), then the main field alone ("Filter by loan number"), then
 * "Filter cases". No duplicates; always ends with the fallback.
 */
export function caseSearchPlaceholders(fields: readonly FieldLabel[] | undefined): string[] {
  const list = fields ?? [];
  const primary = list.find((f) => f.primary && f.label.trim());
  const candidates = [caseSearchPlaceholder(list), primary ? caseSearchPlaceholder([primary]) : CASE_SEARCH_FALLBACK, CASE_SEARCH_FALLBACK];
  return candidates.filter((text, i) => candidates.indexOf(text) === i);
}

/**
 * The first text whose measured width fits the room, otherwise the last text (fail closed: a width or room that
 * is unknown never fits, so the result is the last, shortest text).
 */
export function firstThatFits(texts: readonly string[], widthOf: (text: string) => number | null, room: number | null): string {
  const last = texts[texts.length - 1] ?? CASE_SEARCH_FALLBACK;
  if (room === null || !Number.isFinite(room)) return last;
  for (const text of texts.slice(0, -1)) {
    const width = widthOf(text);
    if (width !== null && Number.isFinite(width) && width <= room) return text;
  }
  return last;
}

/* ---------- Helpers ---------- */

const ACRONYMS = new Set(['SSN', 'ID', 'EIN', 'ITIN', 'IBAN', 'TIN', 'VIN', 'NPI', 'ABA', 'FICO', 'PDF', 'API', 'URL']);

/**
 * A configured case field name as it reads inside a sentence (owner, U014 review): "Loan number" becomes
 * "loan number", "Borrower Name" becomes "borrower name". Only plain capitalised or lower-case words are lowered;
 * known acronyms, all-capital words and mixed-case words ("SSN", "MERS", "eNote") keep their configured spelling.
 */
export function fieldNameInSentence(label: string): string {
  return label.trim().split(/(\s+)/).map((w) => {
    if (!w.trim() || ACRONYMS.has(w.toUpperCase())) return w;
    return /^\p{Lu}?[\p{Ll}\d'’-]*$/u.test(w) ? w.toLowerCase() : w;
  }).join('');
}

/** The first letter in upper case and the rest as written: for a sentence that starts with a field name. */
export function capitalizeFirst(text: string): string {
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/** UPPER_SNAKE or Title Case to "Sentence case", keeping known acronyms. */
export function sentenceCase(raw: string): string {
  const words = raw.trim().split(/[_\s]+/).filter(Boolean);
  return words.map((w, i) => {
    if (ACRONYMS.has(w.toUpperCase())) return w.toUpperCase();
    const lower = w.toLowerCase();
    return i === 0 ? lower.charAt(0).toUpperCase() + lower.slice(1) : lower;
  }).join(' ');
}

/**
 * The heading over the sensitive types in a policy ("Sensitive types (4)"). In this product "entity" means only a
 * legal entity (the entity switch), never a kind of sensitive data.
 */
export const SENSITIVE_TYPES_HEADING = 'Sensitive types';

/** Task 0062: regulation packs, locked items and styles on the policy screen. */
export const CATALOG_WORDS = {
  packsHeading: 'Regulation packs',
  packsHint: 'Turning a pack on turns on its sensitive types below; then turn single types on or off by hand. Turning a pack off leaves its types on until you turn them off. A pack helps with a rule; it does not make a document compliant by itself.',
  notCovered: 'Not covered:',
  tunedOff: 'Turned off by hand:',
  suggested: 'Suggested with this pack, off until you turn it on below:',
  locked: 'always on',
  lockedSoon: 'on with your next save',
  lockedHint: 'Full card numbers, card security codes and PINs are locked: always on, and always removed in full.',
  lockedPending: 'This entity does not have the locked items yet (full card number, card security code, PIN). They turn on with your next save of this card, for new cases, and can’t be turned off again.',
  styleHeading: 'What stays visible',
  styleHint: 'For the types that are on. Keep the last 4 shows only the last four digits on the cover, for values read from the document’s own text with at least eight characters; a scanned or uncertain value is removed in full. New documents only.',
  removeFully: 'Remove fully',
  keepLastFour: 'Keep the last 4',
} as const;

/** Task 0044: the entity's "searchable redacted pages" switch on the policy screen (on by default). */
export const SEARCHABLE_PAGES_WORDS = {
  label: 'Searchable redacted pages',
  hint: 'When on, a redacted page also gets hidden text read from the blacked-out image, so it can be searched and copied. The redacted values are never in that text. When off, redacted pages are images only.',
} as const;

/** Task 0064: the entity's vision settings. */
export const VISION_WORDS = {
  label: 'Read hard pages with the vision model',
  hint: 'Handwriting, ID copies, checks, photos and poor scans are read from the page image by a model on your own servers. When off, or when the model is not available, those pages go to a person. No page passes unread.',
  threshold: 'A scanned page is hard when its text-reading confidence is below',
} as const;

/* ---------- Columns on Cases (owner's U007 answer) ---------- */

/** LexaVault's own Cases columns, by the stable key the server sends (DashboardColumnConfigurationService). */
export const SYSTEM_COLUMN_NAMES: Record<string, string> = {
  received: 'Received',
  stage: 'Stage',
  documents: 'Documents',
  attention: 'Attention',
  intakeSource: 'Intake source',
  exportStatus: 'Export status',
  lastUpdated: 'Last updated',
  exportCycles: 'Export cycles',
};

/**
 * The name of a Cases column. A case field keeps its configured label as it is; a LexaVault column is named from
 * its key, and an unknown LexaVault column falls back to its server label in sentence case.
 */
export function dashboardColumnName(column: { key: string; label: string; kind: string }): string {
  if (column.kind === 'IDENTIFIER') return column.label;
  return SYSTEM_COLUMN_NAMES[column.key] ?? sentenceCase(column.label);
}

/* ---------- Cases rows and the case panel (UI task U003) ---------- */

/** The next step in words, shown in each Cases row instead of the small bars. */
export const NEXT_STEP = {
  waitingForDocuments: 'Waiting for documents',
  readyToSubmit: 'Ready to submit',
  queued: 'Queued',
  finding: 'Finding sensitive data…',
  processingAgain: 'Processing again…',
  waitingForReview: 'Waiting for review',
  readyToApprove: 'Redaction done, ready to approve',
  sent: 'Redacted and sent',
  stopped: 'Processing stopped',
  notAccepted: 'Rejected, nothing more to do',
  cancelled: 'Cancelled, nothing more to do',
  unknown: 'Status not recognised',
} as const;

export function findingsToReview(count: number): string {
  return `${count} finding${count === 1 ? '' : 's'} to review`;
}

/** The one action a row offers, by kind. */
export const ACTION_WORDS = {
  review: 'Review',
  approve: 'Approve',
  retry: 'Retry',
  continueManually: 'Continue manually',
  processAgain: 'Process again',
} as const;

export const CASE_SECTIONS = {
  keeping: 'Keeping and deleting',
  details: 'Case details',
  whatWentWrong: 'What went wrong',
  sentTo: 'Sent to',
} as const;

/* ---------- Sensitivity levels (task 0021) ----------
 * The source system sets a level; LexaVault keeps it and passes it on, and never changes it. It limits nothing in
 * LexaVault, so it appears only as one read-only line in the case panel (no badge anywhere else). */

export const SENSITIVITY_LEVELS = ['STANDARD', 'CONFIDENTIAL', 'HIGHLY_CONFIDENTIAL'] as const;
export type SensitivityLevelCode = (typeof SENSITIVITY_LEVELS)[number];

export const SENSITIVITY_NAMES: Record<SensitivityLevelCode, string> = {
  STANDARD: 'Standard',
  CONFIDENTIAL: 'Confidential',
  HIGHLY_CONFIDENTIAL: 'Highly Confidential',
};

/**
 * Task 0023 A4: the value a level dropdown starts at. Standard by default everywhere: nothing saved, nothing sent, or a
 * value this screen does not know all preselect Standard (the server treats them the same way).
 */
export function sensitivityChoice(raw: string | null | undefined): SensitivityLevelCode {
  return raw && (SENSITIVITY_LEVELS as readonly string[]).includes(raw) ? raw as SensitivityLevelCode : 'STANDARD';
}

/** The plain name of a level code. Nothing sent means Standard. */
export function sensitivityName(raw: string | null | undefined): string {
  if (!raw) return SENSITIVITY_NAMES.STANDARD;
  return (SENSITIVITY_NAMES as Record<string, string>)[raw] ?? sentenceCase(raw);
}

/** Task 0050: the redacted copy of a signed document. */
export const SIGNATURE_REMOVED_LINE = 'A digital signature was removed by redaction. The redacted copy is not signed.';

/**
 * The case panel's one line: "Sensitivity: Confidential, as sent by the source system". It shows the case's own level
 * as sent (nothing sent = Standard), not the highest level in the case (owner's answer, task 0022 A1). A document whose
 * own level differs is marked next to its name instead (documentSensitivityNote).
 */
export function caseSensitivityLine(caseLevel: string | null | undefined): string {
  return `Sensitivity: ${sensitivityName(caseLevel)}, as sent by the source system`;
}

/** A document's own level, shown next to it only when it differs from the case's level; otherwise null. */
export function documentSensitivityNote(documentLevel: string | null | undefined, caseLevel: string | null | undefined): string | null {
  const doc = documentLevel || 'STANDARD';
  const kase = caseLevel || 'STANDARD';
  return doc === kase ? null : sensitivityName(doc);
}

/** Task 0073: a case's priority. */
export const PRIORITIES = ['URGENT', 'NORMAL', 'LOW'] as const;
export type PriorityCode = (typeof PRIORITIES)[number];
export const PRIORITY_NAMES: Record<PriorityCode, string> = { URGENT: 'Urgent', NORMAL: 'Normal', LOW: 'Low' };
/** Nothing sent, or a name this screen does not know, is Normal. */
export const priorityChoice = (raw: string | null | undefined): PriorityCode => PRIORITIES.find((p) => p === raw) ?? 'NORMAL';
export const priorityRank = (raw: string | null | undefined): number => (raw === 'BULK' ? PRIORITIES.length : PRIORITIES.indexOf(priorityChoice(raw)));
/** Task 0079: the name of any priority, Bulk too (a case of a migration source). */
export const priorityName = (raw: string | null | undefined): string => (raw === 'BULK' ? 'Bulk' : PRIORITY_NAMES[priorityChoice(raw)]);

export const BULK_WORDS = {
  toggle: 'Migration (Bulk)',
  hint: 'For a large backlog. Its cases run after all other work, only in the times below, on at most half of the workers.',
  on: 'This source is a migration now. Cases it sends from now on are Bulk.',
  off: 'This source is no longer a migration. Its waiting cases are Low now.',
  saved: 'The migration times are saved.',
  save: 'Save times',
  from: 'Weeknights from',
  to: 'to',
  weekends: 'All of Saturday and Sunday',
  expected: 'expected to finish',
  endTitle: 'End the migration of',
  endConfirm: 'End migration',
  endBody: 'New cases from this source are worked on like any other. Its cases still waiting become Low and no longer wait for the night.',
} as const;

type BulkProgress = { open: boolean; done: number; waiting: number; failed: number; perOpenHour?: number | null };
export const bulkStateText = (b: Pick<BulkProgress, 'open' | 'waiting'>): string =>
  b.open ? 'Its cases may run now.' : b.waiting > 0 ? 'Its cases wait for the next time below.' : 'Outside the times below.';
/** "12,400 of 40,000 done · 120 an hour · 3 stopped". */
export function bulkProgressText(b: BulkProgress): string {
  const n = (v: number) => v.toLocaleString('en-US');
  const parts = [`${n(b.done)} of ${n(b.done + b.waiting + b.failed)} done`];
  if (b.perOpenHour) parts.push(`about ${n(Math.max(1, Math.round(b.perOpenHour)))} an hour while open`);
  if (b.failed > 0) parts.push(`${n(b.failed)} stopped`);
  return parts.join(' · ');
}

export const PRIORITY_FIELD = {
  label: 'Priority',
  hint: 'Urgent cases are worked on first.',
  sourceLabel: 'Priority of cases from this source',
  sourceHint: 'Used when the source sends none. Cases already here keep theirs.',
} as const;

export const SENSITIVITY_FIELD = {
  label: 'Sensitivity',
  hint: 'Passed on unchanged when the case is sent.',
  folderLabel: 'Sensitivity of files from this folder',
  folderHint: 'Every file picked up from this folder gets this level.',
} as const;

/** Where a case was delivered, from the lifecycle's destination type ("document-store", "local-folder"). */
export function destinationName(raw: string | null | undefined): string {
  if (!raw) return 'its destination';
  const key = raw.trim().toLowerCase();
  if (key === 'document-store') return 'the document store';
  if (key === 'local-folder' || key.includes('folder') || key.includes('filesystem')) return 'the delivery folder';
  return sentenceCase(raw.replace(/-/g, ' '));
}

/** "2 of 3 runs left": how many more times a delivered case can be processed again. */
export function runsLeft(used: number, maximum: number): string {
  const left = Math.max(0, maximum - used);
  return `${left} of ${maximum} run${maximum === 1 ? '' : 's'} left`;
}

/* ---------- Processing problems (UI task U012; task 0025: words from the LV code registry) ---------- */

export interface ProblemReason {
  /** The registry title of the LV code, for example "Text reading timed out". */
  title: string;
  /** One plain sentence for "What happened": the registry's short description of the code. */
  sentence: string;
  /** False when the reason has no LV code of its own: it reads as LV-SYS-001 and the reason stays under Technical details. */
  known: boolean;
  /** The LexaVault error code, for example "LV-PRC-004". */
  code: string;
  /** "Text reading timed out · LV-PRC-004": the Support row, the problem page title and the case panel. */
  label: string;
}

/**
 * A processing problem in words. The server's lvCode wins when it sent a known one; otherwise the reason code
 * (TechnicalFailureCode) is mapped through the generated registry; anything else reads as LV-SYS-001.
 * There is no second hand-written list: every word comes from lvErrorCodes.generated.ts.
 */
export function problemReason(reasonCode: string | null | undefined, lvCode?: string | null): ProblemReason {
  const code = lvCodeFor(reasonCode, lvCode);
  const entry = lvEntry(code);
  return { title: entry.title, sentence: entry.description, known: isLvCode(lvCode) || hasLvCode(reasonCode), code, label: lvLabel(code) };
}

/** Where in processing a problem happened (ProcessingStage), for "at text recognition". */
export const PROCESSING_STAGE_WORDS: Record<string, string> = {
  INTAKE: 'receiving',
  TEXT_EXTRACTION: 'reading the text',
  OCR: 'text recognition',
  AI_ANALYSIS: 'AI analysis',
  SENSITIVE_DETECTION: 'finding sensitive data',
  DOCUMENT_PROFILE: 'recognising the document type',
  IDENTIFIER_EXTRACTION: 'reading the case fields',
  MANUAL_REVIEW: 'review',
  REDACTION: 'redacting',
  VERIFICATION: 'checking the redaction',
  DERIVED_DOCUMENT_SPLIT: 'splitting the documents',
  ROUTING: 'choosing where to send it',
  DELIVERY: 'sending',
  STORAGE: 'storing documents',
  RETENTION: 'keeping and deleting',
  MIGRATION_REVALIDATION: 'checking again after an update',
  DOCUMENT_PROCESSING: 'processing',
};

export function processingStageWords(stage: string | null | undefined): string {
  return (stage && PROCESSING_STAGE_WORDS[stage.trim().toUpperCase()]) || 'processing';
}

/**
 * Task 0116: the Cases banner while processing waits for the AI servers. They resume by themselves; IT has been told.
 * The time as the screen shows times (hh:mm, the entity's zone applied by the caller).
 */
export function processingPauseBanner(since: string, casesWaiting: number, reasonCode?: string | null): string {
  const waiting = casesWaiting === 1 ? '1 case waiting' : `${casesWaiting} cases waiting`;
  // Task 0142: a storage outage pauses processing the same way; the code tells IT which.
  const why = reasonCode === 'STORAGE_UNAVAILABLE' ? 'document storage not usable (LV-SYS-002)'
    : reasonCode === 'STORAGE_NODES_SETTLING' ? 'a LexaVault server is starting (LV-SYS-016)'
      : 'AI server unreachable';
  return `Processing paused since ${since}: ${why} · ${waiting}. Cases go on by themselves when it is back.`;
}
