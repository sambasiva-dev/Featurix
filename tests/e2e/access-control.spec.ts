import { randomUUID } from 'node:crypto';
import type { APIRequestContext } from '@playwright/test';
import {
  ENVIRONMENTS,
  FEATURES,
  FLAG_KEYS_WITH_ENVIRONMENT,
  IDENTITIES,
  ROLES,
  USERS,
  assignmentPath,
  expect,
  expectForbidden,
  expectProblem,
  fieldError,
  test,
  userPath,
  type ApiFlag,
  type User,
} from './support/access';
import { WORKFLOWS, WORKSPACES, type Environment } from './support/featurix';

// Authorization by stored roles (specs/api-authentication, feature-flags, environments, workflows, workspaces, users).
// Identities: `request` = bootstrap token (featurix-admin-client); `access.as(client)` = a token whose `oid` is the identity
// the journey registers (docker/mock-oauth2-server/config.json). The deployment must run with
// FEATURIX_SECURITY_IDENTITY_CLAIM=oid (docker-compose.yml). Checks 401, then 403, then 400/404 are exercised over a real
// socket; the in-process ITs own the finer cases.
// Residue: users and assignments are deleted in teardown. Feature flags cannot be deleted, so every flag a journey creates
// stays in the seeded Global workspace and is reported as an `e2e-residue` annotation; names carry an `e2e-<run>-` prefix.

const stamp = () => randomUUID().slice(0, 8);

async function flagNames(request: APIRequestContext): Promise<string[]> {
  const response = await request.get(FEATURES);
  expect(response.status()).toBe(200);
  return ((await response.json()) as ApiFlag[]).map((flag) => flag.name);
}

async function readFlag(request: APIRequestContext, path: string) {
  const response = await request.get(path);
  expect(response.status()).toBe(200);
  return { flag: (await response.json()) as ApiFlag, etag: response.headers()['etag'] };
}

test('a user holding Developer on Dev creates a flag in Dev and the response names that environment', async ({
  access,
  request,
}) => {
  // GIVEN a registered user assigned Developer on Dev, sending a token whose oid is that user's identity
  const { Dev } = await access.environments();
  const user = await access.register(IDENTITIES.userDev);
  await access.assign(user, 'Developer', Dev.id);
  const dev = await access.as('userDev');
  const name = `e2e-${stamp()}-pay`;

  // WHEN it creates a flag with environmentId Dev
  const response = await access.postFlag(dev, await access.flagData(name, Dev.id));

  // THEN 201 application/json, Location and ETag "1", eleven properties, environment exactly {id, name} of Dev, and a
  // read by the bootstrap token returns the same body
  expect(response.status()).toBe(201);
  expect(response.headers()['content-type']).toContain('application/json');
  expect(response.headers()['etag']).toBe('"1"');
  expect(response.headers()['location']).toMatch(new RegExp(`^${FEATURES}/[0-9a-f-]{36}$`));
  const body = (await response.json()) as ApiFlag;
  expect(Object.keys(body).sort()).toEqual(FLAG_KEYS_WITH_ENVIRONMENT);
  expect(body.name).toBe(name.toUpperCase());
  expect(body.environment).toEqual({ id: Dev.id, name: 'Dev' });
  expect(Object.keys(body.environment).sort()).toEqual(['id', 'name']);
  expect((await readFlag(request, response.headers()['location'])).flag).toEqual(body);
});

test('a user holding Developer on Dev is refused a flag in Test, and a bad body is refused before it is validated', async ({
  access,
  request,
}) => {
  // GIVEN Developer on Dev only
  const { Dev, Test } = await access.environments();
  const user = await access.register(IDENTITIES.userDev);
  await access.assign(user, 'Developer', Dev.id);
  const dev = await access.as('userDev');
  const name = `e2e-${stamp()}-test`;
  const before = await flagNames(request);

  // WHEN it creates a flag in Test, one without environmentId, one in an unknown environment, and posts an empty body
  const inTest = await dev.post(FEATURES, { data: await access.flagData(name, Test.id) });
  const noEnvironment = await dev.post(FEATURES, { data: await access.flagData(name, undefined) });
  const unknown = await dev.post(FEATURES, { data: await access.flagData(name, randomUUID()) });
  const empty = await dev.post(FEATURES, { data: {} });

  // THEN every answer is a 403 problem for /api/v1/features, not a 400, and no flag was stored
  for (const response of [inTest, noEnvironment, unknown, empty]) {
    await expectForbidden(response, FEATURES);
  }
  expect(await flagNames(request)).toEqual(before);
});

test('a user holding Developer on Dev updates a flag in Dev, but not one in Test, and an unknown flag is 403 for it and 404 for the bootstrap token', async ({
  access,
  request,
}) => {
  // GIVEN flags in Dev and in Test created by the bootstrap token, and a user holding Developer on Dev
  const { Dev, Test } = await access.environments();
  const user = await access.register(IDENTITIES.userDev);
  await access.assign(user, 'Developer', Dev.id);
  const dev = await access.as('userDev');
  const inDev = await access.seedFlag(`e2e-${stamp()}-upd-dev`, Dev.id);
  const inTest = await access.seedFlag(`e2e-${stamp()}-upd-test`, Test.id);
  const unknownPath = `${FEATURES}/${randomUUID()}`;

  // WHEN the user updates each flag with If-Match "1", and both identities update an unknown flag
  const ok = await dev.put(inDev.path, {
    headers: { 'If-Match': '"1"' },
    data: await access.flagData(inDev.flag.name, Dev.id, { description: 'changed by developer' }),
  });
  const refused = await dev.put(inTest.path, {
    headers: { 'If-Match': '"1"' },
    data: await access.flagData(inTest.flag.name, Test.id, { description: 'must not change' }),
  });
  const devUnknown = await dev.put(unknownPath, { data: await access.flagData('e2e-none', Dev.id) });
  const adminUnknown = await request.put(unknownPath, { data: await access.flagData('e2e-none', Dev.id) });

  // THEN the Dev update is 200 with ETag "2" and the new description; the Test update is a 403 problem and that flag is
  // unchanged (ETag "1"); the unknown flag is 403 for the user and 404 for the bootstrap token
  expect(ok.status()).toBe(200);
  expect(ok.headers()['etag']).toBe('"2"');
  expect(((await ok.json()) as ApiFlag).description).toBe('changed by developer');
  await expectForbidden(refused, inTest.path);
  const unchanged = await readFlag(request, inTest.path);
  expect(unchanged.etag).toBe('"1"');
  expect(unchanged.flag).toEqual(inTest.flag);
  await expectForbidden(devUnknown, unknownPath);
  await expectProblem(adminUnknown, 404, unknownPath);
});

test('a flag needs a known environment, cannot change its environment, and the answers are 400 problems for the bootstrap token', async ({
  access,
  request,
}) => {
  // GIVEN a flag in Dev created by the bootstrap token
  const { Dev, Test } = await access.environments();
  const seeded = await access.seedFlag(`e2e-${stamp()}-env`, Dev.id);
  const before = await readFlag(request, seeded.path);
  const missing = randomUUID();

  // WHEN the bootstrap token creates flags without environmentId, with a malformed one and with an unknown one, and
  // updates the flag naming Test and naming an unknown environment
  const noEnvironment = await request.post(FEATURES, { data: await access.flagData(`e2e-${stamp()}-a`, undefined) });
  const malformed = await request.post(FEATURES, { data: await access.flagData(`e2e-${stamp()}-b`, 'not-a-uuid') });
  const unknown = await request.post(FEATURES, { data: await access.flagData(`e2e-${stamp()}-c`, missing) });
  const moved = await request.put(seeded.path, {
    headers: { 'If-Match': '"1"' },
    data: await access.flagData(seeded.flag.name, Test.id),
  });
  const movedUnknown = await request.put(seeded.path, {
    data: await access.flagData(seeded.flag.name, missing),
  });

  // THEN the three creates are 400 problems naming environmentId (the unknown one with UNKNOWN_ENVIRONMENT), both
  // updates are 400 ENVIRONMENT_IMMUTABLE, and the flag keeps its environment and ETag
  expect((await expectProblem(noEnvironment, 400, FEATURES)).errors).toEqual(
    expect.arrayContaining([expect.objectContaining({ field: 'environmentId' })]),
  );
  expect((await expectProblem(malformed, 400, FEATURES)).errors).toEqual(
    expect.arrayContaining([expect.objectContaining({ field: 'environmentId' })]),
  );
  expect((await expectProblem(unknown, 400, FEATURES)).errors).toEqual([
    fieldError('environmentId', 'UNKNOWN_ENVIRONMENT'),
  ]);
  expect((await expectProblem(moved, 400, seeded.path)).errors).toEqual([
    fieldError('environmentId', 'ENVIRONMENT_IMMUTABLE'),
  ]);
  expect((await expectProblem(movedUnknown, 400, seeded.path)).errors).toEqual([
    fieldError('environmentId', 'ENVIRONMENT_IMMUTABLE'),
  ]);
  expect(await readFlag(request, seeded.path)).toEqual(before);
});

test('a registered user with no assignments, an unregistered token and a client-credentials token are view-only', async ({
  access,
  request,
  reader,
}) => {
  // GIVEN a registered user with no assignments, a valid token that matches no user, and the reader client token
  // (no oid claim, so no user)
  const { Dev } = await access.environments();
  await access.register(IDENTITIES.userDev);
  const bare = await access.as('userDev');
  const unregistered = await access.as('userUnregistered');
  const before = await flagNames(request);
  const reads = [FEATURES, ENVIRONMENTS, WORKFLOWS, WORKSPACES, ROLES];

  for (const [label, caller] of [
    ['registered without assignments', bare],
    ['unregistered', unregistered],
    ['client credentials', reader],
  ] as const) {
    // WHEN the caller reads every open family, then tries a flag create and lists users
    const statuses = await Promise.all(reads.map(async (path) => (await caller.get(path)).status()));
    const create = await caller.post(FEATURES, { data: await access.flagData(`e2e-${stamp()}-view`, Dev.id) });
    const list = await caller.get(USERS);

    // THEN every read is 200, the flag create is a 403 problem, the user list is a 403 problem, and nothing is stored
    expect(statuses, label).toEqual(reads.map(() => 200));
    await expectForbidden(create, FEATURES);
    await expectForbidden(list, USERS);
  }
  expect(await flagNames(request)).toEqual(before);
});

test('a user holding only Developer on Dev is refused every administration write, but may still write a workspace', async ({
  access,
  request,
  ledger,
}) => {
  // GIVEN Developer on Dev only, and a journey user and journey environment to aim writes at
  const { Dev, Test } = await access.environments();
  const user = await access.register(IDENTITIES.userDev);
  await access.assign(user, 'Developer', Dev.id);
  const dev = await access.as('userDev');
  const victim = await access.register(`e2e-victim-${stamp()}`);
  const environment = await ledger.createEnvironment('guarded');
  const workflows = (await (await request.get(WORKFLOWS)).json()) as Array<{ id: string }>;
  const roleId = await access.roleId('Tester');
  const writes: Array<[string, () => ReturnType<APIRequestContext['post']>]> = [
    [USERS, () => dev.post(USERS, { data: { identity: `e2e-nope-${stamp()}` } })],
    [userPath(victim.id), () => dev.delete(userPath(victim.id))],
    [
      assignmentPath(victim.id, roleId, Test.id),
      () => dev.put(assignmentPath(victim.id, roleId, Test.id)),
    ],
    [ROLES, () => dev.post(ROLES, { data: { name: `e2e-${stamp()}-role`, description: 'no' } })],
    [ENVIRONMENTS, () => dev.post(ENVIRONMENTS, { data: { name: `e2e-${stamp()}-env`, description: 'no' } })],
    [`${ENVIRONMENTS}/${environment.id}`, () => dev.delete(`${ENVIRONMENTS}/${environment.id}`)],
    [
      WORKFLOWS,
      () =>
        dev.post(WORKFLOWS, {
          data: { name: `e2e-${stamp()}-wf`, description: 'no', environmentIds: [Dev.id, Test.id] },
        }),
    ],
    [`${WORKFLOWS}/${workflows[0].id}`, () => dev.delete(`${WORKFLOWS}/${workflows[0].id}`)],
  ];

  // WHEN it attempts each write
  const responses = await Promise.all(writes.map(([, send]) => send()));

  // THEN each is a 403 problem for its own path; the victim, the environment and every workflow still exist
  for (const [index, [path]] of writes.entries()) {
    await expectForbidden(responses[index], path);
  }
  expect(((await (await request.get(userPath(victim.id))).json()) as User).assignments).toEqual([]);
  expect((await request.get(`${ENVIRONMENTS}/${environment.id}`)).status()).toBe(200);
  expect((await request.get(`${WORKFLOWS}/${workflows[0].id}`)).status()).toBe(200);

  // AND a workspace write stays open: the same user creates a workspace (201) and the bootstrap token removes it
  const created = await dev.post(WORKSPACES, {
    data: { name: `e2e-${stamp()}-open`, description: 'open write', defaultWorkflowId: workflows[0].id },
  });
  expect(created.status()).toBe(201);
  const workspace = (await created.json()) as { id: string };
  expect((await request.delete(`${WORKSPACES}/${workspace.id}`)).status()).toBe(204);
});

test('a user holding Manager on Dev reads the user registry but cannot write to it', async ({ access, request }) => {
  // GIVEN a registered user assigned Manager (which grants Manage-Workspace) on Dev
  const { Dev } = await access.environments();
  const user = await access.register(IDENTITIES.userManager);
  await access.assign(user, 'Manager', Dev.id);
  const manager = await access.as('userManager');

  // WHEN it lists users, retrieves its own record, lists its assignments, and then registers a user and deletes itself
  const list = await manager.get(USERS);
  const own = await manager.get(userPath(user.id));
  const assignments = await manager.get(`${userPath(user.id)}/assignments`);
  const post = await manager.post(USERS, { data: { identity: `e2e-nope-${stamp()}` } });
  const del = await manager.delete(userPath(user.id));

  // THEN the three reads are 200 JSON, the two writes are 403 problems, and the user still exists
  expect(list.status()).toBe(200);
  expect(((await list.json()) as User[]).some((entry) => entry.id === user.id)).toBe(true);
  expect(own.status()).toBe(200);
  expect(((await own.json()) as User).identity).toBe(IDENTITIES.userManager);
  expect(assignments.status()).toBe(200);
  await expectForbidden(post, USERS);
  await expectForbidden(del, userPath(user.id));
  expect((await request.get(userPath(user.id))).status()).toBe(200);
});

test('a user holding the stored Admin role is an administrator: it writes environments, roles, users and flags', async ({
  access,
  request,
}) => {
  // GIVEN a registered user assigned Admin on Dev (organization-wide), with a token that has no featurix-admin role
  const { Dev, Test } = await access.environments();
  const user = await access.register(IDENTITIES.userStoredAdmin);
  await access.assign(user, 'Admin', Dev.id);
  const admin = await access.as('userStoredAdmin');
  const created: Array<() => Promise<unknown>> = [];

  try {
    // WHEN it creates an environment, a role, a user and a flag in Test (an environment it holds nothing on by itself)
    const environment = await admin.post(ENVIRONMENTS, { data: { name: `e2e-${stamp()}-adm`, description: 'by admin' } });
    const environmentBody = (await environment.json()) as Environment;
    created.push(() => request.delete(`${ENVIRONMENTS}/${environmentBody.id}`));
    const role = await admin.post(ROLES, { data: { name: `e2e-${stamp()}-adm`, description: 'by admin' } });
    const roleBody = (await role.json()) as { id: string };
    created.push(() => request.delete(`${ROLES}/${roleBody.id}`));
    const registered = await admin.post(USERS, { data: { identity: `e2e-by-admin-${stamp()}` } });
    const registeredBody = (await registered.json()) as User;
    created.push(() => request.delete(userPath(registeredBody.id)));
    const flag = await access.postFlag(admin, await access.flagData(`e2e-${stamp()}-adm`, Test.id));

    // THEN every create is 201 with its normal body
    expect(environment.status()).toBe(201);
    expect(role.status()).toBe(201);
    expect(registered.status()).toBe(201);
    expect(flag.status()).toBe(201);
    expect(((await flag.json()) as ApiFlag).environment).toEqual({ id: Test.id, name: 'Test' });
  } finally {
    for (const undo of created.reverse()) {
      await undo();
    }
  }
});

test('a token whose identity differs only in case matches no user and is refused a flag update', async ({ access, request }) => {
  // GIVEN a user registered as e2e-user-dev holding Developer on Dev, a flag in Dev, and a token whose oid is E2E-USER-DEV
  const { Dev } = await access.environments();
  const user = await access.register(IDENTITIES.userDev);
  await access.assign(user, 'Developer', Dev.id);
  const seeded = await access.seedFlag(`e2e-${stamp()}-case`, Dev.id);
  const upper = await access.as('userDevUpper');

  // WHEN the upper-case token updates the flag
  const response = await upper.put(seeded.path, {
    headers: { 'If-Match': '"1"' },
    data: await access.flagData(seeded.flag.name, Dev.id, { description: 'must not change' }),
  });

  // THEN the answer is a 403 problem, and the flag is unchanged
  await expectForbidden(response, seeded.path);
  expect(await readFlag(request, seeded.path)).toEqual({ flag: seeded.flag, etag: '"1"' });
});

test('removing an assignment takes effect on the very next write, and deleting the user does the same', async ({
  access,
}) => {
  // GIVEN a user holding Developer on Dev who has just created a flag
  const { Dev } = await access.environments();
  const developer = await access.roleId('Developer');
  const user = await access.register(IDENTITIES.userDev);
  await access.assign(user, 'Developer', Dev.id);
  const dev = await access.as('userDev');
  const allowed = await access.postFlag(dev, await access.flagData(`e2e-${stamp()}-fresh-a`, Dev.id));
  expect(allowed.status()).toBe(201);

  // WHEN the assignment is removed and the same token writes again, then the assignment is restored and the user deleted
  expect((await access.admin.delete(assignmentPath(user.id, developer, Dev.id))).status()).toBe(200);
  const afterRemoval = await dev.post(FEATURES, { data: await access.flagData(`e2e-${stamp()}-fresh-b`, Dev.id) });
  await access.assign(user, 'Developer', Dev.id);
  const restored = await access.postFlag(dev, await access.flagData(`e2e-${stamp()}-fresh-c`, Dev.id));
  expect((await access.admin.delete(userPath(user.id))).status()).toBe(204);
  const afterDelete = await dev.post(FEATURES, { data: await access.flagData(`e2e-${stamp()}-fresh-d`, Dev.id) });

  // THEN the write after the removal is a 403 problem, the write after the restore is 201, and the write after the user
  // was deleted is a 403 problem
  await expectForbidden(afterRemoval, FEATURES);
  expect(restored.status()).toBe(201);
  await expectForbidden(afterDelete, FEATURES);
});

test('an environment used by a flag is not deleted, and the 409 names the flag with its workspace', async ({
  access,
  request,
}, testInfo) => {
  // GIVEN a journey environment and a flag in it, owned by the seeded Global workspace. The flag API has no delete, so
  // this environment and flag stay behind as residue (reported as an annotation). The ledger is not used here because
  // its teardown requires every environment to be deletable.
  const created = await request.post(ENVIRONMENTS, { data: { name: `e2e-${stamp()}-flagged`, description: 'e2e' } });
  expect(created.status()).toBe(201);
  const environment = (await created.json()) as Environment;
  testInfo.annotations.push({
    type: 'e2e-residue',
    description: `environment ${environment.name} (${environment.id}) is kept: a flag uses it and flags cannot be deleted`,
  });
  const seeded = await access.seedFlag(`e2e-${stamp()}-inuse`, environment.id);
  const path = `${ENVIRONMENTS}/${environment.id}`;

  // WHEN the bootstrap token deletes the environment
  const response = await request.delete(path);

  // THEN the answer is a 409 problem whose detail names the flag as NAME (Global), the environment still exists and the
  // flag still shows it
  const body = await expectProblem(response, 409, path);
  expect(body.detail).toContain(`${seeded.flag.name} (Global)`);
  expect((await request.get(path)).status()).toBe(200);
  expect((await readFlag(request, seeded.path)).flag.environment.id).toBe(environment.id);
});

test('the flag and administration routes check the token before anything else', async ({ anonymous, access }) => {
  // GIVEN a client with no Authorization header
  const { Dev } = await access.environments();
  const data = await access.flagData(`e2e-${stamp()}-anon`, Dev.id);
  const unknownFlag = `${FEATURES}/${randomUUID()}`;

  // WHEN it creates a flag, updates an unknown flag, posts an environment and posts an empty workflow
  const responses = [
    [await anonymous.post(FEATURES, { data }), FEATURES],
    [await anonymous.put(unknownFlag, { data }), unknownFlag],
    [await anonymous.post(ENVIRONMENTS, { data: {} }), ENVIRONMENTS],
    [await anonymous.post(WORKFLOWS, { data: {} }), WORKFLOWS],
  ] as const;

  // THEN every answer is a 401 problem with a Bearer challenge, not a 403, 400 or 404
  for (const [response, path] of responses) {
    await expectProblem(response, 401, path);
    expect(response.headers()['www-authenticate']).toMatch(/^Bearer/);
  }
});
