/**
 * Design chat 5 Dec 07:46: the scorecard prints how many pages the app read the standard way although the round asked
 * for the reading service (each logs READING_FALLBACK page=… reason=…, TesseractOcrAdapter). A run with --reading python
 * and any fallback is a mixed run: it says so, so it can never pass unseen as a reading-service run.
 */
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

/** The number of READING_FALLBACK page lines in an app log's text. */
export function countReadingFallbacks(logText) {
  return (logText.match(/READING_FALLBACK page=/g) ?? []).length;
}

/** The count from a run folder's logs\app.log; null when there is no log. */
export function readingFallbacksIn(run) {
  try {
    return countReadingFallbacks(readFileSync(join(run, 'logs', 'app.log'), 'utf8'));
  } catch {
    return null;
  }
}

/** The scorecard's words for the count: shown for every round that names its reading. */
export function readingFallbacksMarkdown(reading, count) {
  if (!reading) return '';
  if (count === null || count === undefined) return ' · reading fallbacks not counted (no app log)';
  if (reading.startsWith('python') && count > 0) {
    return ` · **reading fallbacks ${count}: a mixed run, ${count} page read(s) the standard way; not a reading-service result**`;
  }
  return ` · reading fallbacks ${count}`;
}

/**
 * Task 0263 part 2: which reading read each document, from the app's DOCUMENT_READING lines (one per Text, Find and
 * Vision step): a document read one way in one step and another way in another is MIXED. Null when the log has none
 * (an app from before 0263).
 */
export function documentReadings(logText) {
  const per = new Map();
  for (const m of logText.matchAll(/DOCUMENT_READING document=(\S+) stage=\S+ reading=(PYTHON|STANDARD|MIXED)\b/g)) {
    const before = per.get(m[1]);
    per.set(m[1], !before || before === m[2] ? m[2] : 'MIXED');
  }
  if (per.size === 0) return null;
  const counts = { PYTHON: 0, MIXED: 0, STANDARD: 0 };
  for (const reading of per.values()) counts[reading]++;
  return counts;
}

/** The counts from a run folder's logs\app.log; null when there is no log or no line. */
export function documentReadingsIn(run) {
  try {
    return documentReadings(readFileSync(join(run, 'logs', 'app.log'), 'utf8'));
  } catch {
    return null;
  }
}

/** The scorecard's words for the counts; nothing when there are none. */
export function documentReadingsMarkdown(counts) {
  if (!counts) return '';
  return ` · documents read: python ${counts.PYTHON}, mixed ${counts.MIXED}, standard ${counts.STANDARD}`;
}
