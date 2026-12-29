import {
  ENVIRONMENTS,
  expect,
  expectProblem,
  grantPath,
  keysOf,
  onEnvironment,
  onSeeded,
  rolePath,
  seededEnvironments,
  test,
  type Environment,
  type Role,
} from './support/roles';

// Environment deletion against role grants (environments capability, MODIFIED requirement "Delete an environment").
// Journeys create their own roles and environments. A role is created BEFORE the environment whose grants are
// journeyed, because a new role starts with default views on every environment that exists at that moment. No seeded
// role is changed: the cascade would move nothing on it, but its grants could not be restored.

const withoutEnvironment = (grants: Role['grants'], environmentId: string) =>
  grants.filter((grant) => grant.environment.id !== environmentId);

// Read-only apart from a refused delete. Runs only against a freshly migrated database.
test.describe('fresh system', () => {
  test.skip(process.env.E2E_FRESH_DB !== '1', 'set E2E_FRESH_DB=1 for a freshly migrated database');

  test('deleting the seeded Test environment is refused, names Standard Release, and keeps every seeded grant', async ({
    request,
    roles,
  }) => {
    // GIVEN a freshly migrated deployment, in which Standard Release uses Test, and every role as it stands
    const seeded = await seededEnvironments(request);
    const before = await roles.list();
    const path = `${ENVIRONMENTS}/${seeded.Test.id}`;

    // WHEN the client deletes Test
    const response = await request.delete(path);

    // THEN the response is a 409 problem whose detail names Standard Release, Test still exists, and every role is
    // exactly as before, including Tester's 18 grants with Edit-Flag on Test
    const body = await expectProblem(response, 409, path);
    expect(body.detail).toContain('Standard Release');
    expect((await request.get(path)).status()).toBe(200);
    const after = await roles.list();
    expect(after).toEqual(before);
    const tester = after.find((role) => role.name === 'Tester')!;
    expect(tester.grants).toHaveLength(18);
    expect(keysOf(tester.grants)).toContain('Edit-Flag@Test');
  });
});

test('deleting an environment removes the grants that refer to it and nothing else', async ({
  request,
  roles,
  ledger,
}) => {
  // GIVEN two roles created before the environment Sandbox, so neither holds anything on it; View-Flag and Manage-Flag
  // are then granted to the first and Edit-Flag to the second (ETags "3" and "2"), and both are read
  const seeded = await seededEnvironments(request);
  const { body: first } = await roles.create(roles.name('sbx-first'));
  const { body: second } = await roles.create(roles.name('sbx-second'));
  const sandbox = await ledger.createEnvironment('sandbox');
  for (const [role, responsibility] of [
    [first, 'View-Flag'],
    [first, 'Manage-Flag'],
    [second, 'Edit-Flag'],
  ] as const) {
    const granted = await request.put(grantPath(role.id, responsibility, sandbox.id));
    expect(granted.status()).toBe(200);
  }
  const beforeFirst = await roles.read(first.id);
  const beforeSecond = await roles.read(second.id);
  expect(beforeFirst.etag).toBe('"3"');
  expect(beforeSecond.etag).toBe('"2"');
  expect(onEnvironment(beforeFirst.role.grants, sandbox.id)).toHaveLength(2);
  expect(onEnvironment(beforeSecond.role.grants, sandbox.id)).toHaveLength(1);
  const path = `${ENVIRONMENTS}/${sandbox.id}`;

  // WHEN the client deletes Sandbox
  const deleted = await request.delete(path);

  // THEN the response is 204 with an empty body and Sandbox reads as 404
  expect(deleted.status()).toBe(204);
  expect((await deleted.body()).length).toBe(0);
  await expectProblem(await request.get(path), 404, path);

  // AND both roles still exist with the same name, description and grants on every other environment (16 default
  // views on the seeded ones), hold nothing on Sandbox, and keep their ETag and updatedAt
  for (const before of [beforeFirst, beforeSecond]) {
    const after = await roles.read(before.role.id);
    expect(after.etag).toBe(before.etag);
    expect(after.role.updatedAt).toBe(before.role.updatedAt);
    expect(after.role).toMatchObject({ name: before.role.name, description: before.role.description });
    expect(after.role.grants).toEqual(withoutEnvironment(before.role.grants, sandbox.id));
    expect(after.role.effectiveGrants).toEqual(withoutEnvironment(before.role.effectiveGrants, sandbox.id));
    expect(onEnvironment(after.role.grants, sandbox.id)).toEqual([]);
    expect(onEnvironment(after.role.effectiveGrants, sandbox.id)).toEqual([]);
    expect(onSeeded(after.role.grants, seeded)).toHaveLength(16);
  }

  // AND no role anywhere refers to an environment that no longer exists
  const environments = (await (await request.get(ENVIRONMENTS)).json()) as Environment[];
  const existing = new Set(environments.map((environment) => environment.id));
  for (const role of await roles.list()) {
    for (const grant of [...role.grants, ...role.effectiveGrants]) {
      expect(existing.has(grant.environment.id), `${role.name} ${grant.responsibility}`).toBe(true);
    }
  }
});

test('an environment used by a workflow is not deleted, and every grant on it is kept', async ({
  request,
  roles,
  ledger,
}) => {
  // GIVEN environments dev and stage used by the workflow Release path, then a role created after them that is granted
  // Edit-Flag on stage (ETag "2")
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const { body: role } = await roles.create(roles.name('in-use'));
  const granted = await request.put(grantPath(role.id, 'Edit-Flag', stage.id));
  expect(granted.status()).toBe(200);
  const before = await roles.read(role.id);
  expect(before.etag).toBe('"2"');
  expect(onEnvironment(before.role.grants, stage.id).map((grant) => grant.responsibility)).toContain('Edit-Flag');
  const path = `${ENVIRONMENTS}/${stage.id}`;

  // WHEN the client deletes stage
  const response = await request.delete(path);

  // THEN the response is a 409 problem naming Release path, stage still exists, and the role is exactly as before with
  // its grants on stage
  const body = await expectProblem(response, 409, path);
  expect(body.detail).toContain(workflow.name);
  expect((await request.get(path)).status()).toBe(200);
  expect(await roles.read(role.id)).toEqual(before);
});

test('a stale If-Match cannot delete an environment with grants, and the current one removes them', async ({
  request,
  roles,
  ledger,
}) => {
  // GIVEN a role, then an environment created after it and advanced to ETag "2", on which the role holds Edit-Flag
  const { body: role } = await roles.create(roles.name('stale-env'));
  const environment = await ledger.createEnvironment('stale');
  const path = `${ENVIRONMENTS}/${environment.id}`;
  const advanced = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name: environment.name, description: 'advanced' },
  });
  expect(advanced.status()).toBe(200);
  expect(advanced.headers()['etag']).toBe('"2"');
  expect((await request.put(grantPath(role.id, 'Edit-Flag', environment.id))).status()).toBe(200);
  const before = await roles.read(role.id);
  expect(onEnvironment(before.role.grants, environment.id)).toHaveLength(1);

  // WHEN the client deletes the environment with the old tag, then with the current one
  const stale = await request.delete(path, { headers: { 'If-Match': '"1"' } });
  const afterStale = await roles.read(role.id);
  const current = await request.delete(path, { headers: { 'If-Match': '"2"' } });

  // THEN the stale delete is a 412 problem, the environment is still at ETag "2" and the role still holds its grant;
  // the current delete is 204 and the role loses only that grant, keeping its ETag
  await expectProblem(stale, 412, path);
  expect(afterStale).toEqual(before);
  expect(current.status()).toBe(204);
  expect((await request.get(path)).status()).toBe(404);
  const after = await roles.read(role.id);
  expect(after.etag).toBe(before.etag);
  expect(after.role.updatedAt).toBe(before.role.updatedAt);
  expect(after.role.grants).toEqual(withoutEnvironment(before.role.grants, environment.id));
  expect((await request.get(rolePath(role.id))).status()).toBe(200);
});
