import {
  ENVIRONMENTS,
  PROBLEM_TYPE_BASE,
  WORKFLOWS,
  WORKSPACES,
  expect,
  expectProblem,
  test,
  type Workspace,
} from './support/featurix';

// Workflow deletion against the workspaces that use the workflow as their default (specs/workflows/spec.md, MODIFIED
// "Delete a workflow", and specs/workspaces/spec.md, "Workflow renames"). Every journey creates its own rows.

/** Names in the order the API lists them: ascending, ignoring letter case. */
function sortedIgnoringCase(names: string[]): string[] {
  return [...names].sort((a, b) => {
    const left = a.toLowerCase();
    const right = b.toLowerCase();
    return left < right ? -1 : left > right ? 1 : 0;
  });
}

test('a workflow used as a workspace default cannot be deleted, and the 409 names those workspaces', async ({
  request,
  ledger,
}) => {
  // SPEC workflows: S13
  // GIVEN Release path used as the default of Payments team and Search team, and Hotfix path used by Unrelated team
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const release = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const hotfix = await ledger.createWorkflow(ledger.name('Hotfix path'), [stage.id, dev.id]);
  const payments = await ledger.createWorkspace(ledger.name('Payments team'), release.id);
  const search = await ledger.createWorkspace(ledger.name('Search team'), release.id, 'Search toggles');
  const unrelated = await ledger.createWorkspace(ledger.name('Unrelated team'), hotfix.id);
  const releasePath = `${WORKFLOWS}/${release.id}`;
  const releaseBefore = await (await request.get(releasePath)).json();

  // WHEN the client deletes Release path
  const response = await request.delete(releasePath);

  // THEN the response is a 409 problem whose detail names exactly the two workspaces that use it, in name order
  const body = await expectProblem(response, 409, releasePath);
  const expected = sortedIgnoringCase([payments.name, search.name]);
  expect(body).toMatchObject({
    title: 'Workflow in use',
    type: `${PROBLEM_TYPE_BASE}workflow-in-use`,
    detail: `The workflow is the default workflow of these workspaces: ${expected.join(', ')}.`,
  });

  // AND Release path and the three workspaces are unchanged
  const after = await request.get(releasePath);
  expect(after.status()).toBe(200);
  expect(after.headers()['etag']).toBe('"1"');
  expect(await after.json()).toEqual(releaseBefore);
  for (const workspace of [payments, search, unrelated]) {
    const read = await request.get(`${WORKSPACES}/${workspace.id}`);
    expect(read.status()).toBe(200);
    expect((await read.json()) as Workspace).toEqual(workspace);
  }
});

test('a stale If-Match cannot delete a workflow in use', async ({ request, ledger }) => {
  // SPEC workflows: S14
  // GIVEN Release path advanced to ETag "2", and used as the default of Payments team
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const release = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  await ledger.createWorkspace(ledger.name('Payments team'), release.id);
  const releasePath = `${WORKFLOWS}/${release.id}`;
  const advanced = await request.put(releasePath, {
    headers: { 'If-Match': '"1"' },
    data: { name: release.name, description: 'Advanced', environmentIds: [dev.id, stage.id] },
  });
  expect(advanced.status()).toBe(200);
  expect(advanced.headers()['etag']).toBe('"2"');

  // WHEN the client deletes Release path with If-Match "1"
  const stale = await request.delete(releasePath, { headers: { 'If-Match': '"1"' } });

  // THEN the response is a 412 problem, and Release path still exists at ETag "2"
  await expectProblem(stale, 412, releasePath);
  const after = await request.get(releasePath);
  expect(after.status()).toBe(200);
  expect(after.headers()['etag']).toBe('"2"');
});

test('a workflow is deletable once no workspace uses it as its default, and its environments stay', async ({
  request,
  ledger,
}) => {
  // SPEC workflows: S16 (the update-to-another-default route)
  // GIVEN Release path used as the default of Payments team, and Hotfix path
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const release = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const hotfix = await ledger.createWorkflow(ledger.name('Hotfix path'), [dev.id, stage.id]);
  const workspace = await ledger.createWorkspace(ledger.name('Payments team'), release.id);
  const workspacePath = `${WORKSPACES}/${workspace.id}`;

  // WHEN the client moves Payments team to Hotfix path, and then deletes Release path
  const moved = await request.put(workspacePath, {
    headers: { 'If-Match': '"1"' },
    data: { name: workspace.name, description: 'Payments toggles', defaultWorkflowId: hotfix.id },
  });
  expect(moved.status()).toBe(200);
  expect(moved.headers()['etag']).toBe('"2"');
  const deleted = await request.delete(`${WORKFLOWS}/${release.id}`);

  // THEN the workflow delete is 204 with an empty body, and Release path is a 404 problem afterwards
  expect(deleted.status()).toBe(204);
  expect((await deleted.body()).length).toBe(0);
  await expectProblem(await request.get(`${WORKFLOWS}/${release.id}`), 404, `${WORKFLOWS}/${release.id}`);

  // AND the environments and the moved workspace are unchanged
  expect((await request.get(`${ENVIRONMENTS}/${dev.id}`)).status()).toBe(200);
  expect((await request.get(`${ENVIRONMENTS}/${stage.id}`)).status()).toBe(200);
  const read = (await (await request.get(workspacePath)).json()) as Workspace;
  expect(read.defaultWorkflow).toEqual({ id: hotfix.id, name: hotfix.name });
});
