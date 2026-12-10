import assert from 'node:assert/strict';
import test from 'node:test';
import { closedDeletionNote, deliveryLabel, deliveryStateWords, documentStoreWords, itToldLine, manualActionShown, nextStepText, rowAction, rowDestination, rowReason } from './caseRules.ts';
import { canContinueManually } from './support/supportRules.ts';

// Capabilities as the backend grants them (ProductAuthorizationPolicy), per role.
const PROCESSOR = ['DASHBOARD_ACCESS', 'DOCUMENT_INTAKE', 'MANUAL_REVIEW', 'FINDING_DECISION', 'REVIEW_SUBMIT'];
const SUPERVISOR = [...PROCESSOR, 'PACKAGE_APPROVE_DELIVERY', 'PACKAGE_REPROCESS'];
const IT_ADMIN = ['TECHNICAL_EXCEPTION_VIEW', 'TECHNICAL_RETRY', 'TENANT_INTEGRATION_MANAGE', 'TENANT_AUTH_MANAGE'];
const REPORT_VIEWER = ['REPORT_EXECUTIVE_VIEW'];

test('Review: shown only with MANUAL_REVIEW and open findings', () => {
  assert.deepEqual(rowAction('PENDING_REVIEW', PROCESSOR, 3), { kind: 'review', label: 'Review' });
  assert.deepEqual(rowAction('IN_REVIEW', SUPERVISOR, 1), { kind: 'review', label: 'Review' });
  assert.equal(rowAction('PENDING_REVIEW', PROCESSOR, 0), null, 'nothing to review');
  assert.equal(rowAction('PENDING_REVIEW', REPORT_VIEWER, 3), null);
  assert.equal(rowAction('PENDING_REVIEW', IT_ADMIN, 3), null);
});

test('Approve: shown only with PACKAGE_APPROVE_DELIVERY', () => {
  assert.deepEqual(rowAction('PENDING_FINAL_APPROVAL', SUPERVISOR, 0), { kind: 'approve', label: 'Approve' });
  assert.equal(rowAction('PENDING_FINAL_APPROVAL', ['DASHBOARD_ACCESS', 'MANUAL_REVIEW'], 0), null);
  assert.equal(rowAction('PENDING_FINAL_APPROVAL', IT_ADMIN, 0), null);
});

test('Retry: shown to whoever holds TECHNICAL_RETRY (IT Administrator), before Continue manually', () => {
  assert.deepEqual(rowAction('FAILED', IT_ADMIN, 0), { kind: 'technical-retry', label: 'Retry' });
  assert.deepEqual(rowAction('FAILED', [...SUPERVISOR, 'TECHNICAL_RETRY'], 0), { kind: 'technical-retry', label: 'Retry' });
  assert.equal(rowAction('FAILED', REPORT_VIEWER, 0), null);
});

test('Continue manually: shown with MANUAL_REVIEW and no TECHNICAL_RETRY (Processor and Supervisor)', () => {
  assert.deepEqual(rowAction('FAILED', PROCESSOR, 0), { kind: 'manual-fallback', label: 'Continue manually' });
  assert.deepEqual(rowAction('FAILED', SUPERVISOR, 0), { kind: 'manual-fallback', label: 'Continue manually' });
  assert.equal(rowAction('FAILED', ['DASHBOARD_ACCESS'], 0), null);
});

test('Continue manually on the row follows the one shared rule (canContinueManually)', () => {
  for (const caps of [PROCESSOR, SUPERVISOR, REPORT_VIEWER, ['DASHBOARD_ACCESS'], ['MANUAL_REVIEW']]) {
    assert.equal(rowAction('FAILED', caps, 0)?.kind === 'manual-fallback', canContinueManually(caps), caps.join(','));
  }
});

test('no action for cases nobody needs to move now', () => {
  for (const status of ['CREATED', 'UPLOADED', 'SUBMITTED', 'PROCESSING', 'COMPLETED', 'REJECTED', 'SOMETHING_NEW']) {
    assert.equal(rowAction(status, [...SUPERVISOR, ...IT_ADMIN], 5), null, status);
  }
});

test('the next step in words', () => {
  assert.equal(nextStepText('PENDING_REVIEW', 2), '2 findings to review');
  assert.equal(nextStepText('PENDING_REVIEW', 1), '1 finding to review');
  assert.equal(nextStepText('PENDING_REVIEW', undefined), 'Waiting for review');
  assert.equal(nextStepText('PENDING_FINAL_APPROVAL', 0), 'Redaction done, ready to approve');
  assert.equal(nextStepText('PROCESSING', 0), 'Finding sensitive data…');
  assert.equal(nextStepText('SUBMITTED', 0), 'Queued');
  assert.equal(nextStepText('FAILED', 0), 'Processing stopped');
  assert.equal(nextStepText('REJECTED', 0), 'Rejected, nothing more to do');
  assert.equal(nextStepText('COMPLETED', 0), 'Redacted and sent');
  assert.equal(nextStepText('SOMETHING_NEW', 0), 'Status not recognised');
  assert.equal(nextStepText('CANCELLED', 0), 'Cancelled, nothing more to do', 'task 0111: a cancelled case is not unrecognised');
});

/* ---------- Task 0023 B4: the case panel's delivery line never shows a file name ---------- */

test('0023 B4: a delivery is named by its destination, else the document type, else a short document id; never the file name', () => {
  const base = { sourceDocumentId: '3f2a9c1e-0000-4000-8000-000000000001', fileName: 'Maria_Alvarez_title.pdf' };
  assert.equal(deliveryLabel({ ...base, destinationLabel: 'Title pages' }, 'DEED'), 'Title pages');
  assert.equal(deliveryLabel({ ...base, destinationLabel: '' }, 'TITLE_COMMITMENT'), 'Title commitment');
  assert.equal(deliveryLabel({ ...base }, undefined), 'Document 3f2a9c1e');
  assert.equal(deliveryLabel({ ...base, destinationLabel: '   ' }, '  '), 'Document 3f2a9c1e');
  assert.equal(deliveryLabel({ sourceDocumentId: '', fileName: 'Maria_Alvarez_title.pdf' }, undefined), 'Destination');
  for (const label of [deliveryLabel(base, undefined), deliveryLabel(base, 'DEED'), deliveryLabel({ ...base, sourceDocumentId: '' }, undefined)]) {
    assert.equal(label.includes('Maria'), false);
    assert.equal(label.includes('.pdf'), false);
  }
});

// Task 0038: the plain stop reason and the destination on each row.
test('a stopped, rejected or waiting row says why in the code title; other rows say nothing more', () => {
  assert.equal(rowReason({ status: 'FAILED', stopReasonCode: 'LV-PRC-004' }), 'Text reading timed out');
  assert.equal(rowReason({ status: 'IN_REVIEW', exportState: 'NEEDS_IT', stopReasonCode: 'LV-DLV-004' }), 'Destination refused the file');
  assert.equal(rowReason({ status: 'APPROVED', exportState: 'WAITING_FOR_YOU', stopReasonCode: 'LV-DLV-004' }), 'Destination refused the file');
  assert.equal(rowReason({ status: 'REJECTED', stopReasonCode: 'LV-PRC-004' }), 'Text reading timed out');
  assert.equal(rowReason({ status: 'REJECTED' }), null, 'no rejection reason is stored yet');
  assert.equal(rowReason({ status: 'IN_REVIEW', stopReasonCode: 'LV-PRC-004' }), null, 'a case in review neither stopped nor waits');
  assert.equal(rowReason({ status: 'FAILED', stopReasonCode: 'Jane Doe 123-45-6789' }), null, 'never text that is no known code');
  assert.equal(rowReason({ status: 'FAILED', stopReasonCode: null }), null);
});

test('the destination shows once one is chosen', () => {
  assert.equal(rowDestination({ destinationName: 'Records archive' }), 'To Records archive');
  assert.equal(rowDestination({ destinationName: '  ' }), null);
  assert.equal(rowDestination({}), null);
});

// Task 0048: the case panel says which processing step a case is at, in the same words in both pipelines.
test('processing step: Text, Find, Redact from the documents; Review while a person decides; Exporting', async () => {
  const { processingStepOf } = await import('./caseRules.ts');
  const label = (status: string, docs: string[], exporting = false, open?: number) =>
    processingStepOf(status, docs, exporting, open)?.label ?? null;
  assert.equal(label('SUBMITTED', ['UPLOADED']), 'Text');
  assert.equal(label('PROCESSING', ['UPLOADED', 'DETECTING']), 'Text', 'while any document is still read');
  assert.equal(label('PROCESSING', ['EXTRACTING', 'REDACTING']), 'Text');
  assert.equal(label('PROCESSING', ['DETECTING', 'REDACTING']), 'Find');
  assert.equal(label('PROCESSING', ['REDACTING', 'PROCESSED']), 'Redact');
  assert.equal(label('PENDING_REVIEW', ['REDACTING'], false, 2), 'Review');
  assert.equal(label('IN_REVIEW', ['REDACTING'], false, undefined), 'Review', 'the queue is not visible: still Review');
  assert.equal(label('PENDING_REVIEW', ['REDACTING', 'PROCESSED'], false, 0), 'Redact', 'reviewed, being redacted');
  assert.equal(label('PROCESSING', ['PROCESSED'], true), 'Exporting');
  assert.equal(label('PROCESSING', ['PROCESSED']), null, 'between the last redaction and the export job');
  for (const status of ['CREATED', 'PENDING_FINAL_APPROVAL', 'COMPLETED', 'FAILED', 'CANCELLED']) {
    assert.equal(label(status, ['PROCESSED']), null, status);
  }
  assert.equal(processingStepOf('PROCESSING', ['DETECTING'], false, undefined)?.chipStage, 'redacting');
  assert.equal(processingStepOf('PENDING_REVIEW', ['REDACTING'], false, 1)?.chipStage, 'review');
  assert.equal(processingStepOf('PROCESSING', [], true, undefined)?.chipStage, 'exporting');
});

test('0310 (R14, replaces 0117 (a)): the case panel only says where a routed delivery is; nothing sends it again', () => {
  assert.equal(deliveryStateWords('DELIVERED'), 'Delivered');
  assert.equal(deliveryStateWords('PENDING'), 'Waiting to send');
  assert.equal(deliveryStateWords('DELIVERING'), 'Sending');
  assert.equal(deliveryStateWords('RETRY_PENDING'), 'Not received; LexaVault tries again');
  assert.equal(deliveryStateWords('UNCONFIRMED'), 'Maybe received; IT is checking');
  assert.equal(deliveryStateWords('RECONCILED'), 'Closed by IT');
  assert.equal(deliveryStateWords('ATTENTION_REQUIRED'), 'Needs IT');
  assert.equal(deliveryStateWords('SOMETHING_NEW'), 'Needs IT');
});

test('task 0115: after its files are deleted a case says exported or not, and why', async () => {
  const { filesDeletedLine } = await import('./caseRules.ts');
  assert.equal(filesDeletedLine(undefined), null);
  assert.equal(filesDeletedLine({ filesDeleted: null }), null, 'files kept: nothing to say');
  assert.deepEqual(filesDeletedLine({ filesDeleted: 'DELIVERED', filesDeletedReason: 'KEEP_PERIOD_ENDED' }),
    { status: 'Exported, files deleted', reason: 'The keep period after export ended.' });
  assert.deepEqual(filesDeletedLine({ filesDeleted: 'NOT_DELIVERED', filesDeletedReason: 'NOT_DELIVERED_IN_TIME' }),
    { status: 'Not exported, files deleted', reason: 'It was not exported; it was closed without delivery and its files were deleted.' }); // task 0141
  assert.equal(filesDeletedLine({ filesDeleted: 'NOT_DELIVERED', filesDeletedReason: 'REJECTED' })?.reason, 'A person rejected it; nothing was exported.');
  assert.match(filesDeletedLine({ filesDeleted: 'NOT_DELIVERED', filesDeletedReason: 'SOMETHING_NEW' })?.reason ?? '', /deleted/, 'an unknown reason still says something plain');
});

test('a closed case says its keep setting, counted from the close (task 0154)', () => {
  assert.equal(closedDeletionNote(24), '(1 day after the case was closed)');
  assert.equal(closedDeletionNote(120), '(5 days after the case was closed)');
  assert.equal(closedDeletionNote(168), '(7 days after the case was closed)');
  assert.equal(closedDeletionNote(36), '(36 hours after the case was closed)');
  assert.equal(closedDeletionNote(undefined), '(after the case was closed)');
  assert.doesNotMatch(closedDeletionNote(24), /without delivery|Delivered/, 'the real status stays elsewhere; no "delivered" here');
});

test('task 0151: a stopped case says IT has been told, with the incident reference; no line without one', () => {
  assert.equal(itToldLine('FAILED', 'R-01JABCDEF'), 'IT has been told (reference R-01JABCDEF).');
  assert.equal(itToldLine('FAILED', ''), null);
  assert.equal(itToldLine('FAILED', undefined), null);
  assert.equal(itToldLine('PENDING_REVIEW', 'R-01JABCDEF'), null, 'only a stopped case');
});

test('task 0151: Continue manually shows for a case stopped in FIND when the server says eligible, never without its answer', () => {
  // The answer for D21's case: stopped in FIND (DATABASE_WRITE_REFUSED), its file fine.
  const findStop = { eligible: true, reason: '', itReference: 'R-01JD21' };
  assert.equal(manualActionShown('manual-fallback', findStop), true);
  assert.equal(itToldLine('FAILED', findStop.itReference), 'IT has been told (reference R-01JD21).');
  assert.equal(manualActionShown('manual-fallback', { eligible: false }), false);
  assert.equal(manualActionShown('manual-fallback', undefined), false, 'not before the answer');
  assert.equal(manualActionShown('reprocess', undefined), true, 'other actions are not affected');
});

test('task 0312: a split also sent to the document store says where it stands there; others say nothing', () => {
  assert.equal(documentStoreWords('IN_STORE', 'file-7'), 'also in the document store (file-7)');
  assert.equal(documentStoreWords('IN_STORE', null), 'also in the document store');
  assert.equal(documentStoreWords('ON_ITS_WAY'), 'on its way to the document store');
  assert.equal(documentStoreWords(null), null);
  assert.equal(documentStoreWords(undefined), null);
});
