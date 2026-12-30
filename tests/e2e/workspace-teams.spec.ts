import { randomUUID } from 'node:crypto';
import {
  FEATURES,
  IDENTITIES,
  ROLES,
  expect,
  expectForbidden,
  expectProblem,
  test,
  userPath,
  type ApiFlag,
  type User,
} from './support/access';
import { ENVIRONMENTS, WORKSPACES, type Workspace } from './support/featurix';
import { listFlags } from './support/feature-flags';
import {
  emptyWorkspace,
  expectProblemJson,
  expectTeamShape,
  readTeam,
  standardRelease,
  summary,
  teamAssignmentPath,
  teamPath,
  type Team,
} from './support/teams';

// Workspace teams (specs/workspace-teams, workspaces, api-authentication, feature-flags, users). Identities: `request` is
// the bootstrap token; `access.as('userDev')` / `access.as('userManager')` carry the `oid` the journey registers
// (docker/mock-oauth2-server/config.json; no client was added for this change). Check order 401, 403, 400/404/409 is
// exercised over a real socket; the in-process ITs own the finer cases.
// Residue: every user (and with it every team and direct assignment) and every workspace a journey creates is deleted in
// teardown. Flags cannot be deleted, so flags are created only in the seeded Global workspace, which doubles as the
// workspace whose team the flag journeys use; the one flag a journey moves is moved back before teardown. Each flag a
// journey creates is reported as an `e2e-residue` annotation by `access`.

const stamp = () => randomUUID().slice(0, 8);

async function readFlag(request: import('@playwright/test').APIRequestContext, path: string) {
  const response = await request.get(path);
  expect(response.status()).toBe(200);
  return { flag: (await response.json()) as ApiFlag, etag: response.headers()['etag'] };
}

test('WST-E2E-01 an administrator reads, fills, reorders and empties the team of a new workspace', async ({
  access,
  request,
  ledger,
}) => {
  // GIVEN a new workspace with no assignments and two registered users whose identities sort differently by case
  const { Dev, Test } = await access.environments();
  const workspace = await emptyWorkspace(request, ledger, 'team-life');
  const lower = await access.register(`e2e-b-${stamp()}`);
  const upper = await access.register(`e2e-A-${stamp()}`);
  const developer = await access.roleId('Developer');
  const tester = await access.roleId('Tester');
  const path = teamPath(workspace.id);

  // WHEN the administrator reads the empty team, assigns Tester on Test to the lower-case user and Developer on Dev to the
  // upper-case one, repeats the first add, removes Developer on Dev twice, and tries to POST and PUT the team itself
  const empty = await request.get(path);
  const first = await request.put(teamAssignmentPath(workspace.id, lower.id, tester, Test.id));
  const second = await request.put(teamAssignmentPath(workspace.id, upper.id, developer, Dev.id));
  const repeated = await request.put(teamAssignmentPath(workspace.id, lower.id, tester, Test.id));
  const removed = await request.delete(teamAssignmentPath(workspace.id, upper.id, developer, Dev.id));
  const removedAgain = await request.delete(teamAssignmentPath(workspace.id, upper.id, developer, Dev.id));
  const posted = await request.post(path, { data: { name: 'x' } });
  const putTeam = await request.put(path, { data: { name: 'x' } });

  // THEN the empty team is 200 with assignments [] and no ETag; each write is 200 with the whole team body (exactly
  // workspaceId and assignments, elements exactly user/role/environment, no ETag); the order ignores case; the repeat
  // changes nothing; the second removal is a 200 no-op; the user body shows no team assignment; POST and PUT on /team
  // are 405 problems
  expect(empty.status()).toBe(200);
  const emptyBody = (await empty.json()) as Team;
  expectTeamShape(empty, emptyBody, workspace.id);
  expect(emptyBody.assignments).toEqual([]);
  expect(first.status()).toBe(200);
  expectTeamShape(first, (await first.json()) as Team, workspace.id);
  expect(second.status()).toBe(200);
  const both = (await second.json()) as Team;
  expectTeamShape(second, both, workspace.id);
  expect(summary(both)).toEqual([`${upper.identity}|Developer|Dev`, `${lower.identity}|Tester|Test`]);
  expect(repeated.status()).toBe(200);
  expect(summary((await repeated.json()) as Team)).toEqual(summary(both));
  expect(removed.status()).toBe(200);
  expect(summary((await removed.json()) as Team)).toEqual([`${lower.identity}|Tester|Test`]);
  expect(removedAgain.status()).toBe(200);
  expect(summary((await removedAgain.json()) as Team)).toEqual([`${lower.identity}|Tester|Test`]);
  const userBody = (await (await request.get(userPath(lower.id))).json()) as User;
  expect(userBody.assignments).toEqual([]);
  expect(userBody.effectiveGrants).toEqual([]);
  await expectProblemJson(posted, 405, path);
  await expectProblemJson(putTeam, 405, path);
  expect(summary(await readTeam(request, workspace.id))).toEqual([`${lower.identity}|Tester|Test`]);
});

test('WST-E2E-02 a team add refuses unknown parents with 404, bad identifiers with 400 and Admin with 409, in that order', async ({
  access,
  request,
  ledger,
}) => {
  // GIVEN a workspace, a registered user and the seeded Admin and Developer roles
  const { Dev } = await access.environments();
  const workspace = await emptyWorkspace(request, ledger, 'team-errors');
  const user = await access.register(`e2e-err-${stamp()}`);
  const developer = await access.roleId('Developer');
  const admin = await access.roleId('Admin');
  const unknown = randomUUID();
  const put = (w: string, u: string, r: string, e: string) => request.put(teamAssignmentPath(w, u, r, e));

  // WHEN the administrator adds with an unknown workspace, user, role and environment, with a malformed id in each of the
  // four positions, Admin with all parents present, Admin with an unknown workspace, user and environment, and removes
  // Admin with all parents present
  const unknownParents = [
    await put(unknown, user.id, developer, Dev.id),
    await put(workspace.id, unknown, developer, Dev.id),
    await put(workspace.id, user.id, unknown, Dev.id),
    await put(workspace.id, user.id, developer, unknown),
  ];
  const malformed = [
    await put('not-a-uuid', user.id, developer, Dev.id),
    await put(workspace.id, 'not-a-uuid', developer, Dev.id),
    await put(workspace.id, user.id, 'not-a-uuid', Dev.id),
    await put(workspace.id, user.id, developer, 'not-a-uuid'),
  ];
  const adminRefused = await put(workspace.id, user.id, admin, Dev.id);
  const adminUnknown = [
    await put(unknown, user.id, admin, Dev.id),
    await put(workspace.id, unknown, admin, Dev.id),
    await put(workspace.id, user.id, admin, unknown),
  ];
  const adminRemoved = await request.delete(teamAssignmentPath(workspace.id, user.id, admin, Dev.id));
  const unknownTeam = await request.get(teamPath(unknown));
  const malformedTeam = await request.get(`${WORKSPACES}/not-a-uuid/team`);

  // THEN the four unknown-parent adds and the three Admin-with-unknown-parent adds are 404 problems (never 409); the four
  // malformed ones are 400 problems; Admin with all parents present is a 409 problem whose detail names Admin and the
  // team; removing Admin is a 200 no-op; the team stayed empty; the 404 for an unknown team names the request path and
  // carries no internals
  const paths = [
    teamAssignmentPath(unknown, user.id, developer, Dev.id),
    teamAssignmentPath(workspace.id, unknown, developer, Dev.id),
    teamAssignmentPath(workspace.id, user.id, unknown, Dev.id),
    teamAssignmentPath(workspace.id, user.id, developer, unknown),
  ];
  for (const [index, response] of unknownParents.entries()) {
    await expectProblem(response, 404, paths[index]);
  }
  const malformedPaths = [
    teamAssignmentPath('not-a-uuid', user.id, developer, Dev.id),
    teamAssignmentPath(workspace.id, 'not-a-uuid', developer, Dev.id),
    teamAssignmentPath(workspace.id, user.id, 'not-a-uuid', Dev.id),
    teamAssignmentPath(workspace.id, user.id, developer, 'not-a-uuid'),
  ];
  for (const [index, response] of malformed.entries()) {
    await expectProblemJson(response, 400, malformedPaths[index]);
  }
  const refusal = await expectProblem(adminRefused, 409, teamAssignmentPath(workspace.id, user.id, admin, Dev.id));
  expect(refusal.detail).toMatch(/Admin/);
  expect(refusal.detail).toMatch(/team/);
  const adminUnknownPaths = [
    teamAssignmentPath(unknown, user.id, admin, Dev.id),
    teamAssignmentPath(workspace.id, unknown, admin, Dev.id),
    teamAssignmentPath(workspace.id, user.id, admin, unknown),
  ];
  for (const [index, response] of adminUnknown.entries()) {
    await expectProblem(response, 404, adminUnknownPaths[index]);
  }
  expect(adminRemoved.status()).toBe(200);
  expect((await adminRemoved.json()) as Team).toMatchObject({ workspaceId: workspace.id, assignments: [] });
  await expectProblem(unknownTeam, 404, teamPath(unknown));
  await expectProblemJson(malformedTeam, 400, `${WORKSPACES}/not-a-uuid/team`);
  expect((await readTeam(request, workspace.id)).assignments).toEqual([]);
});

test('WST-E2E-03 a manager holding Manage-Workspace only through one workspace team writes and edits only that workspace', async ({
  access,
  request,
  ledger,
}) => {
  // GIVEN two workspaces, and a registered user assigned Manager on Dev through the first workspace's team only
  const { Dev } = await access.environments();
  const own = await emptyWorkspace(request, ledger, 'mgr-own');
  const other = await emptyWorkspace(request, ledger, 'mgr-other');
  const workflow = await standardRelease(request);
  const manager = await access.register(IDENTITIES.userManager);
  const member = await access.register(`e2e-member-${stamp()}`);
  const managerRole = await access.roleId('Manager');
  const developer = await access.roleId('Developer');
  expect((await request.put(teamAssignmentPath(own.id, manager.id, managerRole, Dev.id))).status()).toBe(200);
  const client = await access.as('userManager');
  const workspacesBefore = ((await (await request.get(WORKSPACES)).json()) as Workspace[]).map((w) => w.id).sort();
  const ownTag = (await request.get(`${WORKSPACES}/${own.id}`)).headers()['etag'];
  const otherTag = (await request.get(`${WORKSPACES}/${other.id}`)).headers()['etag'];

  // WHEN it assigns through its own team and through the other workspace's team, reads its own team, edits both
  // workspaces, deletes its own, creates a workspace, and creates a role
  const ownWrite = await client.put(teamAssignmentPath(own.id, member.id, developer, Dev.id));
  const otherWrite = await client.put(teamAssignmentPath(other.id, member.id, developer, Dev.id));
  const ownRead = await client.get(teamPath(own.id));
  const ownEdit = await client.put(`${WORKSPACES}/${own.id}`, {
    headers: { 'If-Match': ownTag },
    data: { name: own.name, description: 'edited by team manager', defaultWorkflowId: workflow.id },
  });
  const otherEdit = await client.put(`${WORKSPACES}/${other.id}`, {
    headers: { 'If-Match': otherTag },
    data: { name: other.name, description: 'must not change', defaultWorkflowId: workflow.id },
  });
  const ownDelete = await client.delete(`${WORKSPACES}/${own.id}`);
  const create = await client.post(WORKSPACES, {
    data: { name: `e2e-${stamp()}-nope`, description: 'no', defaultWorkflowId: workflow.id },
  });
  const role = await client.post(ROLES, { data: { name: `e2e-${stamp()}-role`, description: 'no' } });

  // THEN the own-team write is 200 and its body lists both assignments; the other team write, the team read, the other
  // workspace edit, the own delete, the create and the role create are 403 problems; the own edit is 200; the other
  // team and workspace are unchanged; no workspace was added
  expect(ownWrite.status()).toBe(200);
  expect(summary((await ownWrite.json()) as Team)).toEqual(
    expect.arrayContaining([`${member.identity}|Developer|Dev`, `${manager.identity}|Manager|Dev`]),
  );
  await expectForbidden(otherWrite, teamAssignmentPath(other.id, member.id, developer, Dev.id));
  await expectForbidden(ownRead, teamPath(own.id));
  expect(ownEdit.status()).toBe(200);
  expect(((await ownEdit.json()) as Workspace).description).toBe('edited by team manager');
  await expectForbidden(otherEdit, `${WORKSPACES}/${other.id}`);
  await expectForbidden(ownDelete, `${WORKSPACES}/${own.id}`);
  await expectForbidden(create, WORKSPACES);
  await expectForbidden(role, ROLES);
  expect((await readTeam(request, other.id)).assignments).toEqual([]);
  expect((await request.get(`${WORKSPACES}/${other.id}`)).headers()['etag']).toBe(otherTag);
  expect(((await (await request.get(WORKSPACES)).json()) as Workspace[]).map((w) => w.id).sort()).toEqual(
    workspacesBefore,
  );
});

test('WST-E2E-04 a manager holding Manage-Workspace directly creates, reads, fills and deletes a workspace', async ({
  access,
  request,
}) => {
  // GIVEN a registered user assigned Manager on Dev directly, and a registered member
  const { Dev } = await access.environments();
  const manager = await access.register(IDENTITIES.userManager);
  await access.assign(manager, 'Manager', Dev.id);
  const member = await access.register(`e2e-member-${stamp()}`);
  const client = await access.as('userManager');
  const workflow = await standardRelease(request);
  const developer = await access.roleId('Developer');
  let createdId: string | undefined;

  try {
    // WHEN it creates a workspace, reads its team, assigns a member through it, and deletes the workspace
    const created = await client.post(WORKSPACES, {
      data: { name: `e2e-${stamp()}-direct`, description: 'by manager', defaultWorkflowId: workflow.id },
    });
    expect(created.status()).toBe(201);
    createdId = ((await created.json()) as Workspace).id;
    const read = await client.get(teamPath(createdId));
    const write = await client.put(teamAssignmentPath(createdId, member.id, developer, Dev.id));
    const deleted = await client.delete(`${WORKSPACES}/${createdId}`);

    // THEN create is 201; the team read is 200 and empty; the assignment is 200; the delete is 204, the team is then 404
    // for the administrator, and the member still exists
    expect(read.status()).toBe(200);
    expect(((await read.json()) as Team).assignments).toEqual([]);
    expect(write.status()).toBe(200);
    expect(summary((await write.json()) as Team)).toEqual([`${member.identity}|Developer|Dev`]);
    expect(deleted.status()).toBe(204);
    await expectProblem(await request.get(teamPath(createdId)), 404, teamPath(createdId));
    expect((await request.get(userPath(member.id))).status()).toBe(200);
  } finally {
    if (createdId) {
      expect([204, 404]).toContain((await request.delete(`${WORKSPACES}/${createdId}`)).status());
    }
  }
});

test('WST-E2E-05 callers without Manage-Workspace are refused every workspace write and team route before validation or lookup', async ({
  access,
  request,
  reader,
  anonymous,
  ledger,
}) => {
  // GIVEN a workspace; a registered user holding only Developer on Dev; a token matching no user; the client-credentials
  // token; and a client with no token
  const { Dev } = await access.environments();
  const workspace = await emptyWorkspace(request, ledger, 'refused');
  const workflow = await standardRelease(request);
  const user = await access.register(IDENTITIES.userDev);
  await access.assign(user, 'Developer', Dev.id);
  const developer = await access.roleId('Developer');
  const callers = [
    ['developer', await access.as('userDev')],
    ['unregistered', await access.as('userUnregistered')],
    ['client credentials', reader],
  ] as const;
  const unknown = randomUUID();
  const tag = (await request.get(`${WORKSPACES}/${workspace.id}`)).headers()['etag'];
  const workspacesBefore = ((await (await request.get(WORKSPACES)).json()) as Workspace[]).map((w) => w.id).sort();
  const putPath = teamAssignmentPath(workspace.id, user.id, developer, Dev.id);

  for (const [label, caller] of callers) {
    // WHEN it reads the workspaces, then creates (empty body), edits and deletes a workspace, deletes an unknown one with
    // a malformed If-Match, reads the team, assigns through it, and reads an unknown team and assigns with a malformed user
    const read = await caller.get(WORKSPACES);
    const create = await caller.post(WORKSPACES, { data: {} });
    const edit = await caller.put(`${WORKSPACES}/${workspace.id}`, {
      headers: { 'If-Match': tag },
      data: { name: workspace.name, description: 'must not change', defaultWorkflowId: workflow.id },
    });
    const remove = await caller.delete(`${WORKSPACES}/${workspace.id}`);
    const removeUnknown = await caller.delete(`${WORKSPACES}/${unknown}`, { headers: { 'If-Match': 'abc' } });
    const teamRead = await caller.get(teamPath(workspace.id));
    const teamWrite = await caller.put(putPath);
    const unknownTeam = await caller.get(teamPath(unknown));
    const malformedWrite = await caller.put(teamAssignmentPath(workspace.id, 'not-a-uuid', developer, Dev.id));

    // THEN the read is 200 and every write or team route is a 403 problem for its own path (not 400, 404 or 412), and
    // the workspace, the list and the team are unchanged
    expect(read.status(), label).toBe(200);
    await expectForbidden(create, WORKSPACES);
    await expectForbidden(edit, `${WORKSPACES}/${workspace.id}`);
    await expectForbidden(remove, `${WORKSPACES}/${workspace.id}`);
    await expectForbidden(removeUnknown, `${WORKSPACES}/${unknown}`);
    await expectForbidden(teamRead, teamPath(workspace.id));
    await expectForbidden(teamWrite, putPath);
    await expectForbidden(unknownTeam, teamPath(unknown));
    await expectForbidden(malformedWrite, teamAssignmentPath(workspace.id, 'not-a-uuid', developer, Dev.id));
  }
  expect((await request.get(`${WORKSPACES}/${workspace.id}`)).headers()['etag']).toBe(tag);
  expect(((await (await request.get(WORKSPACES)).json()) as Workspace[]).map((w) => w.id).sort()).toEqual(
    workspacesBefore,
  );
  expect((await readTeam(request, workspace.id)).assignments).toEqual([]);

  // AND the administrator, for the same requests that were refused, gets the validation and not-found answers
  await expectProblem(await request.get(teamPath(unknown)), 404, teamPath(unknown));
  await expectProblemJson(
    await request.put(teamAssignmentPath(workspace.id, 'not-a-uuid', developer, Dev.id)),
    400,
    teamAssignmentPath(workspace.id, 'not-a-uuid', developer, Dev.id),
  );
  expect((await request.delete(`${WORKSPACES}/${unknown}`)).status()).toBe(404);

  // AND a client with no token gets 401 with a Bearer challenge, not 403
  for (const [response, path] of [
    [await anonymous.get(teamPath(workspace.id)), teamPath(workspace.id)],
    [await anonymous.put(putPath), putPath],
    [await anonymous.post(WORKSPACES, { data: {} }), WORKSPACES],
    [await anonymous.get(WORKSPACES), WORKSPACES],
  ] as const) {
    await expectProblem(response, 401, path);
    expect(response.headers()['www-authenticate']).toMatch(/^Bearer/);
  }
});

test('WST-E2E-06 a team assignment allows the next flag write in its workspace only, and removing it stops the next one', async ({
  access,
  request,
  ledger,
}) => {
  // GIVEN the seeded Global workspace and an empty second workspace, and a registered user with no direct assignment
  const { Dev, Test } = await access.environments();
  const global = await access.globalWorkspace();
  const second = await emptyWorkspace(request, ledger, 'flag-other');
  const user = await access.register(IDENTITIES.userDev);
  const developer = await access.roleId('Developer');
  const dev = await access.as('userDev');
  const beforeAssign = await dev.post(FEATURES, { data: await access.flagData(`e2e-${stamp()}-pre`, Dev.id) });
  const secondBefore = (await listFlags(request, second.name)).map((flag) => flag.name);

  // WHEN the administrator assigns Developer on Dev through Global's team and the user immediately creates a flag in Global
  // for Dev, then for Test, then in the second workspace for Dev, updates the flag it created, and the administrator then
  // removes the assignment and the user creates in Global for Dev again
  const assigned = await request.put(teamAssignmentPath(global.id, user.id, developer, Dev.id));
  const own = await access.postFlag(dev, await access.flagData(`e2e-${stamp()}-team`, Dev.id));
  const inTest = await dev.post(FEATURES, { data: await access.flagData(`e2e-${stamp()}-test`, Test.id) });
  const inSecond = await dev.post(FEATURES, {
    data: await access.flagData(`e2e-${stamp()}-second`, Dev.id, { workspaceId: second.id }),
  });
  const created = (await own.json()) as ApiFlag;
  const updated = await dev.put(own.headers()['location'], {
    headers: { 'If-Match': own.headers()['etag'] },
    data: await access.flagData(created.name, Dev.id, { description: 'changed through the team' }),
  });
  const userBody = (await (await request.get(userPath(user.id))).json()) as User;
  const removed = await request.delete(teamAssignmentPath(global.id, user.id, developer, Dev.id));
  const afterRemoval = await dev.post(FEATURES, { data: await access.flagData(`e2e-${stamp()}-gone`, Dev.id) });

  // THEN before any assignment the create is a 403; after it the next create is 201 with environment Dev; Test and the
  // second workspace are 403 problems; the update is 200 with the new description and ETag "2"; the user body shows no
  // team assignment; after the removal the very next create is a 403 problem; the second workspace owns no flag
  await expectForbidden(beforeAssign, FEATURES);
  expect(assigned.status()).toBe(200);
  expect(own.status()).toBe(201);
  expect(created.environment).toEqual({ id: Dev.id, name: 'Dev' });
  await expectForbidden(inTest, FEATURES);
  await expectForbidden(inSecond, FEATURES);
  expect(updated.status()).toBe(200);
  expect(updated.headers()['etag']).toBe('"2"');
  expect(((await updated.json()) as ApiFlag).description).toBe('changed through the team');
  expect(userBody.assignments).toEqual([]);
  expect(userBody.effectiveGrants).toEqual([]);
  expect(removed.status()).toBe(200);
  await expectForbidden(afterRemoval, FEATURES);
  expect((await listFlags(request, second.name)).map((flag) => flag.name)).toEqual(secondBefore);
});

test('WST-E2E-07 a team-only caller cannot update a flag another workspace owns, even one shared with its team, nor move one without a right there', async ({
  access,
  request,
  ledger,
}) => {
  // GIVEN a flag owned by Global in Dev, an empty second workspace, and a user assigned Developer on Dev through the second
  // workspace's team only
  const { Dev } = await access.environments();
  const global = await access.globalWorkspace();
  const second = await emptyWorkspace(request, ledger, 'move-target');
  const seeded = await access.seedFlag(`e2e-${stamp()}-owned`, Dev.id);
  const user = await access.register(IDENTITIES.userDev);
  const developer = await access.roleId('Developer');
  expect((await request.put(teamAssignmentPath(second.id, user.id, developer, Dev.id))).status()).toBe(200);
  const dev = await access.as('userDev');
  const before = await readFlag(request, seeded.path);

  // WHEN it updates the flag keeping Global as owner, and moves it to the second workspace, where it holds the right
  const keeps = await dev.put(seeded.path, {
    headers: { 'If-Match': before.etag },
    data: await access.flagData(seeded.flag.name, Dev.id, { description: 'must not change' }),
  });
  const moves = await dev.put(seeded.path, {
    headers: { 'If-Match': before.etag },
    data: await access.flagData(seeded.flag.name, Dev.id, { workspaceId: second.id, description: 'must not change' }),
  });

  // THEN both are 403 problems for the flag path and the flag keeps its owner, body and ETag
  await expectForbidden(keeps, seeded.path);
  await expectForbidden(moves, seeded.path);
  expect(await readFlag(request, seeded.path)).toEqual(before);
  expect(before.flag.workspaceId).toBe(global.id);
});

test('WST-E2E-08 a team-only caller updates its own workspace flag, is refused a move without a right in the target or without a readable target, and moves where it holds both', async ({
  access,
  request,
  ledger,
}) => {
  // GIVEN a flag owned by Global in Dev, an empty second workspace, and a user assigned Developer on Dev through Global's
  // team only
  const { Dev } = await access.environments();
  const global = await access.globalWorkspace();
  const second = await emptyWorkspace(request, ledger, 'move-to');
  const seeded = await access.seedFlag(`e2e-${stamp()}-move`, Dev.id);
  const user = await access.register(IDENTITIES.userDev);
  const developer = await access.roleId('Developer');
  expect((await request.put(teamAssignmentPath(global.id, user.id, developer, Dev.id))).status()).toBe(200);
  const dev = await access.as('userDev');
  let moved = false;
  const putAs = async (caller: typeof dev, etag: string, extra: Record<string, unknown>) =>
    caller.put(seeded.path, {
      headers: { 'If-Match': etag },
      data: await access.flagData(seeded.flag.name, Dev.id, extra),
    });

  try {
    // WHEN it updates keeping the owner; moves to the second workspace where it holds nothing; sends a short name together
    // with that move; sends no workspaceId and a malformed one; the administrator sends the missing and the malformed
    // workspaceId; then it is also assigned Developer on Dev through the second workspace and moves the flag there
    const keeps = await putAs(dev, seeded.etag, { description: 'kept owner' });
    const afterKeep = await readFlag(request, seeded.path);
    const noRight = await putAs(dev, afterKeep.etag, { workspaceId: second.id });
    const invalidAndNoRight = await putAs(dev, afterKeep.etag, { workspaceId: second.id, name: 'ab' });
    const missing = await putAs(dev, afterKeep.etag, { workspaceId: undefined });
    const malformed = await putAs(dev, afterKeep.etag, { workspaceId: 'not-a-uuid' });
    const adminMissing = await putAs(request, afterKeep.etag, { workspaceId: undefined });
    const adminMalformed = await putAs(request, afterKeep.etag, { workspaceId: 'not-a-uuid' });
    const unchanged = await readFlag(request, seeded.path);
    expect((await request.put(teamAssignmentPath(second.id, user.id, developer, Dev.id))).status()).toBe(200);
    const move = await putAs(dev, afterKeep.etag, { workspaceId: second.id, description: 'moved by team member' });
    moved = move.status() === 200;

    // THEN the same-owner update is 200 with ETag "2"; the four refused requests are 403 problems and leave the flag as it
    // was; the administrator gets 400 problems naming workspaceId for the same two bodies; after the second assignment the
    // move is 200 and the flag now names the second workspace as owner with ETag "3"
    expect(keeps.status()).toBe(200);
    expect(keeps.headers()['etag']).toBe('"2"');
    for (const response of [noRight, invalidAndNoRight, missing, malformed]) {
      await expectForbidden(response, seeded.path);
    }
    for (const response of [adminMissing, adminMalformed]) {
      const problem = await expectProblem(response, 400, seeded.path);
      expect(problem.errors).toEqual(expect.arrayContaining([expect.objectContaining({ field: 'workspaceId' })]));
    }
    expect(unchanged).toEqual(afterKeep);
    expect(move.status()).toBe(200);
    expect(((await move.json()) as ApiFlag).workspaceId).toBe(second.id);
    expect(move.headers()['etag']).toBe('"3"');
  } finally {
    // The flag cannot be deleted, but moving it back leaves the second workspace empty so teardown can delete it.
    if (moved) {
      const current = await readFlag(request, seeded.path);
      const back = await putAs(request, current.etag, { workspaceId: global.id });
      expect(back.status()).toBe(200);
    }
  }
});

test('WST-E2E-09 deleting a user, a role, an environment or a workspace removes the matching team assignments', async ({
  access,
  request,
  ledger,
  roles,
}) => {
  // GIVEN a workspace whose team holds assignments for a user to delete, for a user who stays through a journey role and
  // through a journey environment, and Tester on Test for the survivor
  const { Dev, Test } = await access.environments();
  const workspace = await emptyWorkspace(request, ledger, 'cleanup');
  const doomed = await access.register(`e2e-doomed-${stamp()}`);
  const survivor = await access.register(`e2e-survivor-${stamp()}`);
  const developer = await access.roleId('Developer');
  const tester = await access.roleId('Tester');
  const { body: role } = await roles.create(ledger.name('team-role'));
  const environment = await ledger.createEnvironment('team-env');
  const put = (user: User, roleId: string, environmentId: string) =>
    request.put(teamAssignmentPath(workspace.id, user.id, roleId, environmentId));
  for (const response of [
    await put(doomed, developer, Dev.id),
    await put(survivor, tester, Test.id),
    await put(survivor, role.id, Dev.id),
    await put(survivor, developer, environment.id),
  ]) {
    expect(response.status()).toBe(200);
  }
  expect((await readTeam(request, workspace.id)).assignments).toHaveLength(4);

  // WHEN the administrator deletes the doomed user, the journey role and the journey environment, one after the other
  const deleteUser = await request.delete(userPath(doomed.id));
  const afterUser = summary(await readTeam(request, workspace.id));
  const deleteRole = await request.delete(`${ROLES}/${role.id}`);
  const afterRole = summary(await readTeam(request, workspace.id));
  const deleteEnvironment = await request.delete(`${ENVIRONMENTS}/${environment.id}`);
  const afterEnvironment = summary(await readTeam(request, workspace.id));

  // THEN each delete is 204 and the team loses exactly the matching rows, so only the survivor's Tester on Test is left
  expect(deleteUser.status()).toBe(204);
  expect(afterUser).toHaveLength(3);
  expect(afterUser.some((line) => line.startsWith(doomed.identity))).toBe(false);
  expect(deleteRole.status()).toBe(204);
  expect(afterRole).toHaveLength(2);
  expect(deleteEnvironment.status()).toBe(204);
  expect(afterEnvironment).toEqual([`${survivor.identity}|Tester|Test`]);

  // AND deleting the workspace is 204 (the team is no blocker), its team is then 404, and the user and the seeded role stay
  const deleteWorkspace = await request.delete(`${WORKSPACES}/${workspace.id}`);
  expect(deleteWorkspace.status()).toBe(204);
  await expectProblem(await request.get(teamPath(workspace.id)), 404, teamPath(workspace.id));
  expect((await request.get(userPath(survivor.id))).status()).toBe(200);
  expect((await request.get(`${ROLES}/${tester}`)).status()).toBe(200);
});

test('WST-E2E-10 a registered user who is deleted and registered again does not regain its team rights', async ({
  access,
  request,
}) => {
  // GIVEN a user assigned Developer on Dev through Global's team who then is deleted, and the same identity registered
  // again
  const { Dev } = await access.environments();
  const global = await access.globalWorkspace();
  const developer = await access.roleId('Developer');
  const first = await access.register(IDENTITIES.userDev);
  expect((await request.put(teamAssignmentPath(global.id, first.id, developer, Dev.id))).status()).toBe(200);
  const dev = await access.as('userDev');
  expect((await request.delete(userPath(first.id))).status()).toBe(204);
  const again = await access.register(IDENTITIES.userDev);

  // WHEN that user's token creates a flag in Global for Dev
  const response = await dev.post(FEATURES, { data: await access.flagData(`e2e-${stamp()}-reborn`, Dev.id) });

  // THEN the answer is a 403 problem, a different user id was issued, and Global's team holds nothing for the identity
  await expectForbidden(response, FEATURES);
  expect(again.id).not.toBe(first.id);
  expect(summary(await readTeam(request, global.id)).some((line) => line.startsWith(IDENTITIES.userDev))).toBe(false);
});
