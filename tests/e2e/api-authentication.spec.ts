import { randomUUID } from 'node:crypto';
import type { APIResponse } from '@playwright/test';
import { contextWith } from './support/fixtures';
import {
  ENVIRONMENTS,
  ROLES,
  RESPONSIBILITIES,
  ROLE_KEYS,
  expect,
  expectProblem,
  grantPath,
  rolePath,
  test,
  type Role,
} from './support/roles';
import { WORKFLOWS, WORKSPACES } from './support/featurix';
import { FEATURES } from './support/feature-flags';

// Capability api-authentication (specs/api-authentication/spec.md) against the deployed stack and the mock IdP.
// Needs no fresh database, so it runs in the `default` project. Identities come from support/fixtures.ts:
// `request` is the admin token, `reader` a valid token without featurix-admin, `anonymous` sends no header.
// Residue: admin journeys delete the roles they create (the `roles` fixture backstops a failed assertion). Reader and
// anonymous journeys only issue requests that must be rejected, and the ones that could store something check that
// nothing was stored.

const HEALTH = '/actuator/health';
const INFO = '/actuator/info';

/** 401 problem: status, problem+json, instance, and a Bearer challenge that does not echo any token. */
async function expectUnauthorized(response: APIResponse, instance: string) {
  await expectProblem(response, 401, instance);
  expect(response.headers()['www-authenticate']).toMatch(/^Bearer/);
}

/** 403 problem: status, problem+json, instance, and no Bearer challenge. */
async function expectForbidden(response: APIResponse, instance: string) {
  await expectProblem(response, 403, instance);
  expect(response.headers()['www-authenticate']).toBeUndefined();
}

test('a client with the admin token reads environments', async ({ request }) => {
  // GIVEN a client that sends the token of featurix-admin-client
  // WHEN it lists environments
  const response = await request.get(ENVIRONMENTS);

  // THEN the answer is 200 application/json with an array body
  expect(response.status()).toBe(200);
  expect(response.headers()['content-type']).toContain('application/json');
  expect(Array.isArray(await response.json())).toBe(true);
});

test('a client with the admin token creates and deletes a role', async ({ request, roles }) => {
  // GIVEN a client that sends the admin token and an unused role name
  const name = roles.name('auth-admin');

  // WHEN it creates the role and then deletes it
  const create = await roles.post({ name, description: 'e2e auth role' });
  const created = (await create.json()) as Role;
  const remove = await request.delete(rolePath(created.id));
  const readBack = await request.get(rolePath(created.id));

  // THEN the create is 201 with the role body and a Location header, the delete is 204 and the role is gone (404)
  expect(create.status()).toBe(201);
  expect(Object.keys(created).sort()).toEqual(ROLE_KEYS);
  expect(created.name).toBe(name);
  expect(create.headers()['location']).toContain(rolePath(created.id));
  expect(remove.status()).toBe(204);
  expect(readBack.status()).toBe(404);
});

test('a request without a token is refused on a read with a 401 problem', async ({ anonymous }) => {
  // GIVEN a client that sends no Authorization header
  // WHEN it lists workspaces
  const response = await anonymous.get(WORKSPACES);

  // THEN the answer is 401 problem+json for /api/v1/workspaces with a Bearer challenge
  await expectUnauthorized(response, WORKSPACES);
});

test('a request without a token is refused on a role write and stores no role', async ({ anonymous, roles }) => {
  // GIVEN a client that sends no Authorization header and a valid role body
  const name = roles.name('auth-none');

  // WHEN it posts the role
  const response = await anonymous.post(ROLES, { data: { name, description: 'must not be stored' } });

  // THEN the answer is 401 problem+json with a Bearer challenge
  await expectUnauthorized(response, ROLES);
  // AND no role with that name exists
  expect((await roles.list()).map((role) => role.name)).not.toContain(name);
});

test('a token for another audience is refused with a 401 problem', async ({ baseURL }) => {
  // GIVEN a client that sends the token of featurix-wrong-audience-client (valid signature, audience other-api)
  const wrongAudience = await contextWith(baseURL, 'wrongAudience');
  try {
    // WHEN it lists environments
    const response = await wrongAudience.get(ENVIRONMENTS);

    // THEN the answer is 401 problem+json with a Bearer challenge
    await expectUnauthorized(response, ENVIRONMENTS);
  } finally {
    await wrongAudience.dispose();
  }
});

test('a token for another tenant is refused with a 401 problem', async ({ baseURL }) => {
  // GIVEN a client that sends the token of featurix-wrong-tenant-client (valid signature, another tid)
  const wrongTenant = await contextWith(baseURL, 'wrongTenant');
  try {
    // WHEN it lists environments
    const response = await wrongTenant.get(ENVIRONMENTS);

    // THEN the answer is 401 problem+json with a Bearer challenge
    await expectUnauthorized(response, ENVIRONMENTS);
  } finally {
    await wrongTenant.dispose();
  }
});

test('a client with the reader token reads every API family', async ({ reader }) => {
  // GIVEN a client that sends the token of featurix-reader-client (valid, no featurix-admin)
  const families = [ENVIRONMENTS, WORKFLOWS, WORKSPACES, FEATURES, ROLES, RESPONSIBILITIES];

  // WHEN it lists each family
  const responses = await Promise.all(families.map((path) => reader.get(path)));

  // THEN every answer is 200 application/json with an array body
  for (const [index, response] of responses.entries()) {
    expect(response.status(), families[index]).toBe(200);
    expect(response.headers()['content-type'], families[index]).toContain('application/json');
    expect(Array.isArray(await response.json()), families[index]).toBe(true);
  }
});

test('a client with the reader token is forbidden to create a role and no role is stored', async ({ reader, roles }) => {
  // GIVEN a client that sends the reader token and a valid role body
  const name = roles.name('auth-reader');

  // WHEN it posts the role
  const response = await reader.post(ROLES, { data: { name, description: 'must not be stored' } });

  // THEN the answer is 403 problem+json for /api/v1/roles with no WWW-Authenticate header
  await expectForbidden(response, ROLES);
  // AND no role with that name exists
  expect((await roles.list()).map((role) => role.name)).not.toContain(name);
});

test('a client with the reader token is forbidden to change or delete a role or its grants, and the role is unchanged', async ({
  reader,
  roles,
  request,
}) => {
  // GIVEN a role created by the admin, and one existing environment
  const { body: role } = await roles.create(roles.name('auth-reader-2'));
  const before = await roles.read(role.id);
  const environments = (await (await request.get(ENVIRONMENTS)).json()) as Array<{ id: string }>;
  expect(environments.length).toBeGreaterThan(0);
  const grant = grantPath(role.id, 'Manage-Flag', environments[0].id);

  // WHEN the reader tries to update and delete the role, and to add and remove a grant
  const update = await reader.put(rolePath(role.id), { data: { name: role.name, description: 'changed' } });
  const remove = await reader.delete(rolePath(role.id));
  const add = await reader.put(grant);
  const revoke = await reader.delete(grant);

  // THEN each answer is 403 problem+json for its own path with no WWW-Authenticate header
  await expectForbidden(update, rolePath(role.id));
  await expectForbidden(remove, rolePath(role.id));
  await expectForbidden(add, grant);
  await expectForbidden(revoke, grant);
  // AND the role is unchanged: same body and same ETag
  const after = await roles.read(role.id);
  expect(after.role).toEqual(before.role);
  expect(after.etag).toBe(before.etag);
});

test('a role write by the reader is refused before the role is looked up or the body is checked', async ({ reader }) => {
  // GIVEN a client that sends the reader token, a role id that does not exist, and an invalid body
  const unknown = rolePath(randomUUID());

  // WHEN it deletes the unknown role and posts an invalid role
  const remove = await reader.delete(unknown);
  const invalid = await reader.post(ROLES, { data: {} });

  // THEN both answers are 403, not 404 or 400
  await expectForbidden(remove, unknown);
  await expectForbidden(invalid, ROLES);
});

test('the health endpoint answers without a token with exactly status UP', async ({ anonymous }) => {
  // GIVEN a client that sends no Authorization header
  // WHEN it gets /actuator/health
  const response = await anonymous.get(HEALTH);

  // THEN the answer is 200 application/json whose body is exactly {"status":"UP"}
  expect(response.status()).toBe(200);
  expect(response.headers()['content-type']).toContain('json');
  expect(await response.json()).toEqual({ status: 'UP' });
});

test('another actuator route needs a token', async ({ anonymous }) => {
  // GIVEN a client that sends no Authorization header
  // WHEN it gets /actuator/info
  const response = await anonymous.get(INFO);

  // THEN the answer is 401 with a Bearer challenge
  expect(response.status()).toBe(401);
  expect(response.headers()['www-authenticate']).toMatch(/^Bearer/);
});
