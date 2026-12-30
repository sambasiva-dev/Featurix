// Shared k6 helpers for the access-control profile (user-access-control).
//
// What this layer measures: every guarded write now costs one persistence-backed access lookup on the request path
// (users left-joined to assignments left-joined to role grants, by exact identity), plus, for a flag update, one read of
// the flag's environment. Caching is deferred (design Q17), so the profile baselines the uncached cost. A bootstrap
// token is allowed with NO lookup, so `create_bootstrap` is the control: stored-user minus bootstrap is the lookup cost.
//
// Nothing here is a measured baseline. Every ceiling in SLI_P95_MS is PROPOSED (see performance-test.md, section 1).
//
// Tokens. Stored-user tokens carry the configured identity claim and are SUPPLIED by the operator (the mock IdP config has
// no such client). Required environment variables, each a JWT issued for audience/tenant the API accepts:
//   TOKEN_DEVELOPER     identity IDENTITY_DEVELOPER; registered here and assigned Developer on Dev (Manage-Flag@Dev)
//   TOKEN_MANAGER       identity IDENTITY_MANAGER;   registered here and assigned Manager on Dev (Manage-Workspace)
//   TOKEN_STORED_ADMIN  identity IDENTITY_ADMIN;     registered here and assigned Admin (stored administrator, no bootstrap role)
//   TOKEN_UNREGISTERED  any valid token whose identity is NOT registered (it must not be the bootstrap role)
// and the exact identity claim value inside each of the first three: IDENTITY_DEVELOPER, IDENTITY_MANAGER, IDENTITY_ADMIN.
// TOKEN_STORED_ADMIN, TOKEN_DEVELOPER and TOKEN_MANAGER must carry no `featurix-admin` role: that would skip the lookup
// this profile exists to measure. Optional: TOKEN_BOOTSTRAP (else minted from TOKEN_URL, see support/auth.js).
// Tokens expire (the mock issues 3600 s); mint them just before the run.
import http from 'k6/http';
import { check, fail } from 'k6';
import { bearer, bootstrapToken, requireEnv } from './auth.js';
import {
  BASE_URL, ENVIRONMENTS, FEATURES, WORKFLOWS, WORKSPACES, flagBody, headerOf, mustCreate, phaseOf, runId, url,
} from './feature-flags.js';

export { BASE_URL };
export const USERS = '/api/v1/users';
export const ROLES = '/api/v1/roles';

// Seeded identifiers pinned by migrations 004 and 005 (never looked up by name).
export const DEV_ID = '01a2afa5-ac00-7000-9573-f3341b7b3b4e';
export const TEST_ID = '01a2afa5-ac00-7001-a92d-4138eb8e064e';
export const ROLE = {
  admin: { id: 'fb7de667-1ce0-42a8-9cf3-1f6b48bde174', name: 'Admin' },
  developer: { id: '21b6521a-aba6-4347-bb26-180685ae8a16', name: 'Developer' },
  manager: { id: 'cc1302d6-ae6f-4409-9043-a88633178fa1', name: 'Manager' },
  tester: { id: '13cf43dd-9b56-4743-87b6-b9a11d3a6891', name: 'Tester' },
};

// PROPOSED p95 ceilings in milliseconds. A guarded request is the legacy operation plus ONE indexed lookup on a unique
// key, so each ceiling sits near the legacy ceiling (feature-flags.js) and the 403 paths, which do a lookup and no write,
// sit far below it. None is agreed; none has been measured.
export const SLI_P95_MS = {
  create_stored: 120,
  update_stored: 120,
  get_open: 50,
  create_bootstrap: 100,
  denied_env: 40,
  denied_unregistered: 40,
  users_list_admin: 100,
  users_get_manager: 60,
  assignment_put: 150,
  assignment_delete: 150,
};

const JSON_BODY = { 'Content-Type': 'application/json', Accept: 'application/json' };
const ACCEPT_ONLY = { Accept: 'application/json' };

function params(op, phase, token, { json = false, headers = {}, expected } = {}) {
  const p = {
    headers: { ...(json ? JSON_BODY : ACCEPT_ONLY), ...bearer(token), ...headers },
    tags: { op, phase },
  };
  if (expected !== undefined) {
    // A 403 is the CORRECT answer on a denial path; it must not count as a failed request in http_req_failed.
    p.responseCallback = http.expectedStatuses(...[].concat(expected));
  }
  return p;
}

function contentType(res) {
  return (headerOf(res, 'Content-Type') || '').toLowerCase();
}

function jsonOf(res) {
  try {
    return res.json();
  } catch (e) {
    return undefined;
  }
}

/** Status, content type AND body correctness, every iteration, never sampled. `bodyOk` receives the parsed body. */
function verify(res, op, phase, status, mediaType, bodyOk) {
  check(res, {
    [`${op} returns ${status}`]: (r) => r.status === status,
    [`${op} content type is ${mediaType}`]: (r) => contentType(r).startsWith(mediaType),
    [`${op} body is correct`]: (r) => {
      const body = jsonOf(r);
      return body !== undefined && body !== null && bodyOk(body);
    },
  }, { op, phase });
}

const hasAssignment = (user, role, environmentId) =>
  Array.isArray(user.assignments)
  && user.assignments.some((a) => a.role && a.role.id === role.id && a.role.name === role.name
    && a.environment && a.environment.id === environmentId);

const isDenial = (body) => body.status === 403 && typeof body.type === 'string' && body.title !== undefined;

// Setup-time helpers. A failure aborts the run: no result can be trusted without its fixture.
function mustGet(path, token, expectedName) {
  const res = http.get(url(path), params('seed', 'seed', token));
  if (res.status !== 200 || (expectedName !== undefined && res.json('name') !== expectedName)) {
    fail(`seed GET ${path} expected 200 named ${expectedName}, got ${res.status}: ${res.body}`);
  }
}

function registerUser(identity, token) {
  const res = http.post(url(USERS), JSON.stringify({ identity }), params('seed', 'seed', token, { json: true, expected: [201, 409] }));
  if (res.status === 201) {
    return res.json('id');
  }
  if (res.status === 409) {
    // Re-run against a database that already holds the identity: reuse it.
    const list = http.get(url(USERS), params('seed', 'seed', token)).json();
    const found = Array.isArray(list) ? list.find((u) => u.identity === identity) : undefined;
    if (found) {
      return found.id;
    }
  }
  return fail(`seed register ${identity} expected 201, got ${res.status}: ${res.body}`);
}

function assign(userId, role, environmentId, token) {
  const res = http.put(
    url(`${USERS}/${userId}/assignments/${role.id}/environments/${environmentId}`),
    null,
    params('seed', 'seed', token),
  );
  if (res.status !== 200) {
    fail(`seed assign ${role.name} expected 200, got ${res.status}: ${res.body}`);
  }
}

/**
 * Builds the fixture once per run. The four seeded roles and the Dev and Test environments are pinned by migration, so
 * they are verified, not created. Created: three registered users (developer, manager, stored admin) with the identities
 * of the supplied tokens, `churnUsers` throwaway users (one per VU, for assignment churn), a workflow over Dev and Test,
 * and one workspace that owns every flag the run writes. Flags cannot be deleted, so run against a disposable database.
 */
export function setupAccessFixture({ warmupMs, churnUsers }) {
  const run = runId();
  const bootstrap = bootstrapToken();
  const tokens = {
    developer: requireEnv('TOKEN_DEVELOPER'),
    manager: requireEnv('TOKEN_MANAGER'),
    admin: requireEnv('TOKEN_STORED_ADMIN'),
    unregistered: requireEnv('TOKEN_UNREGISTERED'),
    bootstrap,
  };
  const identities = {
    developer: requireEnv('IDENTITY_DEVELOPER'),
    manager: requireEnv('IDENTITY_MANAGER'),
    admin: requireEnv('IDENTITY_ADMIN'),
  };

  mustGet(`${ENVIRONMENTS}/${DEV_ID}`, bootstrap, 'Dev');
  mustGet(`${ENVIRONMENTS}/${TEST_ID}`, bootstrap, 'Test');
  for (const role of Object.values(ROLE)) {
    mustGet(`${ROLES}/${role.id}`, bootstrap, role.name);
  }

  const developerId = registerUser(identities.developer, bootstrap);
  const managerId = registerUser(identities.manager, bootstrap);
  const adminId = registerUser(identities.admin, bootstrap);
  assign(developerId, ROLE.developer, DEV_ID, bootstrap);
  assign(managerId, ROLE.manager, DEV_ID, bootstrap);
  assign(adminId, ROLE.admin, DEV_ID, bootstrap);

  const churn = [];
  for (let index = 0; index < churnUsers; index += 1) {
    churn.push(registerUser(`perf-${run}-churn-${index}`, bootstrap));
  }

  const workflow = mustCreate(WORKFLOWS, {
    name: `perf-${run}-release`, description: 'performance workflow', environmentIds: [DEV_ID, TEST_ID],
  }, 'seed', bootstrap);
  const workspace = mustCreate(WORKSPACES, {
    name: `perf-${run}-ws`, description: 'performance workspace', defaultWorkflowId: workflow.id,
  }, 'seed', bootstrap);

  return {
    run, tokens, identities, developerId, churn, workspaceId: workspace.id, warmupMs, startedAt: Date.now(),
  };
}

/**
 * One iteration. Flags are unique to the VU and iteration, so the workload is conflict-free and any 4xx outside the
 * expected 403s is a defect. Order: stored-user create, open read, stored-user update, two denials, the bootstrap control,
 * the two user reads, then one assignment add and remove on this VU's own throwaway user.
 */
export function accessIteration(data) {
  const phase = phaseOf(data);
  const t = data.tokens;
  const name = `perf-${data.run}-v${__VU}i${__ITER}`;

  // create_stored: Developer holds Manage-Flag on Dev. Filter buffers the body, one lookup, then the controller runs.
  let res = http.post(
    url(FEATURES),
    flagBody({ name, workspaceId: data.workspaceId, environmentId: DEV_ID }),
    params('create_stored', phase, t.developer, { json: true }),
  );
  verify(res, 'create_stored', phase, 201, 'application/json', (b) =>
    typeof b.id === 'string' && b.name === name.toUpperCase()
    && b.environment && b.environment.id === DEV_ID && b.environment.name === 'Dev');
  if (res.status !== 201) {
    return;
  }
  const id = res.json('id');
  const etag = headerOf(res, 'ETag');

  // get_open: reads need only a valid token, so no lookup; measured to show the open path is unaffected.
  res = http.get(url(`${FEATURES}/${id}`), params('get_open', phase, t.developer));
  verify(res, 'get_open', phase, 200, 'application/json', (b) => b.id === id && b.environment && b.environment.id === DEV_ID);

  // update_stored: lookup plus the flag's environment read, then the update. The environment must not move.
  res = http.put(
    url(`${FEATURES}/${id}`),
    flagBody({ name, workspaceId: data.workspaceId, environmentId: DEV_ID, status: true, value: { enabled: false } }),
    params('update_stored', phase, t.developer, { json: true, headers: { 'If-Match': etag } }),
  );
  verify(res, 'update_stored', phase, 200, 'application/json', (b) =>
    b.id === id && b.status === true && b.environment && b.environment.id === DEV_ID);

  // denied_env: Developer holds nothing on Test. A valid body, so only the grant can explain the 403; no flag is written.
  res = http.post(
    url(FEATURES),
    flagBody({ name: `${name}-t`, workspaceId: data.workspaceId, environmentId: TEST_ID }),
    params('denied_env', phase, t.developer, { json: true, expected: 403 }),
  );
  verify(res, 'denied_env', phase, 403, 'application/problem+json', isDenial);

  // denied_unregistered: a valid token with no user record is view-only.
  res = http.post(
    url(FEATURES),
    flagBody({ name: `${name}-u`, workspaceId: data.workspaceId, environmentId: DEV_ID }),
    params('denied_unregistered', phase, t.unregistered, { json: true, expected: 403 }),
  );
  verify(res, 'denied_unregistered', phase, 403, 'application/problem+json', isDenial);

  // create_bootstrap: the control. Allowed with no lookup; same write as create_stored.
  res = http.post(
    url(FEATURES),
    flagBody({ name: `${name}-b`, workspaceId: data.workspaceId, environmentId: DEV_ID }),
    params('create_bootstrap', phase, t.bootstrap, { json: true }),
  );
  verify(res, 'create_bootstrap', phase, 201, 'application/json', (b) =>
    b.name === `${name}-b`.toUpperCase() && b.environment && b.environment.id === DEV_ID);

  // users_list_admin: a stored administrator reads the registry; the three setup users must be in it.
  res = http.get(url(USERS), params('users_list_admin', phase, t.admin));
  verify(res, 'users_list_admin', phase, 200, 'application/json', (b) =>
    Array.isArray(b)
    && Object.values(data.identities).every((identity) => b.some((u) => u.identity === identity)));

  // users_get_manager: Manage-Workspace by grant (not by role name) reads one user; assignments and grants are one snapshot.
  res = http.get(url(`${USERS}/${data.developerId}`), params('users_get_manager', phase, t.manager));
  verify(res, 'users_get_manager', phase, 200, 'application/json', (b) =>
    b.id === data.developerId && b.identity === data.identities.developer
    && hasAssignment(b, ROLE.developer, DEV_ID)
    && Array.isArray(b.effectiveGrants) && b.effectiveGrants.length > 0);

  // assignment_put / assignment_delete: administrator-only writes on this VU's own user, so no two VUs contend on a row.
  const churnId = data.churn[(__VU - 1) % data.churn.length];
  const assignmentPath = `${USERS}/${churnId}/assignments/${ROLE.tester.id}/environments/${TEST_ID}`;
  res = http.put(url(assignmentPath), null, params('assignment_put', phase, t.admin));
  verify(res, 'assignment_put', phase, 200, 'application/json', (b) =>
    b.id === churnId && hasAssignment(b, ROLE.tester, TEST_ID));
  res = http.del(url(assignmentPath), null, params('assignment_delete', phase, t.admin));
  verify(res, 'assignment_delete', phase, 200, 'application/json', (b) =>
    b.id === churnId && !hasAssignment(b, ROLE.tester, TEST_ID));
}

/**
 * The threshold map. Every SLI is a threshold, so a breach fails the run:
 *  - steady-state failed-request rate is exactly 0: the 403 denials are declared expected, everything else is conflict-free
 *    by design, so any other 4xx or 5xx is a defect (the endpoints are persistence-backed, but nothing in this workload
 *    should fail; the platform-wide "< 0.1%" allowance would hide a defect and is not used);
 *  - every steady-state check passes (status, content type and body, every iteration);
 *  - each operation has at least one steady sample (a guard against a vacuous pass);
 *  - each operation's p95 is under its PROPOSED ceiling times `factor`.
 */
export function accessThresholds(factor = 1) {
  const thresholds = {
    'http_req_failed{phase:steady}': ['rate==0'],
    'checks{phase:steady}': ['rate==1'],
  };
  for (const [op, ceiling] of Object.entries(SLI_P95_MS)) {
    thresholds[`http_reqs{phase:steady,op:${op}}`] = ['count>0'];
    thresholds[`http_req_duration{phase:steady,op:${op}}`] = [`p(95)<${ceiling * factor}`];
  }
  return thresholds;
}
