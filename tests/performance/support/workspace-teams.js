// Shared k6 helpers for the workspace-teams profile (workspace-teams).
//
// What this layer measures (design.md, Decisions and Risks):
//   - the per-request access query is now `UNION ALL` of a direct branch and a team branch, so EVERY guarded request of a
//     registered caller loads the caller's team rows for every workspace, whether or not the route can use them;
//   - a flag update by a team-only caller reads the flag placement (environment and owner), then BUFFERS and parses the body
//     (FlagUpdateGuardFilter, step 8); direct holders and administrators are never buffered, so they are the control;
//   - flag create by a team-only caller reads `workspaceId` as well as `environmentId` from the buffered body;
//   - workspace writes and the team routes are chain rules with one profile load each (no flag or workspace lookup to decide);
//   - team add and remove take four FOR KEY SHARE locks in one transaction and return the whole team body.
//
// Nothing here is a measured baseline. Every ceiling in SLI_P95_MS is PROPOSED (see performance-test.md, section 1).
//
// Tokens. Stored-user tokens carry the configured identity claim and are SUPPLIED by the operator (the mock IdP config has
// no such client; see support/access-control.js). The names below are shared with the access-control profile, so the same
// four tokens can be reused:
//   TOKEN_DEVELOPER, IDENTITY_DEVELOPER        registered here; DIRECT Developer on Dev (Manage-Flag@Dev, the unbuffered control)
//   TOKEN_MANAGER, IDENTITY_MANAGER            registered here; DIRECT Manager on Dev (Manage-Workspace)
//   TOKEN_STORED_ADMIN, IDENTITY_ADMIN         registered here; stored Admin (no bootstrap role)
//   TOKEN_UNREGISTERED                         valid token, identity not registered
// and two NEW team-only users, each registered here with NO direct assignment:
//   TOKEN_TEAM_DEVELOPER, IDENTITY_TEAM_DEVELOPER   Developer@Dev through the workspace teams only
//   TOKEN_TEAM_MANAGER,   IDENTITY_TEAM_MANAGER     Manager@Dev through the workspace team of W only
// None of them may carry the `featurix-admin` role: a bootstrap token skips the lookup this profile measures. Tokens
// expire (the mock issues 3600 s); mint them just before the run.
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

// PROPOSED p95 ceilings in milliseconds. None is agreed; none has been measured.
// Calibration: the path is dependency-backed (PostgreSQL), so the platform-wide 200 ms is NOT reused. Each ceiling sits at
// or near the stage 1 ceiling for the same underlying operation (support/access-control.js) because the new cost is one extra
// indexed UNION ALL branch (and, for team-only flag updates, one body buffer and parse of a body of a few hundred bytes).
// The extra cost is therefore small; a ceiling much above the stage 1 one would hide it. The _direct and _bootstrap rows are
// the in-run controls: the team cost is the team row minus its control, reported but not gated.
export const SLI_P95_MS = {
  create_team: 130,
  update_team_same: 130,
  update_team_move: 150,
  create_direct: 120,
  update_direct: 120,
  create_bootstrap: 100,
  get_open: 50,
  denied_team_other_ws: 40,
  denied_team_move: 50,
  workspace_create_direct: 100,
  workspace_delete_direct: 100,
  workspace_edit_team: 100,
  denied_workspace_write: 40,
  team_get: 80,
  team_put: 150,
  team_delete: 150,
  denied_team_read: 40,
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

const contentType = (res) => (headerOf(res, 'Content-Type') || '').toLowerCase();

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

const isDenial = (body) => body.status === 403 && typeof body.type === 'string' && body.title !== undefined;

const teamHas = (team, workspaceId, userId, role, environmentId) =>
  team.workspaceId === workspaceId && Array.isArray(team.assignments)
  && team.assignments.some((a) => a.user && a.user.id === userId && a.role && a.role.id === role.id
    && a.role.name === role.name && a.environment && a.environment.id === environmentId);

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

function assignDirect(userId, role, environmentId, token) {
  const res = http.put(url(`${USERS}/${userId}/assignments/${role.id}/environments/${environmentId}`), null, params('seed', 'seed', token));
  if (res.status !== 200) {
    fail(`seed direct assign ${role.name} expected 200, got ${res.status}: ${res.body}`);
  }
}

const teamPath = (workspaceId, userId, role, environmentId) =>
  `${WORKSPACES}/${workspaceId}/team/assignments/${userId}/${role.id}/environments/${environmentId}`;

function assignTeam(workspaceId, userId, role, environmentId, token) {
  const res = http.put(url(teamPath(workspaceId, userId, role, environmentId)), null, params('seed', 'seed', token));
  if (res.status !== 200) {
    fail(`seed team assign ${role.name} expected 200, got ${res.status}: ${res.body}`);
  }
}

/**
 * Builds the fixture once per run. Created: a workflow over Dev and Test; workspaces W (owns the flags and the team under
 * test), W2 (the move target: the team-only developer holds Developer@Dev there too) and W3 (the team-only developer holds
 * NOTHING there: the denial target); `fillerWorkspaces` extra workspaces; users (direct developer, direct manager, stored
 * admin, the two team-only users, `fillerUsers` filler team members and one throwaway churn user per VU).
 *
 * Team-only developer: Developer@Dev through W and W2, plus Tester@Test through every filler workspace, so the team branch of
 * the access query returns `2 + fillerWorkspaces` team rows (times the role's grants) on every request. Team-only manager:
 * Manager@Dev through W only. Neither has a direct assignment. Filler users hold Tester@Test through W, so `team_get` returns a
 * team of `fillerUsers + 3` members. Flags cannot be deleted, so run against a disposable database.
 */
export function setupTeamFixture({ warmupMs, churnUsers, fillerUsers, fillerWorkspaces }) {
  const run = runId();
  const bootstrap = bootstrapToken();
  const tokens = {
    developer: requireEnv('TOKEN_DEVELOPER'),
    manager: requireEnv('TOKEN_MANAGER'),
    admin: requireEnv('TOKEN_STORED_ADMIN'),
    unregistered: requireEnv('TOKEN_UNREGISTERED'),
    teamDeveloper: requireEnv('TOKEN_TEAM_DEVELOPER'),
    teamManager: requireEnv('TOKEN_TEAM_MANAGER'),
    bootstrap,
  };
  const identities = {
    developer: requireEnv('IDENTITY_DEVELOPER'),
    manager: requireEnv('IDENTITY_MANAGER'),
    admin: requireEnv('IDENTITY_ADMIN'),
    teamDeveloper: requireEnv('IDENTITY_TEAM_DEVELOPER'),
    teamManager: requireEnv('IDENTITY_TEAM_MANAGER'),
  };

  mustGet(`${ENVIRONMENTS}/${DEV_ID}`, bootstrap, 'Dev');
  mustGet(`${ENVIRONMENTS}/${TEST_ID}`, bootstrap, 'Test');
  for (const role of Object.values(ROLE)) {
    mustGet(`${ROLES}/${role.id}`, bootstrap, role.name);
  }

  const workflow = mustCreate(WORKFLOWS, {
    name: `perf-${run}-release`, description: 'performance workflow', environmentIds: [DEV_ID, TEST_ID],
  }, 'seed', bootstrap);
  const newWorkspace = (suffix) => mustCreate(WORKSPACES, {
    name: `perf-${run}-${suffix}`, description: 'performance workspace', defaultWorkflowId: workflow.id,
  }, 'seed', bootstrap);
  const w = newWorkspace('w');
  const w2 = newWorkspace('w2');
  const w3 = newWorkspace('w3');
  const fillerWs = [];
  for (let index = 0; index < fillerWorkspaces; index += 1) {
    fillerWs.push(newWorkspace(`f${index}`).id);
  }

  const developerId = registerUser(identities.developer, bootstrap);
  const managerId = registerUser(identities.manager, bootstrap);
  const adminId = registerUser(identities.admin, bootstrap);
  const teamDeveloperId = registerUser(identities.teamDeveloper, bootstrap);
  const teamManagerId = registerUser(identities.teamManager, bootstrap);
  assignDirect(developerId, ROLE.developer, DEV_ID, bootstrap);
  assignDirect(managerId, ROLE.manager, DEV_ID, bootstrap);
  assignDirect(adminId, ROLE.admin, DEV_ID, bootstrap);

  assignTeam(w.id, teamDeveloperId, ROLE.developer, DEV_ID, bootstrap);
  assignTeam(w2.id, teamDeveloperId, ROLE.developer, DEV_ID, bootstrap);
  assignTeam(w.id, teamManagerId, ROLE.manager, DEV_ID, bootstrap);
  for (const filler of fillerWs) {
    assignTeam(filler, teamDeveloperId, ROLE.tester, TEST_ID, bootstrap);
  }
  for (let index = 0; index < fillerUsers; index += 1) {
    assignTeam(w.id, registerUser(`perf-${run}-member-${index}`, bootstrap), ROLE.tester, TEST_ID, bootstrap);
  }

  const churn = [];
  for (let index = 0; index < churnUsers; index += 1) {
    churn.push(registerUser(`perf-${run}-churn-${index}`, bootstrap));
  }

  return {
    run,
    tokens,
    identities,
    workflowId: workflow.id,
    workspaceId: w.id,
    workspaceName: `perf-${run}-w`,
    moveTargetId: w2.id,
    deniedWorkspaceId: w3.id,
    teamDeveloperId,
    teamManagerId,
    teamSize: fillerUsers + 2,
    churn,
    warmupMs,
    startedAt: Date.now(),
  };
}

/**
 * One iteration. Flags are unique to the VU and iteration, so the workload is conflict-free and any 4xx outside the expected
 * 403s is a defect. Order: team-only flag create, open read, same-owner update, refused move, two moves, the direct and
 * bootstrap controls, workspace create and delete by a direct manager, a team-only workspace edit, a refused workspace
 * write, the team read, team add and remove on this VU's own throwaway user, and the refused team read.
 */
export function teamIteration(data) {
  const phase = phaseOf(data);
  const t = data.tokens;
  const w = data.workspaceId;
  const name = `perf-${data.run}-v${__VU}i${__ITER}`;
  const flagPath = (id) => `${FEATURES}/${id}`;
  const put = (id, etag, workspaceId, op, token, expected) => http.put(
    url(flagPath(id)),
    flagBody({ name, workspaceId, environmentId: DEV_ID, status: true, value: { enabled: false } }),
    params(op, phase, token, { json: true, headers: { 'If-Match': etag }, expected }),
  );
  const isFlag = (id, owner) => (b) => b.id === id && b.environment && b.environment.id === DEV_ID
    && b.workspaceId === owner;

  // create_team: team-only Developer, Manage-Flag@Dev through W. Profile (direct + team rows), buffer body, flagWrite with workspace.
  let res = http.post(
    url(FEATURES),
    flagBody({ name, workspaceId: w, environmentId: DEV_ID }),
    params('create_team', phase, t.teamDeveloper, { json: true }),
  );
  verify(res, 'create_team', phase, 201, 'application/json', (b) =>
    typeof b.id === 'string' && b.name === name.toUpperCase() && b.environment && b.environment.id === DEV_ID);
  if (res.status !== 201) {
    return;
  }
  const id = res.json('id');
  let etag = headerOf(res, 'ETag');

  // get_open: reads need only a valid token, so no lookup; shows the open path is unaffected.
  res = http.get(url(flagPath(id)), params('get_open', phase, t.teamDeveloper));
  verify(res, 'get_open', phase, 200, 'application/json', (b) => b.id === id && b.environment && b.environment.id === DEV_ID);

  // update_team_same: profile, placement read, buffer and parse the body, target equals owner, replay. The owner must not move.
  res = put(id, etag, w, 'update_team_same', t.teamDeveloper);
  verify(res, 'update_team_same', phase, 200, 'application/json', (b) => isFlag(id, w)(b) && b.status === true);
  etag = headerOf(res, 'ETag') || etag;

  // denied_team_move: no team row in W3, so the move is refused after the body is read. The flag is not written.
  res = put(id, etag, data.deniedWorkspaceId, 'denied_team_move', t.teamDeveloper, 403);
  verify(res, 'denied_team_move', phase, 403, 'application/problem+json', isDenial);

  // update_team_move: a team row in both W and W2 allows the move; then move back so the next iteration starts from W.
  res = put(id, etag, data.moveTargetId, 'update_team_move', t.teamDeveloper);
  verify(res, 'update_team_move', phase, 200, 'application/json', isFlag(id, data.moveTargetId));
  etag = headerOf(res, 'ETag') || etag;
  res = put(id, etag, w, 'update_team_move', t.teamDeveloper);
  verify(res, 'update_team_move', phase, 200, 'application/json', isFlag(id, w));

  // denied_team_other_ws: a valid create body owned by W3, where the caller holds nothing. Only the grant explains the 403.
  res = http.post(
    url(FEATURES),
    flagBody({ name: `${name}-x`, workspaceId: data.deniedWorkspaceId, environmentId: DEV_ID }),
    params('denied_team_other_ws', phase, t.teamDeveloper, { json: true, expected: 403 }),
  );
  verify(res, 'denied_team_other_ws', phase, 403, 'application/problem+json', isDenial);

  // Controls. create_direct and update_direct: a direct holder is never buffered on update; create_bootstrap: no lookup.
  res = http.post(
    url(FEATURES),
    flagBody({ name: `${name}-d`, workspaceId: w, environmentId: DEV_ID }),
    params('create_direct', phase, t.developer, { json: true }),
  );
  verify(res, 'create_direct', phase, 201, 'application/json', (b) => b.name === `${name}-d`.toUpperCase());
  if (res.status === 201) {
    const directId = res.json('id');
    res = http.put(
      url(flagPath(directId)),
      flagBody({ name: `${name}-d`, workspaceId: w, environmentId: DEV_ID, status: true, value: { enabled: false } }),
      params('update_direct', phase, t.developer, { json: true, headers: { 'If-Match': headerOf(res, 'ETag') } }),
    );
    verify(res, 'update_direct', phase, 200, 'application/json', (b) => b.id === directId && b.status === true);
  }
  res = http.post(
    url(FEATURES),
    flagBody({ name: `${name}-b`, workspaceId: w, environmentId: DEV_ID }),
    params('create_bootstrap', phase, t.bootstrap, { json: true }),
  );
  verify(res, 'create_bootstrap', phase, 201, 'application/json', (b) => b.name === `${name}-b`.toUpperCase());

  // workspace_create_direct and workspace_delete_direct: Manage-Workspace held directly. Create, then delete the same workspace.
  const wsBody = (n) => JSON.stringify({ name: n, description: 'performance workspace', defaultWorkflowId: data.workflowId });
  const wsName = `perf-${data.run}-x${__VU}i${__ITER}`;
  res = http.post(url(WORKSPACES), wsBody(wsName), params('workspace_create_direct', phase, t.manager, { json: true }));
  verify(res, 'workspace_create_direct', phase, 201, 'application/json', (b) => typeof b.id === 'string' && b.name === wsName);
  if (res.status === 201) {
    res = http.del(url(`${WORKSPACES}/${res.json('id')}`), null, params('workspace_delete_direct', phase, t.manager));
    check(res, {
      'workspace_delete_direct returns 204': (r) => r.status === 204,
      'workspace_delete_direct body is empty': (r) => !r.body,
    }, { op: 'workspace_delete_direct', phase });
  }

  // workspace_edit_team: Manage-Workspace through W's team only. Same name, no If-Match, so VUs do not 412 each other.
  res = http.put(url(`${WORKSPACES}/${w}`), wsBody(data.workspaceName), params('workspace_edit_team', phase, t.teamManager, { json: true }));
  verify(res, 'workspace_edit_team', phase, 200, 'application/json', (b) => b.id === w && b.name === data.workspaceName);

  // denied_workspace_write: Manage-Flag is not Manage-Workspace. Refused before validation, nothing written.
  res = http.post(url(WORKSPACES), wsBody(`${wsName}-n`), params('denied_workspace_write', phase, t.developer, { json: true, expected: 403 }));
  verify(res, 'denied_workspace_write', phase, 403, 'application/problem+json', isDenial);

  // team_get: a direct Manager reads the team; it holds the fixture members and the two team-only users.
  res = http.get(url(`${WORKSPACES}/${w}/team`), params('team_get', phase, t.manager));
  verify(res, 'team_get', phase, 200, 'application/json', (b) =>
    b.workspaceId === w && Array.isArray(b.assignments) && b.assignments.length >= data.teamSize
    && teamHas(b, w, data.teamDeveloperId, ROLE.developer, DEV_ID)
    && teamHas(b, w, data.teamManagerId, ROLE.manager, DEV_ID));

  // team_put and team_delete: the team-only manager writes its own team, on this VU's own throwaway user (no row contention).
  const churnId = data.churn[(__VU - 1) % data.churn.length];
  const path = teamPath(w, churnId, ROLE.tester, TEST_ID);
  res = http.put(url(path), null, params('team_put', phase, t.teamManager));
  verify(res, 'team_put', phase, 200, 'application/json', (b) => teamHas(b, w, churnId, ROLE.tester, TEST_ID));
  res = http.del(url(path), null, params('team_delete', phase, t.teamManager));
  verify(res, 'team_delete', phase, 200, 'application/json', (b) => b.workspaceId === w && !teamHas(b, w, churnId, ROLE.tester, TEST_ID));

  // denied_team_read: the accepted asymmetry (design): a team-only manager writes the team but cannot read it.
  res = http.get(url(`${WORKSPACES}/${w}/team`), params('denied_team_read', phase, t.teamManager, { expected: 403 }));
  verify(res, 'denied_team_read', phase, 403, 'application/problem+json', isDenial);
}

/**
 * The threshold map. Every SLI is a threshold, so a breach fails the run:
 *  - steady-state failed-request rate is exactly 0: the 403 denials are declared expected, everything else is conflict-free by
 *    design (the endpoints are persistence-backed, but nothing in this workload should fail, and the platform-wide "< 0.1%"
 *    allowance would hide a defect, so it is not used);
 *  - every steady-state check passes (status, content type and body, every iteration);
 *  - each operation has at least one steady sample (a guard against a vacuous pass);
 *  - each operation's p95 is under its PROPOSED ceiling times `factor`.
 */
export function teamThresholds(factor = 1) {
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
