// Shared k6 helpers for the feature-flag performance profiles (feature-flag-api).
//
// Mirrors tests/e2e/support/feature-flags.ts: the same paths, the same request bodies, and a run-scoped name prefix,
// so the two suites exercise the same contract. Every request carries an `op` tag and a `phase` tag. The profiles'
// thresholds select `phase:steady` samples for one `op`, which keeps warm-up out of the gate.
//
// Nothing here is a measured baseline. The SLI thresholds below are PROPOSED (see performance-test.md, section 1).
import http from 'k6/http';
import { check, fail } from 'k6';
import { bearer, bootstrapToken } from './auth.js';

// user-access-control: every route now needs a bearer token and a flag needs an `environmentId`. These profiles use the
// BOOTSTRAP token (no user lookup), so their figures stay comparable to the pre-change baseline. The cost of the stored
// access lookup is measured by access-control-*.js, not here.

export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

export const ENVIRONMENTS = '/api/v1/environments';
export const WORKFLOWS = '/api/v1/workflows';
export const WORKSPACES = '/api/v1/workspaces';
export const FEATURES = '/api/v1/features';

// PROPOSED p95 ceilings in milliseconds, per operation. None is agreed and none has been measured. Re-baseline after
// the first real run and record the measured figure in performance-test.md before changing a ceiling.
export const SLI_P95_MS = {
  create: 100,
  get: 50,
  update: 100,
  update_share: 250,
  list_seeded: 150,
  list_global: 150,
};

const JSON_BODY = { 'Content-Type': 'application/json', Accept: 'application/json' };
const ACCEPT_ONLY = { Accept: 'application/json' };

export function url(path) {
  return `${BASE_URL}${path}`;
}

/** Six lowercase letters or digits. Names built from it are valid feature-flag and workspace names. */
export function runId() {
  return Math.random().toString(36).slice(2, 8).padEnd(6, '0');
}

/** Steady or warmup, measured from the moment setup() returned (data.startedAt). */
export function phaseOf(data) {
  return Date.now() - data.startedAt < data.warmupMs ? 'warmup' : 'steady';
}

/** Request parameters carrying the op and phase tags. `json` sends a JSON body; `headers` and `params` extend them. */
export function reqParams(op, phase, { json = false, headers = {}, params, token } = {}) {
  const base = json ? JSON_BODY : ACCEPT_ONLY;
  const auth = token ? bearer(token) : {};
  const p = { headers: { ...base, ...auth, ...headers }, tags: { op, phase } };
  if (params !== undefined) {
    p.params = params;
  }
  return p;
}

/** Case-insensitive response header lookup; k6 keeps the server's header spelling. */
export function headerOf(res, name) {
  const wanted = name.toLowerCase();
  for (const key of Object.keys(res.headers)) {
    if (key.toLowerCase() === wanted) {
      return res.headers[key];
    }
  }
  return undefined;
}

/** A feature-flag request body. Names are sent in the case the caller chose; the server stores them uppercase. */
export function flagBody({ name, workspaceId, environmentId, sharedWorkspaces = [], status = false, value = { enabled: true } }) {
  return JSON.stringify({
    name,
    description: 'performance probe',
    workspaceId,
    environmentId,
    sharedWorkspaces,
    type: 'BOOLEAN',
    value,
    status,
  });
}

// Setup-time creates. A failure here aborts the run: no profile result can be trusted without its fixture.
export function mustCreate(path, body, op, token) {
  // flagBody() already returns a JSON string; serialise only plain objects so the body is not encoded twice.
  const payload = typeof body === 'string' ? body : JSON.stringify(body);
  const res = http.post(url(path), payload, reqParams(op, 'seed', { json: true, token }));
  if (res.status !== 201) {
    fail(`${op} expected 201, got ${res.status}: ${res.body}`);
  }
  return res.json();
}

/**
 * Builds the fixture once per run: two environments, one workflow over them, three workspaces (A owns the writes,
 * B is the share target that every writer contends on, C is the read-only listing workspace), and `seedCount` flags
 * owned by C. Because C is never written during the run, its list has a fixed size, so the list SLI measures one
 * volume. The fixture is not torn down: the API has no flag delete, and a workspace that owns or shares a flag cannot
 * be deleted (409). Run against a disposable database.
 */
export function setupFixture({ seedCount, warmupMs }) {
  const run = runId();
  const token = bootstrapToken();
  const dev = mustCreate(ENVIRONMENTS, { name: `perf-${run}-dev`, description: 'performance environment' }, 'seed', token);
  const stage = mustCreate(ENVIRONMENTS, { name: `perf-${run}-stage`, description: 'performance environment' }, 'seed', token);
  const workflow = mustCreate(WORKFLOWS, {
    name: `perf-${run}-release`,
    description: 'performance workflow',
    environmentIds: [dev.id, stage.id],
  }, 'seed', token);

  const names = { a: `perf-${run}-ws-a`, b: `perf-${run}-ws-b`, c: `perf-${run}-ws-c` };
  const wsA = mustCreate(WORKSPACES, { name: names.a, description: 'performance workspace', defaultWorkflowId: workflow.id }, 'seed', token);
  const wsB = mustCreate(WORKSPACES, { name: names.b, description: 'performance workspace', defaultWorkflowId: workflow.id }, 'seed', token);
  const wsC = mustCreate(WORKSPACES, { name: names.c, description: 'performance workspace', defaultWorkflowId: workflow.id }, 'seed', token);

  for (let index = 0; index < seedCount; index += 1) {
    mustCreate(FEATURES, flagBody({ name: `perf-${run}-s${index}`, workspaceId: wsC.id, environmentId: dev.id }), 'seed', token);
  }

  return {
    run,
    token,
    environmentId: dev.id,
    seedCount,
    warmupMs,
    workspaceA: wsA.id,
    workspaceB: wsB.id,
    workspaceCName: names.c,
    startedAt: Date.now(),
  };
}

/**
 * One write-and-read lifecycle, on a flag unique to this VU and iteration:
 * create in A, get, update (status and value, no workspace lock), share into B (locks B's row), unshare (no lock),
 * then the seeded list of C. Each update carries the ETag from the previous response as If-Match, so a stale version
 * shows up as a failed check. The unshare keeps B's view bounded to the flags that are currently shared into it.
 */
export function flagLifecycle(data) {
  const phase = phaseOf(data);
  const name = `perf-${data.run}-v${__VU}i${__ITER}`;

  const environmentId = data.environmentId;
  const token = data.token;

  let res = http.post(url(FEATURES), flagBody({ name, workspaceId: data.workspaceA, environmentId }), reqParams('create', phase, { json: true, token }));
  check(res, { 'create returns 201': (r) => r.status === 201 }, { op: 'create', phase });
  if (res.status !== 201) {
    return;
  }
  const id = res.json('id');
  let etag = headerOf(res, 'ETag');

  res = http.get(url(`${FEATURES}/${id}`), reqParams('get', phase, { token }));
  check(res, { 'get returns 200': (r) => r.status === 200 }, { op: 'get', phase });

  res = http.put(
    url(`${FEATURES}/${id}`),
    flagBody({ name, workspaceId: data.workspaceA, environmentId, status: true, value: { enabled: false } }),
    reqParams('update', phase, { json: true, headers: { 'If-Match': etag }, token }),
  );
  check(res, { 'update returns 200': (r) => r.status === 200 }, { op: 'update', phase });
  etag = headerOf(res, 'ETag') || etag;

  res = http.put(
    url(`${FEATURES}/${id}`),
    flagBody({ name, workspaceId: data.workspaceA, environmentId, sharedWorkspaces: [data.workspaceB], status: true, value: { enabled: false } }),
    reqParams('update_share', phase, { json: true, headers: { 'If-Match': etag }, token }),
  );
  check(res, { 'share returns 200': (r) => r.status === 200 }, { op: 'update_share', phase });
  etag = headerOf(res, 'ETag') || etag;

  res = http.put(
    url(`${FEATURES}/${id}`),
    flagBody({ name, workspaceId: data.workspaceA, environmentId, sharedWorkspaces: [], status: true, value: { enabled: false } }),
    reqParams('update', phase, { json: true, headers: { 'If-Match': etag }, token }),
  );
  check(res, { 'unshare returns 200': (r) => r.status === 200 }, { op: 'update', phase });

  listSeeded(data);
}

/** The filtered list of C, which must return exactly the seeded flags: a fixed volume is what makes the SLI meaningful. */
export function listSeeded(data) {
  const phase = phaseOf(data);
  // k6 has no request-level query option, so the filter is put in the URL. A `params` entry is ignored and would list the Global default instead.
  const query = `?workspaceName=${encodeURIComponent(data.workspaceCName)}`;
  const res = http.get(`${url(FEATURES)}${query}`, reqParams('list_seeded', phase, { token: data.token }));
  check(res, {
    'list of seeded workspace returns 200': (r) => r.status === 200,
    'list of seeded workspace returns exactly the seeded flags': (r) => {
      const body = r.json();
      return Array.isArray(body) && body.length === data.seedCount;
    },
  }, { op: 'list_seeded', phase });
}

/** The Global default list, with no filter. Its size is whatever Global holds, so it is meaningful only on a clean database. */
export function listGlobal(data) {
  const phase = phaseOf(data);
  const res = http.get(url(FEATURES), reqParams('list_global', phase, { token: data.token }));
  check(res, {
    'global default list returns 200': (r) => r.status === 200,
    'global default list is an array': (r) => Array.isArray(r.json()),
  }, { op: 'list_global', phase });
}

/**
 * The threshold map for the given operations. Every SLI is a threshold, so a breach fails the run:
 *  - steady-state unexpected-status rate is exactly 0 (the workload is conflict-free by design, so any 4xx or 5xx is a defect);
 *  - every steady-state check passes;
 *  - each operation has at least one steady sample (a guard against a vacuous pass);
 *  - each operation's p95 is under its PROPOSED ceiling.
 */
export function sliThresholds(ops) {
  const thresholds = {
    'http_req_failed{phase:steady}': ['rate==0'],
    'checks{phase:steady}': ['rate==1'],
  };
  for (const op of ops) {
    thresholds[`http_reqs{phase:steady,op:${op}}`] = ['count>0'];
    thresholds[`http_req_duration{phase:steady,op:${op}}`] = [`p(95)<${SLI_P95_MS[op]}`];
  }
  return thresholds;
}
