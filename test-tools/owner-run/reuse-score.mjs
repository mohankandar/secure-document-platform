/**
 * Speed-up 1 (owner 5 Dec 08:01; design chat 07:46: "only when the as-proposed file is byte-identical, never by
 * assumption"). The as-proposed pass takes a file's before-review result as it stands only when both hold:
 *   - the delivered file's bytes are the same (SHA-256) as the one scored before review, and
 *   - the case's findings are the same (kind, place, status, reason, detector: everything the result records about
 *     them), since a result names the finding at each value's place.
 * Anything else is scored again, as before. Results and keys never hold a value.
 */
import { createHash } from 'node:crypto';

/** A key for a case's findings list, independent of the list's order. */
export function findingsKey(list) {
  const rows = (list ?? []).map((f) => JSON.stringify(Object.keys(f).sort().map((k) => [k, f[k]])));
  return createHash('sha256').update(rows.sort().join('\n')).digest('hex');
}

/**
 * The before-review result to reuse for one delivered file, or null. previous: the before-review scored object (its
 * files carry sha256, its drops findingsKey); drop, file: the names; sha256: the delivered file's hash now; key: the
 * case's findingsKey now.
 */
export function reusableResult(previous, drop, file, sha256, key) {
  if (!previous || !sha256 || !key) return null;
  const before = previous.files?.find((f) => f.drop === drop && f.file === file);
  const beforeDrop = previous.drops?.find((d) => d.name === drop);
  if (!before || !before.delivered || !before.sha256 || before.sha256 !== sha256) return null;
  if (!beforeDrop || beforeDrop.findingsKey !== key) return null;
  return { ...structuredClone(before), reused: true };
}
