import { API_BASE_URL, defaultHeaders, baseHeaders } from './config';
import { expireOidcSession, isOidcSecurityMode } from './auth';
import { selectedOidcTenant, oidcTenantContextRevision } from './tenantContext';
import { beginWrite } from './pendingWork';
import type { PolicyEstimate } from '../studio/admin/policyRules';
import type { RecordRetention, RecordRetentionDue } from '../studio/admin/recordRetentionRules';
import type { CaseView, CaseViewSettings } from '../studio/caseView';
import type { FieldCheck, FieldCheckBox } from '../studio/fieldCheckRules';
import type { RedactionRecordOfCase, RedactionRecordsOfDocument } from '../studio/compliance/redactionRecordRules';
import type {
  CaseExport, DestinationView as ExportDestinationView, NeedsIt, ReachabilityAlert, RetentionSettings, WaitingForYou,
} from '../studio/exportRules';
import type {
  AddClientCertificateRequest, ClientCertificate, ClientCertificates, ClientCertificateTestResult, SenderCertificate, SenderCertificates,
  FinishPageResult,
  ReviewCasesPage,
  CasePageSettings,
  AutomationPeriod,
  CaseBatch,
  AutomationReport,
  PackageSummary,
  PackageDetail,
  CreatePackageRequest,
  WatchedFolderSettings,
  TriggerMapping,
  MappableField,
  TriggerMappingTestResult,
  TriggerDiscovery,
  WorkList,
  WorkListCheck,
  WorkListUpload,
  EntityWatchedFolderStatus,
  PackageStatusResult,
  DocumentUploadResult,
  AuditRecordResult,
  ApiError,
  FocusedReviewQueue,
  ReviewPagePreview,
  ReviewBoundingBox,
  ReviewResolutionResult,
  ManualFallbackDetail,
  ManualFallbackPagePreview,
  ManualFallbackRegion,
  IdentifierDefinition,
  BusinessAdminConfiguration,
  BusinessAdminIdentifierDraft,
  DashboardAdminColumnConfiguration,
  SensitiveDataPolicyConfiguration,
  LifecyclePolicyConfiguration,
  ReportingConfiguration,
  PackageLifecycleSummary,
  OperationsDashboard,
  OperationalReports,
  DailyReport,
  ReportFilters,
  ReportSource,
  DashboardStage,
  PlatformAdminOverview,
  PipelineQueue,
  ProcessingCapacity,
  SourcePriorities,
  BulkSources,
  ProductTelemetryStatus,
  CurrentUser,
  TechnicalExceptionDetail,
  SupportIncidentSearchPage,
  SupportIncidentDetail,
  IntegrationConnection,
  DestinationProfile,
  IntegrationConnectionRequest,
  PollingConnectionStatus,
  PollingRun,
  DocumentStoreConnectionTestResult,
  DraftConnectionTestResult,
  RoutingRule,
  RoutingRuleRequest,
  SourceIntakeType,
  IntakeType,
  RoutingDestinationOption,
  DerivedDelivery,
  ProcessingStorageOverview,
  ProcessingStorageProvider,
  CreateProcessingStorageProviderRequest,
  LicensingView,
  SupportStatusView,
  EffectiveBranding,
  BrandingOverview,
  BrandingConfiguration,
  BrandingUpdateRequest,
  TenantBrandingDetail,
  EnterpriseIdentityOverview,
  SignInTestAnswer,
  SignInChangeAnswer,
  GrantHistoryRow,
  EntitySlotsOverview,
  EntityChangeAnswer,
  ApprovalAnswer,
  NotificationBusinessOverview,
  NotificationEventChange,
  NotificationItOverview,
  IntakeSettings,
  KindsList,
} from '../types';

/** Task 0101: the longest a page preview may take before it is shown as failed. */
const PAGE_PREVIEW_TIMEOUT_MS = 60_000;

class ApiClient {
  private baseUrl = API_BASE_URL;

  private request<T>(path: string, options: RequestInit = {}): Promise<T> {
    // Writes in flight count as in-progress work (an organization switch asks for confirmation first).
    const method = (options.method ?? 'GET').toUpperCase();
    if (method === 'GET' || method === 'HEAD') return this.send<T>(path, options);
    const endWrite = beginWrite();
    return this.send<T>(path, options).finally(endWrite);
  }

  private async send<T>(path: string, options: RequestInit = {}): Promise<T> {
    const url = `${this.baseUrl}${path}`;
    const startingTenant = selectedOidcTenant();
    const startingRevision = oidcTenantContextRevision();
    const headers = { ...(await defaultHeaders()), ...options.headers };
    // A tenant change during asynchronous token refresh must never send stale context.
    if (isOidcSecurityMode() && (startingTenant !== selectedOidcTenant() || startingRevision !== oidcTenantContextRevision())) {
      throw new Error('Tenant context changed before the request was sent');
    }

    if (import.meta.env.DEV && path === '/me') console.info('[LexaVault OIDC] Calling authenticated GET /api/v1/me. Bearer token value is intentionally not logged.');
    const response = await fetch(url, { ...options, headers });
    if (isOidcSecurityMode() && (startingTenant !== selectedOidcTenant() || startingRevision !== oidcTenantContextRevision())) {
      throw new Error('Tenant context changed while the request was in progress');
    }
    if (import.meta.env.DEV && path === '/me') console.info('[LexaVault OIDC] GET /api/v1/me response.', { status: response.status, statusText: response.statusText });

    if (!response.ok) {
      if (response.status === 401 && isOidcSecurityMode()) {
        expireOidcSession();
      }
      let error: ApiError = { message: 'Request failed' };
      try {
        error = await response.json();
      } catch {
        error.message = `HTTP ${response.status}: ${response.statusText}`;
      }
      if (import.meta.env.DEV && path === '/me') {
        console.error('[LexaVault OIDC] GET /api/v1/me rejected.', { status: response.status, statusText: response.statusText, error });
      }
      throw { ...error, httpStatus: response.status, httpStatusText: response.statusText };
    }

    const contentType = response.headers.get('content-type');
    if (contentType && contentType.includes('application/json')) {
      const result = await response.json();
      if (isOidcSecurityMode() && (startingTenant !== selectedOidcTenant() || startingRevision !== oidcTenantContextRevision())) {
        throw new Error('Tenant context changed while the response was being read');
      }
      return result;
    }
    return response as unknown as T;
  }

  async getAvailableOidcTenants(): Promise<Array<{ tenantId: string; name: string; slug: string; roles: string[]; lastUsed?: boolean }>> {
    return this.request('/me/tenants');
  }

  /**
   * Task 0272: the entities local test mode can pick (LOCAL mode of a development build only). Anywhere else the address
   * does not exist (404): no entities, so no picker.
   */
  async getLocalEntities(): Promise<Array<{ id: string; name: string; demo: boolean }>> {
    try {
      const list = await this.request<Array<{ id: string; name: string; demo: boolean }>>('/local/entities');
      return Array.isArray(list) ? list : [];
    } catch (e) {
      if ((e as { httpStatus?: number })?.httpStatus === 404) return [];
      throw e;
    }
  }

  async getCurrentUser(): Promise<CurrentUser> {
    return this.request('/me');
  }

  /**
   * Asks the server whether this person may enter `tenantId`, without changing the current selection.
   * The server revalidates the hint against the verified token and memberships, as on every request.
   */
  async getCurrentUserForTenant(tenantId: string): Promise<CurrentUser> {
    return this.request('/me', { headers: { 'X-Selected-Tenant-Id': tenantId } });
  }

  /**
   * The person enters an entity (task 0058): the server checks it as on every request, remembers it for the next sign-in and
   * records a switch. Without an id: the entity already entered.
   */
  async enteredEntity(tenantId?: string): Promise<void> {
    await this.request('/me/entity', { method: 'POST', ...(tenantId ? { headers: { 'X-Selected-Tenant-Id': tenantId } } : {}) });
  }

  /** Task 0058: the connection in use, the draft of a change and what going back gives. */
  async getEnterpriseIdentityOverview(): Promise<EnterpriseIdentityOverview> {
    return this.request('/admin/enterprise-identity');
  }

  /** Tests the ACTIVE sign-in connection (task 0054): no input, and nothing is stored or changed. */
  async testSignInConnection(): Promise<SignInTestAnswer> {
    return this.request('/admin/enterprise-identity/test-sign-in', { method: 'POST' });
  }

  // --- Admin, Sign-in: a change of the connection (task 0058). The server finds the draft; only its version is sent. ---
  private signInStep(path: string, body: object, method = 'POST'): Promise<SignInChangeAnswer> {
    return this.request(`/admin/enterprise-identity${path}`, { method, body: JSON.stringify(body), cache: 'no-store' });
  }

  startSignInDraft(activeVersion: number) { return this.signInStep('/draft', { expectedVersion: activeVersion }); }

  saveSignInDraft(version: number, values: { providerId: string; issuerUri: string; browserClientId: string; apiAudience: string }) {
    return this.signInStep('/draft', { expectedVersion: version, ...values }, 'PUT');
  }

  testSignInDraft(version: number, token: string | null) { return this.signInStep('/draft/test-sign-in', { expectedVersion: version, token }); }

  activateSignInDraft(version: number) { return this.signInStep('/draft/activate', { expectedVersion: version }); }

  discardSignInDraft(version: number) { return this.signInStep('/draft/discard', { expectedVersion: version }); }

  rollBackSignIn(activeVersion: number) { return this.signInStep('/rollback', { expectedVersion: activeVersion }); }

  // --- UI branding ---

  async getCurrentBranding(): Promise<EffectiveBranding> {
    return this.request('/branding/current');
  }

  async getBrandingOverview(): Promise<BrandingOverview> {
    return this.request('/platform/branding');
  }

  async getTenantBranding(tenantId: string): Promise<TenantBrandingDetail> {
    return this.request(`/platform/branding/tenants/${tenantId}`);
  }

  async updateDeploymentBranding(body: BrandingUpdateRequest): Promise<BrandingConfiguration> {
    return this.request('/platform/branding/deployment', { method: 'PUT', body: JSON.stringify(body) });
  }

  async updateTenantBranding(tenantId: string, body: BrandingUpdateRequest): Promise<BrandingConfiguration> {
    return this.request(`/platform/branding/tenants/${tenantId}`, { method: 'PUT', body: JSON.stringify(body) });
  }

  async clearTenantBranding(tenantId: string): Promise<void> {
    await this.request(`/platform/branding/tenants/${tenantId}`, { method: 'DELETE' });
  }


  // --- Package intake ---

  async listIdentifierDefinitions(): Promise<IdentifierDefinition[]> {
    return this.request('/intake/identifier-definitions');
  }


  // --- Business Admin ---

  async getBusinessAdminConfiguration(): Promise<BusinessAdminConfiguration> {
    return this.request('/business-admin/configuration');
  }

  async updateBusinessIdentifiers(identifiers: BusinessAdminIdentifierDraft[]): Promise<BusinessAdminConfiguration> {
    return this.request('/business-admin/identifiers', {
      method: 'PUT',
      body: JSON.stringify({ identifiers }),
    });
  }

  async updateDashboardColumns(columns: DashboardAdminColumnConfiguration[]): Promise<BusinessAdminConfiguration> {
    return this.request('/business-admin/dashboard-columns', {
      method: 'PUT',
      body: JSON.stringify({
        columns: columns.map(({ key, allowed, defaultVisible }) => ({ key, allowed, defaultVisible })),
      }),
    });
  }

  async updateSensitiveDataPolicy(policy: SensitiveDataPolicyConfiguration): Promise<BusinessAdminConfiguration> {
    // lockedItemsOn is the server's to say (task 0062), never sent.
    return this.request('/business-admin/sensitive-data-policy', {
      method: 'PUT',
      body: JSON.stringify({ ...policy, lockedItemsOn: undefined }),
    });
  }

  /** Task 0019 B2 / UI task U023: cases and findings a person would check in the last 30 days, saved vs proposed. */
  async sensitiveDataPolicyEstimate(query: Record<string, string>, signal?: AbortSignal): Promise<PolicyEstimate> {
    const params = new URLSearchParams(query);
    return this.request(`/business-admin/sensitive-data-policy/estimate?${params.toString()}`, { cache: 'no-store', signal });
  }

  /** Task 0223: Accept duplicate documents (its own card; every other policy value stays as stored). */
  async updateIntakeSettings(settings: IntakeSettings): Promise<BusinessAdminConfiguration> {
    return this.request('/business-admin/intake-settings', {
      method: 'PUT',
      body: JSON.stringify(settings),
    });
  }

  async updateLifecyclePolicy(policy: Pick<LifecyclePolicyConfiguration, 'originalRetentionHours' | 'redactedCacheHours' | 'finalApprovalRequired'>): Promise<BusinessAdminConfiguration> {
    return this.request('/business-admin/lifecycle-policy', {
      method: 'PUT',
      body: JSON.stringify(policy),
    });
  }

  async updateReportingConfiguration(configuration: ReportingConfiguration): Promise<BusinessAdminConfiguration> {
    return this.request('/business-admin/reporting-configuration', {
      method: 'PUT',
      body: JSON.stringify({
        enabledDimensionDefinitionIds: configuration.dimensions.filter((dimension) => dimension.enabled).map((dimension) => dimension.definitionId),
        deliveryTargetMinutes: configuration.deliveryTargetMinutes,
        deliveryTargetPercent: configuration.deliveryTargetPercent,
        straightThroughTargetPercent: configuration.straightThroughTargetPercent,
        reviewWaitTargetMinutes: configuration.reviewWaitTargetMinutes,
        reviewWaitTargetPercent: configuration.reviewWaitTargetPercent,
        // Left out (undefined) when not known: the server then keeps the stored value.
        minutesPerPage: configuration.minutesPerPage,
      }),
    });
  }




  // --- Shared operational dashboard + reports ---

  async getOperationsDashboard(params: {
    stage?: DashboardStage;
    search?: string;
    offset?: number;
    limit?: number;
    sort?: 'receivedAt' | 'updatedAt' | 'stage';
    direction?: 'asc' | 'desc';
  } = {}): Promise<OperationsDashboard> {
    const query = new URLSearchParams();
    if (params.stage) query.set('stage', params.stage);
    if (params.search) query.set('search', params.search);
    query.set('offset', String(params.offset ?? 0));
    query.set('limit', String(params.limit ?? 25));
    query.set('sort', params.sort ?? 'receivedAt');
    query.set('direction', params.direction ?? 'desc');
    return this.request(`/operations/dashboard?${query.toString()}`);
  }

  async getOperationalReports(params: ReportFilters | { from: string; to: string; source: string; outcome: string }): Promise<OperationalReports> {
    const query = new URLSearchParams({ ...params });
    return this.request(`/operations/reports?${query.toString()}`);
  }


  /** Task 0081: the source systems of the Reports filter. */
  async getReportSources(): Promise<ReportSource[]> {
    return this.request('/operations/reports/sources');
  }

  /** Task 0105: Reports › Automation, of this entity. */
  async getAutomationReport(period: AutomationPeriod): Promise<AutomationReport> {
    return this.request(`/operations/reports/automation?period=${encodeURIComponent(period)}`);
  }

  async getDailyReport(params: ReportFilters): Promise<DailyReport> {
    const query = new URLSearchParams({ ...params });
    return this.request(`/operations/reports/daily?${query.toString()}`);
  }

  /** The stage view of the reader's own entity. */
  async getReportQueue(): Promise<PipelineQueue> {
    return this.request('/operations/reports/queue');
  }

  async exportReportTab(tab: 'overview' | 'daily' | 'operations', params: ReportFilters): Promise<Blob> {
    const query = new URLSearchParams({ ...params });
    const response = await this.request<Response>(`/operations/reports/${tab}/export?${query.toString()}`);
    return response.blob();
  }

  // --- Tenant integration connections ---

  async listIntegrationConnections(): Promise<IntegrationConnection[]> {
    return this.request('/integrations');
  }

  async createIntegrationConnection(body: IntegrationConnectionRequest): Promise<IntegrationConnection> {
    return this.request('/integrations', { method: 'POST', body: JSON.stringify(body) });
  }

  async updateIntegrationConnection(connectionId: string, body: IntegrationConnectionRequest): Promise<IntegrationConnection> {
    return this.request(`/integrations/${connectionId}`, { method: 'PUT', body: JSON.stringify(body) });
  }

  async setIntegrationConnectionEnabled(connectionId: string, enabled: boolean): Promise<IntegrationConnection> {
    return this.request(`/integrations/${connectionId}/${enabled ? 'enable' : 'disable'}`, { method: 'POST' });
  }

  async getPollingConnectionStatus(connectionId: string): Promise<PollingConnectionStatus> {
    return this.request(`/integrations/${connectionId}/polling`);
  }

  async testPollingConnection(connectionId: string): Promise<PollingConnectionStatus> {
    return this.request(`/integrations/${connectionId}/polling/test-connection`, { method: 'POST' });
  }

  /** Task 0309: a connection's client certificates. */
  async listClientCertificates(connectionId: string): Promise<ClientCertificates> {
    return this.request(`/integrations/${connectionId}/client-certificates`, { cache: 'no-store' });
  }

  async addClientCertificate(connectionId: string, body: AddClientCertificateRequest): Promise<ClientCertificate> {
    return this.request(`/integrations/${connectionId}/client-certificates`, { method: 'POST', body: JSON.stringify(body) });
  }

  async switchClientCertificate(connectionId: string): Promise<ClientCertificate> {
    return this.request(`/integrations/${connectionId}/client-certificates/switch`, { method: 'POST' });
  }

  async scheduleClientCertificate(connectionId: string, at: string): Promise<ClientCertificate> {
    return this.request(`/integrations/${connectionId}/client-certificates/schedule`, { method: 'POST', body: JSON.stringify({ at }) });
  }

  async discardNextClientCertificate(connectionId: string): Promise<ClientCertificate> {
    return this.request(`/integrations/${connectionId}/client-certificates/discard-next`, { method: 'POST' });
  }

  async testNextClientCertificate(connectionId: string): Promise<ClientCertificateTestResult> {
    return this.request(`/integrations/${connectionId}/client-certificates/test-next`, { method: 'POST' });
  }

  /** Task 0309b part 2: the sender certificates a receiving connection accepts, and its require switch. */
  async listSenderCertificates(connectionId: string): Promise<SenderCertificates> {
    return this.request(`/integrations/${connectionId}/sender-certificates`, { cache: 'no-store' });
  }

  async setSenderCertificateRequired(connectionId: string, required: boolean): Promise<SenderCertificates> {
    return this.request(`/integrations/${connectionId}/sender-certificates/required`, { method: 'PUT', body: JSON.stringify({ required }) });
  }

  async addSenderCertificate(connectionId: string, pem: string, switchAt?: string): Promise<SenderCertificate> {
    return this.request(`/integrations/${connectionId}/sender-certificates`, { method: 'POST', body: JSON.stringify({ pem, switchAt }) });
  }

  async switchSenderCertificate(connectionId: string): Promise<SenderCertificate> {
    return this.request(`/integrations/${connectionId}/sender-certificates/switch`, { method: 'POST' });
  }

  async scheduleSenderCertificate(connectionId: string, at: string): Promise<SenderCertificate> {
    return this.request(`/integrations/${connectionId}/sender-certificates/schedule`, { method: 'POST', body: JSON.stringify({ at }) });
  }

  async discardNextSenderCertificate(connectionId: string): Promise<SenderCertificate> {
    return this.request(`/integrations/${connectionId}/sender-certificates/discard-next`, { method: 'POST' });
  }

  async runPollingNow(connectionId: string): Promise<PollingRun> {
    return this.request(`/integrations/${connectionId}/polling/run-now`, { method: 'POST' });
  }

  /** Task 0087: the destinations' published profiles in the installation's profile folder. */
  async listDestinationProfiles(): Promise<DestinationProfile[]> {
    return this.request('/integrations/destination-profiles');
  }

  /** Tests settings before they are saved. With connectionId, an empty key reference reuses that connection's stored key. Saves nothing. */
  async testDraftConnection(body: IntegrationConnectionRequest, connectionId?: string): Promise<DraftConnectionTestResult> {
    const query = connectionId ? `?connectionId=${encodeURIComponent(connectionId)}` : '';
    return this.request(`/integrations/test-draft${query}`, { method: 'POST', body: JSON.stringify(body) });
  }

  async testDocumentStoreConnection(connectionId: string): Promise<DocumentStoreConnectionTestResult> {
    return this.request(`/integrations/${connectionId}/document-store/test-connection`, { method: 'POST' });
  }

  async testDerivedConnection(connectionId: string): Promise<{ connectionId: string; healthStatus: string; configurationVersion: number }> {
    return this.request(`/integrations/${connectionId}/derived/test-connection`, { method: 'POST' });
  }

  async listRoutingRules(): Promise<RoutingRule[]> {
    return this.request('/business-admin/routing-rules');
  }

  async listRoutingDestinations(): Promise<RoutingDestinationOption[]> {
    return this.request('/business-admin/routing-rules/destinations');
  }

  async createRoutingRule(body: RoutingRuleRequest): Promise<RoutingRule> {
    return this.request('/business-admin/routing-rules', { method: 'POST', body: JSON.stringify(body) });
  }

  async updateRoutingRule(ruleId: string, body: RoutingRuleRequest): Promise<RoutingRule> {
    return this.request(`/business-admin/routing-rules/${ruleId}`, { method: 'PUT', body: JSON.stringify(body) });
  }

  async deleteRoutingRule(ruleId: string): Promise<void> {
    await this.request(`/business-admin/routing-rules/${ruleId}`, { method: 'DELETE' });
  }

  /** Task 0322: the kinds list (task 0317): every kind, its group, our suggestion and the presets. */
  async getKindsList(): Promise<KindsList> {
    return this.request('/business-admin/kinds');
  }

  /** Task 0108: the entity's Cases-page settings (Business Admin): waiting-time colours and empty-case expiry. */
  async getCasePageSettings(): Promise<CasePageSettings> {
    return this.request('/business-admin/case-page-settings');
  }

  async saveCasePageSettings(settings: Omit<CasePageSettings, 'defaultEmptyCaseExpiryDays'>): Promise<CasePageSettings> {
    return this.request('/business-admin/case-page-settings', { method: 'PUT', body: JSON.stringify(settings) });
  }

  async listDerivedDeliveries(packageId: string): Promise<DerivedDelivery[]> {
    return this.request(`/packages/${packageId}/derived-deliveries`);
  }

  /** Task 0104: the case's batches, each with what every file was (processed as which version, or an exact copy). */
  async getCaseBatches(packageId: string): Promise<CaseBatch[]> {
    return this.request(`/packages/${packageId}/batches`);
  }

  /** Task 0124: a possible version (same name, other bytes, no id) becomes the next version of the document it may follow. */
  async linkAsVersion(packageId: string, documentId: string): Promise<{ documentId: string; version: number; replacesDocumentId: string }> {
    return this.request(`/packages/${packageId}/documents/${documentId}/link-as-version`, { method: 'POST' });
  }

  /** Task 0107: the cases whose case-field check waits for a person. */
  async listHeldFieldChecks(): Promise<string[]> {
    return this.request('/case-field-checks/held');
  }

  /** Task 0107: the case-field check of a case, read again from its documents. */
  async getFieldCheck(packageId: string): Promise<FieldCheck> {
    return this.request(`/packages/${packageId}/case-field-check`);
  }

  async decideFieldCheck(packageId: string, body: { choice: 'SAVE' | 'KEEP'; values?: Record<string, string>; reason: string; confirmMove?: boolean }): Promise<{ kind: 'DECIDED' | 'MOVE_NEEDED' | 'MOVED' | string; otherCaseId: string | null; resumed: boolean }> {
    return this.request(`/packages/${packageId}/case-field-check/decision`, { method: 'POST', body: JSON.stringify(body) });
  }

  /** Task 0107: one page of a document's redacted copy (never the original). */
  /** Task 0156 (D20): where a field's value stands on a page of the redacted copy, for the highlight. */
  async getFieldCheckMarks(packageId: string, documentId: string, page: number, field: string): Promise<FieldCheckBox[]> {
    return this.request(`/packages/${packageId}/case-field-check/marks?documentId=${encodeURIComponent(documentId)}&page=${page}&field=${encodeURIComponent(field)}`);
  }

  async getFieldCheckPage(packageId: string, documentId: string, page: number): Promise<Blob> {
    const url = `${this.baseUrl}/packages/${packageId}/case-field-check/page?documentId=${encodeURIComponent(documentId)}&page=${page}`;
    const response = await fetch(url, {
      headers: { ...(await baseHeaders()), Accept: 'image/png, application/json' },
      cache: 'no-store',
      signal: AbortSignal.timeout(PAGE_PREVIEW_TIMEOUT_MS),
    });
    if (!response.ok) throw { message: `HTTP ${response.status}: ${response.statusText}`, httpStatus: response.status };
    return response.blob();
  }

  async listDerivedDeliveryAttention(): Promise<DerivedDelivery[]> {
    return this.request('/derived-deliveries/attention');
  }

  async retryDerivedDelivery(deliveryId: string): Promise<DerivedDelivery> {
    return this.request(`/derived-deliveries/${deliveryId}/technical-retry`, { method: 'POST' });
  }

  /** Task 0310 (R14): IT closes a routed document that may have arrived; nothing is sent. */
  async reconcileDerivedDelivery(deliveryId: string, how: 'DESTINATION_HAS_IT' | 'SENT_BY_HAND'): Promise<DerivedDelivery> {
    return this.request(`/derived-deliveries/${deliveryId}/reconcile`, { method: 'POST', body: JSON.stringify({ how }) });
  }

  // --- IT / Platform Admin (Unit 24) ---

  async getPlatformAdminOverview(): Promise<PlatformAdminOverview> {
    return this.request('/platform-admin/overview');
  }

  async runPlatformHealthCheck(): Promise<PlatformAdminOverview> {
    return this.request('/platform-admin/health-check', { method: 'POST' });
  }

  async getPipelineQueue(): Promise<PipelineQueue> {
    return this.request('/platform-admin/queue');
  }

  // Task 0065: document text.
  async caseInstructionsSetting(): Promise<{ enabled: boolean; maxCharacters: number }> {
    return this.request('/intake/case-instructions');
  }

  async caseInstructions(packageId: string): Promise<{ enabled: boolean; text: string }> {
    return this.request(`/packages/${packageId}/instructions`);
  }

  async changeCaseInstructions(packageId: string, text: string): Promise<{ enabled: boolean; text: string }> {
    return this.request(`/packages/${packageId}/instructions`, { method: 'PUT', body: JSON.stringify({ enabled: true, text }) });
  }

  async changeCasePriority(packageId: string, priority: string): Promise<{ priority: string }> {
    return this.request(`/packages/${packageId}/priority`, { method: 'PUT', body: JSON.stringify({ priority }) });
  }

  async getBulkSources(): Promise<BulkSources> {
    return this.request('/bulk-sources');
  }

  async markBulkSource(source: string, window: { from?: string; to?: string; weekends?: boolean }): Promise<BulkSources> {
    return this.request(`/bulk-sources/${encodeURIComponent(source)}`, { method: 'PUT', body: JSON.stringify(window) });
  }

  async unmarkBulkSource(source: string): Promise<BulkSources> {
    return this.request(`/bulk-sources/${encodeURIComponent(source)}`, { method: 'DELETE' });
  }

  /** Task 0307 (R12): each intake source is Live or Migration. */
  async listIntakeTypes(): Promise<SourceIntakeType[]> {
    return this.request('/integrations/intake-types');
  }

  async setIntakeType(sourceKey: string, intakeType: IntakeType): Promise<SourceIntakeType> {
    return this.request('/integrations/intake-types', { method: 'PUT', body: JSON.stringify({ sourceKey, intakeType }) });
  }

  async getSourcePriorities(): Promise<SourcePriorities> {
    return this.request('/source-priorities');
  }

  async changeSourcePriority(source: string, priority: string): Promise<SourcePriorities> {
    return this.request(`/source-priorities/${encodeURIComponent(source)}`, { method: 'PUT', body: JSON.stringify({ priority }) });
  }

  async getProcessingCapacity(): Promise<ProcessingCapacity> {
    return this.request('/platform-admin/capacity');
  }

  async changeProcessingMaximums(maximums: Record<string, number | null>): Promise<ProcessingCapacity> {
    return this.request('/platform-admin/capacity', { method: 'PUT', body: JSON.stringify({ maximums }) });
  }

  async getProductTelemetryStatus(): Promise<ProductTelemetryStatus> {
    return this.request('/platform/product-telemetry/status');
  }

  /** Task 0021: the level the installed watched folder gives every file it picks up. */
  async getWatchedFolderSettings(): Promise<WatchedFolderSettings> {
    return this.request('/platform-admin/watched-folder/settings');
  }

  async updateWatchedFolderSettings(sensitivityLevel: string): Promise<WatchedFolderSettings> {
    return this.request('/platform-admin/watched-folder/settings', { method: 'PUT', body: JSON.stringify({ sensitivityLevel }) });
  }

  /** Task 0023: outcome says whether this server checked the folder (SCANNED) or why not. */
  async scanPlatformWatchedFolder(): Promise<{ discovered: number; waitingForTrigger: number; accepted: number; rejected: number; duplicates: number; outcome?: string | null }> {
    return this.request('/platform-admin/watched-folder/scan', { method: 'POST' });
  }

  // --- Platform-managed processing storage ---

  async getProcessingStorageOverview(): Promise<ProcessingStorageOverview> {
    return this.request('/platform/processing-storage');
  }

  async createProcessingStorageProvider(body: CreateProcessingStorageProviderRequest): Promise<ProcessingStorageProvider> {
    return this.request('/platform/processing-storage/providers', { method: 'POST', body: JSON.stringify(body) });
  }

  async testProcessingStorageProvider(providerId: string): Promise<ProcessingStorageOverview> {
    return this.request(`/platform/processing-storage/providers/${providerId}/test`, { method: 'POST' });
  }

  async activateProcessingStorageDefault(providerId: string): Promise<ProcessingStorageProvider> {
    return this.request(`/platform/processing-storage/providers/${providerId}/activate-default`, { method: 'POST' });
  }

  async activateProcessingStorageTenant(providerId: string, tenantId: string): Promise<ProcessingStorageProvider> {
    return this.request(`/platform/processing-storage/providers/${providerId}/activate-tenant/${tenantId}`, { method: 'POST' });
  }

  async clearProcessingStorageTenantOverride(tenantId: string): Promise<void> {
    await this.request(`/platform/processing-storage/tenant-overrides/${tenantId}`, { method: 'DELETE' });
  }

  async retireProcessingStorageProvider(providerId: string): Promise<ProcessingStorageProvider> {
    return this.request(`/platform/processing-storage/providers/${providerId}/retire`, { method: 'POST' });
  }

  // --- Support, Status (task 0057) ---

  async getSupportStatus(): Promise<SupportStatusView> {
    return this.request('/support/status');
  }

  /** The diagnostic bundle (IT Admin): a zip without document data or secrets. */
  async downloadDiagnosticBundle(): Promise<Blob> {
    const response = (await this.request<unknown>('/support/diagnostic-bundle')) as Response;
    return response.blob();
  }

  // --- Admin, Entities (task 0058) ---
  async getEntities(): Promise<EntitySlotsOverview> {
    return this.request('/admin/entities');
  }

  async activateEntity(slotId: string, name: string): Promise<EntityChangeAnswer> {
    return this.request(`/admin/entities/${encodeURIComponent(slotId)}/activate`, { method: 'POST', body: JSON.stringify({ name }) });
  }

  async renameEntity(slotId: string, name: string): Promise<EntityChangeAnswer> {
    return this.request(`/admin/entities/${encodeURIComponent(slotId)}/name`, { method: 'PUT', body: JSON.stringify({ name }) });
  }

  async suspendEntity(slotId: string): Promise<EntityChangeAnswer> {
    return this.request(`/admin/entities/${encodeURIComponent(slotId)}/suspend`, { method: 'POST' });
  }

  async resumeEntity(slotId: string): Promise<EntityChangeAnswer> {
    return this.request(`/admin/entities/${encodeURIComponent(slotId)}/resume`, { method: 'POST' });
  }

  async setEntityTimeZone(slotId: string, timeZone: string | null): Promise<EntityChangeAnswer> {
    return this.request(`/admin/entities/${encodeURIComponent(slotId)}/time-zone`, { method: 'PUT', body: JSON.stringify({ timeZone }) });
  }

  // --- Admin, Notifications, and approval links (task 0059). A token goes in the body, never in an address. ---
  async getNotificationsIt(): Promise<NotificationItOverview> {
    return this.request('/admin/notifications/it');
  }

  async saveNotificationMail(body: Record<string, unknown>): Promise<NotificationItOverview> {
    return this.request('/admin/notifications/it/mail', { method: 'PUT', body: JSON.stringify(body) });
  }

  async sendNotificationTest(): Promise<void> {
    await this.request('/admin/notifications/it/test', { method: 'POST' });
  }

  async getNotificationsBusiness(): Promise<NotificationBusinessOverview> {
    return this.request('/admin/notifications/business');
  }

  async saveNotificationEvent(part: 'it' | 'business', id: string, body: NotificationEventChange): Promise<NotificationItOverview | NotificationBusinessOverview> {
    return this.request(`/admin/notifications/${part}/events/${encodeURIComponent(id)}`, { method: 'PUT', body: JSON.stringify(body) });
  }

  async openApprovalLink(token: string): Promise<ApprovalAnswer> {
    return this.request('/approvals/link/open', { method: 'POST', body: JSON.stringify({ token }), cache: 'no-store' });
  }

  async decideApprovalLink(token: string, action: 'APPROVE' | 'DECLINE', reason: string | null): Promise<ApprovalAnswer> {
    return this.request('/approvals/link/decide', { method: 'POST', body: JSON.stringify({ token, action, reason }), cache: 'no-store' });
  }

  async getLicensing(): Promise<LicensingView> {
    return this.request('/licensing');
  }

  async getTechnicalException(packageId: string): Promise<TechnicalExceptionDetail> {
    return this.request(`/technical-exceptions/${packageId}`);
  }

  async retryTechnicalException(packageId: string): Promise<{ packageId: string; status: string }> {
    return this.request(`/technical-exceptions/${packageId}/retry`, { method: 'POST' });
  }

  /** Task 0297: how many cases stopped as too busy (LV-PRC-012) since a time, still stopped; IT Admin only. */
  async readingBusyCount(since: string): Promise<{ since: string; count: number; more: boolean; lvCode: string }> {
    return this.request(`/technical-exceptions/reading-busy?since=${encodeURIComponent(since)}`);
  }

  /** Task 0297: retries exactly the counted cases (refused when the number has changed since). */
  async readingBusyRetry(since: string, expectedCount: number): Promise<{ retried: number; notRetried: number }> {
    return this.request('/technical-exceptions/reading-busy/retry', {
      method: 'POST', body: JSON.stringify({ since, expectedCount }),
    });
  }

  async searchSupportIncidents(params: {
    businessIdentifier?: string;
    incidentId?: string;
    correlationId?: string;
    packageId?: string;
    documentId?: string;
    stage?: string;
    reasonCode?: string;
    status?: string;
    businessOutcome?: string;
    businessContinuityUsed?: boolean;
    retryable?: boolean;
    from?: string;
    to?: string;
    tenantId?: string;
    page?: number;
    size?: number;
  } = {}): Promise<SupportIncidentSearchPage> {
    const query = new URLSearchParams();
    Object.entries(params).forEach(([key, value]) => {
      if (value !== undefined && value !== null && value !== '') query.set(key, String(value));
    });
    const suffix = query.toString() ? `?${query.toString()}` : '';
    return this.request(`/support/incidents${suffix}`);
  }

  async getSupportIncident(incidentId: string, tenantId?: string): Promise<SupportIncidentDetail> {
    const suffix = tenantId ? `?tenantId=${encodeURIComponent(tenantId)}` : '';
    return this.request(`/support/incidents/${incidentId}${suffix}`);
  }

  async actOnSupportIncident(incidentId: string, body: { action: string; holdDays?: number; resolutionCode?: string }, tenantId?: string): Promise<{ incidentId: string; packageId: string; action: string; status: string }> {
    const suffix = tenantId ? `?tenantId=${encodeURIComponent(tenantId)}` : '';
    return this.request(`/support/incidents/${incidentId}/actions${suffix}`, {
      method: 'POST',
      body: JSON.stringify(body),
    });
  }

  /** Task 0108: this person's View menu choices on the Cases page, kept on the server, and what the entity offers. */
  async getCaseView(): Promise<CaseView> {
    return this.request('/me/case-view');
  }

  /** Task 0108: saves the View menu; anything the entity doesn't offer is refused whole (LV-CFG-001). */
  async saveCaseView(settings: CaseViewSettings): Promise<CaseView> {
    return this.request('/me/case-view', { method: 'PUT', body: JSON.stringify(settings) });
  }

  /**
   * Task 0111: every case the dashboard shows (the server leaves out the ones it hides), page by page, so the counts are
   * true. Stops at 50 pages (5,000 cases); the server lists them oldest first, in an order stable across pages.
   */
  async listPackages(): Promise<PackageSummary[]> {
    const pageSize = 100;
    const all: PackageSummary[] = [];
    for (let page = 0; page < 50; page += 1) {
      const batch = await this.request<PackageSummary[]>(`/packages?dashboard=true&offset=${page * pageSize}&limit=${pageSize}`);
      if (!Array.isArray(batch)) return batch;
      all.push(...batch);
      if (batch.length < pageSize) break;
    }
    return all;
  }

  // --- Export jobs (tasks 0027/0028 API, task 0029 screens) ---

  async getWaitingForYou(): Promise<WaitingForYou> {
    return this.request('/export-jobs/waiting-for-you');
  }

  async resendExportJobs(jobIds: string[]): Promise<Array<{ jobId: string; status: string | null; lvCode: string | null; saved: boolean }>> {
    return this.request('/export-jobs/resend', { method: 'POST', body: JSON.stringify({ jobIds }) });
  }

  async resendAllExportJobs(destinationId: string): Promise<{ destinationId: string; queued: number; jobIds: string[] }> {
    return this.request('/export-jobs/resend-all', { method: 'POST', body: JSON.stringify({ destinationId }) });
  }

  async getCaseExport(packageId: string): Promise<CaseExport> {
    return this.request(`/packages/${packageId}/export-jobs`);
  }

  async getExportNeedsIt(): Promise<NeedsIt> {
    return this.request('/support/export-jobs/needs-it');
  }

  async getExportDestinations(): Promise<ExportDestinationView[]> {
    return this.request('/support/export-destinations');
  }

  async getExportAlert(): Promise<ReachabilityAlert> {
    return this.request('/support/export-destinations/alert');
  }

  /** Task 0116: whether processing waits for the AI servers, since when, and how many of the entity's cases. */
  async getProcessingPause(): Promise<{ pausedSince: string | null; reasonCode: string | null; casesWaiting: number }> {
    return this.request('/operations/processing-pause');
  }

  async retryExportGroup(destinationId: string | null, code: string): Promise<Array<{ jobId: string; status: string | null }>> {
    return this.request('/support/export-jobs/retry-group', { method: 'POST', body: JSON.stringify({ destinationId, code }) });
  }

  async setExportDestinationWorking(destinationId: string): Promise<{ destinationId: string; state: string }> {
    return this.request(`/support/export-destinations/${destinationId}/working`, { method: 'POST' });
  }

  async checkExportDestinationNow(destinationId: string): Promise<{ destinationId: string; passed: boolean; resumed: boolean; state: string }> {
    return this.request(`/support/export-destinations/${destinationId}/check`, { method: 'POST' });
  }

  async getExportRetention(): Promise<RetentionSettings> {
    return this.request('/business-admin/export-retention');
  }

  async updateExportRetention(body: { masterHours: number | null; splitDestinations: Array<{ destinationId: string; hours: number | null }> }): Promise<RetentionSettings> {
    return this.request('/business-admin/export-retention', { method: 'PUT', body: JSON.stringify(body) });
  }

  /** The years the records about the work are kept (Business admin sets, IT reads). */
  async getRecordRetention(): Promise<RecordRetention> {
    return this.request('/business-admin/record-retention');
  }

  /** Counts only: what the next daily clean-up would erase with these years. */
  async getRecordRetentionDue(years: number): Promise<RecordRetentionDue> {
    return this.request(`/business-admin/record-retention/due?years=${encodeURIComponent(String(years))}`);
  }

  /** fewerYearsUnderstood: the Business admin confirmed what fewer years erase now; the server asks for it too. */
  async updateRecordRetention(years: number, fewerYearsUnderstood = false): Promise<RecordRetention> {
    return this.request('/business-admin/record-retention', { method: 'PUT', body: JSON.stringify({ years, fewerYearsUnderstood }) });
  }

  async getPackage(packageId: string): Promise<PackageDetail> {
    const detail = await this.request<PackageDetail>(`/packages/${packageId}`);
    return {
      ...detail,
      // The detail endpoint historically omitted documentCount even though the
      // dashboard summary includes it. Derive it defensively so the UI never
      // renders "Documents (undefined)" while remaining compatible with a
      // future API response that includes the field explicitly.
      documentCount: Number.isFinite(detail.documentCount) ? detail.documentCount : (detail.documents?.length ?? 0),
    };
  }

  async getPackageLifecycle(packageId: string): Promise<PackageLifecycleSummary> {
    return this.request(`/packages/${packageId}/lifecycle`);
  }

  async reprocessPackage(packageId: string): Promise<{ packageId: string; status: string; nextExportCycle: number }> {
    return this.request(`/packages/${packageId}/reprocess`, { method: 'POST' });
  }

  /** Task 0076: whether bulk approval is on, and which of these cases this person reviewed (they can't be selected). */
  async bulkApprovalOffer(packageIds: readonly string[]): Promise<{ enabled: boolean; maximum: number; reviewedByYou: string[] }> {
    return this.request('/bulk-approval/offer', { method: 'POST', body: JSON.stringify({ packageIds }) });
  }

  /** Task 0076: each case is approved as its own action; one that fails has its reason. */
  async bulkApprove(packageIds: readonly string[]): Promise<{ packageId: string; approved: boolean; reasonCode?: string | null }[]> {
    return this.request('/bulk-approval', { method: 'POST', body: JSON.stringify({ packageIds }) });
  }

  /** Task 0071: ends the case as Rejected. The reason is an LV code of the fixed list. */
  async rejectCase(packageId: string, step: 'review' | 'approval', reasonCode: string): Promise<{ packageId: string; status: string; reasonCode: string }> {
    return this.request(`/packages/${packageId}/${step}/reject`, { method: 'POST', body: JSON.stringify({ reasonCode }) });
  }

  async approvePackageDelivery(packageId: string): Promise<{ packageId: string; status: string }> {
    return this.request(`/packages/${packageId}/approve-delivery`, { method: 'POST' });
  }


  async extendTechnicalHold(packageId: string, holdHoursFromNow: number): Promise<PackageLifecycleSummary> {
    return this.request(`/packages/${packageId}/technical-hold`, {
      method: 'POST',
      body: JSON.stringify({ holdHoursFromNow }),
    });
  }

  async createPackage(data: CreatePackageRequest): Promise<PackageStatusResult> {
    return this.request('/packages', {
      method: 'POST',
      body: JSON.stringify(data),
    });
  }

  async uploadDocument(packageId: string, file: File): Promise<DocumentUploadResult> {
    const formData = new FormData();
    formData.append('file', file);

    const url = `${this.baseUrl}/packages/${packageId}/documents`;
    const endWrite = beginWrite();
    try {
      const response = await fetch(url, {
        method: 'POST',
        headers: await baseHeaders(),
        body: formData,
      });

      if (!response.ok) {
        let error: ApiError = { message: 'Upload failed' };
        try {
          error = await response.json();
        } catch {
          error.message = `HTTP ${response.status}: ${response.statusText}`;
        }
        throw error;
      }
      return await response.json();
    } finally {
      endWrite();
    }
  }

  async submitPackage(packageId: string): Promise<PackageStatusResult> {
    return this.request(`/packages/${packageId}/submit`, { method: 'POST' });
  }

  async finalizePackage(packageId: string): Promise<PackageStatusResult> {
    return this.request(`/packages/${packageId}/finalize`, { method: 'POST' });
  }

  // --- Focused Manual Review ---

  async listReviewItems(limit = 50, packageId?: string): Promise<FocusedReviewQueue> {
    const params = new URLSearchParams({ limit: String(limit) });
    if (packageId) params.set('packageId', packageId);
    return this.request(`/review-items?${params.toString()}`);
  }

  /** Task 0186: the cases in Review, 50 a page; {@code after} is the place the previous page gave. */
  async listReviewCases(after?: string | null): Promise<ReviewCasesPage> {
    return this.request(after ? `/review-cases?after=${encodeURIComponent(after)}` : '/review-cases');
  }

  /** Task 0186: "Finish this page": covers the named open values of one page; each is audited on its own. */
  async finishReviewPage(documentId: string, pageNumber: number, findingIds: readonly string[], nothingElseReadable = false): Promise<FinishPageResult> {
    return this.request('/review-items/finish-page', { method: 'POST', body: JSON.stringify({ documentId, pageNumber, findingIds, nothingElseReadable }) });
  }

  async getReviewPagePreview(findingId: string): Promise<ReviewPagePreview> {
    const url = `${this.baseUrl}/review-items/${findingId}/page-preview`;
    const response = await fetch(url, {
      headers: { ...(await baseHeaders()), Accept: 'image/png, application/json' },
      cache: 'no-store',
      // Task 0101: a page that never comes is shown as failed, with Try again, not as an endless spinner.
      signal: AbortSignal.timeout(PAGE_PREVIEW_TIMEOUT_MS),
    });
    if (!response.ok) {
      const raw = await response.text();
      let parsed: ApiError | null = null;
      if (raw) {
        try {
          parsed = JSON.parse(raw) as ApiError;
        } catch {
          // Some container/security failures may return a non-JSON 4xx body.
        }
      }
      // Task 0023 D5: keep the HTTP status with the body, as request() does, so REVIEW_ALREADY_DECIDED (409) is recognised.
      if (parsed?.message || parsed?.errorCode) throw { ...parsed, httpStatus: response.status };
      throw { message: `HTTP ${response.status}: ${response.statusText}`, httpStatus: response.status };
    }
    const pageNumber = Number(response.headers.get('X-Review-Page-Number'));
    return {
      blob: await response.blob(),
      pageNumber: Number.isFinite(pageNumber) && pageNumber > 0 ? pageNumber : 0,
    };
  }

  async confirmReviewItem(
    findingId: string,
    boundingBox?: ReviewBoundingBox,
    reason = 'Reviewer confirmed sensitive content'
  ): Promise<ReviewResolutionResult> {
    return this.request(`/review-items/${findingId}/confirm`, {
      method: 'POST',
      body: JSON.stringify({ reason, boundingBox: boundingBox || null }),
    });
  }

  /** Task 0074: an unreadable page was checked by hand; each box is redacted. */
  async checkReviewPage(findingId: string, boxes: readonly ReviewBoundingBox[]): Promise<ReviewResolutionResult> {
    return this.request(`/review-items/${findingId}/page-checked`, { method: 'POST', body: JSON.stringify({ reviewed: true, boxes }) });
  }

  async dismissReviewItem(
    findingId: string,
    reason = 'Reviewer marked item as not sensitive',
    /** Task 0258: the tick "I checked, there is no <kind> here", needed for a finding with no place. */
    checkedNoValue = false
  ): Promise<ReviewResolutionResult> {
    return this.request(`/review-items/${findingId}/dismiss`, {
      method: 'POST',
      body: JSON.stringify(checkedNoValue ? { reason, checkedNoValue } : { reason }),
    });
  }

  // --- Business continuity manual fallback ---

  /** Task 0151: also the reference IT was given for the stopped case ("IT has been told"), empty when none. */
  async getManualFallbackEligibility(packageId: string): Promise<{ eligible: boolean; reason: string; itReference?: string }> {
    return this.request(`/packages/${packageId}/manual-fallback/eligibility`);
  }

  async startManualFallback(packageId: string): Promise<ManualFallbackDetail> {
    return this.request(`/packages/${packageId}/manual-fallback/start`, { method: 'POST' });
  }

  async getManualFallback(packageId: string): Promise<ManualFallbackDetail> {
    return this.request(`/packages/${packageId}/manual-fallback`);
  }

  async getManualFallbackPagePreview(
    packageId: string,
    documentId: string,
    pageNumber: number
  ): Promise<ManualFallbackPagePreview> {
    const url = `${this.baseUrl}/packages/${packageId}/manual-fallback/documents/${documentId}/pages/${pageNumber}/preview`;
    const response = await fetch(url, {
      headers: { ...(await baseHeaders()), Accept: 'image/png, application/json' },
      cache: 'no-store',
      // Task 0101: a page that never comes is shown as failed, with Try again, not as an endless spinner.
      signal: AbortSignal.timeout(PAGE_PREVIEW_TIMEOUT_MS),
    });
    if (!response.ok) {
      const raw = await response.text();
      let parsed: ApiError | null = null;
      if (raw) {
        try { parsed = JSON.parse(raw) as ApiError; } catch { /* non-JSON security/container response */ }
      }
      // Task 0023 D5: keep the HTTP status with the body, as request() does, so REVIEW_ALREADY_DECIDED (409) is recognised.
      if (parsed?.message || parsed?.errorCode) throw { ...parsed, httpStatus: response.status };
      throw { message: `HTTP ${response.status}: ${response.statusText}`, httpStatus: response.status };
    }
    const resolvedPage = Number(response.headers.get('X-Manual-Page-Number'));
    return {
      blob: await response.blob(),
      pageNumber: Number.isFinite(resolvedPage) && resolvedPage > 0 ? resolvedPage : pageNumber,
    };
  }

  async addManualFallbackRegion(
    packageId: string,
    documentId: string,
    pageNumber: number,
    entityType: string,
    boundingBox: ReviewBoundingBox
  ): Promise<ManualFallbackRegion> {
    return this.request(`/packages/${packageId}/manual-fallback/regions`, {
      method: 'POST',
      body: JSON.stringify({ documentId, pageNumber, entityType, boundingBox }),
    });
  }

  async removeManualFallbackRegion(packageId: string, findingId: string): Promise<void> {
    await this.request(`/packages/${packageId}/manual-fallback/regions/${findingId}`, { method: 'DELETE' });
  }

  async submitManualFallback(packageId: string, reviewAttested: boolean): Promise<PackageStatusResult> {
    return this.request(`/packages/${packageId}/manual-fallback/submit`, {
      method: 'POST',
      body: JSON.stringify({ reviewAttested }),
    });
  }

  // Legacy original/vault access workflow is intentionally not part of the V1 UI.

  async downloadRedactedArtifact(documentId: string): Promise<Blob> {
    const url = `${this.baseUrl}/documents/${documentId}/artifacts/redacted/content`;
    const response = await fetch(url, { headers: await baseHeaders() });
    if (!response.ok) {
      let error: ApiError = { message: 'Download failed' };
      try {
        error = await response.json();
      } catch {
        error.message = `HTTP ${response.status}: ${response.statusText}`;
      }
      throw error;
    }
    return response.blob();
  }



  // --- Audit ---

  async listAuditRecords(filters?: Record<string, string>): Promise<AuditRecordResult[]> {
    const params = new URLSearchParams();
    if (filters) {
      Object.entries(filters).forEach(([key, value]) => {
        if (value) params.append(key, value);
      });
    }
    const query = params.toString() ? `?${params.toString()}` : '';
    return this.request(`/audit-records${query}`);
  }

  /**
   * U022: POST /compliance-reports. Returns the PDF and the server's Content-Disposition only; the caller downloads it
   * and keeps nothing (no file, response or hash) afterwards.
   */
  async createComplianceReport(body: object): Promise<{ pdf: Blob; disposition: string | null }> {
    const response = await this.request<Response>('/compliance-reports', {
      method: 'POST', headers: { Accept: 'application/pdf' }, body: JSON.stringify(body), cache: 'no-store',
    });
    return { pdf: await response.blob(), disposition: response.headers.get('content-disposition') };
  }

  /** Task 0294 (R7): a delivered document's redaction record(s), newest delivery first; recorded false: not recorded. */
  async redactionRecordOfDocument(documentId: string): Promise<RedactionRecordsOfDocument> {
    return this.request(`/redaction-records/documents/${encodeURIComponent(documentId)}`, { cache: 'no-store' });
  }

  /** Task 0294: which documents of a case have a redaction record. */
  async redactionRecordsOfCase(caseId: string): Promise<RedactionRecordOfCase[]> {
    return this.request(`/redaction-records/cases/${encodeURIComponent(caseId)}`, { cache: 'no-store' });
  }

  /** Task 0294: the record's PDF (the newest delivery's, or one cycle's). */
  async redactionRecordPdf(documentId: string, cycle?: number): Promise<{ pdf: Blob; disposition: string | null }> {
    const query = cycle === undefined ? '' : `?cycle=${cycle}`;
    const response = await this.request<Response>(`/redaction-records/documents/${encodeURIComponent(documentId)}/pdf${query}`, {
      method: 'GET', headers: { Accept: 'application/pdf' }, cache: 'no-store',
    });
    return { pdf: await response.blob(), disposition: response.headers.get('content-disposition') };
  }

  /** Task 0041: the entity's sign-in access changes (platform-identity grant history), newest first, read-only. */
  async listGrantHistory(range: { from?: string; to?: string }): Promise<GrantHistoryRow[]> {
    const params = new URLSearchParams();
    if (range.from) params.append('from', range.from);
    if (range.to) params.append('to', range.to);
    const query = params.toString() ? `?${params.toString()}` : '';
    return this.request(`/audit-records/grant-history${query}`);
  }

  /** Task 0019 A1: how many records the full audit trail appendix would print for the period. */
  async auditRecordCount(query: Record<string, string>, signal?: AbortSignal): Promise<{ count: number }> {
    const params = new URLSearchParams(query);
    return this.request(`/audit-records/count?${params.toString()}`, { cache: 'no-store', signal });
  }

  async exportAuditRecords(filters: Record<string, string>, format: 'csv' | 'json'): Promise<Blob> {
    const params = new URLSearchParams({ ...filters, format });
    const response = await fetch(`${this.baseUrl}/audit-records/export?${params.toString()}`, { headers: await baseHeaders() });
    if (!response.ok) {
      let error: ApiError = { message: 'Audit export failed' };
      try { error = await response.json(); } catch { error.message = `HTTP ${response.status}: ${response.statusText}`; }
      throw error;
    }
    return response.blob();
  }

  /** Task 0274: this entity's own watched folders and how each was last read. */
  async listEntityWatchedFolders(): Promise<EntityWatchedFolderStatus[]> {
    return this.request('/platform-admin/watched-folders');
  }

  async scanEntityWatchedFolder(connectionId: string): Promise<{ discovered: number; waitingForTrigger: number; accepted: number; rejected: number; duplicates: number; outcome?: string | null }> {
    return this.request(`/platform-admin/watched-folders/${encodeURIComponent(connectionId)}/scan`, { method: 'POST' });
  }

  async getEntityWatchedFolderSettings(connectionId: string): Promise<WatchedFolderSettings> {
    return this.request(`/platform-admin/watched-folders/${encodeURIComponent(connectionId)}/settings`);
  }

  /** Task 0293: the folder's trigger file mapping, its versions, go back and Test. */
  async getTriggerMapping(connectionId: string): Promise<TriggerMapping> {
    return this.request(`/platform-admin/watched-folders/${encodeURIComponent(connectionId)}/trigger-mapping`);
  }

  async saveTriggerMapping(connectionId: string, mapping: TriggerMapping): Promise<TriggerMapping> {
    return this.request(`/platform-admin/watched-folders/${encodeURIComponent(connectionId)}/trigger-mapping`, { method: 'PUT', body: JSON.stringify(mapping) });
  }

  async getTriggerMappingFields(connectionId: string): Promise<MappableField[]> {
    return this.request(`/platform-admin/watched-folders/${encodeURIComponent(connectionId)}/trigger-mapping/fields`);
  }

  async getTriggerMappingVersions(connectionId: string): Promise<TriggerMapping[]> {
    return this.request(`/platform-admin/watched-folders/${encodeURIComponent(connectionId)}/trigger-mapping/versions`);
  }

  async restoreTriggerMapping(connectionId: string, version: number): Promise<TriggerMapping> {
    return this.request(`/platform-admin/watched-folders/${encodeURIComponent(connectionId)}/trigger-mapping/versions/${version}/restore`, { method: 'POST' });
  }

  /** Task 0304: the sample as pasted text, or as a file's bytes in base64 (so an .xlsx is sent as it is). */
  async testTriggerMapping(connectionId: string, mapping: TriggerMapping, sample: string | { base64: string }, dropNames?: string[]): Promise<TriggerMappingTestResult> {
    const body = {
      ...(typeof sample === 'string' ? { mapping, sample } : { mapping, sampleBase64: sample.base64 }),
      ...(dropNames && dropNames.length ? { dropNames } : {}),
    };
    return this.request(`/platform-admin/watched-folders/${encodeURIComponent(connectionId)}/trigger-mapping/test`, { method: 'POST', body: JSON.stringify(body) });
  }

  /** Task 0304: "Start from an example": what an example trigger file holds. Nothing is stored. */
  /** Task 0308: a migration source's work lists, newest first. */
  async listWorkLists(connectionId: string): Promise<WorkList[]> {
    return this.request(`/integrations/${encodeURIComponent(connectionId)}/work-lists`);
  }

  async discoverWorkList(connectionId: string, fileBase64: string): Promise<TriggerDiscovery> {
    return this.request(`/integrations/${encodeURIComponent(connectionId)}/work-lists/discover`, { method: 'POST', body: JSON.stringify({ fileBase64 }) });
  }

  /** Reads the list and says what would be fetched; nothing is saved. */
  async checkWorkList(connectionId: string, upload: WorkListUpload): Promise<WorkListCheck> {
    return this.request(`/integrations/${encodeURIComponent(connectionId)}/work-lists/check`, { method: 'POST', body: JSON.stringify(upload) });
  }

  async uploadWorkList(connectionId: string, upload: WorkListUpload): Promise<WorkListCheck> {
    return this.request(`/integrations/${encodeURIComponent(connectionId)}/work-lists`, { method: 'POST', body: JSON.stringify(upload) });
  }

  async changeWorkList(connectionId: string, listId: string, action: 'pause' | 'resume' | 'cancel'): Promise<WorkList> {
    return this.request(`/integrations/${encodeURIComponent(connectionId)}/work-lists/${encodeURIComponent(listId)}/${action}`, { method: 'POST' });
  }

  /** Every row with its state and reason, as CSV. */
  async downloadWorkListReconciliation(connectionId: string, listId: string): Promise<Blob> {
    const response = await this.request<Response>(`/integrations/${encodeURIComponent(connectionId)}/work-lists/${encodeURIComponent(listId)}/reconciliation`);
    return response.blob();
  }

  async discoverTriggerMapping(connectionId: string, base64: string): Promise<TriggerDiscovery> {
    return this.request(`/platform-admin/watched-folders/${encodeURIComponent(connectionId)}/trigger-mapping/discover`, { method: 'POST', body: JSON.stringify({ sampleBase64: base64 }) });
  }

  async updateEntityWatchedFolderSettings(connectionId: string, sensitivityLevel: string): Promise<WatchedFolderSettings> {
    return this.request(`/platform-admin/watched-folders/${encodeURIComponent(connectionId)}/settings`, { method: 'PUT', body: JSON.stringify({ sensitivityLevel }) });
  }
}

export const apiClient = new ApiClient();
