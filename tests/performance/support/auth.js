// Token helpers shared by the k6 profiles (user-access-control).
//
// Every /api/v1 route needs a JWT bearer token. Two kinds of token are used:
//   - the BOOTSTRAP token: the mock IdP's `featurix-admin-client` (roles claim `featurix-admin`). The API allows it with
//     NO user lookup, so it is used for fixtures and as the "no lookup" control in the access-control profile.
//   - STORED-USER tokens: they carry an identity claim (default `oid`) whose value matches a registered user, so each
//     guarded request costs one access lookup. The mock IdP config in docker/mock-oauth2-server/config.json has no such
//     client today, so these tokens are SUPPLIED BY THE OPERATOR through environment variables (see
//     support/access-control.js). Nothing here mints them and nothing hardcodes a token or a host.
//
// The client secret default is the documented placeholder the e2e suite uses (the mock accepts any secret). Set
// CLIENT_SECRET when TOKEN_URL points at an IdP that checks it.
import http from 'k6/http';
import { fail } from 'k6';

export const TOKEN_URL = __ENV.TOKEN_URL || 'http://localhost:8081/featurix/token';
const CLIENT_SECRET = __ENV.CLIENT_SECRET || 'dev';
const BOOTSTRAP_CLIENT = __ENV.BOOTSTRAP_CLIENT_ID || 'featurix-admin-client';

/** The bootstrap token: TOKEN_BOOTSTRAP if given, otherwise a client-credentials token from TOKEN_URL. Call from setup(). */
export function bootstrapToken() {
  if (__ENV.TOKEN_BOOTSTRAP) {
    return __ENV.TOKEN_BOOTSTRAP;
  }
  const res = http.post(
    TOKEN_URL,
    { grant_type: 'client_credentials', client_id: BOOTSTRAP_CLIENT, client_secret: CLIENT_SECRET },
    { tags: { op: 'seed', phase: 'seed' } },
  );
  if (res.status !== 200) {
    fail(`token request for ${BOOTSTRAP_CLIENT} answered ${res.status}; is the IdP up at TOKEN_URL, or set TOKEN_BOOTSTRAP?`);
  }
  const token = res.json('access_token');
  if (!token) {
    fail(`token response for ${BOOTSTRAP_CLIENT} has no access_token`);
  }
  return token;
}

/** A required environment variable; the run is aborted with its name when it is missing. */
export function requireEnv(name) {
  const value = __ENV[name];
  if (!value) {
    fail(`environment variable ${name} is required by this profile (see performance-test.md, section 3)`);
  }
  return value;
}

export function bearer(token) {
  return { Authorization: `Bearer ${token}` };
}
