import type { APIRequestContext, APIResponse } from '@playwright/test';
import { ENVIRONMENTS, expect, test as ledgerTest, type Environment, type Ledger } from './featurix';

export { ENVIRONMENTS, ISO_UTC, UUID, expect, expectProblem, fieldError, type Environment } from './featurix';

export const ROLES = '/api/v1/roles';
export const RESPONSIBILITIES = '/api/v1/responsibilities';

export const rolePath = (id: string) => `${ROLES}/${id}`;
export const grantPath = (roleId: string, responsibility: string, environmentId: string) =>
  `${ROLES}/${roleId}/grants/${responsibility}/environments/${environmentId}`;

export type EnvironmentRef = { id: string; name: string };
export type Grant = { responsibility: string; environment: EnvironmentRef };
export type Role = {
  id: string;
  name: string;
  description: string;
  grants: Grant[];
  effectiveGrants: Grant[];
  createdAt: string;
  updatedAt: string;
};

export const ROLE_KEYS = ['createdAt', 'description', 'effectiveGrants', 'grants', 'id', 'name', 'updatedAt'];

// The fixed contract of specs/roles/spec.md, restated here so the suite does not trust the server to describe itself.
export const SEEDED_ENVIRONMENTS = ['Dev', 'Test', 'Stage', 'Production'] as const;
export type SeededEnvironments = Record<(typeof SEEDED_ENVIRONMENTS)[number], Environment>;

export const RESPONSIBILITY_NAMES = [
  'Approve-Propagation',
  'Edit-Flag',
  'Manage-Flag',
  'Manage-Workspace',
  'View-Environment',
  'View-Flag',
  'View-Workflow',
  'View-Workspace',
];

export const IMPLIES: Record<string, string[]> = {
  'Approve-Propagation': [],
  'Edit-Flag': [],
  'Manage-Flag': ['Edit-Flag', 'View-Flag'],
  'Manage-Workspace': ['View-Workspace'],
  'View-Environment': [],
  'View-Flag': [],
  'View-Workflow': [],
  'View-Workspace': [],
};

export const VIEWS = ['View-Environment', 'View-Flag', 'View-Workflow', 'View-Workspace'];

export const key = (responsibility: string, environment: string) => `${responsibility}@${environment}`;

/** The explicit grants a seeded role holds on a freshly initialized system, as sorted `responsibility@environment`. */
export function seededExplicitGrants(role: string): string[] {
  const all = [...SEEDED_ENVIRONMENTS];
  const extra: Record<string, [string, string[]][]> = {
    Admin: RESPONSIBILITY_NAMES.map((name) => [name, all]),
    Developer: [['Manage-Flag', ['Dev']]],
    Tester: [
      ['Edit-Flag', ['Test']],
      ['Approve-Propagation', ['Test']],
    ],
    'Team-Lead': [
      ['Edit-Flag', ['Test', 'Stage']],
      ['Approve-Propagation', ['Test', 'Stage']],
    ],
    Manager: [
      ['Manage-Flag', all],
      ['Manage-Workspace', all],
      ['Approve-Propagation', all],
    ],
    'Business-Owner': [
      ['Edit-Flag', ['Stage', 'Production']],
      ['Approve-Propagation', ['Stage', 'Production']],
    ],
  };
  const keys = new Set(VIEWS.flatMap((view) => all.map((environment) => key(view, environment))));
  for (const [responsibility, environments] of extra[role]) {
    for (const environment of environments) {
      keys.add(key(responsibility, environment));
    }
  }
  return [...keys].sort();
}

/** Explicit grants plus the grants they imply on the same environment, de-duplicated and sorted. */
export function withImplied(keys: string[]): string[] {
  const all = new Set(keys);
  for (const entry of keys) {
    const [responsibility, environment] = entry.split('@');
    for (const implied of IMPLIES[responsibility]) {
      all.add(key(implied, environment));
    }
  }
  return [...all].sort();
}

/** Looks up the four seeded environments by name. Their ids are never copied into the suite. */
export async function seededEnvironments(request: APIRequestContext): Promise<SeededEnvironments> {
  const response = await request.get(ENVIRONMENTS);
  expect(response.status()).toBe(200);
  const all = (await response.json()) as Environment[];
  const found: Partial<SeededEnvironments> = {};
  for (const name of SEEDED_ENVIRONMENTS) {
    const matches = all.filter((environment) => environment.name === name);
    expect(matches, `seeded environment ${name}`).toHaveLength(1);
    found[name] = matches[0];
  }
  return found as SeededEnvironments;
}

/** The grants on the four seeded environments only, so a journey is not disturbed by other environments that exist. */
export function onSeeded(grants: Grant[], seeded: SeededEnvironments): Grant[] {
  const ids = new Set(Object.values(seeded).map((environment) => environment.id));
  return grants.filter((grant) => ids.has(grant.environment.id));
}

export const keysOf = (grants: Grant[]): string[] =>
  grants.map((grant) => key(grant.responsibility, grant.environment.name)).sort();

export const onEnvironment = (grants: Grant[], environmentId: string): Grant[] =>
  grants.filter((grant) => grant.environment.id === environmentId);

/** Grants are ordered by responsibility ignoring case, then environment name. */
export function expectGrantOrder(grants: Grant[]) {
  const compare = (a: Grant, b: Grant) => {
    const left = a.responsibility.toLowerCase();
    const right = b.responsibility.toLowerCase();
    if (left !== right) {
      return left < right ? -1 : 1;
    }
    return a.environment.name < b.environment.name ? -1 : a.environment.name > b.environment.name ? 1 : 0;
  };
  expect(grants).toEqual([...grants].sort(compare));
}

/** Creates roles and deletes, after the journey, every one the server accepted. Seeded roles are never tracked. */
export class Roles {
  private readonly ids: string[] = [];

  constructor(
    readonly request: APIRequestContext,
    private readonly ledger: Ledger,
  ) {}

  /** A role name unique to this journey (the ledger prefix is 13 characters; the label may add up to 22). */
  name(label: string): string {
    return this.ledger.name(label);
  }

  async post(data: unknown): Promise<APIResponse> {
    const response = await this.request.post(ROLES, { data: data as object });
    if (response.status() === 201) {
      this.ids.push((await response.json()).id);
    }
    return response;
  }

  async create(name: string, description = 'e2e role') {
    const response = await this.post({ name, description });
    expect(response.status()).toBe(201);
    return { response, body: (await response.json()) as Role };
  }

  async read(id: string) {
    const response = await this.request.get(rolePath(id));
    expect(response.status()).toBe(200);
    return { role: (await response.json()) as Role, etag: response.headers()['etag'] };
  }

  async list(): Promise<Role[]> {
    const response = await this.request.get(ROLES);
    expect(response.status()).toBe(200);
    return (await response.json()) as Role[];
  }

  async cleanUp() {
    for (const id of this.ids) {
      const response = await this.request.delete(rolePath(id));
      expect([204, 404]).toContain(response.status());
    }
  }
}

/** The ledger test, plus a `roles` fixture. Roles are torn down before the ledger removes environments. */
export const test = ledgerTest.extend<{ roles: Roles }>({
  roles: async ({ request, ledger }, use) => {
    const roles = new Roles(request, ledger);
    await use(roles);
    await roles.cleanUp();
  },
});
