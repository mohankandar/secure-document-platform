import assert from 'node:assert/strict';
import test from 'node:test';
import {
  MAX_UPLOAD_BYTES, countPdfPages, fileProblem, fileProblemText, fileProblemWords, hasPdfHeader, intakeRulesLine, sizeLimitText, prefillIdentifier, scannerDisplayName,
  tooManyFilesText, tooManyPages, inCodeOrder, inspectFile, PAGE_COUNT_READ_BYTES, lengthAllows, intakeFieldHint, NEEDED_BEFORE_EXPORT,
} from './intakeRules.ts';

const bytes = (text: string) => new Uint8Array(Buffer.from(text, 'latin1'));
const PDF_HEAD = bytes('%PDF-1.7\n');

/** A small uncompressed PDF with `pages` pages in one flat tree. */
function pdf(pages: number): Uint8Array {
  const kids = Array.from({ length: pages }, (_, i) => `${i + 3} 0 R`).join(' ');
  const pageObjects = Array.from({ length: pages }, (_, i) => `${i + 3} 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] >>\nendobj\n`).join('');
  return bytes(`%PDF-1.7\n1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n2 0 obj\n<< /Type /Pages /Kids [${kids}] /Count ${pages} >>\nendobj\n${pageObjects}trailer\n<< /Root 1 0 R >>\n%%EOF\n`);
}

test('the rule line states the limits the server enforces (task 0038: pages per file and files per case)', () => {
  assert.equal(intakeRulesLine(), 'PDF only · up to 250 MB and 500 pages each · up to 50 files per case');
  assert.equal(MAX_UPLOAD_BYTES, 250 * 1024 * 1024);
});

test('over 500 pages or over 50 files is refused with what to do (task 0038)', () => {
  assert.equal(tooManyPages(500), false);
  assert.equal(tooManyPages(501), true);
  assert.equal(tooManyPages(null), false, 'an unknown count is left to the server');
  assert.equal(fileProblemText.TOO_MANY_PAGES, 'Over 500 pages — split it into smaller PDFs first');
  assert.equal(tooManyFilesText(50), null);
  assert.equal(tooManyFilesText(51), 'A case holds up to 50 files. Remove 1 file, or put the rest in another case.');
  assert.equal(tooManyFilesText(53), 'A case holds up to 50 files. Remove 3 files, or put the rest in another case.');
});

test('a file the server would refuse is named with what to do', () => {
  assert.equal(fileProblem({ name: 'Deed.pdf', type: 'application/pdf', size: 1000 }, PDF_HEAD), null);
  assert.equal(fileProblem({ name: 'scanned_batch_14.tif', type: 'image/tiff', size: 1000 }, bytes('II*\0')), 'NOT_PDF');
  assert.equal(fileProblem({ name: 'renamed.pdf', type: 'application/pdf', size: 1000 }, bytes('PK\u0003\u0004')), 'NOT_PDF');
  assert.equal(fileProblem({ name: 'empty.pdf', type: 'application/pdf', size: 0 }, new Uint8Array()), 'NOT_PDF');
  assert.equal(fileProblem({ name: 'Big.pdf', type: 'application/pdf', size: MAX_UPLOAD_BYTES + 1 }, PDF_HEAD), 'TOO_LARGE');
  assert.equal(fileProblem({ name: 'Edge.pdf', type: 'application/pdf', size: MAX_UPLOAD_BYTES }, PDF_HEAD), null);
  assert.equal(fileProblemText.NOT_PDF, 'Not a PDF — remove it or convert it first');
  assert.equal(fileProblemText.TOO_LARGE, 'Over 250 MB — remove it or split it first');
});

test('a limit IT raised is the one the screen checks and says', () => {
  const twoGb = 2 * 1024 * 1024 * 1024;
  assert.equal(fileProblem({ name: 'Big.pdf', type: 'application/pdf', size: MAX_UPLOAD_BYTES + 1 }, PDF_HEAD, twoGb), null);
  assert.equal(fileProblem({ name: 'Huge.pdf', type: 'application/pdf', size: twoGb + 1 }, PDF_HEAD, twoGb), 'TOO_LARGE');
  assert.equal(intakeRulesLine(twoGb), 'PDF only · up to 2 GB and 500 pages each · up to 50 files per case');
  assert.equal(fileProblemWords('TOO_LARGE', twoGb), 'Over 2 GB — remove it or split it first');
  assert.equal(fileProblemWords('TOO_LARGE', 500 * 1024 * 1024), 'Over 500 MB — remove it or split it first');
  assert.equal(fileProblemWords('NOT_PDF', twoGb), fileProblemText.NOT_PDF);
  assert.equal(sizeLimitText(1536 * 1024 * 1024), '1536 MB');
});

test('the PDF header may sit within the first 1024 bytes, not later', () => {
  assert.ok(hasPdfHeader(bytes(' \r\n%PDF-1.4')));
  assert.ok(!hasPdfHeader(bytes(`${' '.repeat(1100)}%PDF-1.4`)));
});

test('page count comes from the root page tree', () => {
  assert.equal(countPdfPages(pdf(1)), 1);
  assert.equal(countPdfPages(pdf(12)), 12);
  // A nested tree: the root holds the total, the child (with /Parent) is ignored.
  const nested = bytes('%PDF-1.7\n2 0 obj\n<</Type/Pages/Kids[5 0 R]/Count 8>>\nendobj\n5 0 obj\n<</Type/Pages/Parent 2 0 R/Kids[6 0 R]/Count 3>>\nendobj\n');
  assert.equal(countPdfPages(nested), 8);
});

test('page count fails closed when it cannot be read with certainty', () => {
  // Page tree inside a compressed object stream: nothing readable.
  assert.equal(countPdfPages(bytes('%PDF-1.7\n7 0 obj\n<< /Type /ObjStm /N 3 /Filter /FlateDecode >>\nstream\nxx\nendstream\nendobj\n')), null);
  // An edited file with two roots that disagree.
  const edited = new Uint8Array([...pdf(3), ...bytes('2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n')]);
  assert.equal(countPdfPages(edited), null);
  // A root without a count, and a zero count.
  assert.equal(countPdfPages(bytes('2 0 obj\n<< /Type /Pages /Kids [] >>\nendobj\n')), null);
  assert.equal(countPdfPages(bytes('2 0 obj\n<< /Type /Pages /Kids [] /Count 0 >>\nendobj\n')), null);
});

test('New case reads ?id= for the primary identifier, and the older ?for=', () => {
  assert.equal(prefillIdentifier(new URLSearchParams('id=LN204901')), 'LN204901');
  assert.equal(prefillIdentifier(new URLSearchParams('for=LN204901')), 'LN204901');
  assert.equal(prefillIdentifier(new URLSearchParams('id=%20%20')), null);
  assert.equal(prefillIdentifier(new URLSearchParams('via=scan')), null);
});

test('the scanner is named by its site', () => {
  assert.equal(scannerDisplayName('HOME-LAB'), 'Scanner at HOME-LAB');
});

test('the result of an upload or a scan names the entity', async () => {
  const { uploadedWords, scannedWords } = await import('./intakeRules.ts');
  assert.equal(uploadedWords(3, 'Acme Mortgage'), '3 files uploaded to Acme Mortgage.');
  assert.equal(uploadedWords(1, 'Acme Mortgage'), '1 file uploaded to Acme Mortgage.');
  assert.equal(scannedWords('Acme Mortgage', true), 'The scan was handed to Acme Mortgage.');
  assert.equal(scannedWords('Acme Mortgage', false), 'The scan was handed to LexaVault.');
});

test('0111 U5: choices in their code order', () => {
  assert.deepEqual(inCodeOrder(['002 Loan', '000 Other', '010 Card', '001 Lease']), ['000 Other', '001 Lease', '002 Loan', '010 Card']);
  assert.deepEqual(inCodeOrder(['B', 'a', 'C']), ['a', 'B', 'C']);
});

test('0111 U4: typing stops at the configured length', () => {
  const exact = { exactLength: 9, maxLength: null, stripSeparators: true };
  assert.equal(lengthAllows(exact, '123-45-678', '123-45-6789'), true, 'separators are not counted');
  assert.equal(lengthAllows(exact, '123-45-6789', '123-45-67890'), false);
  const max = { exactLength: null, maxLength: 5, stripSeparators: false };
  assert.equal(lengthAllows(max, 'ABCD', 'ABCDE'), true);
  assert.equal(lengthAllows(max, 'ABCDE', 'ABCDEF'), false);
  assert.equal(lengthAllows(max, 'AB', 'ABC-DEF'), false, 'a paste past the limit is refused');
  assert.equal(lengthAllows(max, 'ABCDEFGH', 'ABCDEFG'), true, 'a value already too long can be shortened');
  assert.equal(lengthAllows({ exactLength: null, maxLength: null, stripSeparators: false }, '', 'x'.repeat(500)), true);
});

test('0113 (U10): a dropdown value shows its name, or its code; named values keep the admin\'s order', async () => {
  const { valueName, choiceOrder } = await import('./identity.ts');
  const named = { allowedValues: ['002', '000', '001'], allowedValueNames: { '000': 'Club', '001': 'Walmart' } };
  assert.equal(valueName(named, '000'), 'Club');
  assert.equal(valueName(named, '002'), '002');
  assert.deepEqual(choiceOrder(named, (c) => [...c].sort()), ['002', '000', '001']);
  assert.deepEqual(choiceOrder({ allowedValues: ['002', '000'] }, (c) => [...c].sort()), ['000', '002']);
});

test('0268: a field required at export only is optional at intake and says it is needed before export', () => {
  assert.equal(NEEDED_BEFORE_EXPORT, 'Can be added later; needed before export');
  assert.equal(intakeFieldHint({ required: false, requiredAtExport: true, exactLength: null, allowedValues: [] }), NEEDED_BEFORE_EXPORT);
  assert.equal(intakeFieldHint({ required: false, requiredAtExport: true, exactLength: 8, allowedValues: [] }), `8 characters · ${NEEDED_BEFORE_EXPORT}`);
  assert.equal(intakeFieldHint({ required: true, requiredAtExport: true, exactLength: 8, allowedValues: [] }), '8 characters', 'required at intake: no note');
  assert.equal(intakeFieldHint({ required: false, exactLength: null, allowedValues: [] }), null, 'optional: nothing, as before');
  assert.equal(intakeFieldHint({ required: false, allowedValues: ['A', 'B'] }), 'A / B');
});

/** A browser file stand-in: its first bytes, its size, and whether reading it whole fails or was asked. */
function browserFile(head: Uint8Array, size: number, whole: () => Uint8Array = () => { throw new Error('cannot hold it'); }) {
  const asked = { whole: 0 };
  const buffer = (b: Uint8Array) => b.buffer.slice(b.byteOffset, b.byteOffset + b.byteLength) as ArrayBuffer;
  return {
    asked,
    file: {
      name: 'Deed.pdf', type: 'application/pdf', size,
      slice: () => ({ arrayBuffer: async () => buffer(head) }),
      arrayBuffer: async () => { asked.whole++; return buffer(whole()); },
    },
  };
}

test('a file the browser cannot read whole is left to the server, never called "Not a PDF"', async () => {
  const { file } = browserFile(PDF_HEAD, 1000);
  assert.deepEqual(await inspectFile(file), { problem: null, pages: null });
  const unreadable = { ...file, slice: () => ({ arrayBuffer: async (): Promise<ArrayBuffer> => { throw new Error('gone'); } }) };
  assert.deepEqual(await inspectFile(unreadable), { problem: null, pages: null });
});

test('pages are counted only up to the read size; a larger file is not read whole', async () => {
  const small = browserFile(PDF_HEAD, 1000, () => pdf(3));
  assert.deepEqual(await inspectFile(small.file), { problem: null, pages: 3 });
  const large = browserFile(PDF_HEAD, PAGE_COUNT_READ_BYTES + 1, () => pdf(3));
  assert.deepEqual(await inspectFile(large.file), { problem: null, pages: null });
  assert.equal(large.asked.whole, 0);
  const over = browserFile(PDF_HEAD, MAX_UPLOAD_BYTES + 1, () => pdf(3));
  assert.deepEqual(await inspectFile(over.file), { problem: 'TOO_LARGE', pages: null });
  assert.deepEqual(await inspectFile(browserFile(bytes('PK\u0003\u0004'), 1000).file), { problem: 'NOT_PDF', pages: null });
});
