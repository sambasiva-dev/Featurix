import { randomUUID } from 'node:crypto';
import { expect, type APIRequestContext, type APIResponse, type TestInfo } from '@playwright/test';
import { test as base } from './fixtures';
import {
  ENVIRONMENTS,
  WORKFLOWS,
  WORKSPACES,
  type Environment,
  type Workflow,
  type Workspace,
} from './featurix';

// Feature-flag capability (specs/feature-flags/spec.md). The shared Ledger in featurix.ts cannot tear down flag-owning
// workspaces: the Feature Flag API has no delete (DELETE answers 405), so a workspace that owns or shares a flag answers
// 409 "Workspace in use" to every delete. FlagLedger therefore records what it cannot remove, instead of failing on it,
// and reports each kept row as a Playwright annotation (type "e2e-residue"). See e2e-test.md, section 2.

export const FEATURES = '/api/v1/features';

/** The seeded Dev environment, where the legacy flag journeys place their flags. */
export const DEV_ENVIRONMENT_ID = '01a2afa5-ac00-7000-9573-f3341b7b3b4e';

/** The eleven properties of a feature flag body, sorted as Object.keys(...).sort() returns them. */
export const FLAG_KEYS = [
  'createdAt',
  'description',
  'environment',
  'id',
  'name',
  'sharedWorkspaces',
  'status',
  'type',
  'updatedAt',
  'value',
  'workspaceId',
];

export type FeatureFlag = {
  id: string;
  name: string;
  description: string;
  workspaceId: string;
  sharedWorkspaces: string[];
  type: string;
  value: unknown;
  status: boolean;
  createdAt: string;
  updatedAt: string;
};

/**
 * A valid create body: a BOOLEAN flag with a description. A journey overrides the fields its scenario turns on. Passing
 * `undefined` for a field removes it from the JSON, which is how the "missing" cases are sent.
 */
export function flagBody(fields: Record<string, unknown>): Record<string, unknown> {
  return { description: 'Payments API toggle', environmentId: DEV_ENVIRONMENT_ID, type: 'BOOLEAN', value: { enabled: true }, ...fields };
}

/** Lists flags, with the `workspaceName` filter when one is given and without it otherwise (the Global default). */
export async function listFlags(request: APIRequestContext, workspaceName?: string): Promise<FeatureFlag[]> {
  const response = await request.get(FEATURES, workspaceName === undefined ? undefined : { params: { workspaceName } });
  expect(response.status()).toBe(200);
  return (await response.json()) as FeatureFlag[];
}

/** The seeded Global workspace, read through the list so its identifier is not hardcoded, with its current ETag. */
export async function readGlobal(request: APIRequestContext): Promise<{ body: Workspace; etag: string }> {
  const listed = (await (await request.get(WORKSPACES)).json()) as Workspace[];
  const found = listed.filter((workspace) => workspace.name === 'Global');
  expect(found).toHaveLength(1);
  const response = await request.get(`${WORKSPACES}/${found[0].id}`);
  expect(response.status()).toBe(200);
  return { body: (await response.json()) as Workspace, etag: response.headers()['etag'] };
}

/** The path of a created flag, from its Location header (relative to BASE_URL). */
export function flagPath(created: APIResponse): string {
  const location = created.headers()['location'];
  expect(location).toMatch(new RegExp(`^${FEATURES}/[0-9a-f-]{36}$`));
  return location;
}

/** Removes a row if the API allows it; a 409 for an in-use row is kept and returned as residue. */
async function removeOrKeep(request: APIRequestContext, path: string, inUseTitle: string): Promise<string | undefined> {
  const response = await request.delete(path);
  if (response.status() === 204 || response.status() === 404) {
    return undefined;
  }
  expect(response.status(), `teardown of ${path}`).toBe(409);
  const body = await response.json();
  expect(body.title).toBe(inUseTitle);
  return `${path} kept (${body.detail})`;
}

/**
 * Creates the rows one feature-flag journey needs and remembers every one the server accepted. Names carry a per-journey
 * prefix. Teardown removes workspaces, then workflows, then environments, and keeps any the server refuses as in use.
 * Feature flags are never removed, because the API offers no delete; each one is reported as residue.
 */
export class FlagLedger {
  private readonly environmentIds: string[] = [];
  private readonly workflowIds: string[] = [];
  private readonly workspaceIds: string[] = [];
  private readonly flags: Array<{ path: string; name: string }> = [];
  readonly prefix: string;

  constructor(
    readonly request: APIRequestContext,
    run: string,
  ) {
    this.prefix = `e2e-${run}-`;
  }

  /** A name unique to this journey. */
  name(label: string): string {
    return `${this.prefix}${label}`;
  }

  async environment(label: string): Promise<Environment> {
    const response = await this.request.post(ENVIRONMENTS, {
      data: { name: this.name(label), description: 'e2e environment' },
    });
    expect(response.status()).toBe(201);
    const body = (await response.json()) as Environment;
    this.environmentIds.push(body.id);
    return body;
  }

  /** Two environments and a workflow over them, named Release path. Call once per journey. */
  async defaultWorkflow(): Promise<Workflow> {
    const dev = await this.environment('dev');
    const stage = await this.environment('stage');
    const response = await this.request.post(WORKFLOWS, {
      data: { name: this.name('Release path'), description: 'e2e workflow', environmentIds: [dev.id, stage.id] },
    });
    expect(response.status()).toBe(201);
    const body = (await response.json()) as Workflow;
    this.workflowIds.push(body.id);
    return body;
  }

  async workspace(label: string, defaultWorkflowId: string): Promise<Workspace> {
    const response = await this.request.post(WORKSPACES, {
      data: { name: this.name(label), description: 'e2e feature flag workspace', defaultWorkflowId },
    });
    expect(response.status()).toBe(201);
    const body = (await response.json()) as Workspace;
    this.workspaceIds.push(body.id);
    return body;
  }

  /** Posts a flag as given. A created flag is recorded as residue, because it cannot be removed. */
  async postFlag(data: Record<string, unknown>): Promise<APIResponse> {
    const response = await this.request.post(FEATURES, { data });
    if (response.status() === 201) {
      this.flags.push({ path: flagPath(response), name: String(data.name).toUpperCase() });
    }
    return response;
  }

  async cleanUp(testInfo: TestInfo) {
    const residue: string[] = [];
    for (const id of this.workspaceIds) {
      const kept = await removeOrKeep(this.request, `${WORKSPACES}/${id}`, 'Workspace in use');
      if (kept) residue.push(kept);
    }
    for (const id of this.workflowIds) {
      const kept = await removeOrKeep(this.request, `${WORKFLOWS}/${id}`, 'Workflow in use');
      if (kept) residue.push(kept);
    }
    for (const id of this.environmentIds) {
      const kept = await removeOrKeep(this.request, `${ENVIRONMENTS}/${id}`, 'Environment in use');
      if (kept) residue.push(kept);
    }
    for (const flag of this.flags) {
      residue.push(`feature flag ${flag.name} remains at ${flag.path} (the API has no delete)`);
    }
    if (residue.length > 0) {
      testInfo.annotations.push({ type: 'e2e-residue', description: residue.join('; ') });
    }
  }
}

/** Each journey gets its own FlagLedger; the random run id keeps its names unique. */
export const test = base.extend<{ flags: FlagLedger }>({
  flags: async ({ request }, use, testInfo) => {
    const flags = new FlagLedger(request, randomUUID().slice(0, 8));
    await use(flags);
    await flags.cleanUp(testInfo);
  },
});

export { expect };
