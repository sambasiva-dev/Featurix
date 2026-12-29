import { randomBytes, randomUUID } from 'node:crypto';
import type { APIRequestContext } from '@playwright/test';
import {
  ISO_UTC,
  UUID,
  WORKFLOWS,
  WORKSPACES,
  expect,
  expectProblem,
  fieldError,
  test,
  type Ledger,
  type Workspace,
} from './support/featurix';

// Workspace capability (specs/workspaces/spec.md). Each journey creates its own workflows, environments and
// workspaces through the ledger, so teardown removes everything it created. The seeded Global workspace is only
// read here (see global-workspace.spec.ts for the journeys that touch it).

const WORKSPACE_KEYS = ['createdAt', 'defaultWorkflow', 'description', 'id', 'name', 'updatedAt'];
const DEFAULT_WORKFLOW_KEYS = ['id', 'name'];
const LETTERS_AND_DIGITS = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';
// Twenty-two characters: with the 13-character journey prefix ("e2e-" + 8 hex + "-") the name is exactly 35.
const TWENTY_TWO_CHARACTERS = 'abcdefghijklmnopqrstuv';

/**
 * A name of exactly five characters that no earlier run used: a letter, then four random letters or digits. A
 * five-character name cannot carry the journey prefix, so the random suffix keeps it apart from leftover rows.
 */
function randomFiveCharacterName(): string {
  const suffix = Array.from(randomBytes(4), (byte) => LETTERS_AND_DIGITS[byte % LETTERS_AND_DIGITS.length]).join('');
  return `w${suffix}`;
}

/** Two environments for a journey's workflows. */
async function twoEnvironments(ledger: Ledger) {
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  return { dev, stage };
}

async function listWorkspaces(request: APIRequestContext): Promise<Workspace[]> {
  const response = await request.get(WORKSPACES);
  expect(response.status()).toBe(200);
  return (await response.json()) as Workspace[];
}

/** Names in the order the API lists them: ascending, ignoring letter case. */
function sortedIgnoringCase(names: string[]): string[] {
  return [...names].sort((a, b) => {
    const left = a.toLowerCase();
    const right = b.toLowerCase();
    return left < right ? -1 : left > right ? 1 : 0;
  });
}

test('a workspace lives through create, read, list, update and delete', async ({ request, ledger }) => {
  // SPEC workspaces: W01, W04, W39, W41, W55
  // GIVEN two environments, a workflow named Release path and a second workflow named Hotfix path
  const { dev, stage } = await twoEnvironments(ledger);
  const release = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const hotfix = await ledger.createWorkflow(ledger.name('Hotfix path'), [dev.id, stage.id]);
  const name = ledger.name('Payments team');

  // WHEN the client creates a workspace on Release path
  const created = await ledger.postWorkspace({
    name,
    description: 'Payments toggles',
    defaultWorkflowId: release.id,
  });

  // THEN the response is 201 with a Location, ETag "1" and exactly the documented body
  expect(created.status()).toBe(201);
  expect(created.headers()['content-type']).toContain('application/json');
  const body = (await created.json()) as Workspace;
  const path = `${WORKSPACES}/${body.id}`;
  expect(created.headers()['location']).toMatch(new RegExp(`${path}$`));
  expect(created.headers()['etag']).toBe('"1"');
  expect(body.id).toMatch(UUID);
  expect(Object.keys(body).sort()).toEqual(WORKSPACE_KEYS);
  expect(Object.keys(body.defaultWorkflow).sort()).toEqual(DEFAULT_WORKFLOW_KEYS);
  expect(body).toMatchObject({
    name,
    description: 'Payments toggles',
    defaultWorkflow: { id: release.id, name: release.name },
  });
  expect(body.createdAt).toMatch(ISO_UTC);
  expect(body.updatedAt).toBe(body.createdAt);

  // AND reading returns the same body and ETag, and listing includes it
  const read = await request.get(path);
  expect(read.status()).toBe(200);
  expect(read.headers()['etag']).toBe('"1"');
  expect(await read.json()).toEqual(body);
  const listed = (await (await request.get(WORKSPACES)).json()) as Workspace[];
  expect(listed).toContainEqual(body);

  // AND a conditional update replaces the name, description and default workflow, keeps identity and creation time,
  // and advances the version
  const renamed = ledger.name('Billing team');
  const updated = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name: renamed, description: 'Billing toggles', defaultWorkflowId: hotfix.id },
  });
  expect(updated.status()).toBe(200);
  expect(updated.headers()['etag']).toBe('"2"');
  const after = (await updated.json()) as Workspace;
  expect(Object.keys(after).sort()).toEqual(WORKSPACE_KEYS);
  expect(after).toMatchObject({
    id: body.id,
    name: renamed,
    description: 'Billing toggles',
    defaultWorkflow: { id: hotfix.id, name: hotfix.name },
    createdAt: body.createdAt,
  });
  expect(Date.parse(after.updatedAt)).toBeGreaterThanOrEqual(Date.parse(body.updatedAt));
  expect(await (await request.get(path)).json()).toEqual(after);

  // AND delete removes the workspace and leaves its workflows in place
  const deleted = await request.delete(path);
  expect(deleted.status()).toBe(204);
  expect((await deleted.body()).length).toBe(0);
  await expectProblem(await request.get(path), 404, path);
  expect((await request.get(`${WORKFLOWS}/${release.id}`)).status()).toBe(200);
  expect((await request.get(`${WORKFLOWS}/${hotfix.id}`)).status()).toBe(200);
});

test('workspaces are listed by name ignoring case, and two may share one default workflow', async ({
  request,
  ledger,
}) => {
  // SPEC workspaces: W02, W37
  // GIVEN one workflow over two environments
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);

  // WHEN the client creates payments team and then Alpha team, both on that workflow
  const payments = await ledger.createWorkspace(ledger.name('payments team'), workflow.id);
  const alpha = await ledger.createWorkspace(ledger.name('Alpha team'), workflow.id);

  // THEN both show the shared default workflow
  for (const workspace of [payments, alpha]) {
    expect(workspace.defaultWorkflow).toEqual({ id: workflow.id, name: workflow.name });
  }

  // AND the list is a 200 array in name order ignoring case, each element with the documented properties
  const response = await request.get(WORKSPACES);
  expect(response.status()).toBe(200);
  expect(response.headers()['content-type']).toContain('application/json');
  const listed = (await response.json()) as Workspace[];
  const keys = listed.map((workspace) => workspace.name.toLowerCase());
  expect(keys).toEqual([...keys].sort());
  for (const workspace of listed) {
    expect(Object.keys(workspace).sort()).toEqual(WORKSPACE_KEYS);
  }
  expect(listed.filter((workspace) => workspace.name === 'Global')).toHaveLength(1);
  const ours = listed.filter((workspace) => workspace.name.startsWith(ledger.prefix)).map((w) => w.name);
  expect(ours).toEqual([alpha.name, payments.name]);
});

test('names at the length bounds and with repeated separators are stored exactly as submitted', async ({
  request,
  ledger,
}) => {
  // SPEC workspaces: W06
  // GIVEN one workflow over two environments
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);

  // WHEN the client creates workspaces named with 5 characters, with 35 characters, and with repeated inner separators
  const names = [randomFiveCharacterName(), ledger.name(TWENTY_TWO_CHARACTERS), ledger.name('Dev  --  Prod')];
  expect(names.map((name) => name.length)).toEqual([5, 35, 26]);

  for (const name of names) {
    const created = await ledger.postWorkspace({
      name,
      description: 'Boundary names',
      defaultWorkflowId: workflow.id,
    });

    // THEN each is 201 with the name exactly as submitted, and a read returns the same name
    expect(created.status()).toBe(201);
    const body = (await created.json()) as Workspace;
    expect(body.name).toBe(name);
    const read = (await (await request.get(`${WORKSPACES}/${body.id}`)).json()) as Workspace;
    expect(read.name).toBe(name);
  }
});

test('invalid names are rejected per field, and nothing is stored', async ({ request, ledger }) => {
  // SPEC workspaces: W07, W08, W09, W10
  // GIVEN one workflow, a valid description, and the workspace list as it stands
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const before = await listWorkspaces(request);

  // WHEN the client creates one workspace per invalid name
  const cases: Array<{ label: string; name?: string; code: string }> = [
    { label: 'missing', code: 'REQUIRED' },
    { label: 'four characters', name: 'Rel1', code: 'INVALID_LENGTH' },
    { label: 'thirty-six characters', name: 'a'.repeat(36), code: 'INVALID_LENGTH' },
    { label: 'underscore', name: 'Payments_team', code: 'INVALID_FORMAT' },
    { label: 'dot', name: 'Payments.team', code: 'INVALID_FORMAT' },
    { label: 'accented letter', name: 'Paymént team', code: 'INVALID_FORMAT' },
    { label: 'tab', name: 'Payments\tteam', code: 'INVALID_FORMAT' },
    { label: 'leading space', name: ' Payments', code: 'INVALID_FORMAT' },
    { label: 'trailing space', name: 'Payments ', code: 'INVALID_FORMAT' },
    { label: 'leading hyphen', name: '-Payments', code: 'INVALID_FORMAT' },
    { label: 'trailing hyphen', name: 'Payments-', code: 'INVALID_FORMAT' },
  ];
  for (const { label, name, code } of cases) {
    const response = await ledger.postWorkspace({
      name,
      description: 'Payments toggles',
      defaultWorkflowId: workflow.id,
    });

    // THEN each is a 400 problem with exactly one errors entry, for name, with a non-blank message
    const body = await expectProblem(response, 400, WORKSPACES);
    expect(body.errors, label).toEqual([fieldError('name', code, code === 'INVALID_LENGTH' ? /5 and 35/ : /\S/)]);
  }

  // AND the workspace list is unchanged
  expect(await listWorkspaces(request)).toEqual(before);
});

test('invalid descriptions are rejected per field, and nothing is stored', async ({ request, ledger }) => {
  // SPEC workspaces: W16, W17, W18
  // GIVEN one workflow, a valid name, and the workspace list as it stands
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const before = await listWorkspaces(request);

  // WHEN the client creates one workspace per invalid description
  const cases: Array<{ label: string; description?: string; code: string; message?: RegExp }> = [
    { label: 'missing', code: 'REQUIRED' },
    { label: 'empty', description: '', code: 'REQUIRED' },
    { label: 'whitespace only', description: '   ', code: 'REQUIRED' },
    { label: 'too long', description: 'x'.repeat(256), code: 'MAX_LENGTH', message: /255/ },
    { label: 'NUL character', description: 'Main\u0000route', code: 'INVALID_FORMAT' },
  ];
  for (const { label, description, code, message } of cases) {
    const response = await ledger.postWorkspace({
      name: ledger.name('bad description'),
      description,
      defaultWorkflowId: workflow.id,
    });

    // THEN each is a 400 problem with exactly one errors entry, for description
    const body = await expectProblem(response, 400, WORKSPACES);
    expect(body.errors, label).toEqual([fieldError('description', code, message ?? /\S/)]);
  }

  // AND the workspace list is unchanged
  expect(await listWorkspaces(request)).toEqual(before);
});

test('boundary descriptions are accepted exactly, and supplementary characters count as two', async ({
  request,
  ledger,
}) => {
  // SPEC workspaces: W15, W19
  // GIVEN one workflow over two environments
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);

  // WHEN the client creates a 255-character description, one of 127 emoji plus a letter (255 UTF-16 units), and one
  // of 128 emoji (256 units)
  const plain = 'x'.repeat(255);
  const mixed = '\u{1F600}'.repeat(127) + 'a';
  const tooLong = '\u{1F600}'.repeat(128);
  expect([plain.length, mixed.length, tooLong.length]).toEqual([255, 255, 256]);

  for (const [label, description] of [
    ['plain', plain],
    ['mixed', mixed],
  ] as const) {
    const created = await ledger.postWorkspace({
      name: ledger.name(`boundary ${label}`),
      description,
      defaultWorkflowId: workflow.id,
    });

    // THEN the first two are 201 and return the description exactly, on create and on read
    expect(created.status(), label).toBe(201);
    const body = (await created.json()) as Workspace;
    expect(body.description).toBe(description);
    expect(((await (await request.get(`${WORKSPACES}/${body.id}`)).json()) as Workspace).description).toBe(description);
  }

  // AND the third is a 400 with an errors entry for description
  const rejected = await ledger.postWorkspace({
    name: ledger.name('boundary too long'),
    description: tooLong,
    defaultWorkflowId: workflow.id,
  });
  const body = await expectProblem(rejected, 400, WORKSPACES);
  expect(body.errors).toEqual([fieldError('description', 'MAX_LENGTH', /255/)]);
});

test('a missing, null, malformed, unknown or response-only default workflow is rejected, and nothing is stored', async ({
  request,
  ledger,
}) => {
  // SPEC workspaces: W03, W20, W21, W22, W25
  // GIVEN one workflow, a valid name and description, and the workspace list as it stands
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const valid = { name: ledger.name('Payments team'), description: 'Payments toggles' };
  const before = await listWorkspaces(request);

  // WHEN the client creates a workspace with each of these default workflows
  const cases: Array<{ label: string; data: Record<string, unknown>; errors: unknown[] }> = [
    { label: 'missing', data: { ...valid }, errors: [fieldError('defaultWorkflowId', 'REQUIRED')] },
    {
      label: 'null',
      data: { ...valid, defaultWorkflowId: null },
      errors: [fieldError('defaultWorkflowId', 'REQUIRED')],
    },
    {
      label: 'malformed',
      data: { ...valid, defaultWorkflowId: 'not-a-uuid' },
      errors: [fieldError('defaultWorkflowId', 'INVALID_UUID')],
    },
    {
      label: 'unknown',
      data: { ...valid, defaultWorkflowId: randomUUID() },
      errors: [fieldError('defaultWorkflowId', 'UNKNOWN_WORKFLOW')],
    },
    {
      label: 'response-only object',
      data: { ...valid, defaultWorkflowId: workflow.id, defaultWorkflow: { id: workflow.id, name: workflow.name } },
      errors: [fieldError('defaultWorkflow', 'UNKNOWN_PROPERTY')],
    },
  ];
  for (const { label, data, errors } of cases) {
    const response = await ledger.postWorkspace(data);

    // THEN each is a 400 problem with the expected errors entry
    const body = await expectProblem(response, 400, WORKSPACES);
    expect(body.errors, label).toEqual(errors);
  }

  // AND the workspace list is unchanged
  expect(await listWorkspaces(request)).toEqual(before);
});

test('an update changes the default workflow, and an unknown one changes nothing', async ({ request, ledger }) => {
  // SPEC workspaces: W23, W24, W42
  // GIVEN a workspace on Release path, and a second workflow named Hotfix path
  const { dev, stage } = await twoEnvironments(ledger);
  const release = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const hotfix = await ledger.createWorkflow(ledger.name('Hotfix path'), [dev.id, stage.id]);
  const workspace = await ledger.createWorkspace(ledger.name('Payments team'), release.id, 'Payments toggles');
  const path = `${WORKSPACES}/${workspace.id}`;

  // WHEN the client updates the workspace to Hotfix path
  const moved = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name: workspace.name, description: 'Payments toggles', defaultWorkflowId: hotfix.id },
  });

  // THEN the response is 200 with Hotfix path as the default, ETag "2", and Release path still exists
  expect(moved.status()).toBe(200);
  expect(moved.headers()['etag']).toBe('"2"');
  expect(((await moved.json()) as Workspace).defaultWorkflow).toEqual({ id: hotfix.id, name: hotfix.name });
  expect((await request.get(`${WORKFLOWS}/${release.id}`)).status()).toBe(200);

  // WHEN the client updates with a new name, description and an unknown default workflow
  const beforeRejected = await request.get(path);
  const beforeBody = await beforeRejected.json();
  const rejected = await request.put(path, {
    data: { name: ledger.name('Billing team'), description: 'Billing toggles', defaultWorkflowId: randomUUID() },
  });

  // THEN the response is a 400 on defaultWorkflowId, and the workspace keeps its body and ETag
  const problem = await expectProblem(rejected, 400, path);
  expect(problem.errors).toEqual([fieldError('defaultWorkflowId', 'UNKNOWN_WORKFLOW')]);
  const afterRejected = await request.get(path);
  expect(afterRejected.headers()['etag']).toBe('"2"');
  expect(await afterRejected.json()).toEqual(beforeBody);
});

test('names are unique ignoring case, and a workspace may change the case of its own name', async ({
  request,
  ledger,
}) => {
  // SPEC workspaces: W11, W12, W13
  // GIVEN workspaces Payments team and Search team on one workflow
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const payments = await ledger.createWorkspace(ledger.name('Payments team'), workflow.id);
  const search = await ledger.createWorkspace(ledger.name('Search team'), workflow.id, 'Search toggles');
  const paymentsPath = `${WORKSPACES}/${payments.id}`;
  const searchPath = `${WORKSPACES}/${search.id}`;
  const searchBefore = await (await request.get(searchPath)).json();

  // WHEN the client creates a workspace whose name differs only in letter case
  const duplicate = await ledger.postWorkspace({
    name: payments.name.toUpperCase(),
    description: 'Duplicate',
    defaultWorkflowId: workflow.id,
  });

  // THEN the response is a 409 problem, and only one workspace has that name ignoring case
  const conflict = await expectProblem(duplicate, 409, WORKSPACES);
  expect(conflict).toMatchObject({
    title: 'Workspace name conflict',
    detail: 'A workspace with the same name already exists.',
  });
  const listed = await listWorkspaces(request);
  expect(listed.filter((w) => w.name.toLowerCase() === payments.name.toLowerCase())).toHaveLength(1);

  // WHEN the client renames Search team to Payments team's name in lower case
  const renamed = await request.put(searchPath, {
    headers: { 'If-Match': '"1"' },
    data: { name: payments.name.toLowerCase(), description: 'Changed', defaultWorkflowId: workflow.id },
  });

  // THEN the response is a 409 problem, and Search team keeps its body and ETag
  await expectProblem(renamed, 409, searchPath);
  const searchAfter = await request.get(searchPath);
  expect(searchAfter.headers()['etag']).toBe('"1"');
  expect(await searchAfter.json()).toEqual(searchBefore);

  // WHEN the client changes only the letter case of Payments team's own name
  const recased = await request.put(paymentsPath, {
    headers: { 'If-Match': '"1"' },
    data: { name: payments.name.toUpperCase(), description: 'Payments toggles', defaultWorkflowId: workflow.id },
  });

  // THEN the response is 200 with the new letter case and ETag "2"
  expect(recased.status()).toBe(200);
  expect(((await recased.json()) as Workspace).name).toBe(payments.name.toUpperCase());
  expect(recased.headers()['etag']).toBe('"2"');
});

test('concurrent creates of one name produce one 201 and one 409', async ({ request, ledger }) => {
  // SPEC workspaces: W14
  // GIVEN one workflow over two environments
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);

  // WHEN the client sends two creates at the same time, named Canary team and canary TEAM
  const responses = await Promise.all([
    ledger.postWorkspace({ name: ledger.name('Canary team'), description: 'Canary toggles', defaultWorkflowId: workflow.id }),
    ledger.postWorkspace({ name: ledger.name('canary TEAM'), description: 'Canary toggles', defaultWorkflowId: workflow.id }),
  ]);

  // THEN the statuses are exactly 201 and 409, the 409 is a problem, and one workspace has that name ignoring case
  expect(responses.map((response) => response.status()).sort()).toEqual([201, 409]);
  const conflict = responses.find((response) => response.status() === 409);
  expect(conflict).toBeDefined();
  await expectProblem(conflict!, 409, WORKSPACES);
  const listed = await listWorkspaces(request);
  expect(listed.filter((w) => w.name.toLowerCase() === ledger.name('canary team').toLowerCase())).toHaveLength(1);
});

test('a stale If-Match cannot update or delete, and the current one is honoured', async ({ request, ledger }) => {
  // SPEC workspaces: W58, W59, W60
  // GIVEN a workspace advanced to ETag "2" by an update with If-Match "1"
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const workspace = await ledger.createWorkspace(ledger.name('Payments team'), workflow.id);
  const path = `${WORKSPACES}/${workspace.id}`;
  const advanced = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name: workspace.name, description: 'Advanced', defaultWorkflowId: workflow.id },
  });
  expect(advanced.status()).toBe(200);
  expect(advanced.headers()['etag']).toBe('"2"');
  const current = await advanced.json();

  // WHEN the client updates with the stale tag "1"
  const staleUpdate = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name: ledger.name('Stale team'), description: 'Stale', defaultWorkflowId: workflow.id },
  });

  // THEN the response is a 412 problem, and the workspace is unchanged at ETag "2"
  await expectProblem(staleUpdate, 412, path);
  const afterUpdate = await request.get(path);
  expect(afterUpdate.headers()['etag']).toBe('"2"');
  expect(await afterUpdate.json()).toEqual(current);

  // WHEN the client deletes with the stale tag "1"
  const staleDelete = await request.delete(path, { headers: { 'If-Match': '"1"' } });

  // THEN the response is a 412 problem, and the workspace still exists
  await expectProblem(staleDelete, 412, path);
  expect((await request.get(path)).status()).toBe(200);

  // WHEN the client deletes with the current tag "2"
  const deleted = await request.delete(path, { headers: { 'If-Match': '"2"' } });

  // THEN the response is 204
  expect(deleted.status()).toBe(204);
});

test('a malformed If-Match is refused even for an unknown workspace', async ({ request, ledger }) => {
  // SPEC workspaces: W52, W54 (and the invalid-body-first rule of W52)
  // GIVEN an identifier that matches no workspace, and a workflow
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const unknown = `${WORKSPACES}/${randomUUID()}`;
  const body = { name: ledger.name('Payments team'), description: 'Payments toggles', defaultWorkflowId: workflow.id };

  // WHEN the client updates with If-Match "abc" and with W/"1", and deletes with the same two headers
  for (const ifMatch of ['abc', 'W/"1"']) {
    const updated = await request.put(unknown, { headers: { 'If-Match': ifMatch }, data: body });

    // THEN each is a 412 problem, not a 404, and its detail does not mention another resource
    const problem = await expectProblem(updated, 412, unknown);
    expect(problem.detail, ifMatch).not.toMatch(/workflow|environment/i);

    const deleted = await request.delete(unknown, { headers: { 'If-Match': ifMatch } });
    await expectProblem(deleted, 412, unknown);
  }

  // AND an invalid body is still reported first, as a 400
  const invalid = await request.put(unknown, {
    headers: { 'If-Match': 'abc' },
    data: { ...body, name: 'Rel1' },
  });
  const invalidBody = await expectProblem(invalid, 400, unknown);
  expect(invalidBody.errors).toEqual([fieldError('name', 'INVALID_LENGTH', /5 and 35/)]);
});

test('an unknown workspace is 404 on read, update and delete', async ({ request, ledger }) => {
  // SPEC workspaces: W40, W43, W56, W57
  // GIVEN an identifier that matches no workspace, and a valid body
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const unknown = `${WORKSPACES}/${randomUUID()}`;
  const body = { name: ledger.name('Payments team'), description: 'Payments toggles', defaultWorkflowId: workflow.id };

  // WHEN the client reads, updates, and deletes that identifier, with and without a tag
  // THEN each is a 404 problem whose instance is that path
  await expectProblem(await request.get(unknown), 404, unknown);
  await expectProblem(await request.put(unknown, { data: body }), 404, unknown);
  await expectProblem(await request.delete(unknown), 404, unknown);
  await expectProblem(await request.delete(unknown, { headers: { 'If-Match': '"1"' } }), 404, unknown);
});

test('an update reports the first failing rule in precedence order', async ({ request, ledger }) => {
  // SPEC workspaces: W47, W48, W49
  // GIVEN a workspace advanced to ETag "2", a workflow, and identifiers of no workflow or workspace
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const workspace = await ledger.createWorkspace(ledger.name('Payments team'), workflow.id);
  const path = `${WORKSPACES}/${workspace.id}`;
  const advanced = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name: workspace.name, description: 'Advanced', defaultWorkflowId: workflow.id },
  });
  expect(advanced.headers()['etag']).toBe('"2"');
  const before = await (await request.get(path)).json();
  const unknown = `${WORKSPACES}/${randomUUID()}`;
  const badWorkflow = randomUUID();

  // WHEN an update with a 4-character name targets an unknown workspace
  const invalidOnUnknown = await request.put(unknown, {
    data: { name: 'Rel1', description: 'Payments toggles', defaultWorkflowId: workflow.id },
  });

  // THEN the invalid body is reported, not the 404
  const invalidBody = await expectProblem(invalidOnUnknown, 400, unknown);
  expect(invalidBody.errors).toEqual([fieldError('name', 'INVALID_LENGTH', /5 and 35/)]);

  // WHEN an update with If-Match "1" and an unknown default workflow targets an unknown workspace
  const unknownWorkspace = await request.put(unknown, {
    headers: { 'If-Match': '"1"' },
    data: { name: ledger.name('Payments team'), description: 'Payments toggles', defaultWorkflowId: badWorkflow },
  });

  // THEN the response is the 404, not the stale tag or the bad workflow
  await expectProblem(unknownWorkspace, 404, unknown);

  // WHEN an update with the stale tag "1" and an unknown default workflow targets the existing workspace
  const stale = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name: workspace.name, description: 'Stale', defaultWorkflowId: badWorkflow },
  });

  // THEN the response is the 412, not the bad workflow, and the workspace is unchanged
  await expectProblem(stale, 412, path);
  const after = await request.get(path);
  expect(after.headers()['etag']).toBe('"2"');
  expect(await after.json()).toEqual(before);
});

test('a workflow rename shows in the workspace without changing its version or timestamp', async ({
  request,
  ledger,
}) => {
  // SPEC workspaces: W05, W62, W63
  // GIVEN a workspace at ETag "1" on Release path
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const workspace = await ledger.createWorkspace(ledger.name('Payments team'), workflow.id);
  const path = `${WORKSPACES}/${workspace.id}`;
  const beforeResponse = await request.get(path);
  expect(beforeResponse.headers()['etag']).toBe('"1"');
  const before = (await beforeResponse.json()) as Workspace;

  // WHEN Release path is renamed to Release route
  const renamedName = ledger.name('Release route');
  const renamed = await request.put(`${WORKFLOWS}/${workflow.id}`, {
    headers: { 'If-Match': '"1"' },
    data: { name: renamedName, description: workflow.description, environmentIds: [dev.id, stage.id] },
  });
  expect(renamed.status()).toBe(200);

  // THEN the workspace shows the new workflow name with the same id, ETag "1" and an unchanged updatedAt
  const afterResponse = await request.get(path);
  expect(afterResponse.status()).toBe(200);
  const after = (await afterResponse.json()) as Workspace;
  expect(after.defaultWorkflow).toEqual({ id: workflow.id, name: renamedName });
  expect(afterResponse.headers()['etag']).toBe('"1"');
  expect(after.updatedAt).toBe(before.updatedAt);

  // AND an If-Match taken before the rename still updates the workspace, to ETag "2"
  const updated = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name: workspace.name, description: 'Payments toggles', defaultWorkflowId: workflow.id },
  });
  expect(updated.status()).toBe(200);
  expect(updated.headers()['etag']).toBe('"2"');
});

test('malformed, unknown-field and unreadable requests are 400 problems that store nothing', async ({
  request,
  ledger,
}) => {
  // SPEC workspaces: W67, W68
  // GIVEN one workflow
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);

  // WHEN the client sends broken JSON, a text/plain body, a valid body with an extra color property
  const broken = await request.post(WORKSPACES, {
    headers: { 'Content-Type': 'application/json' },
    data: '{"name":',
  });
  const plain = await request.post(WORKSPACES, {
    headers: { 'Content-Type': 'text/plain' },
    data: 'name=Payments team',
  });
  const extra = await ledger.postWorkspace({
    name: ledger.name('Payments team'),
    description: 'Payments toggles',
    defaultWorkflowId: workflow.id,
    color: 'blue',
  });

  // THEN each is a 400 problem with its instance set to the request path
  await expectProblem(broken, 400, WORKSPACES);
  await expectProblem(plain, 400, WORKSPACES);
  const extraBody = await expectProblem(extra, 400, WORKSPACES);
  expect(extraBody.errors).toEqual([fieldError('color', 'UNKNOWN_PROPERTY')]);

  // AND GET of a path that is not a UUID is a 400 naming the workspace identifier
  const path = `${WORKSPACES}/not-a-uuid`;
  const pathBody = await expectProblem(await request.get(path), 400, path);
  expect(pathBody.errors).toEqual([fieldError('workspaceId', 'INVALID_UUID', /workspace identifier/)]);
  expect(pathBody.errors[0].message).not.toMatch(/environment|workflow/);

  // AND nothing from this journey was stored
  expect((await listWorkspaces(request)).filter((w) => w.name.startsWith(ledger.prefix))).toEqual([]);
});

test('an oversized request body is a 4xx problem and stores nothing', async ({ request, ledger }) => {
  // SPEC workspaces: W36
  // GIVEN one workflow, and a create body larger than 256 KB
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const body = JSON.stringify({
    name: ledger.name('oversized'),
    description: 'Payments toggles',
    defaultWorkflowId: workflow.id,
    padding: 'x'.repeat(300_000),
  });
  expect(new TextEncoder().encode(body).length).toBeGreaterThan(256 * 1024);

  // WHEN the client posts it
  const response = await request.post(WORKSPACES, {
    headers: { 'Content-Type': 'application/json' },
    data: body,
  });

  // THEN the status is 4xx, never 5xx, with a problem body whose status matches
  const status = response.status();
  expect(status).toBeGreaterThanOrEqual(400);
  expect(status).toBeLessThan(500);
  expect(response.headers()['content-type']).toContain('application/problem+json');
  expect((await response.json()).status).toBe(status);

  // AND nothing from this journey was stored
  expect((await listWorkspaces(request)).filter((w) => w.name.startsWith(ledger.prefix))).toEqual([]);
});

test('the workspace API serves a client that sends the admin token', async ({ request, ledger }) => {
  // SPEC workspaces: W69, W70 (now the 401 rule of api-authentication.spec.ts)
  // GIVEN one workflow, and a client that sends the admin token (the request fixture sends it)
  const { dev, stage } = await twoEnvironments(ledger);
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);

  // WHEN the client lists workspaces and creates one
  const list = await request.get(WORKSPACES);
  const created = await ledger.postWorkspace({
    name: ledger.name('Payments team'),
    description: 'Payments toggles',
    defaultWorkflowId: workflow.id,
  });

  // THEN the list is 200 with application/json, and the create is 201
  expect(list.status()).toBe(200);
  expect(list.headers()['content-type']).toContain('application/json');
  expect(created.status()).toBe(201);
});
