import { test, expect, type Page, type Route } from '@playwright/test';
import { capabilitiesFor } from './policyCapabilities';

/**
 * UI task U008: Admin › Integrations and the connection editor (UI spec findings 16, 24, 25), for the IT Administrator:
 * plain view names, one tag and one status line per connection, codes under Technical details, the watched folder
 * once, barcode rules as sentences, failed files by the case's main ID, and the three-step editor.
 *
 * Same harness as adminBusiness.spec.ts: the real app on the Vite dev server (OIDC mode), identity provider and API mocked.
 */

const ISSUER = 'http://idp.test/realms/signin-race';
const ENTITY = { tenantId: 'c8c8c8c8-0000-4000-8000-00000000000d', name: 'IT Entity', slug: 'it-entity' };
const CAPS = capabilitiesFor('TENANT_IT_ADMIN');
const PACKAGE_ID = '6f1c2d3e-0000-4000-8000-000000000001';

const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*', 'Access-Control-Allow-Methods': 'GET,POST,OPTIONS' };
const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url');
const fakeJwt = () => `${encode({ alg: 'none', typ: 'JWT' })}.${encode({ sub: 'it-user', exp: Math.floor(Date.now() / 1000) + 3600 })}.signature`;
const minsAgo = (m: number) => new Date(Date.now() - m * 60000).toISOString();

async function mockIdentityProvider(page: Page) {
  await page.route(`${ISSUER}/**`, async (route: Route) => {
    const request = route.request();
    const url = new URL(request.url());
    if (request.method() === 'OPTIONS') return route.fulfill({ status: 204, headers: cors });
    if (url.pathname.endsWith('/.well-known/openid-configuration')) {
      return route.fulfill({ status: 200, headers: cors, contentType: 'application/json', body: JSON.stringify({
        issuer: ISSUER, authorization_endpoint: `${ISSUER}/protocol/openid-connect/auth`,
        token_endpoint: `${ISSUER}/protocol/openid-connect/token`, end_session_endpoint: `${ISSUER}/protocol/openid-connect/logout`,
      }) });
    }
    if (url.pathname.endsWith('/protocol/openid-connect/auth')) {
      const back = new URL(url.searchParams.get('redirect_uri') || '/');
      back.searchParams.set('code', 'it-code');
      back.searchParams.set('state', url.searchParams.get('state') || '');
      return route.fulfill({ status: 302, headers: { Location: back.toString() } });
    }
    if (url.pathname.endsWith('/protocol/openid-connect/token')) {
      return route.fulfill({ status: 200, headers: cors, contentType: 'application/json', body: JSON.stringify({
        access_token: fakeJwt(), id_token: fakeJwt(), refresh_token: 'it-refresh', token_type: 'Bearer', expires_in: 3600,
      }) });
    }
    return route.fulfill({ status: 404, headers: cors });
  });
}

const connection = (over: Record<string, unknown>) => ({
  connectionId: 'c-x', name: 'X', description: null, purpose: 'INGESTION_SOURCE', direction: 'INBOUND', providerType: 'PUSH_API', authenticationType: 'NONE',
  clientPrincipal: null, endpoint: null, fileShareRoot: null, secretConfigured: false, timeoutSeconds: 30, retryMaxAttempts: 5, incompleteWindowHours: 24,
  maxDocumentsPerIntake: 50, maxPdfSizeBytes: 50 * 1048576, maxPdfPages: 500, pollingScheduleType: null, pollingIntervalMinutes: null, pollingLocalTime: null,
  pollingTimeZone: null, pollingBatchLimit: null, acknowledgementMode: 'NONE', enabled: true, configurationVersion: 3, healthStatus: 'HEALTHY',
  lastSuccessAt: null, lastFailureAt: null, lastFailureCategory: null, createdAt: minsAgo(9000), updatedAt: minsAgo(9000), ...over,
});

const CONNECTIONS = [
  connection({ connectionId: 'c-los', name: 'Loan origination system', clientPrincipal: 'los-service', lastSuccessAt: minsAgo(14) }),
  connection({ connectionId: 'c-poll', name: 'Servicing outbox', direction: 'OUTBOUND', providerType: 'HTTP_API', authenticationType: 'API_KEY', secretConfigured: true,
    endpoint: 'https://servicing.northwind.example/api/outbox', pollingScheduleType: 'INTERVAL', pollingIntervalMinutes: 15, pollingBatchLimit: 100,
    acknowledgementMode: 'SOURCE_PICKUP_ACK', healthStatus: 'DEGRADED', lastSuccessAt: minsAgo(60), lastFailureAt: minsAgo(5), lastFailureCategory: 'POLL_SOURCE_UNAVAILABLE' }),
  connection({ connectionId: 'c-folder', name: 'Watched folder', providerType: 'WATCHED_FOLDER' }),
  connection({ connectionId: 'c-store', name: 'Document store', purpose: 'DOCUMENT_STORE_DELIVERY', direction: 'OUTBOUND', providerType: 'HTTP_API', authenticationType: 'OAUTH2_CLIENT_CREDENTIALS',
    secretConfigured: true, endpoint: 'https://store.northwind.example/api', acknowledgementMode: 'SUBMISSION_ACK', lastSuccessAt: minsAgo(30) }),
  connection({ connectionId: 'c-title', name: 'Title team folder', purpose: 'DERIVED_DOCUMENT_DELIVERY', direction: 'OUTBOUND', providerType: 'FILE_SHARE',
    fileShareRoot: '\\\\files01\\title\\inbound', acknowledgementMode: 'DURABLE_FILE_WRITE', enabled: false, healthStatus: 'DISABLED' }),
];

// Task 0293: made-up field names and paths.
const TRIGGER_FIELDS = [{ key: 'contract_number', label: 'Contract number', sensitive: false }, { key: 'member_ssn', label: 'Member SSN', sensitive: true }];
const TRIGGER_VERSIONS = [{ version: 1, format: 'XML', pattern: '*.xml', fields: { contract_number: '/Package/Number' }, filesPath: null, fileNamePath: null,
  documentIdPath: null, replacesPath: null, priorityPath: '/Package/Handling', priorityWords: { RUSH: 'URGENT' }, levelPath: null, levelWords: {},
  entityCheckPath: null, entityCheckValue: null, restoredFrom: null, createdAt: minsAgo(60) }];

// Task 0304: made-up columns of a made-up CSV.
const TRIGGER_DISCOVERY = {
  format: 'DELIMITED', layout: { delimiter: ';', header: true, rows: 'PER_DOCUMENT', listSeparator: ';' }, rows: 2, filesPath: 'File', fileNamePath: null,
  fields: [
    { name: 'Contract No.', path: 'Contract No.', repeated: true, sample: null, shape: '10 digits', group: null },
    { name: 'SSN', path: 'SSN', repeated: true, sample: null, shape: '9 digits', group: null },
    { name: 'Handling', path: 'Handling', repeated: true, sample: 'RUSH', shape: 'text, 4 characters', group: null },
    { name: 'File', path: 'File', repeated: true, sample: 'a.pdf', shape: 'text, 5 characters', group: null },
  ],
};

const OVERVIEW = {
  generatedAt: minsAgo(0), providers: [],
  watchedFolder: {
    enabled: true, schedulingEnabled: true, scanIntervalMs: 30000, rootPath: 'C:\\LexaVault\\inbound', triggerFileName: 'READY', incompleteVisibilityMinutes: 60,
    acceptedBehavior: 'MOVE', rejectedBehavior: 'MOVE', processingDirectory: 'C:\\LexaVault\\processing', coordinationEnabled: false,
    lastScanAt: minsAgo(1), lastScanOutcome: 'SUCCESS', lastScanResult: { discovered: 3, waitingForTrigger: 1, accepted: 2, rejected: 0, duplicates: 0 },
  },
  resilience: { maxAttempts: 3, initialBackoffMs: 1000, packageProcessingMaxAttempts: 3, aiSecondaryEnabled: false, aiSecondaryProvider: 'none', aiSecondaryModel: 'none' },
};

const ATTENTION = [{
  derivedDeliveryId: 'dd-1', packageId: PACKAGE_ID, primaryIdentifierLabel: 'Loan number', primaryIdentifierValue: 'LN204812', sourceDocumentId: 'doc-1', exportCycle: 1,
  destinationLabel: 'Title pages', markerType: 'BARCODE', markerValue: 'TITLE-001', pageNumbers: [3, 4], fileName: 'title-pages.pdf', status: 'ATTENTION_REQUIRED',
  attemptCount: 5, failureCategory: 'DELIVERY_IO', retryable: true,
}];

type Call = { method: string; path: string; search: string; body: Record<string, unknown> };

/** Task 0308: the sources a test marks Migration (every other source is Live). */
let migrationSources: string[] = [];
const WORK_LIST = {
  id: 'wl-1', name: 'march.csv', state: 'RUNNING', atATime: 2, windowStart: '20:00', windowEnd: '06:00', slowSeconds: 10, fetchAgainEvenIfMigrated: false,
  createdAt: minsAgo(30), updatedAt: minsAgo(1),
  counts: { rows: 10, waiting: 3, fetching: 1, fetched: 4, notFound: 1, skipped: 0, refused: 1, failed: 0, duplicates: 0, left: 4 },
};

const pageErrors: string[] = [];
test.beforeEach(() => { migrationSources = []; });
test.beforeEach(({ page }) => { pageErrors.length = 0; page.on('pageerror', (e) => pageErrors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') pageErrors.push(m.text()); }); });
// The Cases screen loads first and gets an empty mock answer; only errors from the Admin screens count here.
test.afterEach(() => { expect(pageErrors.filter((e) => !/Failed to load resource|GET \/packages returned/.test(e))).toEqual([]); });

async function openIntegrations(page: Page, calls: Call[], connections: readonly unknown[] = CONNECTIONS, folderSettings: unknown = { folderKey: 'installed', sensitivityLevel: 'STANDARD' }, attention: readonly unknown[] = ATTENTION) {
  await mockIdentityProvider(page);
  await page.route('**/api/v1/**', async (route: Route) => {
    const request = route.request();
    const url = new URL(request.url());
    const json = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    if (request.method() !== 'GET') calls.push({ method: request.method(), path: url.pathname, search: url.search, body: JSON.parse(request.postData() || '{}') });
    if (url.pathname === '/api/v1/me/tenants') return json([{ ...ENTITY, roles: ['TENANT_IT_ADMIN'] }]);
    if (url.pathname === '/api/v1/me') {
      return json({ username: 'it.user@example.test', roles: ['TENANT_IT_ADMIN'], tenantName: ENTITY.name, tenantSlug: ENTITY.slug, authenticationMode: 'OIDC', capabilities: CAPS });
    }
    if (url.pathname === '/api/v1/integrations' && request.method() === 'GET') return json(connections);
    // R27-C2: where the entity's delivered cases go now; a main destination retired.
    if (url.pathname.endsWith('/retire') && request.method() === 'POST') {
      const id = url.pathname.split('/').at(-2);
      return json({ ...(connections as { connectionId: string }[]).find((c) => c.connectionId === id), enabled: false, retiredAt: minsAgo(0) });
    }
    if (url.pathname === '/api/v1/integrations/main-destination') return json({ kind: 'ENTITY_STORE', connectionId: 'c-store' });
    if (url.pathname === '/api/v1/integrations' && request.method() === 'POST') return json({ ...connection({ connectionId: 'c-new' }), ...calls.at(-1)!.body });
    if (url.pathname === '/api/v1/platform-admin/overview') return json(OVERVIEW);
    // Task 0021: the watched folder's level (Standard until Tenant IT changes it).
    if (url.pathname === '/api/v1/platform-admin/watched-folder/settings') {
      return json(request.method() === 'PUT' ? { folderKey: 'installed', sensitivityLevel: (calls.at(-1)!.body as { sensitivityLevel: string }).sensitivityLevel } : folderSettings);
    }
    // Task 0293: an entity folder's trigger file mapping (one saved version, then what is saved).
    if (url.pathname === '/api/v1/platform-admin/watched-folders') return json([]);
    if (url.pathname === '/api/v1/platform-admin/watched-folders/c-own/settings') return json({ folderKey: 'connection:c-own', sensitivityLevel: 'STANDARD' });
    if (url.pathname === '/api/v1/platform-admin/watched-folders/c-own/trigger-mapping/fields') return json(TRIGGER_FIELDS);
    if (url.pathname === '/api/v1/platform-admin/watched-folders/c-own/trigger-mapping/versions') return json(TRIGGER_VERSIONS);
    if (url.pathname === '/api/v1/platform-admin/watched-folders/c-own/trigger-mapping') {
      return json(request.method() === 'PUT' ? { ...(calls.at(-1)!.body as object), version: 2, createdAt: minsAgo(0) } : TRIGGER_VERSIONS[0]);
    }
    // Task 0304: what "Start from an example" found in a made-up CSV (a sensitive-looking value as its shape only).
    if (url.pathname === '/api/v1/platform-admin/watched-folders/c-own/trigger-mapping/discover') return json(TRIGGER_DISCOVERY);
    if (url.pathname === '/api/v1/platform-admin/watched-folders/c-own/trigger-mapping/test') {
      // Task 0304: names in a drop sent: the made-up answer is "waits for the completion marker".
      const sentNames = (request.postDataJSON() as { dropNames?: string[] } | null)?.dropNames;
      return json({ refusalCode: null, refusedAt: null, priority: 'URGENT', level: null, files: ['a.pdf'], notFound: [],
        fields: [{ key: 'contract_number', found: true, value: '4471200981', masked: false }, { key: 'member_ssn', found: true, value: null, masked: true }],
        drop: sentNames ? { waiting: 'marker', settleSeconds: 0 } : null });
    }
    if (url.pathname === '/api/v1/derived-deliveries/attention') return json(attention);
    if (url.pathname === '/api/v1/derived-deliveries/dd-1/technical-retry') return json({ ...ATTENTION[0], status: 'DELIVERED' });
    // Task 0307 (R12): every source is Live until an admin sets it.
    if (url.pathname === '/api/v1/integrations/intake-types') {
      if (request.method() === 'PUT') {
        const b = calls.at(-1)!.body as { sourceKey: string; intakeType: string };
        return json({ sourceKey: b.sourceKey, name: 'Watched folder', kind: 'WATCHED_FOLDER', intakeType: b.intakeType });
      }
      return json([{ sourceKey: 'folder:installed', name: 'Installed folder', kind: 'WATCHED_FOLDER', intakeType: 'LIVE' },
        ...connections.map((c) => ({ sourceKey: (c as { connectionId: string }).connectionId, name: 'x', kind: 'PUSH_API', intakeType: migrationSources.includes((c as { connectionId: string }).connectionId) ? 'MIGRATION' : 'LIVE' }))]);
    }
    if (url.pathname === '/api/v1/business-admin/routing-rules' && request.method() !== 'GET') return json({ ruleId: 'r-new', ...calls.at(-1)!.body as object });
    if (url.pathname === '/api/v1/business-admin/routing-rules') {
      return json([{ ruleId: 'r1', destinationLabel: 'Title pages', markerType: 'BARCODE', markerValue: 'TITLE-001', scanRegion: 'TOP_RIGHT', destinationConnectionId: 'c-title', enabled: true }]);
    }
    if (url.pathname === '/api/v1/business-admin/routing-rules/destinations') return json([{ connectionId: 'c-title', name: 'Title team folder', providerType: 'FILE_SHARE', enabled: false, healthStatus: 'DISABLED' }]);
    // Task 0308: a migration source's work lists (one running), what a list file holds, a check and an upload.
    if (url.pathname === '/api/v1/integrations/c-poll/work-lists' && request.method() === 'GET') return json([WORK_LIST]);
    if (url.pathname === '/api/v1/integrations/c-poll/work-lists/discover') {
      return json({ format: 'DELIMITED', layout: { delimiter: ',', header: true, rows: 'PER_DOCUMENT', listSeparator: ';' }, rows: 3, filesPath: null, fileNamePath: null,
        fields: [{ name: 'Contract', path: 'Contract', repeated: true, sample: null, shape: '10 digits', group: null },
          { name: 'Entity', path: 'Entity', repeated: true, sample: 'northwind', shape: 'text, 9 characters', group: null }] });
    }
    if (url.pathname === '/api/v1/integrations/c-poll/work-lists/check' || url.pathname === '/api/v1/integrations/c-poll/work-lists') {
      return json({ listId: url.pathname.endsWith('/check') ? null : 'wl-2', rows: 3, toFetch: 2, otherEntity: 1, noContractNumber: 0, duplicates: 0,
        preview: [{ row: 1, contractNumber: '4471200981', entityId: 'northwind' }, { row: 2, contractNumber: '4471200982', entityId: 'other' }] }, url.pathname.endsWith('/check') ? 200 : 201);
    }
    if (url.pathname === '/api/v1/integrations/c-poll/work-lists/wl-1/pause') return json({ ...WORK_LIST, state: 'PAUSED' });
    if (url.pathname === '/api/v1/integrations/c-poll/polling') return json({ connectionId: 'c-poll', name: 'Servicing outbox', enabled: true, healthStatus: 'DEGRADED', nextScheduledAt: minsAgo(-10), recentRuns: [] });
    if (url.pathname === '/api/v1/integrations/destination-profiles') {
      return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify([{ file: 'archive.json', name: 'records-archive-v1', version: '1.0.0', description: 'A made-up archive', signInTypes: ['OAUTH2_CLIENT_CREDENTIALS'],
      fields: ['caseNumber*'], takesFields: true, otherFields: true, carriesLevel: true, carriesCaseLevel: false, notes: ['Register one client for LexaVault.'], problems: [] },
      { file: 'damaged.json', name: null, version: null, description: null, signInTypes: [], fields: [], takesFields: false, otherFields: false, carriesLevel: false, carriesCaseLevel: false, notes: [], problems: ['INT_PROFILE_SCHEMA /steps'] }]) });
    }
    if (url.pathname === '/api/v1/integrations/test-draft') {
      const draft = calls.at(-1)!.body as { endpoint?: string };
      return json(draft.endpoint?.includes('169.254.169.254') ? { works: false, reasonCode: 'ADDRESS_NOT_ALLOWED' } : { works: true, reasonCode: null });
    }
    if (url.pathname === '/api/v1/integrations/c-store/document-store/test-connection') return json({ connectionId: 'c-store', healthStatus: 'HEALTHY', secretConfigured: true, configurationVersion: 3 });
    if (url.pathname.startsWith('/api/v1/branding')) return json({});
    return json({});
  });
  await page.goto('/');
  await page.getByRole('button', { name: /sign in/i }).first().click();
  await page.getByRole('navigation', { name: 'Workspace' }).getByRole('link', { name: 'Admin' }).click();
  await page.getByRole('navigation', { name: 'Administration areas' }).getByRole('link', { name: /Integrations/ }).click();
  await expect(page.getByRole('region', { name: 'Receiving documents' })).toBeVisible();
}

/** The card's text without Technical details and hidden options, where codes are allowed. */
const mainText = (card: ReturnType<Page['getByRole']>) =>
  card.evaluate((el) => { const c = el.cloneNode(true) as HTMLElement; c.querySelectorAll('details, option').forEach((d) => d.remove()); return c.innerText; });

test('Receiving: plain view names, one tag and one status line each, the watched folder once', async ({ page }) => {
  await openIntegrations(page, []);
  const groups = page.getByRole('group', { name: 'Connection groups' });
  for (const [name, n] of [['Receiving', 3], ['Sending to the main destination', 1], ['Sending by barcode', 1], ['All', 5]] as const) {
    await expect(groups.getByRole('button', { name: `${name} ${n}`, exact: true })).toBeVisible();
  }
  const card = page.getByRole('region', { name: 'Receiving documents' });
  await expect(card.getByText('Systems, folders and scanners that bring documents into LexaVault.')).toBeVisible();
  const los = card.getByRole('listitem').filter({ hasText: 'Loan origination system' });
  await expect(los.locator('.cf-ad-tag')).toHaveText('Sends to LexaVault');
  await expect(los.locator('.cf-ad-conn-status')).toHaveText('Working · last worked 14 min ago');
  const poll = card.getByRole('listitem').filter({ hasText: 'Servicing outbox' });
  await expect(poll.locator('.cf-ad-tag')).toHaveText('LexaVault collects every 15 min');
  await expect(poll.locator('.cf-ad-conn-status')).toHaveText("Having problems · last collected 1 h ago · last try failed: Source system can't be reached · LV-INT-040");
  await expect(poll.locator('.cf-ad-conn-endpoint')).toHaveText('https://servicing.northwind.example/api/outbox');
  await expect(poll.locator('.cf-ad-conn-endpoint')).toHaveCSS('font-family', /mono/i);
  for (const b of ['Collect now', 'Switch off', 'Edit']) await expect(poll.getByRole('button', { name: b })).toBeVisible();

  // The watched folder once, as a Receiving connection with Check now and the folder's own status.
  await expect(page.getByRole('listitem').filter({ hasText: 'Watched folder' })).toHaveCount(1);
  await expect(page.getByText(/Watched-folder intake operations/)).toHaveCount(0);
  const folder = card.getByRole('listitem').filter({ hasText: 'Watched folder' });
  await expect(folder.locator('.cf-ad-tag')).toHaveText('Folder');
  await expect(folder.locator('.cf-ad-conn-status')).toHaveText('Working · checked 1 min ago · 2 accepted, 1 waiting for its READY file');
  await expect(folder.locator('.cf-ad-conn-endpoint')).toHaveText('C:\\LexaVault\\inbound');
  await expect(folder.getByRole('button', { name: 'Check now' })).toBeEnabled();

  // Codes only under Technical details, closed by default.
  const outside = await mainText(card);
  for (const code of [/API_KEY/, /POLL_SOURCE_UNAVAILABLE/, /HTTP_API|PUSH_API/, /\bv3\b/, /DEGRADED|HEALTHY/, /Intake sources|Master delivery|Derived/]) expect(outside).not.toMatch(code);
  const details = poll.locator('details');
  await expect(details).not.toHaveAttribute('open', '');
  await details.locator('summary').click();
  await expect(details).toContainText('API key · key stored');
  await expect(details).toContainText('POLL_SOURCE_UNAVAILABLE');
});

test('U019: the installed watched folder (no folder connection) has Check now only, and says why', async ({ page }) => {
  await openIntegrations(page, [], CONNECTIONS.filter((c) => c.connectionId !== 'c-folder'));
  const card = page.getByRole('region', { name: 'Receiving documents' });
  const folder = card.getByRole('listitem').filter({ hasText: 'Watched folder' });
  await expect(folder).toHaveCount(1);
  await expect(folder.getByRole('button', { name: 'Check now' })).toBeEnabled();
  await expect(folder.locator('.cf-ad-conn-note')).toHaveText('Set up by the install configuration');
  for (const b of ['Switch off', 'Switch on', 'Edit']) await expect(folder.getByRole('button', { name: b })).toHaveCount(0);
  // A connection row keeps its own actions.
  const los = card.getByRole('listitem').filter({ hasText: 'Loan origination system' });
  for (const b of ['Switch off', 'Edit']) await expect(los.getByRole('button', { name: b })).toBeVisible();
});

test('0021: Tenant IT sets the level every file from the watched folder gets (default Standard)', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls, CONNECTIONS.filter((c) => c.connectionId !== 'c-folder'));
  const folder = page.getByRole('region', { name: 'Receiving documents' }).getByRole('listitem').filter({ hasText: 'Watched folder' });
  const choice = folder.getByLabel('Sensitivity of files from this folder');
  await expect(choice).toHaveValue('STANDARD');
  await expect(folder).toContainText('Every file picked up from this folder gets this level.');
  await expect(folder.getByRole('button', { name: 'Save' })).toHaveCount(0);
  await choice.selectOption({ label: 'Highly Confidential' });
  await folder.getByRole('button', { name: 'Save' }).click();
  await expect.poll(() => calls.find((c) => c.method === 'PUT' && c.path === '/api/v1/platform-admin/watched-folder/settings')?.body)
    .toEqual({ sensitivityLevel: 'HIGHLY_CONFIDENTIAL' });
  await expect(page.getByText('Files from this folder will be Highly Confidential.')).toBeVisible();
  await expect(folder.getByRole('button', { name: 'Save' })).toHaveCount(0);
  // Task 0079: marked as a migration with the usual times; the times can be changed; ending it asks first.
  let bulk: object[] = [];
  await page.route('**/api/v1/bulk-sources**', async (route) => {
    const r = route.request();
    if (r.method() === 'PUT') bulk = [{ source: 'folder:installed', from: '19:00', to: '06:00', weekends: true, open: false, done: 12400, waiting: 27600, failed: 0, perOpenHour: 120, expectedFinish: null, ...JSON.parse(r.postData() || '{}') }];
    if (r.method() === 'DELETE') bulk = [];
    if (r.method() !== 'GET') calls.push({ method: r.method(), path: new URL(r.url()).pathname, body: JSON.parse(r.postData() || '{}') });
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ sources: bulk }) });
  });
  await page.reload();
  await expect(folder.getByRole('switch', { name: /Migration \(Bulk\)/ })).not.toBeChecked();
  await folder.getByRole('switch', { name: /Migration \(Bulk\)/ }).click({ force: true });
  await expect(folder.getByTestId('bulk-progress')).toHaveText('12,400 of 40,000 done · about 120 an hour while open');
  await expect(page.getByText('This source is a migration now. Cases it sends from now on are Bulk.')).toBeVisible();
  await expect(folder.getByLabel('Weeknights from')).toHaveValue('19:00');
  await folder.getByLabel('Weeknights from').fill('21:30');
  await folder.getByRole('button', { name: 'Save times' }).click();
  await expect.poll(() => calls.filter((c) => c.method === 'PUT' && c.path.includes('/bulk-sources/')).map((c) => c.body)).toEqual([{}, { from: '21:30', to: '06:00', weekends: true }]);
  // Task 0129: the mock sees the request before the screen has its answer. Wait for the saved result on screen (the answer
  // closes any open dialog), or the "End migration" dialog opened next is closed again by the late answer and its click
  // waits until the test times out.
  await expect(page.getByText('The migration times are saved.')).toBeVisible();
  await expect(folder.getByRole('button', { name: 'Save times' })).toHaveCount(0);
  await folder.getByRole('switch', { name: /Migration \(Bulk\)/ }).click({ force: true });
  await expect(page.getByRole('button', { name: 'End migration' })).toBeEnabled();
  await page.getByRole('button', { name: 'End migration' }).click();
  await expect.poll(() => calls.some((c) => c.method === 'DELETE' && c.path.includes('/bulk-sources/'))).toBe(true);
  await expect(folder.getByTestId('bulk-progress')).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'End migration' })).toHaveCount(0);

  // Task 0073: every receiving source has a default priority.
  await folder.getByLabel('Priority of cases from this source').selectOption({ label: 'Low' });
  await expect.poll(() => calls.find((c) => c.method === 'PUT' && c.path.includes('/source-priorities/'))?.body).toEqual({ priority: 'LOW' });
  // The other connections get no level choice: it belongs to the folder only.
  const los = page.getByRole('region', { name: 'Receiving documents' }).getByRole('listitem').filter({ hasText: 'Loan origination system' });
  await expect(los.getByLabel('Sensitivity of files from this folder')).toHaveCount(0);
});

test('0021: the folder shown on its connection has the level choice too', async ({ page }) => {
  await openIntegrations(page, []);
  const folderConnection = page.getByRole('region', { name: 'Receiving documents' }).getByTestId('folder-sensitivity');
  await expect(folderConnection).toHaveCount(1);
  await expect(folderConnection.getByLabel('Sensitivity of files from this folder')).toHaveValue('STANDARD');
});

// Task 0023 (A4): Standard by default whether or not anything is saved. No setting row saved (no level, null, empty)
// or an unknown value: the choice shows Standard and nothing looks unsaved.
for (const [what, settings] of [
  ['no level in the answer', { folderKey: 'installed' }],
  ['a null level', { folderKey: 'installed', sensitivityLevel: null }],
  ['an empty level', { folderKey: 'installed', sensitivityLevel: '' }],
  ['an unknown level', { folderKey: 'installed', sensitivityLevel: 'TOP_SECRET' }],
] as const) {
  test(`0023 A4: the watched folder with ${what} shows Standard preselected, with no Save`, async ({ page }) => {
    await openIntegrations(page, [], CONNECTIONS.filter((c) => c.connectionId !== 'c-folder'), settings);
    const folder = page.getByRole('region', { name: 'Receiving documents' }).getByRole('listitem').filter({ hasText: 'Watched folder' });
    const choice = folder.getByLabel('Sensitivity of files from this folder');
    await expect(choice).toHaveValue('STANDARD');
    await expect(choice.locator('option:checked')).toHaveText('Standard');
    await expect(folder.getByRole('button', { name: 'Save' })).toHaveCount(0);
  });
}

test('Sending by barcode: rules as a sentence, failed files by loan number, Retry', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls);
  await page.getByRole('group', { name: 'Connection groups' }).getByRole('button', { name: /^Sending by barcode/ }).click();
  const card = page.getByRole('region', { name: 'Sending by barcode' });
  const title = card.getByRole('listitem').filter({ hasText: 'Title team folder' }).first();
  await expect(title.locator('.cf-ad-tag')).toHaveText('File share');
  await expect(title.locator('.cf-ad-conn-status')).toHaveText('Switched off');
  await expect(title.getByRole('button', { name: 'Switch on' })).toBeVisible();
  await expect(card.getByRole('region', { name: 'Rules' })).toContainText('Title pages: barcode “TITLE-001”, top right of the page → Title team folder · destination switched off');
  const failed = card.getByRole('region', { name: "Files that couldn't be sent" });
  await expect(failed).toContainText("1 file couldn't be sent");
  await expect(failed.locator('.cf-ad-conn-status')).toHaveText("LN204812 · pages 3–4 → Title pages · Destination can't be reached · LV-DLV-001 · tried 5 times");
  expect(await mainText(failed)).not.toContain(PACKAGE_ID);
  // Task 0023 B4: Technical details give the document id, never a file name (even if an older server still sends one).
  await failed.locator('summary', { hasText: 'Technical details' }).click();
  await expect(failed.locator('dl')).toContainText('Documentdoc-1');
  await expect(failed).not.toContainText('title-pages.pdf');
  await expect(failed.locator('dt', { hasText: /^File$/ })).toHaveCount(0);
  await expect(card.getByRole('button', { name: 'Technical retry' })).toHaveCount(0);
  await failed.getByRole('button', { name: 'Retry' }).click();
  await expect.poll(() => calls.some((c) => c.path === '/api/v1/derived-deliveries/dd-1/technical-retry')).toBe(true);
});

// Task 0310 (R14): a routed document that may have arrived is never sent again: no Retry, IT checks the destination
// (by the routed document id) and closes it.
test('0310: a routed document that may have arrived has no Retry; IT closes it as received or sent by hand', async ({ page }) => {
  const calls: Call[] = [];
  const maybe = { ...ATTENTION[0], derivedDeliveryId: 'dd-9', status: 'UNCONFIRMED', failureCategory: 'DELIVERY_IO', lvCode: 'LV-DLV-017',
    attemptCount: 1, retryable: false, sourceDerivedDocumentId: 'derived-7f3a' };
  await openIntegrations(page, calls, CONNECTIONS, undefined, [maybe]);
  await page.route('**/api/v1/derived-deliveries/dd-9/reconcile', (route) => {
    calls.push({ method: 'POST', path: new URL(route.request().url()).pathname, search: '', body: JSON.parse(route.request().postData() || '{}') });
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ ...maybe, status: 'RECONCILED' }) });
  });
  await page.getByRole('group', { name: 'Connection groups' }).getByRole('button', { name: /^Sending by barcode/ }).click();
  const failed = page.getByRole('region', { name: 'Sending by barcode' }).getByRole('region', { name: "Files that couldn't be sent" });
  await expect(failed.locator('.cf-ad-conn-status')).toHaveText('LN204812 · pages 3–4 → Title pages · Maybe received: check the destination, then close it · tried 1 time');
  await expect(failed.getByRole('button', { name: 'Retry' })).toHaveCount(0);
  await failed.locator('summary', { hasText: 'Technical details' }).click();
  await expect(failed.locator('dl')).toContainText('Routed document idderived-7f3a');
  await failed.getByRole('button', { name: 'The destination has it' }).click();
  await expect.poll(() => calls.find((c) => c.path === '/api/v1/derived-deliveries/dd-9/reconcile')?.body).toEqual({ how: 'DESTINATION_HAS_IT' });
  expect(calls.some((c) => c.path.endsWith('/technical-retry'))).toBe(false);
});

test('0307: a source is Live or Migration (Live until set), and a rule says which cases it applies to (Live only by default)', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls, CONNECTIONS.filter((c) => c.connectionId !== 'c-folder'));
  const folder = page.getByRole('region', { name: 'Receiving documents' }).getByRole('listitem').filter({ hasText: 'Watched folder' });
  const type = folder.getByTestId('source-intake-type').getByLabel('What this source brings');
  await expect(type).toHaveValue('LIVE');
  await type.selectOption({ label: 'Migration' });
  await expect.poll(() => calls.find((c) => c.method === 'PUT' && c.path === '/api/v1/integrations/intake-types')?.body)
    .toEqual({ sourceKey: 'folder:installed', intakeType: 'MIGRATION' });
  await expect(page.getByText('New cases from the watched folder are migration cases.')).toBeVisible();
  await expect(type).toHaveValue('MIGRATION');

  await page.getByRole('group', { name: 'Connection groups' }).getByRole('button', { name: /^Sending by barcode/ }).click();
  const rules = page.getByRole('region', { name: 'Rules' });
  await expect(rules).toContainText('Title pages: barcode “TITLE-001”, top right of the page → Title team folder · destination switched off');
  await rules.getByRole('button', { name: 'Edit' }).click();
  const sheet = page.getByRole('dialog', { name: 'Edit rule' });
  await expect(sheet.getByLabel('Applies to')).toHaveValue('LIVE_ONLY');
  await sheet.getByLabel('Applies to').selectOption({ label: 'Migration cases only' });
  await expect(sheet).toContainText('A Live-only rule never sends them again.');
  await sheet.getByRole('button', { name: 'Save rule' }).click();
  await expect.poll(() => (calls.find((c) => c.method === 'PUT' && c.path === '/api/v1/business-admin/routing-rules/r1')?.body as { appliesTo?: string } | undefined)?.appliesTo)
    .toBe('MIGRATION_ONLY');
});

test('Add a connection: three steps, plain labels, Advanced closed, and what is saved', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls);
  await page.getByRole('button', { name: 'Add a connection' }).click();
  const sheet = page.getByRole('dialog');
  await expect(sheet).toContainText('Step 1 of 3');
  await expect(sheet.getByRole('radio', { name: /^Receive documents/ })).toBeChecked();
  await expect(sheet.getByRole('radio', { name: /^Send documents/ })).toBeVisible();
  await expect(sheet.getByText('To the main destination (a document store or a folder), or pages by barcode to another place.')).toBeVisible();
  await sheet.getByRole('button', { name: 'Next', exact: true }).click();

  await expect(sheet).toContainText('Step 2 of 3');
  await sheet.getByLabel('Name').fill('Servicing outbox 2');
  await sheet.getByLabel('How documents arrive').selectOption({ label: 'LexaVault collects them on a schedule' });
  await sheet.getByLabel('Address').fill('https://servicing.northwind.example/api/outbox');
  await sheet.getByLabel('How LexaVault proves who it is').selectOption({ label: 'API key' });
  await expect(sheet.getByLabel('Where the key is stored')).toBeVisible();
  await expect(sheet.getByText('A reference to your secrets store. The key itself is never shown.')).toBeVisible();
  await sheet.getByLabel('Collect every: unit').selectOption('minutes');
  await sheet.getByLabel('Collect every', { exact: true }).fill('15');
  const advanced = sheet.locator('details').filter({ hasText: 'Advanced (usually leave as is)' });
  await expect(advanced).not.toHaveAttribute('open', '');
  await expect(sheet.getByLabel('Wait for an answer')).toBeHidden();
  for (const code of [/Purpose/, /Transfer method/, /Acknowledgement/, /client principal/i]) expect(await sheet.innerText()).not.toMatch(code);
  // Task 0326 (F4): a new connection is switched on when saved unless the admin unticks it.
  await expect(sheet.getByRole('switch', { name: 'Switch on when saved' })).toBeChecked();

  await sheet.getByRole('button', { name: 'Next: test and save' }).click();
  await expect(sheet).toContainText('Step 3 of 3');
  await expect(sheet.getByText('The test uses the settings above. Nothing is saved until you choose Save, and you can save without testing.')).toBeVisible();
  await sheet.getByRole('button', { name: 'Test connection' }).click();
  await expect(sheet.getByText('The connection works.')).toBeVisible();
  const draftTest = calls.find((c) => c.path === '/api/v1/integrations/test-draft');
  expect(draftTest?.search).toBe('');
  expect(draftTest?.body).toMatchObject({ endpoint: 'https://servicing.northwind.example/api/outbox', pollingIntervalMinutes: 15 });
  expect(calls.some((c) => c.method === 'POST' && c.path === '/api/v1/integrations')).toBe(false);
  await sheet.getByRole('button', { name: 'Save' }).click();
  await expect.poll(() => calls.find((c) => c.method === 'POST' && c.path === '/api/v1/integrations')?.body).toMatchObject({
    name: 'Servicing outbox 2', purpose: 'INGESTION_SOURCE', direction: 'OUTBOUND', providerType: 'HTTP_API', authenticationType: 'API_KEY',
    endpoint: 'https://servicing.northwind.example/api/outbox', pollingScheduleType: 'INTERVAL', pollingIntervalMinutes: 15, acknowledgementMode: 'SOURCE_PICKUP_ACK', enabled: true,
    // Task 0023 D3: a new connection's size limit is the backend's 50 MB, not 250 MB.
    maxPdfSizeBytes: 52428800,
  });
});

test('0309: a collecting source signs in with OAuth: its token address and client ID are asked and saved, nothing else', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls);
  await page.getByRole('button', { name: 'Add a connection' }).click();
  const sheet = page.getByRole('dialog');
  await sheet.getByRole('button', { name: 'Next', exact: true }).click();
  await sheet.getByLabel('Name').fill('Servicing outbox OAuth');
  await sheet.getByLabel('How documents arrive').selectOption({ label: 'LexaVault collects them on a schedule' });
  await sheet.getByLabel('Address').fill('https://servicing.northwind.example/api/outbox');
  await expect(sheet.getByLabel('Where the token comes from')).toBeHidden();
  await sheet.getByLabel('How LexaVault proves who it is').selectOption({ label: 'OAuth client credentials' });
  await sheet.getByLabel('Where the token comes from').fill('https://login.northwind.example/token');
  await sheet.getByLabel('Client ID').fill('lexavault');
  await sheet.getByLabel('Scope').fill('pickups.read');
  await expect(sheet.getByLabel('Destination’s profile')).toBeHidden();
  await sheet.getByRole('button', { name: 'Next: test and save' }).click();
  await sheet.getByRole('button', { name: 'Save' }).click();
  await expect.poll(() => calls.find((c) => c.method === 'POST' && c.path === '/api/v1/integrations')?.body).toMatchObject({
    purpose: 'INGESTION_SOURCE', providerType: 'HTTP_API', authenticationType: 'OAUTH2_CLIENT_CREDENTIALS',
    destination: { profileFile: null, tokenAddress: 'https://login.northwind.example/token', clientId: 'lexavault', scope: 'pickups.read',
      sendAllFields: false, fieldMapping: {}, sensitiveFields: [] },
  });
});

test('0310: a barcode web destination: ask before sending (off by default) and where to check whether a document arrived', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls);
  await page.getByRole('button', { name: 'Add a connection' }).click();
  const sheet = page.getByRole('dialog');
  await sheet.getByRole('radio', { name: /^Send documents/ }).check();
  await sheet.getByRole('button', { name: 'Next', exact: true }).click();
  await sheet.getByLabel('Name', { exact: true }).fill('Title pages web');
  await sheet.getByLabel('Where documents go').selectOption({ label: 'Pages by barcode, to a web address' });
  await sheet.getByLabel('Address').fill('https://titles.example.test/in');
  const checks = sheet.getByTestId('routed-checks');
  await expect(checks).toContainText('Never sent twice');
  await expect(checks.getByRole('switch', { name: /Ask before sending each document/ })).not.toBeChecked();
  await expect(checks.getByLabel('Answers that mean "it is there"')).toBeHidden();
  await checks.getByLabel('Where to ask whether a document arrived (optional)').fill('/documents/{sourceDerivedDocumentId}/{sourceDerivedDocumentId}');
  await sheet.getByRole('button', { name: 'Next: test and save' }).click();
  await sheet.getByRole('button', { name: 'Save' }).click();
  await expect(sheet.getByText(/names \{sourceDerivedDocumentId\} once/)).toBeVisible();
  expect(calls.some((c) => c.method === 'POST' && c.path === '/api/v1/integrations')).toBe(false);

  await checks.getByLabel('Where to ask whether a document arrived (optional)').fill('/documents/{sourceDerivedDocumentId}');
  await checks.getByLabel('Answers that mean "it is not there"').fill('404, 410');
  await checks.getByRole('switch', { name: /Ask before sending each document/ }).check();
  await sheet.getByRole('button', { name: 'Next: test and save' }).click();
  await sheet.getByRole('button', { name: 'Save' }).click();
  await expect.poll(() => calls.find((c) => c.method === 'POST' && c.path === '/api/v1/integrations')?.body).toMatchObject({
    purpose: 'DERIVED_DOCUMENT_DELIVERY', providerType: 'HTTP_API', endpoint: 'https://titles.example.test/in',
    derivedChecks: { expectContinue: true, presence: { method: 'GET', path: '/documents/{sourceDerivedDocumentId}', present: [200], absent: [404, 410] } },
  });
});

test('Edit a saved connection: Test connection tests the saved settings, and after a change tests the new ones before saving', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls);
  await page.getByRole('group', { name: 'Connection groups' }).getByRole('button', { name: /^Sending to the main destination/ }).click();
  await page.getByRole('region', { name: 'Sending to the main destination' }).getByRole('button', { name: 'Edit' }).click();
  const sheet = page.getByRole('dialog');
  await expect(sheet).toContainText('Step 2 of 3');
  await expect(sheet.getByLabel('Where documents go')).toHaveValue('DOCUMENT_STORE');
  await sheet.getByRole('button', { name: 'Next: test and save' }).click();
  await sheet.getByRole('button', { name: 'Test connection' }).click();
  await expect(sheet.getByText('The connection works.')).toBeVisible();
  expect(calls.some((c) => c.path === '/api/v1/integrations/c-store/document-store/test-connection')).toBe(true);

  await sheet.getByRole('button', { name: 'Back' }).click();
  await sheet.getByLabel('Address').fill('https://store-new.northwind.example/api');
  await sheet.getByRole('button', { name: 'Next: test and save' }).click();
  await expect(sheet.getByText('The test uses the settings above. Nothing is saved until you choose Save, and you can save without testing.')).toBeVisible();
  await sheet.getByRole('button', { name: 'Test connection' }).click();
  await expect(sheet.getByText('The connection works.')).toBeVisible();
  const draftTest = calls.find((c) => c.path === '/api/v1/integrations/test-draft');
  expect(draftTest?.search).toBe('?connectionId=c-store');
  expect(draftTest?.body).toMatchObject({ endpoint: 'https://store-new.northwind.example/api' });

  await sheet.getByRole('button', { name: 'Back' }).click();
  await sheet.getByLabel('Address').fill('http://169.254.169.254/latest');
  await sheet.getByRole('button', { name: 'Next: test and save' }).click();
  await sheet.getByRole('button', { name: 'Test connection' }).click();
  await expect(sheet.getByText("The connection didn't work: Connection settings not valid · LV-CFG-003. Cloud metadata addresses are always refused.")).toBeVisible();
  await expect(sheet.getByRole('button', { name: 'Save' })).toBeEnabled();
  expect(calls.some((c) => c.method === 'PUT')).toBe(false);
});

test('R27-C2: the main destination says where cases go now, and can be the entity’s own folder: no address, sign-in or profile', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls);
  await page.getByRole('group', { name: 'Connection groups' }).getByRole('button', { name: /^Sending to the main destination/ }).click();
  const region = page.getByRole('region', { name: 'Sending to the main destination' });
  await expect(region.getByRole('status')).toHaveText("Delivered cases go to this entity's own document store.");
  await page.getByRole('button', { name: 'Add a connection' }).click();
  const sheet = page.getByRole('dialog');
  await sheet.getByRole('radio', { name: /^Send documents/ }).check();
  await sheet.getByRole('button', { name: 'Next', exact: true }).click();
  await sheet.getByLabel('Name').fill('Own folder');
  await sheet.getByLabel('Where documents go').selectOption({ label: 'To a folder (the full redacted case)' });
  await sheet.getByLabel("This entity's folder").fill('\\\\files\\cases\\northwind');
  await expect(sheet.getByLabel('Address')).toHaveCount(0);
  await expect(sheet.getByLabel('Destination’s profile')).toHaveCount(0);
  await expect(sheet.getByLabel('How LexaVault proves who it is')).toHaveCount(0);
  await sheet.getByRole('button', { name: 'Next: test and save' }).click();
  await expect(sheet.getByRole('button', { name: 'Test connection' })).toBeVisible();
  await sheet.getByRole('button', { name: 'Save' }).click();
  await expect.poll(() => calls.find((c) => c.method === 'POST' && c.path === '/api/v1/integrations')?.body).toMatchObject({
    name: 'Own folder', purpose: 'DOCUMENT_STORE_DELIVERY', direction: 'OUTBOUND', providerType: 'FILE_SHARE', authenticationType: 'NONE',
    fileShareRoot: '\\\\files\\cases\\northwind', acknowledgementMode: 'DURABLE_FILE_WRITE',
  });
  const saved = calls.find((c) => c.method === 'POST' && c.path === '/api/v1/integrations')!.body as Record<string, unknown>;
  expect(saved.endpoint).toBeUndefined();
  expect(saved.destination).toBeUndefined();
});

test('R27-C2: a switched-off main destination can be retired for good, with a reason; a retired one is never switched on or changed', async ({ page }) => {
  const calls: Call[] = [];
  const off = connection({ connectionId: 'c-old', name: 'Old store', purpose: 'DOCUMENT_STORE_DELIVERY', direction: 'OUTBOUND', providerType: 'HTTP_API',
    endpoint: 'https://old-store.northwind.example/api', acknowledgementMode: 'SUBMISSION_ACK', enabled: false, healthStatus: 'DISABLED' });
  const retired = connection({ connectionId: 'c-gone', name: 'Former folder', purpose: 'DOCUMENT_STORE_DELIVERY', direction: 'OUTBOUND', providerType: 'FILE_SHARE',
    fileShareRoot: '\\\\files01\\old', acknowledgementMode: 'DURABLE_FILE_WRITE', enabled: false, healthStatus: 'DISABLED', retiredAt: minsAgo(60 * 24 * 3) });
  await openIntegrations(page, calls, [...CONNECTIONS, off, retired]);
  await page.getByRole('group', { name: 'Connection groups' }).getByRole('button', { name: /^Sending to the main destination/ }).click();
  const region = page.getByRole('region', { name: 'Sending to the main destination' });
  const rowOf = (name: string) => region.getByRole('listitem').filter({ hasText: name });
  // Switched on: no "Stop using". Retired: said so, and nothing to switch or change.
  await expect(rowOf('https://store.northwind.example/api').getByRole('button', { name: 'Stop using' })).toHaveCount(0);
  await expect(rowOf('Former folder')).toContainText('Retired · not used since 3 days ago');
  for (const name of ['Switch on', 'Edit', 'Stop using']) await expect(rowOf('Former folder').getByRole('button', { name })).toHaveCount(0);

  await rowOf('Old store').getByRole('button', { name: 'Stop using' }).click();
  const sheet = page.getByRole('dialog', { name: 'Stop using Old store for good?' });
  await expect(sheet.getByText('It is never used or switched on again.', { exact: false })).toBeVisible();
  const confirm = sheet.getByRole('button', { name: 'Stop using for good' });
  await expect(confirm).toBeDisabled();
  await sheet.getByLabel('Why it is no longer used').fill('  Moved to the new archive  ');
  await expect(confirm).toBeDisabled();
  await sheet.getByLabel('I understand it can never be switched on again.').check();
  await confirm.click();
  await expect.poll(() => calls.find((c) => c.path === '/api/v1/integrations/c-old/retire')?.body).toEqual({ reason: 'Moved to the new archive' });
  await expect(page.getByText('Old store is no longer used.')).toBeVisible();
});

test('0087: a destination: choose its profile, its sign-in and its field names; what it can’t carry is said; the draft holds it all', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls);
  await page.getByRole('group', { name: 'Connection groups' }).getByRole('button', { name: /^Sending to the main destination/ }).click();
  const region = page.getByRole('region', { name: 'Sending to the main destination' });
  await region.getByRole('button', { name: 'Edit' }).click();
  const sheet = page.getByRole('dialog');
  await expect(sheet.getByText('damaged.json can’t be used: INT_PROFILE_SCHEMA /steps')).toBeVisible();
  await sheet.getByLabel('Destination’s profile').selectOption({ label: 'records-archive-v1 1.0.0' });
  await expect(sheet.getByText('Register one client for LexaVault.')).toBeVisible();
  await expect(sheet.getByText('This destination takes a level for each document, but none for the whole case.')).toBeVisible();
  await sheet.getByLabel('Where the token comes from').fill('https://login.northwind.example/token');
  await sheet.getByLabel('Client ID').fill('lexavault');
  await sheet.getByLabel('Other field names').fill('loan');
  await expect(sheet.getByText('“loan” is not “their name=case field key”.')).toBeVisible();
  await sheet.getByLabel('Other field names').fill('loan=contract_number');
  await sheet.getByLabel('Sensitive fields that may be sent').fill('member_ref');
  await sheet.getByLabel('A case above Standard').selectOption('ON_EACH_DOCUMENT');
  await sheet.getByRole('button', { name: 'Next: test and save' }).click();
  await expect(sheet.getByText('records-archive-v1 1.0.0')).toBeVisible();
  await sheet.getByRole('button', { name: 'Test connection' }).click();
  await expect(sheet.getByText('The connection works.')).toBeVisible();
  expect(calls.find((c) => c.path === '/api/v1/integrations/test-draft')?.body).toMatchObject({ destination: { profileFile: 'archive.json',
    tokenAddress: 'https://login.northwind.example/token', clientId: 'lexavault', sendAllFields: true, fieldMapping: { loan: 'contract_number' },
    sensitiveFields: ['member_ref'], caseLevel: 'ON_EACH_DOCUMENT' } });
});

test('0039: a receiving connection stops at the case limits (50 files, 500 pages) and says why; a source stored higher shows and saves the cap', async ({ page }) => {
  const calls: Call[] = [];
  // Stored before the cap with higher values (the server now sends them capped; the screen caps them too).
  const stored = CONNECTIONS.map((c) => (c.connectionId === 'c-los' ? { ...c, maxDocumentsPerIntake: 1000, maxPdfPages: 2000 } : c));
  await openIntegrations(page, calls, stored);
  await page.route('**/api/v1/integrations/c-los', async (route) => {
    const request = route.request();
    if (request.method() !== 'PUT') return route.fallback();
    const body = JSON.parse(request.postData() || '{}');
    calls.push({ method: 'PUT', path: '/api/v1/integrations/c-los', search: '', body });
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ ...stored[0], ...body }) });
  });
  await page.setViewportSize({ width: 1440, height: 1100 });
  const los = page.getByRole('region', { name: 'Receiving documents' }).getByRole('listitem').filter({ hasText: 'Loan origination system' });
  await los.getByRole('button', { name: 'Edit' }).click();
  const sheet = page.getByRole('dialog');
  const advanced = sheet.locator('details').filter({ hasText: 'Advanced (usually leave as is)' });
  await advanced.locator('summary').click();

  const files = sheet.getByLabel('Files per case, at most');
  const pages = sheet.getByLabel('Pages per file, at most');
  await expect(files).toHaveValue('50');
  await expect(pages).toHaveValue('500');
  await expect(files).toHaveAttribute('max', '50');
  await expect(pages).toHaveAttribute('max', '500');
  await expect(sheet.getByText('A case holds up to 50 files.')).toBeVisible();
  await expect(sheet.getByText('A case takes PDFs of up to 500 pages.')).toBeVisible();
  await expect(advanced.locator('.cf-ad-hint')).toContainText('up to 50 files, 50 MB, 500 pages');

  // A value over the limit is marked at once (the server refuses it too, LV-CFG-001).
  await pages.fill('600');
  await expect(sheet.getByText('Enter a value from 1 to 500.')).toBeVisible();
  await pages.fill('500');
  if (process.env.P0039_PROOF) {
    await advanced.scrollIntoViewIfNeeded();
    await page.waitForTimeout(250);
    await page.screenshot({ path: '../../docs/work/0039-proof/integrations-capped-fields.png' });
  }

  await sheet.getByRole('button', { name: 'Next: test and save' }).click();
  await sheet.getByRole('button', { name: 'Save' }).click();
  await expect.poll(() => calls.find((c) => c.method === 'PUT')?.body).toMatchObject({ maxDocumentsPerIntake: 50, maxPdfPages: 500 });
});

// Task 0022 (A4): proof picture, saved to ../../docs/work/compare/0022/ (not committed). Registered only with P0022_PROOF=1.
if (process.env.P0022_PROOF) {
  test('proof: Admin › Integrations, the watched-folder "Sensitivity of files from this folder" setting', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 });
    await openIntegrations(page, [], CONNECTIONS.filter((c) => c.connectionId !== 'c-folder'));
    const folder = page.getByRole('region', { name: 'Receiving documents' }).getByRole('listitem').filter({ hasText: 'Watched folder' });
    await expect(folder.getByLabel('Sensitivity of files from this folder')).toHaveValue('STANDARD');
    await folder.scrollIntoViewIfNeeded();
    await page.waitForTimeout(250);
    await page.screenshot({ path: '../../docs/work/compare/0022/a4-integrations-watched-folder-level-light-1440.png' });
    await folder.screenshot({ path: '../../docs/work/compare/0022/a4-integrations-watched-folder-level-card-light-1440.png' });
  });
}

test('0293: an entity folder sets its trigger file, tests a sample (a sensitive value never shown) and saves a new version', async ({ page }) => {
  const calls: Call[] = [];
  const own = connection({ connectionId: 'c-own', name: 'Branch folder', providerType: 'WATCHED_FOLDER', fileShareRoot: 'D:\drops\branch' });
  await openIntegrations(page, calls, [...CONNECTIONS, own]);
  const section = page.getByTestId('trigger-file-settings');
  await expect(section).toHaveCount(1);
  await section.getByText('Trigger file · version 1').click();
  await expect(section.getByLabel('Format')).toHaveValue('XML');
  await expect(section.getByLabel('Contract number')).toHaveValue('/Package/Number');
  await expect(section.getByLabel('Priority words')).toHaveValue('RUSH = URGENT');
  await expect(section.getByRole('button', { name: 'Save as a new version' })).toBeDisabled();

  await section.getByLabel('Member SSN').fill('/Package/Ssn');
  await section.getByLabel('Sample trigger file').fill('<Package/>');
  await section.getByRole('button', { name: 'Test', exact: true }).click();
  const result = section.getByTestId('trigger-test-result');
  await expect(result).toContainText('Contract number: 4471200981');
  await expect(result).toContainText('Member SSN: found (sensitive, not shown)');
  await expect(result).toContainText('Priority: URGENT');
  const tested = calls.find((c) => c.path.endsWith('/trigger-mapping/test'))!;
  expect((tested.body as { mapping: { fields: Record<string, string> } }).mapping.fields).toEqual({ contract_number: '/Package/Number', member_ssn: '/Package/Ssn' });

  await section.getByRole('button', { name: 'Save as a new version' }).click();
  await expect(page.getByText('Trigger file settings saved as version 2.', { exact: false })).toBeVisible();
  const saved = calls.find((c) => c.method === 'PUT' && c.path.endsWith('/trigger-mapping'))!;
  expect(saved.body).toMatchObject({ format: 'XML', pattern: '*.xml', priorityWords: { RUSH: 'URGENT' }, fields: { member_ssn: '/Package/Ssn' } });
});

test('0304: start from an example, pick the fields, wait for a marker, test with a file and save', async ({ page }) => {
  const calls: Call[] = [];
  const own = connection({ connectionId: 'c-own', name: 'Branch folder', providerType: 'WATCHED_FOLDER', fileShareRoot: 'D:\\drops\\branch' });
  await openIntegrations(page, calls, [...CONNECTIONS, own]);
  const section = page.getByTestId('trigger-file-settings');
  await section.getByText('Trigger file · version 1').click();
  const csv = 'Contract No.;SSN;Handling;File\n4471200981;000-00-0000;RUSH;a.pdf\n4471200981;000-00-0000;RUSH;b.pdf\n';
  await section.getByTestId('trigger-example-input').setInputFiles({ name: 'deal.csv', mimeType: 'text/csv', buffer: Buffer.from(csv) });
  await expect(section.getByTestId('trigger-discovery')).toContainText('Found: CSV, TSV or another delimiter, 2 rows, 4 fields.');
  const discovered = calls.find((c) => c.path.endsWith('/trigger-mapping/discover'))!;
  expect(Buffer.from((discovered.body as { sampleBase64: string }).sampleBase64, 'base64').toString()).toBe(csv);

  await expect(section.getByLabel('Format')).toHaveValue('DELIMITED');
  await expect(section.getByLabel('Delimiter')).toHaveValue(';');
  const pickers = section.getByTestId('trigger-pickers');
  await expect(pickers.getByLabel('Contract number')).toHaveValue('Contract No.');
  // A sensitive case field: only the shape of each choice, never a value.
  await pickers.getByLabel('Member SSN').selectOption('SSN');
  await expect(pickers.getByLabel('Member SSN').locator('option', { hasText: 'Handling' })).toHaveText('Handling (text, 4 characters)');
  await expect(section.getByLabel('List of files', { exact: true })).toHaveValue('File');
  await section.getByLabel('Priority', { exact: true }).selectOption('Handling');

  await section.getByLabel('Take the drop').selectOption('MANIFEST_AND_MARKER');
  await section.getByLabel('Completion marker name or pattern').fill('*.done');
  await section.getByLabel('File name or pattern').fill('*.csv');

  await section.getByTestId('trigger-test-input').setInputFiles({ name: 'deal.csv', mimeType: 'text/csv', buffer: Buffer.from(csv) });
  await expect(section.getByTestId('trigger-test-file')).toHaveText('deal.csv');
  await section.getByLabel('Names in a drop (optional)').fill('a.pdf\nb.pdf\ndeal.csv');
  await section.getByRole('button', { name: 'Test', exact: true }).click();
  await expect(section.getByTestId('trigger-test-result')).toContainText('Member SSN: found (sensitive, not shown)');
  await expect(section.getByTestId('trigger-test-result')).toContainText('A drop with these names would wait: the completion marker is not there.');
  const tested = calls.find((c) => c.path.endsWith('/trigger-mapping/test'))!;
  expect((tested.body as { dropNames: string[] }).dropNames).toEqual(['a.pdf', 'b.pdf', 'deal.csv']);
  expect((tested.body as { sampleBase64?: string; sample?: string }).sample).toBeUndefined();
  expect(Buffer.from((tested.body as { sampleBase64: string }).sampleBase64, 'base64').toString()).toBe(csv);

  await section.getByRole('button', { name: 'Save as a new version' }).click();
  await expect(page.getByText('Trigger file settings saved as version 2.', { exact: false })).toBeVisible();
  const saved = calls.find((c) => c.method === 'PUT' && c.path.endsWith('/trigger-mapping'))!;
  expect(saved.body).toMatchObject({
    format: 'DELIMITED', pattern: '*.csv', fields: { contract_number: 'Contract No.', member_ssn: 'SSN' }, filesPath: 'File', fileNamePath: null,
    priorityPath: 'Handling', layout: { delimiter: ';', header: true, rows: 'PER_DOCUMENT', listSeparator: ';' },
    readiness: { mode: 'MANIFEST_AND_MARKER', pattern: '*.done', settleSeconds: 0 },
  });
});

test('0308: a migration source shows its work lists; IT pauses one and uploads a new list after a check', async ({ page }) => {
  migrationSources = ['c-poll'];
  const calls: Call[] = [];
  await openIntegrations(page, calls);
  const lists = page.getByTestId('work-lists');
  await expect(lists).toHaveCount(1);
  await lists.getByText('Work lists').click();
  const row = lists.getByTestId('work-list');
  await expect(row).toContainText('march.csv');
  await expect(row).toContainText('Running');
  await expect(row.getByTestId('work-list-counts')).toHaveText('10 rows: 4 fetched · 1 not found · 0 skipped · 1 refused · 0 failed · 4 left');
  await expect(row).toContainText('2 at a time, 20:00 to 06:00 entity time; an answer over 10 s is slow');
  await row.getByRole('button', { name: 'Pause' }).click();
  await expect.poll(() => calls.some((c) => c.method === 'POST' && c.path === '/api/v1/integrations/c-poll/work-lists/wl-1/pause')).toBe(true);

  await lists.getByRole('button', { name: 'Upload a work list' }).click();
  const sheet = page.getByRole('dialog', { name: 'Upload a work list' });
  const csv = 'Contract,Entity\n4471200981,northwind\n4471200982,other\n';
  await sheet.getByTestId('work-list-file').setInputFiles({ name: 'april.csv', mimeType: 'text/csv', buffer: Buffer.from(csv) });
  await expect(sheet.getByRole('button', { name: 'Chosen: april.csv' })).toBeVisible();
  await expect(sheet.getByRole('button', { name: 'Upload', exact: true })).toBeDisabled();
  await sheet.getByLabel('Contract number').selectOption({ label: 'Contract: 10 digits' });
  await sheet.getByLabel('Entity ID').selectOption({ label: 'Entity: northwind' });
  await sheet.getByRole('button', { name: 'Check' }).click();
  await expect(sheet.getByTestId('work-list-check')).toContainText('3 rows: 2 to fetch · 1 for another entity (refused)');
  await sheet.getByRole('button', { name: 'Upload', exact: true }).click();
  await expect(page.getByText('Work list uploaded: 3 rows: 2 to fetch', { exact: false })).toBeVisible();
  const uploaded = calls.find((c) => c.method === 'POST' && c.path === '/api/v1/integrations/c-poll/work-lists')!;
  expect(uploaded.body).toMatchObject({ name: 'april.csv', format: 'DELIMITED', layout: { delimiter: ',', header: true }, contractNumber: 'Contract', entityId: 'Entity',
    atATime: 2, windowStart: '20:00', windowEnd: '06:00', slowSeconds: 10, fetchAgainEvenIfMigrated: false });
  expect(Buffer.from((uploaded.body as { fileBase64: string }).fileBase64, 'base64').toString()).toBe(csv);
});

test('0308: a Live source has no work lists', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls);
  await expect(page.getByRole('region', { name: 'Receiving documents' }).getByText('Servicing outbox').first()).toBeVisible();
  await expect(page.getByTestId('work-lists')).toHaveCount(0);
});

test('0309b part 2: a sender\'s certificate is pasted, checked before sending, then required; only fingerprints and dates show', async ({ page }) => {
  const calls: Call[] = [];
  await openIntegrations(page, calls);
  const sha = 'ab'.repeat(32);
  const state = { required: false, certificates: [] as unknown[], history: [] as unknown[] };
  await page.route('**/api/v1/integrations/c-los/sender-certificates**', async (route: Route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    const body = JSON.parse(request.postData() || '{}');
    if (request.method() !== 'GET') calls.push({ method: request.method(), path, search: '', body });
    const json = (b: unknown) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(b) });
    if (request.method() === 'POST' && path.endsWith('/sender-certificates')) {
      const view = { id: 's-1', state: 'CURRENT', sha256: sha, validFrom: minsAgo(60), validTo: minsAgo(-60 * 24 * 300), switchAt: null, addedBy: 'it', addedAt: minsAgo(0), retiredAt: null };
      state.certificates = [view];
      state.history = [{ version: 1, kind: 'ADDED', sha256: sha, by: 'it', at: minsAgo(0) }];
      return json(view);
    }
    if (request.method() === 'PUT' && path.endsWith('/required')) {
      state.required = body.required;
      state.history = [...state.history, { version: 2, kind: 'REQUIRED', by: 'it', at: minsAgo(0) }];
    }
    return json({ receives: true, ...state });
  });
  const los = page.getByRole('region', { name: 'Receiving documents' }).getByRole('listitem').filter({ hasText: 'Loan origination system' });
  await los.locator('summary', { hasText: 'Sender certificates' }).click();
  const panel = los.getByTestId('sender-certificates');
  const required = panel.getByRole('switch', { name: /Require the sender's certificate/ });
  await expect(required).not.toBeChecked();
  await expect(required).toBeDisabled();
  await expect(panel.getByText("Add the sender's certificate first.")).toBeVisible();

  const pem = panel.getByLabel("Sender's certificate (PEM)");
  await pem.fill('-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----\n-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----');
  await expect(panel.getByText("That holds a private key. Paste only the sender's certificate.")).toBeVisible();
  await expect(panel.getByRole('button', { name: 'Add', exact: true })).toBeDisabled();
  await pem.fill('-----BEGIN CERTIFICATE-----\nMIIBsender\n-----END CERTIFICATE-----\n');
  await panel.getByRole('button', { name: 'Add', exact: true }).click();
  await expect.poll(() => calls.find((c) => c.method === 'POST' && c.path.endsWith('/sender-certificates'))?.body)
    .toMatchObject({ pem: '-----BEGIN CERTIFICATE-----\nMIIBsender\n-----END CERTIFICATE-----' });
  await expect(panel.getByText('AB:AB:AB:AB', { exact: false }).first()).toBeVisible();
  for (const word of [/Subject/, /Issuer/, /Keystore/]) expect(await panel.innerText()).not.toMatch(word);

  await expect(required).toBeEnabled();
  await required.click();
  await expect.poll(() => calls.find((c) => c.method === 'PUT')?.body).toEqual({ required: true });
  await expect(required).toBeChecked();
  // Switching it off asks first.
  await required.click();
  await expect(page.getByRole('dialog', { name: "Stop requiring the sender's certificate?" })).toBeVisible();
});
