/**
 * Task 0104: the case's history in plain words. One case per contract: each later arrival is a batch; every file of it
 * was processed (as a new document or as version N) or skipped as an exact copy of a file received before. Ids only from
 * the backend: a document is named here by its version, never by its file name.
 */

export interface BatchFileView {
  outcome: string;
  version: number | null;
}

export interface BatchView {
  number: number;
  source: string;
  earlierFilesDeleted: boolean;
  files: BatchFileView[];
}

const SOURCE: Record<string, string> = {
  WATCHED_FOLDER: 'the watched folder',
  PUSH_API: 'the API',
  POLLING: 'a polled source',
  SCANNER: 'a scan',
  SCAN: 'a scan',
  UPLOAD: 'an upload',
  MANUAL: 'an upload',
  FIRST: 'the first arrival',
  EXISTING: 'the first arrival',
};

/** "Batch 2 · from the API". */
export function batchHeading(batch: Pick<BatchView, 'number' | 'source'>): string {
  return `Batch ${batch.number} · from ${SOURCE[batch.source] ?? 'another source'}`;
}

const plural = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;

/**
 * What the batch brought, e.g. "1 new document, 1 new version (v2), 1 exact copy not processed". Possible versions
 * count as new documents: a person can link them in Review.
 */
export function batchSummary(batch: Pick<BatchView, 'files'>): string {
  const documents = batch.files.filter((f) => f.outcome === 'NEW_DOCUMENT' || f.outcome === 'POSSIBLE_VERSION').length;
  const versions = batch.files.filter((f) => f.outcome === 'NEW_VERSION');
  const copies = batch.files.filter((f) => f.outcome === 'SKIPPED_IDENTICAL').length;
  const parts: string[] = [];
  if (documents) parts.push(plural(documents, 'new document', 'new documents'));
  if (versions.length) {
    const numbers = versions.map((v) => v.version).filter((v): v is number => typeof v === 'number').sort((a, b) => a - b);
    parts.push(`${plural(versions.length, 'new version', 'new versions')}${numbers.length ? ` (${numbers.map((n) => `v${n}`).join(', ')})` : ''}`);
  }
  if (copies) parts.push(`${plural(copies, 'exact copy', 'exact copies')} not processed`);
  return parts.length ? parts.join(', ') : 'No files';
}

/** The history is shown once a case has more than its first batch. */
export function showsHistory(batches: unknown[] | undefined): boolean {
  return Array.isArray(batches) && batches.length > 1;
}

/** A version that arrived after the case was delivered (owner: a "New version" badge). */
export function hasNewVersion(batches: Array<Pick<BatchView, 'files'> & { number: number }> | undefined): boolean {
  if (!batches || batches.length < 2) return false;
  const latest = batches.reduce((a, b) => (b.number > a.number ? b : a));
  return latest.files.some((f) => f.outcome === 'NEW_VERSION');
}

/**
 * Task 0124, "Link as new version": the possible versions of a batch (a file with a document's name, other bytes and no
 * id), each with the document it may follow. A possible version whose document is gone is not offered.
 */
export function possibleVersions(batch: { files: Array<{ outcome: string; documentId: string | null; possibleVersionOf?: string | null }> }):
  Array<{ documentId: string; follows: string }> {
  return batch.files
    .filter((f) => f.outcome === 'POSSIBLE_VERSION' && f.documentId && f.possibleVersionOf)
    .map((f) => ({ documentId: f.documentId as string, follows: f.possibleVersionOf as string }));
}

export const LINK_VERSION_WORDS = {
  action: 'Link as new version',
  line: (name: string, follows: string) => `${name} may be a new version of ${follows}`,
  confirmTitle: 'Link as a new version?',
  consequence: 'The document becomes the next version of the one it may follow. It was processed in full either way, and nothing already delivered changes. Your choice goes to the audit trail.',
  done: 'Linked as a new version.',
  failed: 'The document could not be linked. Nothing was changed.',
} as const;

export const EARLIER_FILES_DELETED = 'Files of earlier batches deleted (kept time ended); their fingerprints are kept, so an exact copy is still recognised.';
