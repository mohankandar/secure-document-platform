/**
 * New case rules (UI task U005): what the server would refuse, said before upload.
 *
 * Pure functions, so the node test runner can check them without a browser.
 */

/**
 * The per-file limit the server enforces on every intake: the installation's `securedoc.intake.max-file-size`, by
 * default 250MB (`FileSizeLimit.DEFAULT` in the backend; MB is 1024 × 1024 bytes), at most 2GB. A larger file is
 * refused as LV-INT-004. The screen reads the installation's value (`maxFileBytes` of `GET /intake/case-instructions`)
 * and passes it in; the default here is used only until that answer comes, and must stay the backend's default.
 *
 * Task 0038: the server also enforces the case limits on every way a case is filled (`CaseLimits`): up to 500 pages
 * per file (LV-INT-028) and 50 files per case (LV-INT-029). They are repeated here; change both together.
 */
export const MAX_UPLOAD_MB = 250;
export const MAX_UPLOAD_BYTES = MAX_UPLOAD_MB * 1024 * 1024;
export const MAX_PAGES_PER_FILE = 500;
export const MAX_FILES_PER_CASE = 50;

/** A size limit in the person's words: whole GB, else whole MB (1024-based, as the server counts). */
export function sizeLimitText(bytes: number): string {
  const mb = 1024 * 1024;
  const gb = 1024 * mb;
  if (bytes >= gb && bytes % gb === 0) return `${bytes / gb} GB`;
  return `${Math.floor(bytes / mb)} MB`;
}

/** The rule line under the drop area, shown before any file is picked. */
export const intakeRulesLine = (maxBytes: number = MAX_UPLOAD_BYTES) =>
  `PDF only · up to ${sizeLimitText(maxBytes)} and ${MAX_PAGES_PER_FILE} pages each · up to ${MAX_FILES_PER_CASE} files per case`;

export type FileProblem = 'NOT_PDF' | 'TOO_LARGE' | 'TOO_MANY_PAGES';

/** What to do, in the words the person sees, at the default size limit. */
export const fileProblemText: Record<FileProblem, string> = {
  NOT_PDF: 'Not a PDF — remove it or convert it first',
  TOO_LARGE: `Over ${MAX_UPLOAD_MB} MB — remove it or split it first`,
  TOO_MANY_PAGES: `Over ${MAX_PAGES_PER_FILE} pages — split it into smaller PDFs first`,
};

/** What to do, in the words the person sees, at the installation's size limit. */
export const fileProblemWords = (problem: FileProblem, maxBytes: number = MAX_UPLOAD_BYTES) =>
  problem === 'TOO_LARGE' ? `Over ${sizeLimitText(maxBytes)} — remove it or split it first` : fileProblemText[problem];

/** A page count the server would refuse. An unknown count (null) is left to the server, which counts itself. */
export const tooManyPages = (pages: number | null) => pages !== null && pages > MAX_PAGES_PER_FILE;

/** The case-level refusal when more files are listed than a case holds, or null. */
export function tooManyFilesText(count: number): string | null {
  if (count <= MAX_FILES_PER_CASE) return null;
  const over = count - MAX_FILES_PER_CASE;
  return `A case holds up to ${MAX_FILES_PER_CASE} files. Remove ${over} ${over === 1 ? 'file' : 'files'}, or put the rest in another case.`;
}

/** The name and type the browser gives: the server accepts only application/pdf (UploadDocumentService). */
export function looksLikePdf(name: string, type: string): boolean {
  return name.toLowerCase().endsWith('.pdf') && (!type || type === 'application/pdf');
}

/** A PDF starts with "%PDF-" within its first 1024 bytes (the same leniency PDF readers allow). */
export function hasPdfHeader(head: Uint8Array): boolean {
  const limit = Math.min(head.length, 1024) - 5;
  for (let i = 0; i <= limit; i += 1) {
    if (head[i] === 0x25 && head[i + 1] === 0x50 && head[i + 2] === 0x44 && head[i + 3] === 0x46 && head[i + 4] === 0x2d) return true;
  }
  return false;
}

/** The first problem the server would refuse the file for, or null. `head` is the file's first bytes. */
export function fileProblem(file: { name: string; type: string; size: number }, head: Uint8Array,
  maxBytes: number = MAX_UPLOAD_BYTES): FileProblem | null {
  if (!looksLikePdf(file.name, file.type) || !hasPdfHeader(head)) return 'NOT_PDF';
  if (file.size > maxBytes) return 'TOO_LARGE';
  return null;
}

/**
 * The page count read from the PDF's page tree, or null when it cannot be read with certainty.
 *
 * Reads the root page-tree object (`/Type /Pages` without `/Parent`) and its `/Count`. Fails closed (null) when no
 * root is readable, which is the case when the tree sits in a compressed object stream, or when the file holds
 * root objects with different counts (an edited file). Null shows as "—"; the server counts pages itself.
 */
export function countPdfPages(bytes: Uint8Array): number | null {
  let text = '';
  const step = 0x8000;
  for (let i = 0; i < bytes.length; i += step) text += String.fromCharCode(...bytes.subarray(i, i + step));

  const counts = new Set<number>();
  for (const chunk of text.split(/\bendobj\b/)) {
    let start = -1;
    for (const header of chunk.matchAll(/\d+\s+\d+\s+obj\b/g)) start = header.index ?? start;
    if (start < 0) continue;
    const object = chunk.slice(start);
    if (!/\/Type\s*\/Pages(?![A-Za-z0-9])/.test(object) || /\/Parent\b/.test(object)) continue;
    const count = object.match(/\/Count\s+(\d+)/);
    if (!count) return null;
    counts.add(Number(count[1]));
  }
  if (counts.size !== 1) return null;
  const [count] = counts;
  return count > 0 ? count : null;
}

/**
 * Files up to this size are read whole in the browser to count their pages. A larger file is left to the server
 * (pages null, shown as "—"): a browser or tablet may not hold a file of the installation's full limit.
 */
export const PAGE_COUNT_READ_BYTES = 50 * 1024 * 1024;

/** The parts of a browser file that are read here. */
export interface ReadableFile {
  name: string;
  type: string;
  size: number;
  slice(start: number, end: number): { arrayBuffer(): Promise<ArrayBuffer> };
  arrayBuffer(): Promise<ArrayBuffer>;
}

/**
 * Reads the file in the browser only: its first bytes for the PDF header, then, up to `PAGE_COUNT_READ_BYTES`, the
 * page tree for the count. The size is judged at the limit given. A file that can't be read is not called "Not a
 * PDF": it is left to the server (problem null, pages null).
 */
export async function inspectFile(file: ReadableFile, maxBytes: number = MAX_UPLOAD_BYTES):
    Promise<{ problem: FileProblem | null; pages: number | null }> {
  let head: Uint8Array;
  try {
    head = new Uint8Array(await file.slice(0, 1024).arrayBuffer());
  } catch {
    return { problem: null, pages: null };
  }
  const problem = fileProblem(file, head, maxBytes);
  if (problem || file.size > PAGE_COUNT_READ_BYTES) return { problem, pages: null };
  try {
    const pages = countPdfPages(new Uint8Array(await file.arrayBuffer()));
    return { problem: tooManyPages(pages) ? 'TOO_MANY_PAGES' : null, pages };
  } catch {
    return { problem: null, pages: null };
  }
}

/** New case pre-fill: `?id=<primary identifier>`. `?for=` is the older spelling and still read. */
export function prefillIdentifier(params: URLSearchParams): string | null {
  const value = (params.get('id') ?? params.get('for'))?.trim();
  return value ? value : null;
}

/** The Scan tab's name for the scanner: the bridge offers no friendly name, so it is named by its site. */
export const scannerDisplayName = (siteId: string) => `Scanner at ${siteId}`;

/** Task 0058: the result names the entity: "3 files uploaded to Acme Mortgage." */
export function uploadedWords(files: number, entity: string): string {
  return `${files} ${files === 1 ? 'file' : 'files'} uploaded to ${entity}.`;
}

/** A scan: the entity is named only when the case is known to be in it. */
export function scannedWords(entity: string, inThisEntity: boolean): string {
  return inThisEntity ? `The scan was handed to ${entity}.` : 'The scan was handed to LexaVault.';
}

/** Task 0111 (U5): a field's choices in their code order (000, 001, 002 …), whatever order they were saved in. */
export const inCodeOrder = (values: string[]): string[] =>
  [...values].sort((a, b) => a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' }));

/**
 * Task 0111 (U4): typing stops at the field's configured length (exact, else maximum), counted as the server counts it:
 * without spaces and dashes when the field strips separators, so "123-45-6789" fits a 9-character field. Removing
 * characters is always allowed, so a value that is already too long can still be corrected.
 */
export function lengthAllows(definition: { exactLength?: number | null; maxLength?: number | null; stripSeparators: boolean },
  before: string, after: string): boolean {
  const limit = definition.exactLength ?? definition.maxLength;
  if (limit == null || limit <= 0 || after.length < before.length) return true;
  const counted = definition.stripSeparators ? after.replace(/[ -]/g, '') : after;
  return counted.length <= limit;
}

/** Task 0268: the words under a field that is required at export but not at intake (artboard AdminCaseFieldsR10). */
export const NEEDED_BEFORE_EXPORT = 'Can be added later; needed before export';

/** The hint under a New case field: its rule (length or values), and for an export-only field that it can wait. */
export function intakeFieldHint(d: { required: boolean; requiredAtExport?: boolean; exactLength?: number | null; allowedValues: string[] }): string | null {
  const rule = d.exactLength != null ? `${d.exactLength} characters` : d.allowedValues.length ? d.allowedValues.join(' / ') : null;
  const later = !d.required && d.requiredAtExport ? NEEDED_BEFORE_EXPORT : null;
  return [rule, later].filter(Boolean).join(' · ') || null;
}
