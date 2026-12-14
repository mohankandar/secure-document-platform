/**
 * B17 (design chat 13 Dec 19:41): an ID barcode is a value of the answer key (label "ID barcode", its value the barcode's
 * text). It is covered only when the delivered page no longer decodes it: ZXing (../lib/barcode/Barcode.java, ZXing core
 * 3.5.3, the product's own dependency) reads every PDF417 and Code 128 on the page; a barcode with the same text still
 * there is missed, a leak, whatever kinds the run switched on. OCR and the vision model are not asked: they cannot tell
 * whether a barcode still decodes.
 */
import { execFileSync } from 'node:child_process';
import { existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
export const BARCODE_JAVA = join(here, '..', 'lib', 'barcode', 'Barcode.java');

/** ZXING_JAR, else ZXing core 3.5.3 in the local Maven repository. None stops the scoring (fail closed). */
export function zxingJar(env = process.env) {
  const jar = env.ZXING_JAR
    ?? join(env.USERPROFILE ?? env.HOME ?? '', '.m2', 'repository', 'com', 'google', 'zxing', 'core', '3.5.3', 'core-3.5.3.jar');
  if (!existsSync(jar)) throw new Error(`no ZXing core jar at ${jar} (set ZXING_JAR): an ID barcode can't be scored without it`);
  return jar;
}

const decoded = new Map();
/** The texts of every barcode ZXing decodes on a page image (PNG path); read once per image. */
export function barcodeTexts(png) {
  if (!decoded.has(png)) {
    const out = execFileSync('java', ['-cp', zxingJar(), BARCODE_JAVA, 'decode', png], { encoding: 'utf8' });
    decoded.set(png, JSON.parse(out.trim()).found.map((f) => f.text));
  }
  return decoded.get(png);
}

/** An ID barcode value is readable (missed) when the page still decodes a barcode with its text. */
export const stillDecodes = (value, texts) => texts.includes(value.value);

/**
 * How an ID barcode reads on a delivered page, as the scorer's list of the ways that still read it: [] is covered.
 * Fail closed: when the original page does not decode it either, it can't be shown covered, so it counts as read.
 */
export function barcodeReadBy(value, copyPng, originalPng, texts = barcodeTexts) {
  if (stillDecodes(value, texts(copyPng))) return ['barcode'];
  if (!originalPng || !stillDecodes(value, texts(originalPng))) return ['barcode (not read on the original)'];
  return [];
}
