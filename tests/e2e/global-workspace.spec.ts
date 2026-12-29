import { randomUUID } from 'node:crypto';
import type { APIRequestContext } from '@playwright/test';
import { UUID, WORKSPACES, expect, expectProblem, fieldError, test, type Workspace } from './support/featurix';

// The seeded Global workspace (specs/workspaces/spec.md, "Global workspace" requirements). Only one journey changes
// the seeded row, the description and default workflow, and it restores both in `finally`. Every other journey here is
// refused and leaves Global as it found it. The fresh-seed journeys run first, before anything changes Global.

const WORKSPACE_KEYS = ['createdAt', 'defaultWorkflow', 'description', 'id', 'name', 'updatedAt'];
const GLOBAL = 'Global';

/** Reads Global through the list (its identifier is not hardcoded) and then by identifier, returning its tag. */
async function readGlobal(request: APIRequestContext): Promise<{ body: Workspace; etag: string }> {
  const listed = (await (await request.get(WORKSPACES)).json()) as Workspace[];
  const found = listed.filter((workspace) => workspace.name === GLOBAL);
  expect(found).toHaveLength(1);
  const response = await request.get(`${WORKSPACES}/${found[0].id}`);
  expect(response.status()).toBe(200);
  return { body: (await response.json()) as Workspace, etag: response.headers()['etag'] };
}

async function listWorkspaces(request: APIRequestContext): Promise<Workspace[]> {
  const response = await request.get(WORKSPACES);
  expect(response.status()).toBe(200);
  return (await response.json()) as Workspace[];
}

// Read-only. Runs first, and only against a freshly migrated database.
test.describe('fresh system', () => {
  test.skip(process.env.E2E_FRESH_DB !== '1', 'set E2E_FRESH_DB=1 for a freshly migrated database');

  test('a fresh system lists only Global, which uses Standard Release', async ({ request }) => {
    // GIVEN a freshly migrated deployment
    // WHEN a client with the admin token lists workspaces
    const response = await request.get(WORKSPACES);

    // THEN exactly one workspace is returned, Global, whose default workflow is Standard Release
    // SPEC workspaces: W26, W38
    expect(response.status()).toBe(200);
    expect(response.headers()['content-type']).toContain('application/json');
    const listed = (await response.json()) as Workspace[];
    expect(listed).toHaveLength(1);
    expect(listed[0]).toMatchObject({ name: GLOBAL, defaultWorkflow: { name: 'Standard Release' } });
    expect(Object.keys(listed[0]).sort()).toEqual(WORKSPACE_KEYS);
  });

  test('Global on a fresh system has ETag "1", a stable identifier and a non-blank description', async ({
    request,
  }) => {
    // GIVEN a freshly migrated deployment
    // WHEN the client retrieves Global twice
    const first = await readGlobal(request);
    const second = await readGlobal(request);

    // THEN both reads return ETag "1", the same identifier, and a non-blank description of at most 255 characters
    // SPEC workspaces: W27
    expect(first.etag).toBe('"1"');
    expect(second.etag).toBe('"1"');
    expect(first.body.id).toMatch(UUID);
    expect(second.body.id).toBe(first.body.id);
    expect(first.body.description).toMatch(/\S/);
    expect(first.body.description.length).toBeLessThanOrEqual(255);
  });
});

test('Global cannot be created under any letter case', async ({ request, ledger }) => {
  // SPEC workspaces: W28, W29, W45, W46
  // GIVEN one workflow and the workspace list as it stands
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const before = await listWorkspaces(request);

  // WHEN the client creates workspaces named Global, GLOBAL and global, each on a valid workflow
  for (const name of ['Global', 'GLOBAL', 'global']) {
    const response = await ledger.postWorkspace({
      name,
      description: 'Shared by everyone',
      defaultWorkflowId: workflow.id,
    });

    // THEN each is a 409 problem whose detail states that the name is reserved
    const body = await expectProblem(response, 409, WORKSPACES);
    expect(body.detail, name).toBe('The name Global is reserved.');
  }

  // WHEN the client creates Global on a workflow that does not exist
  const unknownWorkflow = await ledger.postWorkspace({
    name: GLOBAL,
    description: 'Shared by everyone',
    defaultWorkflowId: randomUUID(),
  });

  // THEN the unknown workflow is reported first, as a 400 on defaultWorkflowId, not the reserved name
  const unknownBody = await expectProblem(unknownWorkflow, 400, WORKSPACES);
  expect(unknownBody.errors).toEqual([fieldError('defaultWorkflowId', 'UNKNOWN_WORKFLOW')]);

  // AND the list is unchanged, so only the one Global exists
  expect(await listWorkspaces(request)).toEqual(before);
});

test("Global's name is locked, and no other workspace can take it", async ({ request, ledger }) => {
  // SPEC workspaces: W30, W31, W32, W50, W51
  // GIVEN Global, one workflow, and a workspace named Payments team
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const payments = await ledger.createWorkspace(ledger.name('Payments team'), workflow.id);
  const before = await readGlobal(request);
  const globalPath = `${WORKSPACES}/${before.body.id}`;
  const paymentsPath = `${WORKSPACES}/${payments.id}`;
  const globalData = (name: string, defaultWorkflowId = before.body.defaultWorkflow.id) => ({
    name,
    description: before.body.description,
    defaultWorkflowId,
  });

  // WHEN the client renames Global to Everyone team, and changes only its letter case to GLOBAL
  for (const name of ['Everyone team', 'GLOBAL']) {
    const response = await request.put(globalPath, {
      headers: { 'If-Match': before.etag },
      data: globalData(name),
    });

    // THEN each is a 409 problem whose detail states that the name cannot be changed
    const body = await expectProblem(response, 409, globalPath);
    expect(body.detail, name).toBe('The name of the Global workspace cannot be changed.');
  }

  // WHEN the client renames Payments team to global
  const reserved = await request.put(paymentsPath, {
    headers: { 'If-Match': '"1"' },
    data: { name: 'global', description: 'Payments toggles', defaultWorkflowId: workflow.id },
  });

  // THEN the response is a 409 problem that states the name is reserved
  const reservedBody = await expectProblem(reserved, 409, paymentsPath);
  expect(reservedBody.detail).toBe('The name Global is reserved.');

  // WHEN the client renames Global to the name Payments team already uses
  const taken = await request.put(globalPath, {
    headers: { 'If-Match': before.etag },
    data: globalData(payments.name),
  });

  // THEN the locked-name refusal is reported, not the duplicate-name conflict
  const takenBody = await expectProblem(taken, 409, globalPath);
  expect(takenBody.detail).toBe('The name of the Global workspace cannot be changed.');

  // WHEN the client updates Global with a locked name and an unknown default workflow
  const badWorkflow = await request.put(globalPath, {
    headers: { 'If-Match': before.etag },
    data: globalData('Everyone team', randomUUID()),
  });

  // THEN the unknown workflow is reported first, as a 400 on defaultWorkflowId
  const badWorkflowBody = await expectProblem(badWorkflow, 400, globalPath);
  expect(badWorkflowBody.errors).toEqual([fieldError('defaultWorkflowId', 'UNKNOWN_WORKFLOW')]);

  // AND Global and Payments team are unchanged, with their ETags
  const after = await readGlobal(request);
  expect(after.body).toEqual(before.body);
  expect(after.etag).toBe(before.etag);
  const paymentsAfter = await request.get(paymentsPath);
  expect(paymentsAfter.headers()['etag']).toBe('"1"');
  expect(await paymentsAfter.json()).toEqual(payments);
});

test('Global cannot be deleted, with or without a tag that does not match its version', async ({ request }) => {
  // SPEC workspaces: W34, W35
  // GIVEN Global and its current ETag
  const before = await readGlobal(request);
  const path = `${WORKSPACES}/${before.body.id}`;
  const version = Number(before.etag.replace(/"/g, ''));

  // WHEN the client deletes Global without a tag
  const deleted = await request.delete(path);

  // THEN the response is a 409 problem that states Global cannot be deleted
  const body = await expectProblem(deleted, 409, path);
  expect(body.detail).toBe('The Global workspace cannot be deleted.');

  // WHEN the client deletes Global with a tag that does not match its current version
  // (a tag one above the current version: on a fresh system no older version exists to send)
  const mismatched = await request.delete(path, { headers: { 'If-Match': `"${version + 1}"` } });

  // THEN the response is a 412 problem, and Global still exists unchanged
  await expectProblem(mismatched, 412, path);
  const after = await readGlobal(request);
  expect(after.body).toEqual(before.body);
  expect(after.etag).toBe(before.etag);
});

test('Global keeps its name while its description and default workflow change', async ({ request, ledger }) => {
  // SPEC workspaces: W33
  // This is the only journey that changes the seeded Global row. It changes the description and default workflow
  // only, and restores both in `finally`, so the seed is left as it was found. It must stay the last journey here.
  // GIVEN Global, and a second workflow named Hotfix path over two environments
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const hotfix = await ledger.createWorkflow(ledger.name('Hotfix path'), [dev.id, stage.id]);
  const original = await readGlobal(request);
  const path = `${WORKSPACES}/${original.body.id}`;
  const version = Number(original.etag.replace(/"/g, ''));

  try {
    // WHEN the client updates Global with its name, a new description and the Hotfix path workflow, using its ETag
    const updated = await request.put(path, {
      headers: { 'If-Match': original.etag },
      data: { name: GLOBAL, description: 'Shared by everyone', defaultWorkflowId: hotfix.id },
    });

    // THEN the response is 200 with the same identifier, Global's name, the new description and workflow, and the
    // next ETag
    expect(updated.status()).toBe(200);
    expect(updated.headers()['etag']).toBe(`"${version + 1}"`);
    expect(await updated.json()).toMatchObject({
      id: original.body.id,
      name: GLOBAL,
      description: 'Shared by everyone',
      defaultWorkflow: { id: hotfix.id, name: hotfix.name },
    });
  } finally {
    // RESTORE the seeded description and default workflow, using the current ETag
    const current = await readGlobal(request);
    const restored = await request.put(path, {
      headers: { 'If-Match': current.etag },
      data: {
        name: GLOBAL,
        description: original.body.description,
        defaultWorkflowId: original.body.defaultWorkflow.id,
      },
    });
    expect(restored.status()).toBe(200);
    expect(await restored.json()).toMatchObject({
      name: GLOBAL,
      description: original.body.description,
      defaultWorkflow: original.body.defaultWorkflow,
    });
    expect(Object.keys((await readGlobal(request)).body).sort()).toEqual(WORKSPACE_KEYS);
  }
});
