import type { APIRequestContext } from '@playwright/test';
import {
  ENVIRONMENTS,
  PROBLEM_TYPE_BASE,
  WORKFLOWS,
  expect,
  expectProblem,
  test,
  type Environment,
  type Workflow,
} from './support/featurix';

// The seeded Standard Release workflow (specs/workflows/spec.md, "Standard Release" requirements). It is Global's default
// workflow, so the protection rules apply to it. Journeys that need the seeded state are gated on E2E_FRESH_DB=1 and
// are read-only; the others only read the seeded row or make a refused request.

const STANDARD_RELEASE = 'Standard Release';
const SEEDED_STEP_NAMES = ['Dev', 'Test', 'Stage', 'Production'];

async function listWorkflows(request: APIRequestContext): Promise<Workflow[]> {
  const response = await request.get(WORKFLOWS);
  expect(response.status()).toBe(200);
  return (await response.json()) as Workflow[];
}

async function findStandardRelease(request: APIRequestContext): Promise<Workflow> {
  const matches = (await listWorkflows(request)).filter((workflow) => workflow.name === STANDARD_RELEASE);
  expect(matches).toHaveLength(1);
  return matches[0];
}

// Read-only. Runs first, and only against a freshly migrated database.
test.describe('fresh system', () => {
  test.skip(process.env.E2E_FRESH_DB !== '1', 'set E2E_FRESH_DB=1 for a freshly migrated database');

  test('a fresh system has Standard Release with four ordered steps and ETag "1"', async ({ request }) => {
    // GIVEN a freshly migrated deployment
    // WHEN a client with the admin token lists workflows and retrieves Standard Release
    const listed = await listWorkflows(request);
    const standardRelease = await findStandardRelease(request);
    const read = await request.get(`${WORKFLOWS}/${standardRelease.id}`);

    // THEN the list holds only Standard Release, its steps are Dev, Test, Stage, Production in that order, and its
    // ETag is "1"
    // SPEC workflows: S01 (and S08)
    expect(listed.map((workflow) => workflow.name)).toEqual([STANDARD_RELEASE]);
    expect(standardRelease.steps.map((step) => step.name)).toEqual(SEEDED_STEP_NAMES);
    expect(read.status()).toBe(200);
    expect(read.headers()['etag']).toBe('"1"');
  });

  test('Standard Release steps reference the seeded environments by identifier', async ({ request }) => {
    // GIVEN a freshly migrated deployment
    // WHEN the client retrieves Standard Release and lists environments
    const standardRelease = await findStandardRelease(request);
    const response = await request.get(ENVIRONMENTS);
    expect(response.status()).toBe(200);
    const environments = (await response.json()) as Environment[];

    // THEN each step's environmentId is the id of the environment with the same name
    // SPEC workflows: S02
    const idByName = new Map<string, string>(
      environments.map((environment) => [environment.name, environment.id] as const),
    );
    for (const step of standardRelease.steps) {
      expect(idByName.get(step.name), step.name).toBe(step.environmentId);
    }
  });

  test('the seeded environments are in use by Standard Release', async ({ request }) => {
    // GIVEN a freshly migrated deployment, in which the seeded environment Dev is used by Standard Release
    const environments = (await (await request.get(ENVIRONMENTS)).json()) as Environment[];
    const dev = environments.find((environment) => environment.name === 'Dev');
    expect(dev).toBeDefined();
    const path = `${ENVIRONMENTS}/${dev!.id}`;

    // WHEN the client deletes Dev
    const response = await request.delete(path);

    // THEN the response is a 409 whose detail names Standard Release, and Dev still exists
    // SPEC workflows: S05
    const body = await expectProblem(response, 409, path);
    expect(body.detail).toContain(STANDARD_RELEASE);
    expect((await request.get(path)).status()).toBe(200);
  });
});

test('a workflow named STANDARD RELEASE in another letter case is a conflict', async ({ request, ledger }) => {
  // SPEC workflows: S03
  // GIVEN two environments, and the Standard Release workflow as it stands
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const before = await findStandardRelease(request);

  // WHEN the client creates a workflow named STANDARD RELEASE
  const response = await ledger.postWorkflow({
    name: 'STANDARD RELEASE',
    description: 'Conflicting name',
    environmentIds: [dev.id, stage.id],
  });

  // THEN the response is a 409 problem, and Standard Release is unchanged
  await expectProblem(response, 409, WORKFLOWS);
  const workflows = await listWorkflows(request);
  expect(workflows.filter((workflow) => workflow.name.toLowerCase() === STANDARD_RELEASE.toLowerCase())).toEqual([
    before,
  ]);
});

test('Standard Release cannot be deleted while Global uses it', async ({ request }) => {
  // SPEC workflows: S04
  // GIVEN Standard Release, which is the default workflow of Global
  const standardRelease = await findStandardRelease(request);
  const path = `${WORKFLOWS}/${standardRelease.id}`;

  // WHEN the client deletes it
  const response = await request.delete(path);

  // THEN the response is a 409 workflow-in-use problem whose detail contains Global
  const body = await expectProblem(response, 409, path);
  expect(body).toMatchObject({
    title: 'Workflow in use',
    type: `${PROBLEM_TYPE_BASE}workflow-in-use`,
  });
  expect(body.detail).toContain('Global');

  // AND Standard Release still exists
  expect((await request.get(path)).status()).toBe(200);
});

test('deleting a client workflow leaves Standard Release listed, in name order', async ({ request, ledger }) => {
  // SPEC workflows: S07, S09
  // GIVEN a client workflow over two environments
  const dev = await ledger.createEnvironment('dev');
  const stage = await ledger.createEnvironment('stage');
  const interim = await ledger.createWorkflow(ledger.name('Interim path'), [dev.id, stage.id]);

  // WHEN the client deletes that workflow and then lists workflows
  const deleted = await request.delete(`${WORKFLOWS}/${interim.id}`);
  expect(deleted.status()).toBe(204);
  const listed = await listWorkflows(request);

  // THEN Standard Release is listed exactly once, the client workflow is gone, and the list is in name order ignoring case
  const names = listed.map((workflow) => workflow.name.toLowerCase());
  expect(names).toEqual([...names].sort());
  expect(listed.filter((workflow) => workflow.name === STANDARD_RELEASE)).toHaveLength(1);
  expect(listed.filter((workflow) => workflow.id === interim.id)).toEqual([]);
});
