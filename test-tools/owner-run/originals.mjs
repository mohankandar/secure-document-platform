/*
 * score-folder.mjs: where a document's original is. The expected file names each document's folder as it was built
 * ("v6e-01-timeshare-radcliffe"); owner-run's drops rename the folder on disk with "-2" once per drop
 * ("v6e-01-timeshare-radcliffe-2-2-2-2"). The original is the file under the folder of exactly that name, else under the
 * one folder that is that name plus one or more "-2"; none, or more than one such folder holding the file: null, and the
 * caller scores nothing of that document (fail closed: without the original, a picture page cannot be told and a
 * must-not value cannot be placed).
 */
import { existsSync, readdirSync, statSync } from 'node:fs';
import { join } from 'node:path';

const escape = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

export function originalFile(originals, folder, file) {
  const exact = join(originals, folder, file);
  if (existsSync(exact)) return exact;
  if (!existsSync(originals)) return null;
  const renamed = new RegExp(`^${escape(folder)}(-2)+$`);
  const found = readdirSync(originals)
    .filter((name) => renamed.test(name) && statSync(join(originals, name)).isDirectory())
    .map((name) => join(originals, name, file))
    .filter((path) => existsSync(path));
  return found.length === 1 ? found[0] : null;
}
