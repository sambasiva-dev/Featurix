import { randomUUID } from 'node:crypto';
import { expect, type APIRequestContext, type APIResponse } from '@playwright/test';
import { test as base } from './fixtures';

export const ENVIRONMENTS = '/api/v1/environments';
export const WORKFLOWS = '/api/v1/workflows';
export const WORKSPACES = '/api/v1/workspaces';
export const PROBLEM_TYPE_BASE = 'https://featurix.io/problems/';
export const ISO_UTC = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/;
export const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

export type Environment = {
  id: string;
  name: string;
  description: string | null;
  createdAt: string;
  updatedAt: string;
};

export type Step = { environmentId: string; name: string };

export type Workflow = {
  id: string;
  name: string;
  description: string;
  steps: Step[];
  createdAt: string;
  updatedAt: string;
};

export type DefaultWorkflow = { id: string; name: string };

export type Workspace = {
  id: string;
  name: string;
  description: string;
  defaultWorkflow: DefaultWorkflow;
  createdAt: string;
  updatedAt: string;
};

/**
 * Creates the environments, workflows and workspaces one journey needs and remembers every one the server accepted.
 * Names carry a per-journey prefix, so repeated runs never collide. Teardown deletes workspaces first, then workflows
 * (their steps go with them), then environments. A 404 during teardown means the journey already removed the row.
 * The seeded Global workspace and Standard Release workflow are never created here, so they are never torn down.
 */
export class Ledger {
  private readonly environmentIds: string[] = [];
  private readonly workflowIds: string[] = [];
  private readonly workspaceIds: string[] = [];
  readonly prefix: string;

  constructor(
    readonly request: APIRequestContext,
    run: string,
  ) {
    this.prefix = `e2e-${run}-`;
  }

  /** A name unique to this journey. Workflow names stay within 35 characters for labels up to 22 characters. */
  name(label: string): string {
    return `${this.prefix}${label}`;
  }

  async createEnvironment(label: string): Promise<Environment> {
    const response = await this.request.post(ENVIRONMENTS, {
      data: { name: this.name(label), description: 'e2e environment' },
    });
    expect(response.status()).toBe(201);
    const body = (await response.json()) as Environment;
    this.environmentIds.push(body.id);
    return body;
  }

  /** Posts a workflow as given. A created workflow is tracked for teardown. */
  async postWorkflow(data: unknown): Promise<APIResponse> {
    const response = await this.request.post(WORKFLOWS, { data: data as object });
    if (response.status() === 201) {
      this.workflowIds.push((await response.json()).id);
    }
    return response;
  }

  /** Creates a workflow that must succeed. */
  async createWorkflow(name: string, environmentIds: string[], description = 'e2e workflow'): Promise<Workflow> {
    const response = await this.postWorkflow({ name, description, environmentIds });
    expect(response.status()).toBe(201);
    return (await response.json()) as Workflow;
  }

  /** Posts a workspace as given. A created workspace is tracked for teardown. */
  async postWorkspace(data: unknown): Promise<APIResponse> {
    const response = await this.request.post(WORKSPACES, { data: data as object });
    if (response.status() === 201) {
      this.workspaceIds.push((await response.json()).id);
    }
    return response;
  }

  /** Creates a workspace that must succeed. */
  async createWorkspace(name: string, defaultWorkflowId: string, description = 'e2e workspace'): Promise<Workspace> {
    const response = await this.postWorkspace({ name, description, defaultWorkflowId });
    expect(response.status()).toBe(201);
    return (await response.json()) as Workspace;
  }

  async cleanUp() {
    for (const id of this.workspaceIds) {
      await expectDeleted(this.request, `${WORKSPACES}/${id}`);
    }
    for (const id of this.workflowIds) {
      await expectDeleted(this.request, `${WORKFLOWS}/${id}`);
    }
    for (const id of this.environmentIds) {
      await expectDeleted(this.request, `${ENVIRONMENTS}/${id}`);
    }
  }
}

async function expectDeleted(request: APIRequestContext, path: string) {
  const response = await request.delete(path);
  expect([204, 404]).toContain(response.status());
}

/** Asserts an RFC 7807 problem: status, content type, instance, non-blank title and detail, and no internals. */
export async function expectProblem(response: APIResponse, status: number, instance: string) {
  expect(response.status()).toBe(status);
  expect(response.headers()['content-type']).toContain('application/problem+json');
  const body = await response.json();
  expect(body).toMatchObject({ status, instance });
  expect(body.title).toMatch(/\S/);
  expect(body.detail).toMatch(/\S/);
  expect(body).not.toHaveProperty('trace');
  expect(body).not.toHaveProperty('stackTrace');
  expect(JSON.stringify(body)).not.toMatch(/Exception|io\.featurix|org\.springframework/);
  return body;
}

/** One entry of a problem's `errors` array. */
export function fieldError(field: string, code: string, message: RegExp = /\S/) {
  return expect.objectContaining({ field, code, message: expect.stringMatching(message) });
}

/** Each journey gets its own ledger; the random run id keeps its names unique. */
export const test = base.extend<{ ledger: Ledger }>({
  ledger: async ({ request }, use) => {
    const ledger = new Ledger(request, randomUUID().slice(0, 8));
    await use(ledger);
    await ledger.cleanUp();
  },
});

export { expect };
