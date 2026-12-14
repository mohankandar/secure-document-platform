import { lazy, Suspense, useEffect, useState, type ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';
import { DEFAULT_TENANT_ID, getCurrentRoles, localEntity, localEntityGone, setCurrentRoles, setCurrentCapabilities, setLocalEntity } from './api/config';
import { apiClient } from './api/client';
import { selectedOidcTenant, setSelectedOidcTenant, TENANT_CONTEXT_CHANGED_EVENT } from './api/tenantContext';
import { beginOidcLogin, clearOidcSession, endOidcSession, getAccessToken, handleOidcCallback, isLocalSecurityMode, OIDC_SESSION_EXPIRED_EVENT, SignInSettingsError, signedInIdentity } from './api/auth';
import { SIGN_IN_SETTINGS_MESSAGE } from './api/runtimeSignIn';
import type { CurrentUser, TenantChoice } from './types';
import { BrandingProvider } from './branding/BrandingContext';
import { BrandLoader } from './studio/BrandLoader';
const CaseFileApp = lazy(() => import('./studio/CaseFileApp'));
// The "no access" screen in the Case File design (UI task U013); loaded only when someone is refused.
const NoAccess = lazy(() => import('./studio/NoAccess'));
// The entity chooser in the Case File design, so it follows the dark setting before sign-in (task 0022 A3).
const EntityChooser = lazy(() => import('./studio/EntityChooser'));
// The sign-in screen in the Case File design, so it follows the dark setting too (task 0023 A2).
const SignIn = lazy(() => import('./studio/SignIn'));

/** The server lists no organization for this account: a refusal, the same as a 403 from /me (owner's decision, U013). */
class NoOrganizationError extends Error {}

/**
 * U027 (WCAG 1.3.1, 2.4.2): the sign-in and entity chooser screens, markup only. One `main` landmark, the product
 * name, and a page title per screen. No sign-in or session logic lives here.
 */
const PRODUCT_NAME = 'LexaVault';
const SIGN_IN_TITLE = `Sign in · ${PRODUCT_NAME}`;
const CHOOSE_ENTITY_TITLE = `Choose an entity · ${PRODUCT_NAME}`;

function AuthScreen({ title, children }: { title: string; children: ReactNode }) {
  useEffect(() => { document.title = title; }, [title]);
  return <main className="auth-shell"><div className="auth-card">{children}</div></main>;
}

export default function App() {
  const navigate = useNavigate();
  const localMode = isLocalSecurityMode();
  const [selectedRole, setSelectedRole] = useState(getCurrentRoles());
  const [currentUser, setCurrentUser] = useState<CurrentUser | null>(null);
  const [authLoading, setAuthLoading] = useState(!localMode);
  const [authError, setAuthError] = useState('');
  const [authDenied, setAuthDenied] = useState(false);
  // Task 0025: the LV code of the refusal (the server's 403 body); NoAccess shows LV-AUT-002 when there is none.
  const [deniedCode, setDeniedCode] = useState<string | null>(null);
  const [tenantChoices, setTenantChoices] = useState<TenantChoice[]>([]);
  const [switchingTenant, setSwitchingTenant] = useState(false);

  useEffect(() => {
    if (localMode) return;
    const onTenantChange = () => {
      setCurrentUser(null);
      setCurrentCapabilities([]);
      setCurrentRoles('DOCUMENT_PROCESSOR');
    };
    window.addEventListener(TENANT_CONTEXT_CHANGED_EVENT, onTenantChange);
    return () => window.removeEventListener(TENANT_CONTEXT_CHANGED_EVENT, onTenantChange);
  }, [localMode]);

  useEffect(() => {
    if (localMode) return;
    const onSessionExpired = () => {
      setCurrentCapabilities([]);
      setCurrentRoles('DOCUMENT_PROCESSOR');
      setCurrentUser(null);
      setTenantChoices([]);
      setAuthDenied(false);
      setAuthError('Your organization session has expired. Sign in again to continue.');
    };
    window.addEventListener(OIDC_SESSION_EXPIRED_EVENT, onSessionExpired);
    return () => window.removeEventListener(OIDC_SESSION_EXPIRED_EVENT, onSessionExpired);
  }, [localMode]);

  useEffect(() => {
    if (localMode) return;
    let active = true;
    const load = async () => {
      try {
        console.info('[LexaVault OIDC] Starting production-session verification.');
        await handleOidcCallback();
        if (!getAccessToken()) {
          console.info('[LexaVault OIDC] No access token is available after callback processing.');
          if (active) setAuthLoading(false);
          return;
        }
        console.info('[LexaVault OIDC] Access token is present; validating it with /api/v1/me. Token value is intentionally not logged.');
        // Discovery can run before tenant selection. Older single-tenant servers
        // reject this optional endpoint, in which case existing /me behavior remains.
        let landed: TenantChoice[] | null = null;
        try {
          const choices = await apiClient.getAvailableOidcTenants();
          // A run that is no longer the active one (e.g. the first React.StrictMode mount) must not
          // change the tenant selection: that would make the active run's in-flight requests stale.
          if (!active) return;
          if (choices.length === 0) {
            throw new NoOrganizationError('No authorized ACTIVE organization is available for this account.');
          }
          const currentSelection = selectedOidcTenant();
          if (currentSelection && !choices.some((choice) => choice.tenantId === currentSelection)) {
            setSelectedOidcTenant(null);
          }
          if (choices.length === 1) setSelectedOidcTenant(choices[0].tenantId);
          else if (!selectedOidcTenant()) {
            // Task 0058: land on the entity used last; the chooser only when there is none, or it is not allowed any more.
            // It is one of the server's own choices for this person, and the server checks it again on every request.
            const last = choices.find((choice) => choice.lastUsed);
            if (!last) {
              if (active) setTenantChoices(choices);
              return;
            }
            setSelectedOidcTenant(last.tenantId);
            landed = choices;
          }
        } catch (discoveryError) {
          // Only an unsupported discovery route can fall back to the legacy /me flow.
          // Network failures, invalid responses and authorization failures must not
          // silently enter a workspace with an unverified tenant selection.
          const status = typeof discoveryError === 'object' && discoveryError !== null && 'httpStatus' in discoveryError
            ? Number((discoveryError as { httpStatus?: number }).httpStatus) : undefined;
          if (discoveryError instanceof NoOrganizationError || (status !== 403 && status !== 404)) throw discoveryError;
        }
        let user: CurrentUser;
        try {
          user = await apiClient.getCurrentUser();
        } catch (entryError) {
          // The entity used last is refused after all (suspended a moment ago, say): the person chooses.
          if (!landed || !active || (entryError as { httpStatus?: number })?.httpStatus !== 403) throw entryError;
          setSelectedOidcTenant(null);
          setTenantChoices(landed);
          return;
        }
        console.info('[LexaVault OIDC] Production session verified.', { roles: user.roles, capabilityCount: (user.capabilities || []).length });
        if (active) {
          setCurrentUser(user);
          setCurrentRoles(user.roles.join(','));
          setCurrentCapabilities(user.capabilities || []);
        }
      } catch (error) {
        // Only the active run may clear the session or report a failure.
        if (!active) return;
        console.error('[LexaVault OIDC] Production-session verification failed.', error);
        const status = typeof error === 'object' && error !== null && 'httpStatus' in error ? Number((error as { httpStatus?: number }).httpStatus) : undefined;
        if (status === 403 || error instanceof NoOrganizationError) {
          if (active) {
            const code = typeof error === 'object' && error !== null && 'code' in error ? (error as { code?: unknown }).code : undefined;
            setDeniedCode(typeof code === 'string' ? code : null);
            setAuthDenied(true);
            setAuthError('');
          }
        } else {
          clearOidcSession();
          if (active) { setAuthDenied(false); setAuthError(status === 401 ? 'Your organization session has expired or could not be verified. Please sign in again.' : 'Sign-in could not be completed. Please try again.'); }
        }
      } finally { if (active) setAuthLoading(false); }
    };
    void load();
    return () => { active = false; };
  }, [localMode]);

  useEffect(() => {
    if (!localMode) return;
    let active = true;
    setCurrentCapabilities([]);
    const loadLocalPrincipal = async () => {
      try {
        // Task 0272: an entity picked in local test mode that can no longer be picked goes back to the demo entity.
        if (localEntity() !== DEFAULT_TENANT_ID && localEntityGone(localEntity(), await apiClient.getLocalEntities())) setLocalEntity(null);
        const user = await apiClient.getCurrentUser();
        if (active) { setCurrentUser(user); setCurrentCapabilities(user.capabilities || []); }
      } catch { if (active) setCurrentUser(null); }
    };
    void loadLocalPrincipal();
    return () => { active = false; };
  }, [localMode, selectedRole]);

  const handleRoleChange = (value: string) => {
    setCurrentCapabilities([]); setCurrentUser(null); setCurrentRoles(value); setSelectedRole(value);
  };

  // One implementation of changing organization, shared by the sign-in chooser and the Case File switch. The server is asked first, so a refused choice changes nothing on screen.
  const listSwitchableTenants = async (): Promise<TenantChoice[] | null> => {
    const choices = await apiClient.getAvailableOidcTenants();
    if (choices.length < 2 || !choices.some((choice) => choice.tenantId === selectedOidcTenant())) return null;
    return choices;
  };

  const applyUser = (user: CurrentUser) => {
    setCurrentUser(user);
    setCurrentRoles(user.roles.join(','));
    setCurrentCapabilities(user.capabilities || []);
  };

  const enterTenant = async (tenantId: string): Promise<boolean> => {
    const previous = selectedOidcTenant();
    try {
      await apiClient.getCurrentUserForTenant(tenantId);
      // Recorded before anything changes on screen: a switch that can't be recorded is not made.
      await apiClient.enteredEntity(tenantId);
    } catch {
      return false; // refused or unreachable: nothing has changed
    }
    setSwitchingTenant(true);
    try {
      // Changing the selection bumps the tenant-context revision, so the API client discards responses to any
      // request started for the previous organization, and TENANT_CONTEXT_CHANGED_EVENT clears the principal.
      // The server revalidates the new selection on this and every later request.
      setSelectedOidcTenant(tenantId);
      applyUser(await apiClient.getCurrentUser());
      setTenantChoices([]);
      navigate('/', { replace: true });
      return true;
    } catch {
      setSelectedOidcTenant(previous);
      if (previous) {
        try { applyUser(await apiClient.getCurrentUser()); } catch { /* normal session handling takes over */ }
      }
      return false;
    } finally {
      setSwitchingTenant(false);
    }
  };

  if (!localMode && authLoading) {
    return (
      <Suspense fallback={<AuthScreen title={SIGN_IN_TITLE}><h1>{PRODUCT_NAME}</h1><p>Verifying your session…</p></AuthScreen>}>
        <SignIn title={SIGN_IN_TITLE} message="Verifying your session…" />
      </Suspense>
    );
  }

  if (!localMode && switchingTenant && !currentUser) {
    return (
      <Suspense fallback={<AuthScreen title={CHOOSE_ENTITY_TITLE}><h1>{PRODUCT_NAME}</h1><p role="status">Switching entity…</p></AuthScreen>}>
        <SignIn title={CHOOSE_ENTITY_TITLE} message="Switching entity…" status />
      </Suspense>
    );
  }

  if (!localMode && !currentUser && tenantChoices.length > 1 && getAccessToken()) {
    const chooseTenant = async (tenantId: string) => {
      setAuthError('');
      const entered = await enterTenant(tenantId);
      if (!entered) setAuthError('Unable to enter that entity. Contact your administrator.');
    };
    return (
      <Suspense fallback={<AuthScreen title={CHOOSE_ENTITY_TITLE}><h1>{PRODUCT_NAME}</h1><p>Loading…</p></AuthScreen>}>
        <EntityChooser title={CHOOSE_ENTITY_TITLE} choices={tenantChoices} error={authError}
          onChoose={(tenantId) => void chooseTenant(tenantId)} />
      </Suspense>
    );
  }

  if (!localMode && !currentUser && authDenied) {
    // Signed in, but refused: the Case File no-access screen (UI spec finding 21, task U013). Only the look and the
    // words changed; the refusal and the session handling are as before.
    return (
      <Suspense fallback={<div className="auth-shell"><div className="auth-card"><p>Loading…</p></div></div>}>
        <NoAccess who={signedInIdentity()} code={deniedCode} onSignOut={() => void endOidcSession()} />
      </Suspense>
    );
  }

  if (!localMode && !currentUser) {
    return (
      <Suspense fallback={<AuthScreen title={SIGN_IN_TITLE}><h1>{PRODUCT_NAME}</h1><p>Loading…</p></AuthScreen>}>
        <SignIn title={SIGN_IN_TITLE} message="Sign in with your organization identity to continue." error={authError || undefined}
          action={{ label: authDenied ? 'Sign in with a different account' : 'Sign in', onClick: () => void beginOidcLogin(authDenied)
            // Task 0277: wrong or missing sign-in settings are said on this screen; other failures as before.
            .catch((failure: unknown) => { if (failure instanceof SignInSettingsError) setAuthError(SIGN_IN_SETTINGS_MESSAGE); else throw failure; }) }} />
      </Suspense>
    );
  }

  const signOut = () => {
    setCurrentCapabilities([]);
    setCurrentRoles('DOCUMENT_PROCESSOR');
    setCurrentUser(null);
    if (localMode) { clearOidcSession(); return; }
    void endOidcSession();
  };


  return (
    <BrandingProvider key={localMode ? 'local' : selectedOidcTenant() || 'oidc-unselected'}>
      {/* Task 0117: the Case File screens are the only screens. Until /me has answered (local mode), the workspace waits. */}
      {currentUser
        ? <Suspense fallback={<WorkspaceLoading />}>
            {/* Keyed by organization: a switch unmounts the whole workspace, including its private data cache. */}
            <CaseFileApp key={localMode ? 'local' : selectedOidcTenant() || 'oidc-unselected'} me={currentUser} onSignOut={signOut} localMode={localMode}
              selectedRole={selectedRole} onRoleChange={handleRoleChange}
              tenantSwitch={localMode ? undefined : { list: listSwitchableTenants, enter: enterTenant }} />
          </Suspense>
        : <WorkspaceLoading />}
    </BrandingProvider>
  );
}

/** Task 0262 (U9): app start waits for the workspace with the LexaVault mark (shown only past 300 ms). */
function WorkspaceLoading() {
  return <div className="cf cf-loader-page"><BrandLoader label="Loading workspace" /></div>;
}
