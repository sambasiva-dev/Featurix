import { randomBytes, randomUUID } from 'node:crypto';
import {
  ENVIRONMENTS,
  ISO_UTC,
  UUID,
  WORKFLOWS,
  expect,
  expectProblem,
  fieldError,
  test,
  type Environment,
  type Workflow,
} from './support/featurix';

const STEP_KEYS = ['environmentId', 'name'];
const WORKFLOW_KEYS = ['createdAt', 'description', 'id', 'name', 'steps', 'updatedAt'];
const LETTERS_AND_DIGITS = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';

/**
 * A name of exactly five characters that no earlier run used: a letter, then four random letters or digits. A
 * five-character name cannot carry the journey prefix, so the random suffix keeps it apart from leftover rows.
 */
function randomFiveCharacterName(): string {
  const suffix = Array.from(randomBytes(4), (byte) => LETTERS_AND_DIGITS[byte % LETTERS_AND_DIGITS.length]).join('');
  return `w${suffix}`;
}

// Read-only apart from a rejected create. Runs first, and only against a freshly migrated database.
test.describe('fresh system', () => {
  test.skip(process.env.E2E_FRESH_DB !== '1', 'set E2E_FRESH_DB=1 for a freshly migrated database');

  test('a fresh system lists only Standard Release', async ({ request }) => {
    // GIVEN a freshly migrated deployment, whose only workflow is the seeded Standard Release
    // WHEN a client with the admin token lists workflows
    const response = await request.get(WORKFLOWS);

    // THEN the response is 200 with exactly one workflow, Standard Release
    // SPEC workflows / List workflows (seeded Standard Release), S08
    expect(response.status()).toBe(200);
    expect(response.headers()['content-type']).toContain('application/json');
    const listed = (await response.json()) as Workflow[];
    expect(listed.map((workflow) => workflow.name)).toEqual(['Standard Release']);
  });
});

test('a workflow lives through create, read, list, update and delete', async ({ request, ledger }) => {
  // GIVEN two environments and an unused workflow name
  const dev = await ledger.createEnvironment('dev');
  const production = await ledger.createEnvironment('production');
  const name = ledger.name('life');

  // WHEN the client creates a workflow over the two environments
  const created = await ledger.postWorkflow({
    name,
    description: 'Main release route',
    environmentIds: [dev.id, production.id],
  });

  // THEN the response is 201 with a Location, ETag "1" and exactly the documented body
  expect(created.status()).toBe(201);
  expect(created.headers()['content-type']).toContain('application/json');
  const body = (await created.json()) as Workflow;
  const path = `${WORKFLOWS}/${body.id}`;
  expect(created.headers()['location']).toMatch(new RegExp(`${path}$`));
  expect(created.headers()['etag']).toBe('"1"');
  expect(Object.keys(body).sort()).toEqual(WORKFLOW_KEYS);
  expect(body.id).toMatch(UUID);
  expect(body).toMatchObject({
    name,
    description: 'Main release route',
    steps: [
      { environmentId: dev.id, name: dev.name },
      { environmentId: production.id, name: production.name },
    ],
  });
  for (const step of body.steps) {
    expect(Object.keys(step).sort()).toEqual(STEP_KEYS);
  }
  expect(body.createdAt).toMatch(ISO_UTC);
  expect(body.updatedAt).toBe(body.createdAt);

  // AND reading returns the same body with the same ETag, and listing includes it
  const read = await request.get(path);
  expect(read.status()).toBe(200);
  expect(read.headers()['etag']).toBe('"1"');
  expect(await read.json()).toEqual(body);
  const listed = (await (await request.get(WORKFLOWS)).json()) as Workflow[];
  expect(listed).toContainEqual(body);

  // AND a conditional update replaces the sequence, keeps identity and creation time, and advances the version
  const updated = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name, description: 'Second route', environmentIds: [production.id, dev.id] },
  });
  expect(updated.status()).toBe(200);
  expect(updated.headers()['etag']).toBe('"2"');
  const after = (await updated.json()) as Workflow;
  expect(after).toMatchObject({
    id: body.id,
    name,
    description: 'Second route',
    createdAt: body.createdAt,
    steps: [
      { environmentId: production.id, name: production.name },
      { environmentId: dev.id, name: dev.name },
    ],
  });
  expect(Date.parse(after.updatedAt)).toBeGreaterThanOrEqual(Date.parse(body.updatedAt));

  // AND delete removes the workflow and leaves its environments in place
  const deleted = await request.delete(path);
  expect(deleted.status()).toBe(204);
  expect((await deleted.body()).length).toBe(0);
  await expectProblem(await request.get(path), 404, path);
  expect((await request.get(`${ENVIRONMENTS}/${dev.id}`)).status()).toBe(200);
  expect((await request.get(`${ENVIRONMENTS}/${production.id}`)).status()).toBe(200);
});

test('steps keep the submitted order', async ({ request, ledger }) => {
  // GIVEN three environments created dev, stage, production, so creation order and name order both differ from
  // the sequence submitted below
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const production = await ledger.createEnvironment('production');

  // WHEN the client creates a workflow in the order production, dev, stage and then reads it back
  const created = await ledger.createWorkflow(ledger.name('order'), [production.id, dev.id, stage.id]);
  const read = await request.get(`${WORKFLOWS}/${created.id}`);

  // THEN the create and the read both list the steps in the submitted order
  const expected = [
    { environmentId: production.id, name: production.name },
    { environmentId: dev.id, name: dev.name },
    { environmentId: stage.id, name: stage.name },
  ];
  expect(created.steps).toEqual(expected);
  expect(read.status()).toBe(200);
  expect(((await read.json()) as Workflow).steps).toEqual(expected);
});

test('an environment rename shows in steps without changing the workflow version', async ({ request, ledger }) => {
  // GIVEN a workflow at ETag "1" that uses the stage environment
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const name = ledger.name('rename');
  const before = await ledger.createWorkflow(name, [dev.id, stage.id]);
  const path = `${WORKFLOWS}/${before.id}`;
  expect((await request.get(path)).headers()['etag']).toBe('"1"');

  // WHEN the environment is renamed and the workflow is read again
  const renamedName = ledger.name('stage-renamed');
  const renamed = await request.put(`${ENVIRONMENTS}/${stage.id}`, {
    data: { name: renamedName, description: 'renamed' },
  });
  expect(renamed.status()).toBe(200);
  const read = await request.get(path);

  // THEN the step shows the new name, and the ETag and updatedAt are unchanged
  expect(read.status()).toBe(200);
  const body = (await read.json()) as Workflow;
  expect(body.steps).toEqual([
    { environmentId: dev.id, name: dev.name },
    { environmentId: stage.id, name: renamedName },
  ]);
  expect(read.headers()['etag']).toBe('"1"');
  expect(body.updatedAt).toBe(before.updatedAt);

  // AND an If-Match taken before the rename still updates the workflow, to ETag "2"
  const updated = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name, description: 'e2e workflow', environmentIds: [dev.id, stage.id] },
  });
  expect(updated.status()).toBe(200);
  expect(updated.headers()['etag']).toBe('"2"');
});

test('deleting a workflow leaves its environments and sibling workflows in place', async ({ request, ledger }) => {
  // GIVEN two workflows that both use the dev and stage environments
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const release = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const hotfix = await ledger.createWorkflow(ledger.name('Hotfix path'), [stage.id, dev.id]);
  expect(hotfix.steps.map((step) => step.environmentId)).toEqual([stage.id, dev.id]);

  // WHEN the release workflow is deleted
  const deleted = await request.delete(`${WORKFLOWS}/${release.id}`);

  // THEN the delete is a 204, the workflow is gone, the sibling is unchanged, and both environments remain
  expect(deleted.status()).toBe(204);
  await expectProblem(await request.get(`${WORKFLOWS}/${release.id}`), 404, `${WORKFLOWS}/${release.id}`);
  const sibling = await request.get(`${WORKFLOWS}/${hotfix.id}`);
  expect(sibling.status()).toBe(200);
  expect(await sibling.json()).toEqual(hotfix);
  for (const environment of [dev, stage]) {
    expect((await request.get(`${ENVIRONMENTS}/${environment.id}`)).status()).toBe(200);
  }
});

test('workflows are listed by name ignoring case', async ({ request, ledger }) => {
  // GIVEN two workflows whose names differ only in the case of their first letter, created in reverse order
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  await ledger.createWorkflow(ledger.name('Beta zulu'), [dev.id, stage.id]);
  await ledger.createWorkflow(ledger.name('alpha zulu'), [dev.id, stage.id]);

  // WHEN the client lists workflows
  const response = await request.get(WORKFLOWS);

  // THEN the list is a 200 array in case-insensitive name order, each element with the documented properties
  expect(response.status()).toBe(200);
  expect(response.headers()['content-type']).toContain('application/json');
  const listed = (await response.json()) as Workflow[];
  const keys = listed.map((workflow) => workflow.name.toLowerCase());
  expect(keys).toEqual([...keys].sort());
  for (const workflow of listed) {
    expect(Object.keys(workflow).sort()).toEqual(WORKFLOW_KEYS);
  }
  const ours = listed.filter((workflow) => workflow.name.startsWith(ledger.prefix)).map((workflow) => workflow.name);
  expect(ours).toEqual([ledger.name('alpha zulu'), ledger.name('Beta zulu')]);
});

test('an unknown environment is a 400 at its index and stores nothing', async ({ request, ledger }) => {
  // GIVEN one existing workflow, and the list as it stands
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  await ledger.createWorkflow(ledger.name('existing'), [dev.id, stage.id]);
  const before = await (await request.get(WORKFLOWS)).json();

  // WHEN a create names an environment that does not exist as its second entry
  const response = await ledger.postWorkflow({
    name: ledger.name('rejected'),
    description: 'e2e workflow',
    environmentIds: [dev.id, randomUUID(), stage.id],
  });

  // THEN the response is a 400 problem pointing at that entry, and the list is unchanged
  const body = await expectProblem(response, 400, WORKFLOWS);
  expect(body.errors).toEqual([fieldError('environmentIds[1]', 'UNKNOWN_ENVIRONMENT')]);
  expect(await (await request.get(WORKFLOWS)).json()).toEqual(before);
});

test('the sequence rules are reported at the offending index', async ({ request, ledger }) => {
  // GIVEN two environments, an identifier of no environment, and the list as it stands
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const unknown = randomUUID();
  const before = await (await request.get(WORKFLOWS)).json();
  const cases: Array<{ label: string; environmentIds?: unknown; errors: unknown[] }> = [
    { label: 'missing', environmentIds: undefined, errors: [fieldError('environmentIds', 'REQUIRED')] },
    { label: 'too short', environmentIds: [dev.id], errors: [fieldError('environmentIds', 'INVALID_LENGTH')] },
    {
      label: 'repeated',
      environmentIds: [dev.id, stage.id, dev.id],
      errors: [fieldError('environmentIds[2]', 'DUPLICATE')],
    },
    {
      label: 'malformed',
      environmentIds: [dev.id, 'not-a-uuid'],
      errors: [fieldError('environmentIds[1]', 'INVALID_UUID')],
    },
    { label: 'null', environmentIds: [dev.id, null], errors: [fieldError('environmentIds[1]', 'REQUIRED')] },
    {
      label: 'unknown listed twice',
      environmentIds: [dev.id, unknown, unknown],
      errors: [fieldError('environmentIds[1]', 'UNKNOWN_ENVIRONMENT'), fieldError('environmentIds[2]', 'DUPLICATE')],
    },
  ];

  // WHEN the client sends each invalid sequence in turn
  for (const { label, environmentIds, errors } of cases) {
    const response = await ledger.postWorkflow({
      name: ledger.name('sequence'),
      description: 'e2e workflow',
      environmentIds,
    });

    // THEN each is a 400 problem whose errors name exactly the offending entries
    const body = await expectProblem(response, 400, WORKFLOWS);
    expect(body.errors, label).toEqual(errors);
  }

  // AND nothing was stored
  expect(await (await request.get(WORKFLOWS)).json()).toEqual(before);
});

test('a ten-environment sequence is accepted in submitted order', async ({ ledger }) => {
  // GIVEN ten environments created in one order
  const environments: Environment[] = [];
  for (let index = 0; index < 10; index += 1) {
    environments.push(await ledger.createEnvironment(`env${String(index).padStart(2, '0')}`));
  }

  // WHEN a workflow lists all ten in a permuted order
  const order = [4, 0, 9, 2, 7, 1, 6, 3, 8, 5];
  const submitted = order.map((index) => environments[index]);
  const created = await ledger.postWorkflow({
    name: ledger.name('ten'),
    description: 'e2e workflow',
    environmentIds: submitted.map((environment) => environment.id),
  });

  // THEN the response is 201 with ten steps in the submitted order
  expect(created.status()).toBe(201);
  const body = (await created.json()) as Workflow;
  expect(body.steps).toEqual(submitted.map((environment) => ({ environmentId: environment.id, name: environment.name })));
});

test('an eleven-environment sequence is refused and stores nothing', async ({ request, ledger }) => {
  // GIVEN eleven environments, and the workflow list as it stands
  const environments: Environment[] = [];
  for (let index = 0; index < 11; index += 1) {
    environments.push(await ledger.createEnvironment(`env${String(index).padStart(2, '0')}`));
  }
  const before = await (await request.get(WORKFLOWS)).json();

  // WHEN a workflow lists all eleven
  const response = await ledger.postWorkflow({
    name: ledger.name('eleven'),
    description: 'e2e workflow',
    environmentIds: environments.map((environment) => environment.id),
  });

  // THEN the response is a 400 problem naming environmentIds with the sequence-length message
  const body = await expectProblem(response, 400, WORKFLOWS);
  expect(body.errors).toEqual([
    fieldError('environmentIds', 'INVALID_LENGTH', /^Provide between 2 and 10 environment identifiers\.$/),
  ]);

  // AND the workflow list is the same as before
  expect(await (await request.get(WORKFLOWS)).json()).toEqual(before);
});

test('invalid names are rejected per field', async ({ ledger }) => {
  // GIVEN two environments, a valid description and a valid sequence
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const cases: Array<{ label: string; name?: string; code: string; message?: RegExp }> = [
    { label: 'missing', name: undefined, code: 'REQUIRED' },
    { label: 'four characters', name: 'Dev1', code: 'INVALID_LENGTH', message: /5 and 35/ },
    { label: 'thirty-six characters', name: 'a'.repeat(36), code: 'INVALID_LENGTH', message: /5 and 35/ },
    { label: 'underscore', name: 'Release_path', code: 'INVALID_FORMAT' },
    { label: 'full stop', name: 'Release.path', code: 'INVALID_FORMAT' },
    { label: 'accented letter', name: 'Relése path', code: 'INVALID_FORMAT' },
    { label: 'tab', name: 'Release\tpath', code: 'INVALID_FORMAT' },
    { label: 'leading space', name: ' Release', code: 'INVALID_FORMAT' },
    { label: 'trailing space', name: 'Release ', code: 'INVALID_FORMAT' },
    { label: 'leading hyphen', name: '-Release', code: 'INVALID_FORMAT' },
    { label: 'trailing hyphen', name: 'Release-', code: 'INVALID_FORMAT' },
  ];

  // WHEN the client sends each name that breaks one rule
  for (const { label, name, code, message } of cases) {
    const response = await ledger.postWorkflow({
      name,
      description: 'e2e workflow',
      environmentIds: [dev.id, stage.id],
    });

    // THEN each is a 400 problem with an errors entry for name, with the workflow's own wording
    const body = await expectProblem(response, 400, WORKFLOWS);
    expect(body.errors, label).toContainEqual(fieldError('name', code, message));
  }
});

test('boundary names are stored exactly as submitted', async ({ request, ledger }) => {
  // GIVEN two environments
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const names = [
    randomFiveCharacterName(), // five characters
    ledger.name('x'.repeat(22)), // thirty-five characters
    ledger.name('Dev  --  Prod'), // repeated inner separators
  ];
  expect(names.map((name) => name.length)).toEqual([5, 35, 26]);

  // WHEN the client creates a workflow with each name
  for (const name of names) {
    const response = await ledger.postWorkflow({
      name,
      description: 'e2e workflow',
      environmentIds: [dev.id, stage.id],
    });

    // THEN each is 201 and returns the name exactly, and a read returns it exactly too
    expect(response.status()).toBe(201);
    const created = (await response.json()) as Workflow;
    expect(created.name).toBe(name);
    const read = await request.get(`${WORKFLOWS}/${created.id}`);
    expect(((await read.json()) as Workflow).name).toBe(name);
  }
});

test('invalid descriptions are rejected per field', async ({ ledger }) => {
  // GIVEN two environments and a valid name and sequence
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const cases: Array<{ label: string; description?: string; code: string; message?: RegExp }> = [
    { label: 'missing', description: undefined, code: 'REQUIRED' },
    { label: 'empty', description: '', code: 'REQUIRED' },
    { label: 'blank', description: '   ', code: 'REQUIRED' },
    { label: 'over-long', description: 'd'.repeat(256), code: 'MAX_LENGTH', message: /255/ },
    { label: 'NUL character', description: 'main\u0000route', code: 'INVALID_FORMAT' },
  ];

  // WHEN the client sends each description that breaks one rule
  for (const { label, description, code, message } of cases) {
    const response = await ledger.postWorkflow({
      name: ledger.name('description'),
      description,
      environmentIds: [dev.id, stage.id],
    });

    // THEN each is a 400 problem with an errors entry for description
    const body = await expectProblem(response, 400, WORKFLOWS);
    expect(body.errors, label).toContainEqual(fieldError('description', code, message));
  }
});

test('boundary descriptions are accepted exactly, with emoji counting as two', async ({ request, ledger }) => {
  // GIVEN two environments
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const plain = 'd'.repeat(255);
  const mixed = '😀'.repeat(127) + 'a';
  const tooLong = '😀'.repeat(128);
  expect([plain.length, mixed.length, tooLong.length]).toEqual([255, 255, 256]);

  // WHEN the client creates workflows with a 255-unit plain description, a 255-unit mix of emoji and a letter,
  // and a 256-unit description of emoji
  for (const [label, description] of [
    ['plain', plain],
    ['mixed', mixed],
  ] as const) {
    const created = await ledger.createWorkflow(ledger.name(`desc-${label}`), [dev.id, stage.id], description);

    // THEN each is 201 and returns the description exactly, on create and on read
    expect(created.description).toBe(description);
    const read = await request.get(`${WORKFLOWS}/${created.id}`);
    expect(((await read.json()) as Workflow).description).toBe(description);
  }
  const rejected = await ledger.postWorkflow({
    name: ledger.name('desc-too-long'),
    description: tooLong,
    environmentIds: [dev.id, stage.id],
  });
  const body = await expectProblem(rejected, 400, WORKFLOWS);
  expect(body.errors).toContainEqual(fieldError('description', 'MAX_LENGTH', /255/));
});

test('a name differing only in case is a conflict on create and on rename', async ({ request, ledger }) => {
  // GIVEN a workflow named Release path and another named Hotfix path
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const hotfix = await ledger.createWorkflow(ledger.name('Hotfix path'), [stage.id, dev.id], 'hotfix');
  const hotfixPath = `${WORKFLOWS}/${hotfix.id}`;

  // WHEN a client creates RELEASE PATH, and renames Hotfix path to release path with another description and sequence
  const create = await ledger.postWorkflow({
    name: ledger.name('RELEASE PATH'),
    description: 'clash',
    environmentIds: [dev.id, stage.id],
  });
  const rename = await request.put(hotfixPath, {
    data: { name: ledger.name('release path'), description: 'renamed', environmentIds: [dev.id, stage.id] },
  });

  // THEN both are 409 problems, only the original Release path exists, and Hotfix path is unchanged
  await expectProblem(create, 409, WORKFLOWS);
  await expectProblem(rename, 409, hotfixPath);
  const listed = (await (await request.get(WORKFLOWS)).json()) as Workflow[];
  expect(listed.filter((workflow) => workflow.name.toLowerCase() === ledger.name('release path'))).toHaveLength(1);
  const unchanged = await request.get(hotfixPath);
  expect(unchanged.headers()['etag']).toBe('"1"');
  expect(await unchanged.json()).toEqual(hotfix);
});

test('a workflow may change the case of its own name', async ({ request, ledger }) => {
  // GIVEN a workflow at ETag "1" named Release path
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const created = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);

  // WHEN it is updated to Release Path with If-Match "1"
  const response = await request.put(`${WORKFLOWS}/${created.id}`, {
    headers: { 'If-Match': '"1"' },
    data: { name: ledger.name('Release Path'), description: 'e2e workflow', environmentIds: [dev.id, stage.id] },
  });

  // THEN the response is 200 with the new case and ETag "2"
  expect(response.status()).toBe(200);
  expect(response.headers()['etag']).toBe('"2"');
  expect(((await response.json()) as Workflow).name).toBe(ledger.name('Release Path'));
});

test('concurrent creates of one name produce one 201 and one 409', async ({ request, ledger }) => {
  // GIVEN two environments and one name claimed in two letter cases
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');

  // WHEN both requests are sent at the same time
  const responses = await Promise.all([
    ledger.postWorkflow({ name: ledger.name('Canary path'), description: 'e2e workflow', environmentIds: [dev.id, stage.id] }),
    ledger.postWorkflow({ name: ledger.name('canary PATH'), description: 'e2e workflow', environmentIds: [dev.id, stage.id] }),
  ]);

  // THEN exactly one is 201, the other is a 409 problem, and one workflow holds that name
  expect(responses.map((response) => response.status()).sort()).toEqual([201, 409]);
  await expectProblem(responses.find((response) => response.status() === 409)!, 409, WORKFLOWS);
  const listed = (await (await request.get(WORKFLOWS)).json()) as Workflow[];
  expect(listed.filter((workflow) => workflow.name.toLowerCase() === ledger.name('canary path'))).toHaveLength(1);
});

test('malformed and unknown-field requests are 400 problems', async ({ request, ledger }) => {
  // GIVEN two environments and a client sending unreadable input
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');

  // WHEN it sends broken JSON, a text body, a valid body with an unknown property, and a non-UUID workflow path
  const broken = await request.post(WORKFLOWS, {
    headers: { 'Content-Type': 'application/json' },
    // A Buffer is sent verbatim; Playwright would re-encode an unparsable string.
    data: Buffer.from('{"name":'),
  });
  const text = await request.post(WORKFLOWS, {
    headers: { 'Content-Type': 'text/plain' },
    data: 'name=QA',
  });
  const unknownProperty = await ledger.postWorkflow({
    name: ledger.name('extra'),
    description: 'e2e workflow',
    environmentIds: [dev.id, stage.id],
    color: 'blue',
  });
  const badId = await request.get(`${WORKFLOWS}/not-a-uuid`);

  // THEN each is a 400 problem; the unknown property and the path identifier are named, with workflow wording
  await expectProblem(broken, 400, WORKFLOWS);
  await expectProblem(text, 400, WORKFLOWS);
  const unknown = await expectProblem(unknownProperty, 400, WORKFLOWS);
  expect(unknown.errors).toContainEqual(fieldError('color', 'UNKNOWN_PROPERTY'));
  const path = await expectProblem(badId, 400, `${WORKFLOWS}/not-a-uuid`);
  expect(path.errors).toContainEqual(fieldError('workflowId', 'INVALID_UUID', /workflow/));
  expect(JSON.stringify(path)).not.toMatch(/environment/i);
});

test('an oversized request body is a 4xx problem and stores nothing', async ({ request, ledger }) => {
  // GIVEN a body of 10,000 identifiers that is larger than 256 KB; no identifier is an environment, so the body
  // would be rejected on content even without the size limit
  const payload = {
    name: ledger.name('oversized'),
    description: 'e2e workflow',
    environmentIds: Array.from({ length: 10_000 }, () => randomUUID()),
  };
  expect(Buffer.byteLength(JSON.stringify(payload))).toBeGreaterThan(256 * 1024);
  const before = await (await request.get(WORKFLOWS)).json();

  // WHEN the client posts it
  const response = await ledger.postWorkflow(payload);

  // THEN the status is 4xx, never 5xx, as an RFC 7807 problem; nothing is stored
  expect(response.status()).toBeGreaterThanOrEqual(400);
  expect(response.status()).toBeLessThan(500);
  expect(response.headers()['content-type']).toContain('application/problem+json');
  expect(await response.json()).toMatchObject({ status: response.status() });
  expect(await (await request.get(WORKFLOWS)).json()).toEqual(before);
});

test('an unknown workflow is 404 on read, update and delete', async ({ request, ledger }) => {
  // GIVEN an existing workflow and an identifier that no workflow has
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const existing = await ledger.createWorkflow(ledger.name('existing'), [dev.id, stage.id]);
  const missing = `${WORKFLOWS}/${randomUUID()}`;

  // WHEN the client reads, updates and deletes the missing identifier
  const read = await request.get(missing);
  const update = await request.put(missing, {
    data: { name: ledger.name('missing'), description: 'e2e workflow', environmentIds: [dev.id, stage.id] },
  });
  const remove = await request.delete(missing);

  // THEN each is a 404 problem, and the existing workflow is unchanged
  for (const response of [read, update, remove]) {
    await expectProblem(response, 404, missing);
  }
  const still = await request.get(`${WORKFLOWS}/${existing.id}`);
  expect(still.status()).toBe(200);
  expect(still.headers()['etag']).toBe('"1"');
  expect(await still.json()).toEqual(existing);
});

test('a stale If-Match is refused and the current one is honoured', async ({ request, ledger }) => {
  // GIVEN a workflow advanced to ETag "2" by an update that carried If-Match "1"
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const name = ledger.name('etag');
  const created = await ledger.createWorkflow(name, [dev.id, stage.id], 'first');
  const path = `${WORKFLOWS}/${created.id}`;
  const advanced = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name, description: 'current', environmentIds: [dev.id, stage.id] },
  });
  expect(advanced.status()).toBe(200);
  expect(advanced.headers()['etag']).toBe('"2"');
  const before = await (await request.get(path)).json();

  // WHEN the client updates and deletes with the old version
  const update = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name, description: 'stale', environmentIds: [stage.id, dev.id] },
  });
  const remove = await request.delete(path, { headers: { 'If-Match': '"1"' } });

  // THEN both are 412 problems that do not mention environments, and the workflow is unchanged
  for (const response of [update, remove]) {
    const body = await expectProblem(response, 412, path);
    expect(body.detail).not.toMatch(/environment/i);
  }
  const read = await request.get(path);
  expect(read.headers()['etag']).toBe('"2"');
  expect(await read.json()).toEqual(before);

  // AND a delete carrying the current version succeeds
  const deleted = await request.delete(path, { headers: { 'If-Match': '"2"' } });
  expect(deleted.status()).toBe(204);
});

test('a malformed If-Match is refused even for an unknown workflow', async ({ request, ledger }) => {
  // GIVEN an identifier that no workflow has, and two environments
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const missing = `${WORKFLOWS}/${randomUUID()}`;
  const body = { name: ledger.name('malformed'), description: 'e2e workflow', environmentIds: [dev.id, stage.id] };

  // WHEN the client sends a valid update with If-Match abc, with W/"1", and a delete with If-Match abc
  const update = await request.put(missing, { headers: { 'If-Match': 'abc' }, data: body });
  const weak = await request.put(missing, { headers: { 'If-Match': 'W/"1"' }, data: body });
  const remove = await request.delete(missing, { headers: { 'If-Match': 'abc' } });

  // THEN each is a 412 problem rather than a 404, and none mentions environments
  for (const response of [update, weak, remove]) {
    const problem = await expectProblem(response, 412, missing);
    expect(problem.detail).not.toMatch(/environment/i);
  }
});

test('an update reports the first failing rule in precedence order', async ({ request, ledger }) => {
  // GIVEN two workflows and two environments
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const hotfix = await ledger.createWorkflow(ledger.name('Hotfix path'), [stage.id, dev.id]);
  const hotfixPath = `${WORKFLOWS}/${hotfix.id}`;
  const missing = `${WORKFLOWS}/${randomUUID()}`;

  // WHEN the client sends an update with a too-short name to an unknown workflow, and an update of Hotfix path
  // that takes Release path's name and names an unknown environment
  const invalidBody = await request.put(missing, {
    data: { name: 'Dev1', description: 'e2e workflow', environmentIds: [dev.id, stage.id] },
  });
  const clash = await request.put(hotfixPath, {
    data: { name: ledger.name('release path'), description: 'clash', environmentIds: [dev.id, randomUUID()] },
  });

  // THEN the invalid body is reported before the unknown workflow, and the unknown environment before the duplicate
  const first = await expectProblem(invalidBody, 400, missing);
  expect(first.errors).toContainEqual(fieldError('name', 'INVALID_LENGTH', /5 and 35/));
  const second = await expectProblem(clash, 400, hotfixPath);
  expect(second.errors).toEqual([fieldError('environmentIds[1]', 'UNKNOWN_ENVIRONMENT')]);
  expect(await (await request.get(hotfixPath)).json()).toEqual(hotfix);
});

test('the workflow API serves a client that sends the admin token', async ({ request, ledger }) => {
  // GIVEN two environments and a client that sends the admin token (the request fixture sends it). The refusal of a
  // client without a token is asserted in api-authentication.spec.ts.
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');

  // WHEN it lists workflows and creates one
  const list = await request.get(WORKFLOWS);
  const created = await ledger.postWorkflow({
    name: ledger.name('anonymous'),
    description: 'e2e workflow',
    environmentIds: [dev.id, stage.id],
  });

  // THEN the list is 200 and the create is 201
  expect(list.status()).toBe(200);
  expect(list.headers()['content-type']).toContain('application/json');
  expect(created.status()).toBe(201);
});
