import { request as apiRequest, type APIRequestContext, type APIResponse } from '@playwright/test';
import { tokenFor, type ClientKey } from './auth';
import { expect, type Workspace, WORKSPACES } from './featurix';
import { FEATURES, flagBody, type FeatureFlag } from './feature-flags';
import { ROLES, seededEnvironments, test as rolesTest, type Role, type SeededEnvironments } from './roles';

export * from './roles';
export { FEATURES, flagBody };

// user-access-control (specs/users, api-authentication, feature-flags, environments, workflows).
// Identities: `request` is the bootstrap token (featurix-admin-client). The `as(client)` fixture returns a context that
// carries the token of a mock client WITH an `oid` claim (see auth.ts CLIENTS and docker/mock-oauth2-server/config.json).
// Each such identity is a registered user only while a journey registers it; every user and assignment a journey
// creates is deleted in teardown. Feature flags cannot be deleted (the API has no delete), so flags are reported as
// residue, as FlagLedger does. See e2e-test.md, section 2.

export const USERS = '/api/v1/users';
export const userPath = (id: string) => `${USERS}/${id}`;
export const assignmentPath = (userId: string, roleId: string, environmentId: string) =>
  `${USERS}/${userId}/assignments/${roleId}/environments/${environmentId}`;

/** The `oid` each user client carries. Equal to the values in docker/mock-oauth2-server/config.json. */
export const IDENTITIES = {
  userDev: 'e2e-user-dev',
  userDevUpper: 'E2E-USER-DEV',
  userManager: 'e2e-user-manager',
  userStoredAdmin: 'e2e-user-stored-admin',
  userUnregistered: 'e2e-user-unregistered',
} as const;

export const USER_KEYS = ['assignments', 'createdAt', 'effectiveGrants', 'id', 'identity', 'updatedAt'];

export type Ref = { id: string; name: string };
export type User = {
  id: string;
  identity: string;
  assignments: Array<{ role: Ref; environment: Ref }>;
  effectiveGrants: Array<{ responsibility: string; environment: Ref }>;
  createdAt: string;
  updatedAt: string;
};
export type ApiFlag = FeatureFlag & { environment: Ref };

export const FLAG_KEYS_WITH_ENVIRONMENT = [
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

/** The pairs `Responsibility@Environment` of a user's effective grants, sorted. */
export const effectiveKeys = (user: User): string[] =>
  user.effectiveGrants.map((grant) => `${grant.responsibility}@${grant.environment.name}`).sort();

/** 403 problem: status, problem+json, instance, no Bearer challenge. Nothing here names the caller. */
export async function expectForbidden(response: APIResponse, instance: string) {
  expect(response.status()).toBe(403);
  expect(response.headers()['content-type']).toContain('application/problem+json');
  expect(response.headers()['www-authenticate']).toBeUndefined();
  const body = await response.json();
  expect(body).toMatchObject({ status: 403, instance });
  expect(body.title).toMatch(/\S/);
  expect(body).not.toHaveProperty('stackTrace');
  expect(body).not.toHaveProperty('trace');
  expect(JSON.stringify(body)).not.toMatch(/Exception|io\.featurix|org\.springframework|e2e-user-/);
  return body;
}

export class Access {
  private readonly userIds: string[] = [];
  private readonly contexts: APIRequestContext[] = [];
  private readonly flags: string[] = [];
  private seeded?: SeededEnvironments;
  private roleIds?: Record<string, string>;

  constructor(
    readonly admin: APIRequestContext,
    private readonly baseURL: string | undefined,
  ) {}

  /** A request context carrying the token of the given mock client. Disposed in teardown. */
  async as(client: ClientKey): Promise<APIRequestContext> {
    const context = await apiRequest.newContext({
      baseURL: this.baseURL,
      extraHTTPHeaders: { Authorization: `Bearer ${await tokenFor(client)}` },
    });
    this.contexts.push(context);
    return context;
  }

  async environments(): Promise<SeededEnvironments> {
    this.seeded ??= await seededEnvironments(this.admin);
    return this.seeded;
  }

  /** The id of a seeded role (Admin, Developer, Tester, Team-Lead, Manager, Business-Owner), looked up by name. */
  async roleId(name: string): Promise<string> {
    if (!this.roleIds) {
      const response = await this.admin.get(ROLES);
      expect(response.status()).toBe(200);
      this.roleIds = Object.fromEntries(((await response.json()) as Role[]).map((role) => [role.name, role.id]));
    }
    expect(this.roleIds[name], `role ${name}`).toBeDefined();
    return this.roleIds[name];
  }

  /** The seeded Global workspace, used as the owner of journey flags so no workspace has to be created. */
  async globalWorkspace(): Promise<Workspace> {
    const listed = (await (await this.admin.get(WORKSPACES)).json()) as Workspace[];
    const found = listed.filter((workspace) => workspace.name === 'Global');
    expect(found).toHaveLength(1);
    return found[0];
  }

  /**
   * Registers a user as the bootstrap token. A user left behind by an aborted earlier run with the same identity is
   * removed first, so a rerun never meets a 409. Only `e2e-user-*` style identities are ever removed this way.
   */
  async register(identity: string): Promise<User> {
    const listed = (await (await this.admin.get(USERS)).json()) as User[];
    for (const stale of listed.filter((user) => user.identity === identity)) {
      expect((await this.admin.delete(userPath(stale.id))).status()).toBe(204);
    }
    const response = await this.admin.post(USERS, { data: { identity } });
    expect(response.status()).toBe(201);
    const user = (await response.json()) as User;
    this.userIds.push(user.id);
    return user;
  }

  /** Assigns a seeded role on a seeded environment; returns the user body. */
  async assign(user: User, role: string, environmentId: string): Promise<User> {
    const response = await this.admin.put(assignmentPath(user.id, await this.roleId(role), environmentId));
    expect(response.status()).toBe(200);
    return (await response.json()) as User;
  }

  /** Posts a flag with the given context. A created flag is remembered so teardown can report it as residue. */
  async postFlag(context: APIRequestContext, data: Record<string, unknown>): Promise<APIResponse> {
    const response = await context.post(FEATURES, { data });
    if (response.status() === 201) {
      this.flags.push(String(data.name).toUpperCase());
    }
    return response;
  }

  /** Creates a flag as the bootstrap token and returns it with its path. */
  async seedFlag(name: string, environmentId: string): Promise<{ flag: ApiFlag; path: string; etag: string }> {
    const workspace = await this.globalWorkspace();
    const response = await this.postFlag(this.admin, flagBody({ name, workspaceId: workspace.id, environmentId }));
    expect(response.status()).toBe(201);
    return {
      flag: (await response.json()) as ApiFlag,
      path: response.headers()['location'],
      etag: response.headers()['etag'],
    };
  }

  /** A valid flag body for the Global workspace. */
  async flagData(name: string, environmentId: string | undefined, extra: Record<string, unknown> = {}) {
    const workspace = await this.globalWorkspace();
    return flagBody({ name, workspaceId: workspace.id, environmentId, ...extra });
  }

  async cleanUp(annotate: (description: string) => void) {
    for (const id of this.userIds) {
      const response = await this.admin.delete(userPath(id));
      expect([204, 404]).toContain(response.status());
    }
    for (const context of this.contexts) {
      await context.dispose();
    }
    if (this.flags.length > 0) {
      annotate(`feature flags remain (the API has no delete): ${this.flags.join(', ')}`);
    }
  }
}

/** The roles test plus an `access` fixture. Users are removed before roles and environments are. */
export const test = rolesTest.extend<{ access: Access }>({
  access: async ({ request, baseURL }, use, testInfo) => {
    const access = new Access(request, baseURL);
    await use(access);
    await access.cleanUp((description) => testInfo.annotations.push({ type: 'e2e-residue', description }));
  },
});
