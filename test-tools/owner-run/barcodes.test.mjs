// B17: an ID barcode is covered only when the delivered page no longer decodes it.  node --test barcodes.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { BARCODE_JAVA, barcodeReadBy, barcodeTexts, zxingJar } from './barcodes.mjs';
import { v6Value } from './labels.mjs';

const value = { value: '@\n\x1e\rANSI 636000090002DL00410278ZV03190008DLDAQT1234567\nDCSTESTER\nDACPAT\n' };

test('the key label "ID barcode" is a barcode value of kind ID_BARCODE', () => {
  const v = v6Value('key', 'f.pdf', 'ID barcode', value.value, 1, [0.2, 0.4, 0.4, 0.07], false);
  assert.equal(v.kind, 'ID_BARCODE');
  assert.equal(v.barcode, true);
  assert.equal(v6Value('key', 'f.pdf', 'Date of birth', '01/02/1980', 1, null, false).barcode, undefined);
});

test('still decoding on the copy is a leak; gone from the copy but read on the original is covered', () => {
  const pages = { copy: [value.value], blank: [], original: [value.value], other: ['another text'] };
  const texts = (png) => pages[png];
  assert.deepEqual(barcodeReadBy(value, 'copy', 'original', texts), ['barcode']);
  assert.deepEqual(barcodeReadBy(value, 'blank', 'original', texts), []);
  assert.deepEqual(barcodeReadBy(value, 'other', 'original', texts), [], 'another barcode is not this one');
});

test('fail closed: a barcode the original does not decode is never counted covered', () => {
  const texts = (png) => ({ blank: [], original: [] })[png];
  assert.deepEqual(barcodeReadBy(value, 'blank', 'original', texts), ['barcode (not read on the original)']);
  assert.deepEqual(barcodeReadBy(value, 'blank', null, texts), ['barcode (not read on the original)']);
});

test('no ZXing jar stops the scoring instead of scoring a barcode as covered', () => {
  assert.throws(() => zxingJar({ ZXING_JAR: join(tmpdir(), 'no-such-zxing.jar') }), /no ZXing core jar/);
});

test('ZXing draws a PDF417 that the scorer reads back exactly, and finds nothing of it on another barcode', () => {
  const dir = mkdtempSync(join(tmpdir(), 'b17-'));
  const draw = (text, png) => {
    writeFileSync(join(dir, `${png}.txt`), text);
    execFileSync('java', ['-cp', zxingJar(), BARCODE_JAVA, 'encode', join(dir, `${png}.txt`), join(dir, png), '600', '200']);
    return join(dir, png);
  };
  const page = draw(value.value, 'id.png');
  const other = draw('SHIP 1Z999AA10123456784', 'label.png');
  assert.deepEqual(barcodeTexts(page), [value.value]);
  assert.deepEqual(barcodeReadBy(value, page, page), ['barcode']);
  assert.deepEqual(barcodeReadBy(value, other, page), []);
});
