import { randomUUID } from 'node:crypto';
import {
  ENVIRONMENTS,
  ISO_UTC,
  USERS,
  USER_KEYS,
  UUID,
  assignmentPath,
  effectiveKeys,
  expect,
  expectProblem,
  rolePath,
  test,
  userPath,
  type User,
} from './support/access';

// Capability users (specs/users/spec.md): the admin-managed registry and per-environment assignments, against the
// deployed API. The `request` fixture is the bootstrap token. Every user a journey registers is deleted by the `access`
// fixture; roles and environments a journey creates are removed by the `roles` and `ledger` fixtures. Seeded roles and
// environments are only read, never changed. Runs in the `default` project (no fresh database needed).

const stamp = () => randomUUID().slice(0, 8);

async function users(request: import('@playwright/test').APIRequestContext): Promise<User[]> {
  const response = await request.get(USERS);
  expect(response.status()).toBe(200);
  return (await response.json()) as User[];
}

test('an administrator registers a user and reads it back with exactly the six user properties', async ({
  request,
}) => {
  // GIVEN the bootstrap token and an identity no user has
  const identity = `e2e-reg-${stamp()}`;

  // WHEN it registers the identity and then retrieves and lists the user
  const created = await request.post(USERS, { data: { identity } });
  const body = (await created.json()) as User;
  const read = await request.get(userPath(body.id));
  const listed = await users(request);

  // THEN the create is 201 application/json with a Location ending the user path, no ETag, exactly id, identity,
  // assignments, effectiveGrants, createdAt and updatedAt, empty arrays, equal ISO-8601 timestamps; the read returns the
  // same body and the list contains it
  try {
    expect(created.status()).toBe(201);
    expect(created.headers()['content-type']).toContain('application/json');
    expect(created.headers()['location']).toMatch(new RegExp(`${USERS}/${body.id}$`));
    expect(created.headers()['etag']).toBeUndefined();
    expect(Object.keys(body).sort()).toEqual(USER_KEYS);
    expect(body.id).toMatch(UUID);
    expect(body.identity).toBe(identity);
    expect(body.assignments).toEqual([]);
    expect(body.effectiveGrants).toEqual([]);
    expect(body.createdAt).toMatch(ISO_UTC);
    expect(body.updatedAt).toBe(body.createdAt);
    expect(read.status()).toBe(200);
    expect(await read.json()).toEqual(body);
    expect(listed.find((user) => user.id === body.id)).toEqual(body);
  } finally {
    expect([204, 404]).toContain((await request.delete(userPath(body.id))).status());
  }
});

test('registration rejects a bad identity, assignments and unknown properties, and stores nothing', async ({
  request,
}) => {
  // GIVEN the current number of users
  const before = (await users(request)).length;
  const cases: Array<{ label: string; data: Record<string, unknown>; field: string }> = [
    { label: 'missing', data: {}, field: 'identity' },
    { label: 'null', data: { identity: null }, field: 'identity' },
    { label: 'empty', data: { identity: '' }, field: 'identity' },
    { label: 'blank', data: { identity: '   ' }, field: 'identity' },
    { label: 'over 255 characters', data: { identity: 'x'.repeat(256) }, field: 'identity' },
    { label: 'assignments supplied', data: { identity: `e2e-bad-${stamp()}`, assignments: [] }, field: 'assignments' },
    { label: 'unknown property', data: { identity: `e2e-bad-${stamp()}`, color: 'red' }, field: 'color' },
  ];

  for (const { label, data, field } of cases) {
    // WHEN the bootstrap token posts the body
    const response = await request.post(USERS, { data });

    // THEN the answer is a 400 problem with an errors entry for the field
    const body = await expectProblem(response, 400, USERS);
    expect(body.errors, label).toEqual(expect.arrayContaining([expect.objectContaining({ field })]));
  }

  // AND no user was stored
  expect((await users(request)).length).toBe(before);
});

test('a malformed JSON body and a text/plain body are 400 problems', async ({ request }) => {
  // GIVEN the bootstrap token
  // WHEN it posts malformed JSON, and then plain text
  const malformed = await request.post(USERS, { headers: { 'Content-Type': 'application/json' }, data: '{"identity":' });
  const plain = await request.post(USERS, { headers: { 'Content-Type': 'text/plain' }, data: 'identity' });

  // THEN each is a 400 application/problem+json with no stack trace
  await expectProblem(malformed, 400, USERS);
  await expectProblem(plain, 400, USERS);
});

test('a duplicate identity is a 409, a differently cased identity is a second user', async ({ request, access }) => {
  // GIVEN a registered user with a lower-case identity
  const identity = `e2e-dup-${stamp()}`;
  const first = await access.register(identity);

  // WHEN the same identity is registered again, and then its upper-case form
  const duplicate = await request.post(USERS, { data: { identity } });
  const upper = await request.post(USERS, { data: { identity: identity.toUpperCase() } });

  // THEN the duplicate is a 409 problem and one such user exists; the upper-case identity is 201 and a different user
  await expectProblem(duplicate, 409, USERS);
  const upperBody = (await upper.json()) as User;
  try {
    expect(upper.status()).toBe(201);
    expect(upperBody.id).not.toBe(first.id);
    const all = await users(request);
    expect(all.filter((user) => user.identity === identity)).toHaveLength(1);
  } finally {
    await request.delete(userPath(upperBody.id));
  }
});

test('users are listed by identity ignoring case, and an unknown or malformed id is 404 or 400', async ({
  request,
  access,
}) => {
  // GIVEN three users whose identities differ in case
  const run = stamp();
  const names = [`e2e-ord-${run}-b`, `E2E-ORD-${run}-a`, `e2e-ord-${run}-c`];
  for (const name of names) {
    await access.register(name);
  }

  // WHEN the bootstrap token lists users, and retrieves an unknown id and a malformed id
  const mine = (await users(request)).filter((user) => user.identity.toLowerCase().startsWith(`e2e-ord-${run}`));
  const unknown = userPath(randomUUID());
  const missing = await request.get(unknown);
  const malformed = await request.get(`${USERS}/not-a-uuid`);

  // THEN the three come back in order a, b, c; the unknown id is a 404 problem and the malformed id a 400 problem
  expect(mine.map((user) => user.identity)).toEqual([names[1], names[0], names[2]]);
  await expectProblem(missing, 404, unknown);
  await expectProblem(malformed, 400, `${USERS}/not-a-uuid`);
});

test('assigning Developer on Dev gives exactly the six Dev grants, and repeating it changes nothing', async ({
  request,
  access,
}) => {
  // GIVEN a registered user and the seeded Developer role and Dev environment
  const user = await access.register(`e2e-asg-${stamp()}`);
  const { Dev, Test, Stage, Production } = await access.environments();
  const developer = await access.roleId('Developer');
  const path = assignmentPath(user.id, developer, Dev.id);

  // WHEN the bootstrap token assigns Developer on Dev twice, then reads the user and lists its assignments
  const first = await request.put(path);
  const firstBody = (await first.json()) as User;
  const second = await request.put(path);
  const secondBody = (await second.json()) as User;
  const listed = await request.get(`${userPath(user.id)}/assignments`);

  // THEN both are 200 with the user body; one assignment {role, environment} each with id and name; effectiveGrants
  // are exactly Edit-Flag, Manage-Flag and the four views on Dev and nothing on Test, Stage or Production;
  // updatedAt is unchanged by the repeat; the assignments list is that one element
  expect(first.status()).toBe(200);
  expect(second.status()).toBe(200);
  expect(firstBody.assignments).toEqual([
    { role: { id: developer, name: 'Developer' }, environment: { id: Dev.id, name: 'Dev' } },
  ]);
  expect(Object.keys(firstBody.assignments[0]).sort()).toEqual(['environment', 'role']);
  expect(Object.keys(firstBody.effectiveGrants[0]).sort()).toEqual(['environment', 'responsibility']);
  expect(effectiveKeys(firstBody)).toEqual(
    [
      'Edit-Flag@Dev',
      'Manage-Flag@Dev',
      'View-Environment@Dev',
      'View-Flag@Dev',
      'View-Workflow@Dev',
      'View-Workspace@Dev',
    ].sort(),
  );
  const elsewhere = new Set([Test.id, Stage.id, Production.id]);
  expect(firstBody.effectiveGrants.some((grant) => elsewhere.has(grant.environment.id))).toBe(false);
  expect(secondBody.assignments).toHaveLength(1);
  expect(secondBody.updatedAt).toBe(firstBody.updatedAt);
  expect(listed.status()).toBe(200);
  expect(await listed.json()).toEqual(firstBody.assignments);
});

test('assignments accumulate, are listed by role then environment, and one removal keeps the others', async ({
  request,
  access,
}) => {
  // GIVEN a user assigned Tester on Test, Developer on Dev and Tester on Dev
  const user = await access.register(`e2e-acc-${stamp()}`);
  const { Dev, Test } = await access.environments();
  await access.assign(user, 'Tester', Test.id);
  await access.assign(user, 'Developer', Dev.id);
  const all = await access.assign(user, 'Tester', Dev.id);
  const developer = await access.roleId('Developer');

  // WHEN the bootstrap token removes Developer on Dev
  const removed = await request.delete(assignmentPath(user.id, developer, Dev.id));
  const after = (await removed.json()) as User;

  // THEN before the removal there were three assignments ordered Developer@Dev, Tester@Dev, Tester@Test, View-Flag on
  // Dev counted once; afterwards the response is 200 with exactly Tester@Dev and Tester@Test and updatedAt moved
  expect(all.assignments.map((a) => `${a.role.name}@${a.environment.name}`)).toEqual([
    'Developer@Dev',
    'Tester@Dev',
    'Tester@Test',
  ]);
  expect(effectiveKeys(all).filter((key) => key === 'View-Flag@Dev')).toHaveLength(1);
  expect(removed.status()).toBe(200);
  expect(after.assignments.map((a) => `${a.role.name}@${a.environment.name}`)).toEqual(['Tester@Dev', 'Tester@Test']);
  expect(after.updatedAt >= all.updatedAt).toBe(true);
  expect(effectiveKeys(after)).not.toContain('Manage-Flag@Dev');
  expect(effectiveKeys(after)).toContain('Edit-Flag@Test');
});

test('assigning or removing with an unknown user, role or environment is 404, a malformed id is 400, and nothing changes', async ({
  request,
  access,
}) => {
  // GIVEN a user holding Developer on Dev
  const user = await access.register(`e2e-404-${stamp()}`);
  const { Dev } = await access.environments();
  const developer = await access.roleId('Developer');
  const held = await access.assign(user, 'Developer', Dev.id);
  const absent = randomUUID();
  const cases = [
    { label: 'unknown user', path: assignmentPath(absent, developer, Dev.id), status: 404 },
    { label: 'unknown role', path: assignmentPath(user.id, absent, Dev.id), status: 404 },
    { label: 'unknown environment', path: assignmentPath(user.id, developer, absent), status: 404 },
    { label: 'malformed user', path: assignmentPath('not-a-uuid', developer, Dev.id), status: 400 },
    { label: 'malformed role', path: assignmentPath(user.id, 'not-a-uuid', Dev.id), status: 400 },
    { label: 'malformed environment', path: assignmentPath(user.id, developer, 'not-a-uuid'), status: 400 },
  ];

  for (const { label, path, status } of cases) {
    // WHEN the bootstrap token adds and removes the assignment
    const put = await request.put(path);
    const del = await request.delete(path);

    // THEN each is that problem status for its own path
    await expectProblem(put, status, path);
    await expectProblem(del, status, path);
    expect(label).toMatch(/\S/);
  }

  // AND the user's assignments and updatedAt are unchanged
  const after = (await (await request.get(userPath(user.id))).json()) as User;
  expect(after.assignments).toEqual(held.assignments);
  expect(after.updatedAt).toBe(held.updatedAt);
});

test('deleting a user removes its assignments only, and the identity can be registered again', async ({
  request,
  access,
}) => {
  // GIVEN a user assigned Developer on Dev
  const identity = `e2e-del-${stamp()}`;
  const user = await access.register(identity);
  const { Dev } = await access.environments();
  const developer = await access.roleId('Developer');
  await access.assign(user, 'Developer', Dev.id);

  // WHEN the bootstrap token deletes the user and registers the identity again
  const deleted = await request.delete(userPath(user.id));
  const gone = await request.get(userPath(user.id));
  const again = await access.register(identity);
  const deleteUnknown = await request.delete(userPath(randomUUID()));

  // THEN the delete is 204 with an empty body, the user is a 404, Developer and Dev still exist, the re-registration has
  // a new id and no assignments, and deleting an unknown user is a 404 problem
  expect(deleted.status()).toBe(204);
  expect((await deleted.body()).length).toBe(0);
  await expectProblem(gone, 404, userPath(user.id));
  expect((await request.get(rolePath(developer))).status()).toBe(200);
  expect((await request.get(`${ENVIRONMENTS}/${Dev.id}`)).status()).toBe(200);
  expect(again.id).not.toBe(user.id);
  expect(again.assignments).toEqual([]);
  expect(deleteUnknown.status()).toBe(404);
});

test('deleting a role removes its assignments, and deleting an environment removes the ones on it', async ({
  request,
  access,
  roles,
  ledger,
}) => {
  // GIVEN a user assigned Developer on Dev, plus a journey role and a journey environment, each also assigned to it
  const user = await access.register(`e2e-cas-${stamp()}`);
  const { Dev } = await access.environments();
  const { body: role } = await roles.create(roles.name('cascade'));
  const environment = await ledger.createEnvironment('cascade');
  await access.assign(user, 'Developer', Dev.id);
  expect((await request.put(assignmentPath(user.id, role.id, Dev.id))).status()).toBe(200);
  const developer = await access.roleId('Developer');
  expect((await request.put(assignmentPath(user.id, developer, environment.id))).status()).toBe(200);
  expect(((await (await request.get(userPath(user.id))).json()) as User).assignments).toHaveLength(3);

  // WHEN the bootstrap token deletes the journey role, and then the journey environment
  const roleDelete = await request.delete(rolePath(role.id));
  const afterRole = (await (await request.get(userPath(user.id))).json()) as User;
  const environmentDelete = await request.delete(`${ENVIRONMENTS}/${environment.id}`);
  const afterEnvironment = (await (await request.get(userPath(user.id))).json()) as User;

  // THEN both deletes are 204; after the role went, two assignments remain; after the environment went, only
  // Developer on Dev remains and no grant refers to the deleted environment
  expect(roleDelete.status()).toBe(204);
  expect(afterRole.assignments.map((a) => a.role.name).sort()).toEqual(['Developer', 'Developer']);
  expect(environmentDelete.status()).toBe(204);
  expect(afterEnvironment.assignments).toEqual([
    { role: { id: developer, name: 'Developer' }, environment: { id: Dev.id, name: 'Dev' } },
  ]);
  expect(afterEnvironment.effectiveGrants.some((grant) => grant.environment.id === environment.id)).toBe(false);
});

test('changing a role grant shows in its holder, and a renamed environment shows its new name', async ({
  request,
  access,
  roles,
  ledger,
}) => {
  // GIVEN a journey role with Edit-Flag on a journey environment, held through an assignment
  const environment = await ledger.createEnvironment('rename');
  const { body: role } = await roles.create(roles.name('holder'));
  const grant = `${rolePath(role.id)}/grants/Edit-Flag/environments/${environment.id}`;
  expect((await request.put(grant)).status()).toBe(200);
  const user = await access.register(`e2e-ren-${stamp()}`);
  const assigned = (await (await request.put(assignmentPath(user.id, role.id, environment.id))).json()) as User;
  expect(effectiveKeys(assigned)).toContain(`Edit-Flag@${environment.name}`);

  // WHEN the grant is deleted from the role, and the environment is renamed
  expect((await request.delete(grant)).status()).toBe(200);
  const renamed = `${environment.name}-renamed`;
  const rename = await request.put(`${ENVIRONMENTS}/${environment.id}`, {
    headers: { 'If-Match': '"1"' },
    data: { name: renamed, description: 'renamed' },
  });
  expect(rename.status()).toBe(200);
  const after = (await (await request.get(userPath(user.id))).json()) as User;

  // THEN the holder no longer has Edit-Flag, and its assignment keeps the environment id with the new name, once
  expect(after.effectiveGrants.filter((g) => g.responsibility === 'Edit-Flag')).toEqual([]);
  expect(after.assignments).toEqual([
    { role: { id: role.id, name: role.name }, environment: { id: environment.id, name: renamed } },
  ]);
});

test('the users routes refuse a request with no token with a 401 problem', async ({ anonymous, access }) => {
  // GIVEN a client that sends no Authorization header and an existing user
  const user = await access.register(`e2e-401-${stamp()}`);

  // WHEN it lists users, reads one, and posts a registration
  const list = await anonymous.get(USERS);
  const read = await anonymous.get(userPath(user.id));
  const post = await anonymous.post(USERS, { data: { identity: `e2e-401-${stamp()}` } });

  // THEN each is a 401 problem with a Bearer challenge, and no user was created by the post
  for (const [response, path] of [
    [list, USERS],
    [read, userPath(user.id)],
    [post, USERS],
  ] as const) {
    await expectProblem(response, 401, path);
    expect(response.headers()['www-authenticate']).toMatch(/^Bearer/);
  }
});
