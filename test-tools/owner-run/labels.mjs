/**
 * The expected files' labels and kinds, shared by owner-run.mjs and score-folder.mjs (moved here from owner-run.mjs for
 * the folder scorer, so both score a value the same way).
 */

export const REAL_KINDS = { SSN: 'SSN', 'Date of birth': 'DATE_OF_BIRTH', 'Bank routing number': 'BANK_ROUTING_NUMBER',
  'Bank account number': 'BANK_ACCOUNT_NUMBER', 'Credit card number': 'CREDIT_CARD_NUMBER',
  "Driver's license number": 'DRIVERS_LICENSE_NUMBER', 'Credit score': 'CREDIT_SCORE' };
export const V6_KINDS = { ...REAL_KINDS, EIN: 'EIN', ITIN: 'ITIN', CVV: 'CVV', 'Passport number': 'PASSPORT_NUMBER',
  'Passport number (MRZ line)': 'PASSPORT_NUMBER', 'Date of birth (MRZ, YYMMDD)': 'DATE_OF_BIRTH',
  // Task 0289 (owner 8 Dec 21:03): foreign national ID cards have their own kind; the card's zone line counts anywhere.
  'National ID number': 'NATIONAL_ID_NUMBER', 'National ID number (MRZ line)': 'NATIONAL_ID_NUMBER',
  // B18 (design chat 13 Dec 19:41, DOB-ADR-002): partial birth dates are covered in full (watched-drops-dob1).
  'Date of birth (year only)': 'DATE_OF_BIRTH', 'Date of birth (month and year)': 'DATE_OF_BIRTH',
  'Date of birth (day and month masked)': 'DATE_OF_BIRTH',
  // B17 (design chat 13 Dec 19:41): an ID's barcode (id1w's licence back), covered only if it no longer decodes (barcodes.mjs).
  'ID barcode': 'ID_BARCODE',
  // Corrected v6 file (1 Dec): a labelled last four is covered while "Treat labeled last-four SSNs as sensitive" is on.
  'SSN (labelled last four; covered because "Treat labeled last-four SSNs as sensitive" is on)': 'SSN' };

/**
 * One value of a v6-family expected file (v6, v6b, v6c, v6d, v6e) as the scorers read it: a CVV or score counts only next
 * to its label; a value of the passport's machine-readable lines (MRZ) runs into other characters, so it counts anywhere
 * on its page. An unknown label stops the scoring.
 */
export function v6Value(source, file, label, value, page, box, hard) {
  const kind = V6_KINDS[label];
  if (!kind) throw new Error(`${source}: unknown label "${label}" (add it to V6_KINDS in labels.mjs)`);
  return { file, page, kind, value, hard, ...(box ? { box } : {}),
    ...(kind === 'CREDIT_SCORE' ? { label: 'score' } : {}),
    ...(kind === 'CVV' ? { label: '(?:cvv|cvc|cid|security code|code)' } : {}), ...(/MRZ/.test(label) ? { inside: true } : {}),
    ...(kind === 'ID_BARCODE' ? { barcode: true } : {}) };
}
