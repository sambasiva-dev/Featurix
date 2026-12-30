import { PROBLEM_TYPE_BASE, WORKSPACES, expect, expectProblem } from './support/featurix';
import { flagBody, flagPath, test, type FeatureFlag } from './support/feature-flags';

// Workspace deletion against the feature flags that the workspace owns or has shared into it (specs/workspaces/spec.md,
// MODIFIED "Delete a workspace"). Every journey creates its own rows through the FlagLedger. Feature flags cannot be
// deleted, so a journey that leaves a flag behind leaves its workspace too; the teardown reports those as residue.

test('a workspace that owns a feature flag cannot be deleted, and the 409 names that flag', async ({ request, flags }) => {
  // SPEC workspaces: W5 (Delete a workspace that owns a feature flag)
  // GIVEN Payments team owning PAY-API
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const path = `${WORKSPACES}/${payments.id}`;
  const created = await flags.postFlag(flagBody({ name: 'PAY-API', workspaceId: payments.id }));
  expect(created.status()).toBe(201);
  const flagUrl = flagPath(created);
  const workspaceBefore = await (await request.get(path)).json();
  const flagBefore = await (await request.get(flagUrl)).json();

  // WHEN the client deletes Payments team
  const refused = await request.delete(path);

  // THEN the response is a 409 problem whose detail names PAY-API (Dev), and nothing changes
  const body = await expectProblem(refused, 409, path);
  expect(body).toMatchObject({
    type: `${PROBLEM_TYPE_BASE}workspace-in-use`,
    title: 'Workspace in use',
    detail: 'The workspace is in use by these feature flags: PAY-API (Dev).',
  });
  const workspaceAfter = await request.get(path);
  expect(workspaceAfter.status()).toBe(200);
  expect(await workspaceAfter.json()).toEqual(workspaceBefore);
  expect(await (await request.get(flagUrl)).json()).toEqual(flagBefore);
});

test('a workspace with a feature flag shared into it cannot be deleted, and the 409 names that flag', async ({
  request,
  flags,
}) => {
  // SPEC workspaces: W6 (Delete a workspace that has a feature flag shared with it)
  // GIVEN Payments team owning SHARED-TOGGLE (Dev), shared with Search team
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const search = await flags.workspace('Search team', workflow.id);
  const shared = await flags.postFlag(
    flagBody({ name: 'SHARED-TOGGLE', workspaceId: payments.id, sharedWorkspaces: [search.id] }),
  );
  expect(shared.status()).toBe(201);
  const searchPath = `${WORKSPACES}/${search.id}`;

  // WHEN the client deletes Search team
  const refused = await request.delete(searchPath);

  // THEN the response is a 409 problem whose detail names SHARED-TOGGLE (Dev), and Search team still exists
  const body = await expectProblem(refused, 409, searchPath);
  expect(body.detail).toBe('The workspace is in use by these feature flags: SHARED-TOGGLE (Dev).');
  expect((await request.get(searchPath)).status()).toBe(200);
});

test('the refusal names every blocking flag, owned and shared alike, in name order', async ({ request, flags }) => {
  // SPEC workspaces: W5, W6. A flag Search team owns and a flag shared into it both block its deletion.
  // GIVEN Search team owning OMEGA-TOGGLE and ALPHA-TOGGLE (Dev), and Payments team owning MID-TOGGLE shared with Search team
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const search = await flags.workspace('Search team', workflow.id);
  for (const data of [
    flagBody({ name: 'OMEGA-TOGGLE', workspaceId: search.id }),
    flagBody({ name: 'ALPHA-TOGGLE', workspaceId: search.id }),
    flagBody({ name: 'MID-TOGGLE', workspaceId: payments.id, sharedWorkspaces: [search.id] }),
  ]) {
    expect((await flags.postFlag(data)).status()).toBe(201);
  }
  const searchPath = `${WORKSPACES}/${search.id}`;

  // WHEN the client deletes Search team
  const refused = await request.delete(searchPath);

  // THEN the detail names all three flags, in name order, and Search team still exists
  const body = await expectProblem(refused, 409, searchPath);
  expect(body.detail).toBe(
    'The workspace is in use by these feature flags: ALPHA-TOGGLE (Dev), MID-TOGGLE (Dev), OMEGA-TOGGLE (Dev).',
  );
  expect((await request.get(searchPath)).status()).toBe(200);
});

test('a stale If-Match is reported before the in-use refusal', async ({ request, flags }) => {
  // SPEC workspaces: W7 (a stale tag is reported before the in-use refusal)
  // GIVEN Payments team owning PAY-API (Dev), with its ETag advanced to "2" by an update with If-Match "1"
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const created = await flags.postFlag(flagBody({ name: 'PAY-API', workspaceId: payments.id }));
  expect(created.status()).toBe(201);
  const path = `${WORKSPACES}/${payments.id}`;
  const advanced = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: { name: payments.name, description: 'Advanced', defaultWorkflowId: workflow.id },
  });
  expect(advanced.status()).toBe(200);
  expect(advanced.headers()['etag']).toBe('"2"');

  // WHEN the client deletes Payments team with the stale tag "1"
  const stale = await request.delete(path, { headers: { 'If-Match': '"1"' } });

  // THEN the response is a 412 problem, not the in-use refusal, and Payments team still exists
  await expectProblem(stale, 412, path);
  expect((await request.get(path)).status()).toBe(200);
});

test('removing the only share lets the workspace be deleted', async ({ request, flags }) => {
  // SPEC workspaces: the refusal follows current state. Its design test is FIT-WSDEL-06.
  // GIVEN SHARED-TOGGLE owned by Payments team and shared with Search team, so Search team cannot be deleted
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const search = await flags.workspace('Search team', workflow.id);
  const shared = await flags.postFlag(
    flagBody({ name: 'SHARED-TOGGLE', workspaceId: payments.id, sharedWorkspaces: [search.id] }),
  );
  expect(shared.status()).toBe(201);
  const flagUrl = flagPath(shared);
  const searchPath = `${WORKSPACES}/${search.id}`;
  expect((await request.delete(searchPath)).status()).toBe(409);

  // WHEN the client removes the share with If-Match "1", and then deletes Search team
  const unshared = await request.put(flagUrl, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({ name: 'SHARED-TOGGLE', workspaceId: payments.id, sharedWorkspaces: [] }),
  });
  expect(unshared.status()).toBe(200);
  expect(unshared.headers()['etag']).toBe('"2"');
  const deleted = await request.delete(searchPath);

  // THEN the delete is 204 with an empty body, and Search team is a 404 problem afterwards
  expect(deleted.status()).toBe(204);
  expect((await deleted.body()).length).toBe(0);
  await expectProblem(await request.get(searchPath), 404, searchPath);

  // AND the flag still exists, owned by Payments team and shared with no workspace
  const kept = (await (await request.get(flagUrl)).json()) as FeatureFlag;
  expect(kept.sharedWorkspaces).toEqual([]);
  expect(kept.workspaceId).toBe(payments.id);
});
