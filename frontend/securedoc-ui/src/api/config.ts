import { getValidAccessToken, isLocalSecurityMode } from './auth';
import { selectedOidcTenant } from './tenantContext';
import { isEntityId, localEntityGone as gone, localEntityOf } from '../security/localEntity';

export const API_BASE_URL = '/api/v1';
export const DEFAULT_TENANT_ID = '30216241-b724-5a3a-aef3-3034fd546d17';
export const DEFAULT_ACTOR_ID = '00000000-0000-0000-0000-000000000099';
export const DEFAULT_ACTOR_ROLES = 'DOCUMENT_PROCESSOR';

let currentRoles = DEFAULT_ACTOR_ROLES;

/**
 * Task 0272 (design chat 2026-12-07 01:03): local test mode's entity, picked in the account menu. Only in LOCAL mode;
 * the demo entity unless another was picked (kept for this browser tab). The server lists the entities only in LOCAL
 * mode of a development build (`GET /local/entities`, 404 anywhere else).
 */
export const LOCAL_ENTITY_KEY = 'lexavault.local.entity';

/** The entity sent in local mode: the picked one, else the demo entity. */
export function localEntity(): string {
  return localEntityOf(typeof sessionStorage === 'undefined' ? null : sessionStorage.getItem(LOCAL_ENTITY_KEY), DEFAULT_TENANT_ID);
}

export function localEntityGone(picked: string, choices: { id: string }[]): boolean {
  return gone(picked, DEFAULT_TENANT_ID, choices);
}

/** Picks the entity (null: back to the demo entity); the caller reloads, so nothing of the other entity stays on screen. */
export function setLocalEntity(entityId: string | null): void {
  if (!isLocalSecurityMode()) return;
  if (entityId === null || entityId === DEFAULT_TENANT_ID) { sessionStorage.removeItem(LOCAL_ENTITY_KEY); return; }
  if (!isEntityId(entityId)) throw new Error('Invalid entity identifier');
  sessionStorage.setItem(LOCAL_ENTITY_KEY, entityId);
}
let currentCapabilities: string[] = [];

export function setCurrentRoles(roles: string) { currentRoles = roles; }
export function getCurrentRoles(): string { return currentRoles; }
export function setCurrentCapabilities(capabilities: string[]) { currentCapabilities = [...capabilities]; }
export function getCurrentCapabilities(): string[] { return [...currentCapabilities]; }
export function hasCurrentCapability(capability: string): boolean { return currentCapabilities.includes(capability); }

export function generateCorrelationId(): string {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) return crypto.randomUUID();
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

async function identityHeaders(): Promise<Record<string, string>> {
  if (isLocalSecurityMode()) {
    return {
      'X-Tenant-Id': localEntity(),
      'X-Actor-Id': DEFAULT_ACTOR_ID,
      'X-Actor-Roles': currentRoles,
    };
  }
  const token = await getValidAccessToken();
  if (!token) return {};
  const selectedTenant = selectedOidcTenant();
  return selectedTenant ? { Authorization: `Bearer ${token}`, 'X-Selected-Tenant-Id': selectedTenant }
    : { Authorization: `Bearer ${token}` };
}

export async function defaultHeaders(): Promise<Record<string, string>> {
  return { 'Content-Type': 'application/json', ...(await identityHeaders()), 'X-Correlation-Id': generateCorrelationId() };
}

export async function baseHeaders(): Promise<Record<string, string>> {
  return { ...(await identityHeaders()), 'X-Correlation-Id': generateCorrelationId() };
}
