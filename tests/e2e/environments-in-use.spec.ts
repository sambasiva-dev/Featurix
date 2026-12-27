import { ENVIRONMENTS, PROBLEM_TYPE_BASE, WORKFLOWS, expect, expectProblem, test, type Workflow } from './support/featurix';

// Environment deletion against the workflows that use the environment (environments capability, ADDED requirement
// "An environment used by a workflow is not deleted" and the MODIFIED "Delete an environment").

test('an environment used by workflows cannot be deleted, and the 409 names those workflows', async ({
  request,
  ledger,
}) => {
  // GIVEN the stage environment, used by two workflows, and an unrelated workflow that does not use it
  const stage = await ledger.createEnvironment('stage');
  const dev = await ledger.createEnvironment('dev');
  const other = await ledger.createEnvironment('other');
  const release = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const hotfix = await ledger.createWorkflow(ledger.name('Hotfix path'), [stage.id, dev.id]);
  await ledger.createWorkflow(ledger.name('Unrelated path'), [dev.id, other.id]);
  const stagePath = `${ENVIRONMENTS}/${stage.id}`;
  const stageBefore = await (await request.get(stagePath)).json();

  // WHEN the client deletes stage without If-Match, and again with its current version
  const refused = await request.delete(stagePath);
  const refusedWithTag = await request.delete(stagePath, { headers: { 'If-Match': '"1"' } });

  // THEN each is a 409 problem with the in-use title and type, whose detail lists exactly those two workflows in
  // name order, and not the unrelated one
  for (const response of [refused, refusedWithTag]) {
    await expectProblem(response, 409, stagePath);
    const body = await response.json();
    expect(body).toMatchObject({
      title: 'Environment in use',
      type: `${PROBLEM_TYPE_BASE}environment-in-use`,
      detail: `The environment is used by these workflows: ${hotfix.name}, ${release.name}.`,
    });
  }

  // AND the environment and both workflows are unchanged, and the environment still exists
  const stageAfter = await request.get(stagePath);
  expect(stageAfter.status()).toBe(200);
  expect(stageAfter.headers()['etag']).toBe('"1"');
  expect(await stageAfter.json()).toEqual(stageBefore);
  for (const workflow of [release, hotfix]) {
    const read = await request.get(`${WORKFLOWS}/${workflow.id}`);
    expect(read.status()).toBe(200);
    expect(read.headers()['etag']).toBe('"1"');
    expect(await read.json()).toEqual(workflow);
  }
});

test('a stale If-Match cannot delete an environment in use', async ({ request, ledger }) => {
  // GIVEN an environment advanced to ETag "2" that a workflow uses
  const stage = await ledger.createEnvironment('stage');
  const dev = await ledger.createEnvironment('dev');
  const workflow = await ledger.createWorkflow(ledger.name('Release path'), [dev.id, stage.id]);
  const stagePath = `${ENVIRONMENTS}/${stage.id}`;
  const advanced = await request.put(stagePath, {
    headers: { 'If-Match': '"1"' },
    data: { name: stage.name, description: 'advanced' },
  });
  expect(advanced.status()).toBe(200);
  expect(advanced.headers()['etag']).toBe('"2"');

  // WHEN the client deletes it with the old version
  const remove = await request.delete(stagePath, { headers: { 'If-Match': '"1"' } });

  // THEN the response is 412 and the environment still exists at ETag "2"
  await expectProblem(remove, 412, stagePath);
  const read = await request.get(stagePath);
  expect(read.status()).toBe(200);
  expect(read.headers()['etag']).toBe('"2"');

  // AND the workflow still uses it
  const steps = ((await (await request.get(`${WORKFLOWS}/${workflow.id}`)).json()) as Workflow).steps;
  expect(steps.map((step) => step.environmentId)).toEqual([dev.id, stage.id]);
});

test('an environment is deletable once no workflow uses it', async ({ request, ledger }) => {
  // GIVEN two environments that each lose their only workflow in a different way
  // row a: the workflow that uses the released environment is deleted
  const released = await ledger.createEnvironment('released');
  const partner = await ledger.createEnvironment('partner');
  const solo = await ledger.createWorkflow(ledger.name('Solo path'), [released.id, partner.id]);
  // row b: the workflow that uses the left environment is updated to leave it out
  const left = await ledger.createEnvironment('left');
  const kept = await ledger.createEnvironment('kept');
  const moved = await ledger.createWorkflow(ledger.name('Moved path'), [left.id, kept.id]);

  // WHEN row a's workflow is deleted and row b's workflow is updated to drop the left environment
  expect((await request.delete(`${WORKFLOWS}/${solo.id}`)).status()).toBe(204);
  const update = await request.put(`${WORKFLOWS}/${moved.id}`, {
    headers: { 'If-Match': '"1"' },
    data: { name: moved.name, description: 'e2e workflow', environmentIds: [kept.id, partner.id] },
  });
  expect(update.status()).toBe(200);

  // THEN each released environment deletes with 204 and then reads as 404
  for (const environment of [released, left]) {
    const path = `${ENVIRONMENTS}/${environment.id}`;
    const deleted = await request.delete(path);
    expect(deleted.status()).toBe(204);
    expect((await deleted.body()).length).toBe(0);
    await expectProblem(await request.get(path), 404, path);
  }
});
