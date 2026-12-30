import { request as apiRequest } from '@playwright/test';

// Tokens come from the mock OAuth2 server in docker-compose (client-credentials flow). Nothing here is a real secret:
// the mock accepts any client secret, and the default below is a documented placeholder. Set E2E_CLIENT_SECRET when the
// suite is pointed at a token endpoint that checks it. See e2e-test.md, section 2.

/** Token endpoint of the identity provider. */
export const AUTH_URL = process.env.AUTH_URL ?? 'http://localhost:8081/featurix/token';
const CLIENT_SECRET = process.env.E2E_CLIENT_SECRET ?? 'dev';

/** Mock clients, defined in docker/mock-oauth2-server/config.json. */
export const CLIENTS = {
  /** Valid token with the `featurix-admin` role. */
  admin: 'featurix-admin-client',
  /** Valid token without `featurix-admin`. */
  reader: 'featurix-reader-client',
  /** Signed by the issuer but for another audience: the API must answer 401. */
  wrongAudience: 'featurix-wrong-audience-client',
  /** Signed by the issuer but for another tenant: the API must answer 401. */
  wrongTenant: 'featurix-wrong-tenant-client',
  // user-access-control: tokens that carry the identity claim `oid` and no featurix-admin role. The oid values are
  // defined in docker/mock-oauth2-server/config.json and registered by the journeys themselves (support/access.ts).
  userDev: 'featurix-user-dev-client',
  userDevUpper: 'featurix-user-dev-upper-client',
  userManager: 'featurix-user-manager-client',
  userStoredAdmin: 'featurix-user-stored-admin-client',
  userUnregistered: 'featurix-user-unregistered-client',
} as const;

export type ClientKey = keyof typeof CLIENTS;

/** A cached token is replaced this long before it expires. */
const REFRESH_MARGIN_MS = 60_000;
const DEFAULT_LIFETIME_S = 3600;

type Cached = { token: string; expiresAt: number };

// One entry per client for the life of the worker process. The promise is cached so concurrent callers share one fetch.
const cache = new Map<ClientKey, Promise<Cached>>();

async function fetchToken(client: ClientKey): Promise<Cached> {
  const context = await apiRequest.newContext();
  try {
    const response = await context.post(AUTH_URL, {
      form: { grant_type: 'client_credentials', client_id: CLIENTS[client], client_secret: CLIENT_SECRET },
    });
    if (response.status() !== 200) {
      throw new Error(`token request for ${CLIENTS[client]} answered ${response.status()}; is the mock IdP up at AUTH_URL?`);
    }
    const body = (await response.json()) as { access_token?: string; expires_in?: number };
    if (!body.access_token) {
      throw new Error(`token response for ${CLIENTS[client]} has no access_token`);
    }
    return { token: body.access_token, expiresAt: Date.now() + (body.expires_in ?? DEFAULT_LIFETIME_S) * 1000 };
  } finally {
    await context.dispose();
  }
}

/** A bearer token for the client, fetched once and fetched again shortly before it expires. */
export async function tokenFor(client: ClientKey): Promise<string> {
  const existing = cache.get(client);
  if (existing) {
    const cached = await existing.catch(() => undefined);
    if (cached && cached.expiresAt - Date.now() > REFRESH_MARGIN_MS) {
      return cached.token;
    }
  }
  const fresh = fetchToken(client);
  cache.set(client, fresh);
  return (await fresh).token;
}

export const adminToken = () => tokenFor('admin');
export const readerToken = () => tokenFor('reader');
export const wrongAudienceToken = () => tokenFor('wrongAudience');
export const wrongTenantToken = () => tokenFor('wrongTenant');
