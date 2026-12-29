import { randomUUID } from 'node:crypto';
import { expect, type APIRequestContext, type APIResponse } from '@playwright/test';
import { test as base } from './support/fixtures'; // `request` carries the admin token

const COLLECTION = '/api/v1/environments';
const ISO_UTC = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

type Environment = {
  id: string;
  name: string;
  description: string | null;
  createdAt: string;
  updatedAt: string;
};

const item = (id: string) => `${COLLECTION}/${id}`;

/** Creates environments and deletes, after the journey, every one the server accepted. */
class Environments {
  private readonly ids: string[] = [];

  constructor(private readonly request: APIRequestContext) {}

  async post(data: unknown): Promise<APIResponse> {
    const response = await this.request.post(COLLECTION, { data: data as object });
    if (response.status() === 201) {
      this.ids.push((await response.json()).id);
    }
    return response;
  }

  async create(name: string, description?: string) {
    const response = await this.post({ name, description });
    expect(response.status()).toBe(201);
    return { response, body: (await response.json()) as Environment };
  }

  async cleanUp() {
    for (const id of this.ids) {
      const response = await this.request.delete(item(id));
      expect([204, 404]).toContain(response.status());
    }
  }
}

const test = base.extend<{ environments: Environments; unique: (label: string) => string }>({
  environments: async ({ request }, use) => {
    const environments = new Environments(request);
    await use(environments);
    await environments.cleanUp();
  },
  unique: async ({}, use) => {
    const run = randomUUID().slice(0, 8);
    await use((label) => `e2e-${run}-${label}`);
  },
});

async function expectProblem(response: APIResponse, status: number, path: string) {
  expect(response.status()).toBe(status);
  expect(response.headers()['content-type']).toContain('application/problem+json');
  const body = await response.json();
  expect(body).toMatchObject({ status, instance: path });
  expect(body.title).toEqual(expect.any(String));
  expect(body.detail).toEqual(expect.any(String));
  expect(body).not.toHaveProperty('trace');
  expect(body).not.toHaveProperty('stackTrace');
  expect(JSON.stringify(body)).not.toMatch(/Exception|io\.featurix|org\.springframework/);
  return body;
}

function fieldError(field: string, code: string) {
  return expect.objectContaining({ field, code, message: expect.stringMatching(/\S/) });
}

// Read-only apart from a rejected create. Runs first, and only against a freshly migrated database.
test.describe('fresh system', () => {
  test.skip(process.env.E2E_FRESH_DB !== '1', 'set E2E_FRESH_DB=1 for a freshly migrated database');

  test('fresh system exposes the four default environments', async ({ request }) => {
    // GIVEN a freshly migrated deployment
    // WHEN a client with the admin token lists environments
    const response = await request.get(COLLECTION);

    // THEN exactly the four defaults are returned, ordered by name
    expect(response.status()).toBe(200);
    expect(response.headers()['content-type']).toContain('application/json');
    const body = (await response.json()) as Environment[];
    expect(body.map(({ name, description }) => [name, description])).toEqual([
      ['Dev', 'Development'],
      ['Production', 'Production'],
      ['Stage', 'Stage'],
      ['Test', 'Test'],
    ]);
    for (const environment of body) {
      expect(environment.id).toMatch(UUID);
      expect(environment.createdAt).toMatch(ISO_UTC);
      expect(environment.updatedAt).toMatch(ISO_UTC);
    }
    expect(new Set(body.map((environment) => environment.id)).size).toBe(4);
  });

  test('a seeded name cannot be taken', async ({ request, environments }) => {
    // GIVEN the seeded Dev environment
    const before = await (await request.get(COLLECTION)).json();

    // WHEN a client creates another Dev
    const response = await environments.post({ name: 'Dev' });

    // THEN it is a conflict and the seed data is unchanged
    await expectProblem(response, 409, COLLECTION);
    expect(await (await request.get(COLLECTION)).json()).toEqual(before);
  });
});

test('an environment lives through create, read, list, update and delete', async ({
  request,
  environments,
  unique,
}) => {
  // GIVEN a client with the admin token and an unused name
  const name = unique('life');

  // WHEN it creates the environment
  const { response: created, body } = await environments.create(name, 'first');

  // THEN the response identifies the new resource at version 1
  expect(created.headers()['content-type']).toContain('application/json');
  expect(created.headers()['location']).toMatch(new RegExp(`${item(body.id)}$`));
  expect(created.headers()['etag']).toBe('"1"');
  expect(Object.keys(body).sort()).toEqual(['createdAt', 'description', 'id', 'name', 'updatedAt']);
  expect(body).toMatchObject({ name, description: 'first' });
  expect(body.id).toMatch(UUID);
  expect(body.createdAt).toMatch(ISO_UTC);
  expect(body.updatedAt).toBe(body.createdAt);

  // AND reading and listing return exactly what was created
  const read = await request.get(item(body.id));
  expect(read.status()).toBe(200);
  expect(read.headers()['etag']).toBe('"1"');
  expect(await read.json()).toEqual(body);
  const listed = await request.get(COLLECTION);
  expect(listed.status()).toBe(200);
  expect(await listed.json()).toContainEqual(body);

  // AND an update keeps identity and creation time and advances the version
  const updated = await request.put(item(body.id), { data: { name, description: 'second' } });
  expect(updated.status()).toBe(200);
  expect(updated.headers()['etag']).toBe('"2"');
  const after = (await updated.json()) as Environment;
  expect(after).toMatchObject({ id: body.id, name, description: 'second', createdAt: body.createdAt });
  expect(Date.parse(after.updatedAt)).toBeGreaterThanOrEqual(Date.parse(body.updatedAt));

  // AND delete removes it
  const deleted = await request.delete(item(body.id));
  expect(deleted.status()).toBe(204);
  expect((await deleted.body()).length).toBe(0);
  await expectProblem(await request.get(item(body.id)), 404, item(body.id));
});

test('environments are listed in name order', async ({ request, environments, unique }) => {
  // GIVEN two environments created in reverse name order
  const second = unique('b');
  const first = unique('a');
  await environments.create(second);
  await environments.create(first);

  // WHEN the client lists environments
  const response = await request.get(COLLECTION);

  // THEN the earlier name comes first
  expect(response.status()).toBe(200);
  const names = ((await response.json()) as Environment[]).map((environment) => environment.name);
  expect(names.filter((name) => name === first || name === second)).toEqual([first, second]);
});

test('names and descriptions are stored exactly as submitted', async ({
  request,
  environments,
  unique,
}) => {
  // GIVEN an existing mixed-case name
  const name = unique('Case');
  await environments.create(name);

  // WHEN the client creates a padded lower-case variant, and a maximum-length environment
  const variant = ` ${name.toLowerCase()} `;
  const { body: padded } = await environments.create(variant);
  const longName = unique('').padEnd(36, 'n');
  const longDescription = 'd'.repeat(500);
  const { body: longest } = await environments.create(longName, longDescription);

  // THEN both are accepted and read back unchanged, with an omitted description as null
  expect(padded).toMatchObject({ name: variant, description: null });
  expect(await (await request.get(item(padded.id))).json()).toMatchObject({
    name: variant,
    description: null,
  });
  expect(await (await request.get(item(longest.id))).json()).toMatchObject({
    name: longName,
    description: longDescription,
  });
});

test('duplicate names are rejected on create and rename', async ({
  request,
  environments,
  unique,
}) => {
  // GIVEN two environments
  const taken = unique('taken');
  await environments.create(taken);
  const { body: other } = await environments.create(unique('other'), 'keep');

  // WHEN the client creates, then renames, using a taken name
  const create = await environments.post({ name: taken });
  const rename = await request.put(item(other.id), { data: { name: taken } });

  // THEN both conflict and nothing changes
  await expectProblem(create, 409, COLLECTION);
  await expectProblem(rename, 409, item(other.id));
  const unchanged = await request.get(item(other.id));
  expect(unchanged.headers()['etag']).toBe('"1"');
  expect(await unchanged.json()).toEqual(other);
  const all = (await (await request.get(COLLECTION)).json()) as Environment[];
  expect(all.filter((environment) => environment.name === taken)).toHaveLength(1);
});

test('concurrent creates of one name produce a single environment', async ({
  request,
  environments,
  unique,
}) => {
  // GIVEN an unused name
  const name = unique('race');

  // WHEN two requests create it at the same time
  const responses = await Promise.all([environments.post({ name }), environments.post({ name })]);

  // THEN one succeeds, one conflicts, and one row exists
  expect(responses.map((response) => response.status()).sort()).toEqual([201, 409]);
  await expectProblem(responses.find((response) => response.status() === 409)!, 409, COLLECTION);
  const all = (await (await request.get(COLLECTION)).json()) as Environment[];
  expect(all.filter((environment) => environment.name === name)).toHaveLength(1);
});

test('a stale If-Match cannot update or delete', async ({ request, environments, unique }) => {
  // GIVEN an environment advanced to version 2 with a matching If-Match
  const name = unique('etag');
  const { body } = await environments.create(name);
  const fresh = await request.put(item(body.id), {
    headers: { 'If-Match': '"1"' },
    data: { name, description: 'current' },
  });
  expect(fresh.status()).toBe(200);
  expect(fresh.headers()['etag']).toBe('"2"');

  // WHEN the client writes with the old version
  const update = await request.put(item(body.id), {
    headers: { 'If-Match': '"1"' },
    data: { name, description: 'stale' },
  });
  const remove = await request.delete(item(body.id), { headers: { 'If-Match': '"1"' } });

  // THEN both are refused and state is unchanged
  await expectProblem(update, 412, item(body.id));
  await expectProblem(remove, 412, item(body.id));
  const read = await request.get(item(body.id));
  expect(read.headers()['etag']).toBe('"2"');
  expect((await read.json()).description).toBe('current');

  // AND the current version can delete it
  const deleted = await request.delete(item(body.id), { headers: { 'If-Match': '"2"' } });
  expect(deleted.status()).toBe(204);
});

test('unknown identifiers are not found', async ({ request }) => {
  // GIVEN an identifier that was never issued
  const path = item(randomUUID());

  // WHEN the client reads, updates and deletes it
  const read = await request.get(path);
  const update = await request.put(path, { data: { name: 'e2e-missing' } });
  const remove = await request.delete(path);

  // THEN each is a 404 problem
  for (const response of [read, update, remove]) {
    await expectProblem(response, 404, path);
  }
});

test('invalid fields are reported per field', async ({ environments }) => {
  // GIVEN payloads that each break one field rule
  const cases = [
    { data: {}, field: 'name', code: 'REQUIRED' },
    { data: { name: '' }, field: 'name', code: 'REQUIRED' },
    { data: { name: '   ' }, field: 'name', code: 'REQUIRED' },
    { data: { name: 'n'.repeat(37) }, field: 'name', code: 'INVALID_LENGTH' },
    { data: { name: 'e2e-desc', description: 'd'.repeat(501) }, field: 'description', code: 'MAX_LENGTH' },
    { data: { name: 'e2e-extra', color: 'blue' }, field: 'color', code: 'UNKNOWN_PROPERTY' },
  ];

  for (const { data, field, code } of cases) {
    // WHEN the client submits it
    const response = await environments.post(data);

    // THEN the problem names the field and code
    const body = await expectProblem(response, 400, COLLECTION);
    expect(body.errors).toContainEqual(fieldError(field, code));
  }
});

test('malformed requests are bad requests', async ({ request }) => {
  // GIVEN a client sending unreadable input
  // WHEN it sends broken JSON, a text body, and a non-UUID identifier
  const broken = await request.post(COLLECTION, {
    headers: { 'Content-Type': 'application/json' },
    // A Buffer is sent verbatim; Playwright would re-encode an unparsable string.
    data: Buffer.from('{"name":'),
  });
  const text = await request.post(COLLECTION, {
    headers: { 'Content-Type': 'text/plain' },
    data: 'name=QA',
  });
  const badId = await request.get(item('not-a-uuid'));

  // THEN each is a 400 problem
  await expectProblem(broken, 400, COLLECTION);
  await expectProblem(text, 400, COLLECTION);
  const body = await expectProblem(badId, 400, item('not-a-uuid'));
  expect(body.errors).toContainEqual(fieldError('environmentId', 'INVALID_UUID'));
});

test('requests the API does not serve keep their HTTP status', async ({ request }) => {
  // GIVEN the deployed HTTP surface
  // WHEN the client uses an unrouted path, a wrong method, and an unacceptable Accept
  const unrouted = await request.get('/api/v1/no-such-resource');
  const method = await request.patch(COLLECTION, { data: {} });
  const accept = await request.get(COLLECTION, { headers: { Accept: 'application/xml' } });

  // THEN the status is 404, 405 and 406, each as problem details
  await expectProblem(unrouted, 404, '/api/v1/no-such-resource');
  await expectProblem(method, 405, COLLECTION);
  expect(method.headers()['allow']).toContain('GET');
  await expectProblem(accept, 406, COLLECTION);
});
