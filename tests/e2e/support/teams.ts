import { expect, type APIRequestContext, type APIResponse } from '@playwright/test';
import { WORKFLOWS, WORKSPACES, type Ledger, type Workflow, type Workspace } from './featurix';

// workspace-teams (specs/workspace-teams). Path builders and body checks for the team routes. Nothing here creates data:
// journeys register users through `access` and create workspaces through the `ledger`, so teardown removes them.

export const teamPath = (workspaceId: string) => `${WORKSPACES}/${workspaceId}/team`;
export const teamAssignmentPath = (workspaceId: string, userId: string, roleId: string, environmentId: string) =>
  `${teamPath(workspaceId)}/assignments/${userId}/${roleId}/environments/${environmentId}`;

export const TEAM_KEYS = ['assignments', 'workspaceId'];
export const TEAM_ELEMENT_KEYS = ['environment', 'role', 'user'];

type Ref = { id: string; name: string };
export type TeamAssignment = { user: { id: string; identity: string }; role: Ref; environment: Ref };
export type Team = { workspaceId: string; assignments: TeamAssignment[] };

/** The seeded Standard Release workflow, looked up by name, used as the default workflow of journey workspaces. */
export async function standardRelease(request: APIRequestContext): Promise<Workflow> {
  const response = await request.get(WORKFLOWS);
  expect(response.status()).toBe(200);
  const found = ((await response.json()) as Workflow[]).filter((workflow) => workflow.name === 'Standard Release');
  expect(found).toHaveLength(1);
  return found[0];
}

/** A workspace that owns no flag, so teardown can delete it. Created through the ledger as the bootstrap token. */
export async function emptyWorkspace(request: APIRequestContext, ledger: Ledger, label: string): Promise<Workspace> {
  return ledger.createWorkspace(ledger.name(label), (await standardRelease(request)).id);
}

export async function readTeam(request: APIRequestContext, workspaceId: string): Promise<Team> {
  const response = await request.get(teamPath(workspaceId));
  expect(response.status()).toBe(200);
  return (await response.json()) as Team;
}

/** `identity|Role|Environment` of each element, in the order returned. */
export const summary = (team: Team): string[] =>
  team.assignments.map((entry) => `${entry.user.identity}|${entry.role.name}|${entry.environment.name}`);

/** A team body: exactly workspaceId and assignments, each element exactly user, role, environment, and no ETag. */
export function expectTeamShape(response: APIResponse, team: Team, workspaceId: string) {
  expect(response.headers()['content-type']).toContain('application/json');
  expect(response.headers()['etag']).toBeUndefined();
  expect(Object.keys(team).sort()).toEqual(TEAM_KEYS);
  expect(team.workspaceId).toBe(workspaceId);
  expect(Array.isArray(team.assignments)).toBe(true);
  for (const entry of team.assignments) {
    expect(Object.keys(entry).sort()).toEqual(TEAM_ELEMENT_KEYS);
    expect(Object.keys(entry.user).sort()).toEqual(['id', 'identity']);
    expect(Object.keys(entry.role).sort()).toEqual(['id', 'name']);
    expect(Object.keys(entry.environment).sort()).toEqual(['id', 'name']);
  }
}

/** A problem answer checked without requiring a detail text: status, problem+json, instance, no internals. */
export async function expectProblemJson(response: APIResponse, status: number, instance: string) {
  expect(response.status()).toBe(status);
  expect(response.headers()['content-type']).toContain('application/problem+json');
  const body = await response.json();
  expect(body).toMatchObject({ status, instance });
  expect(body).not.toHaveProperty('trace');
  expect(body).not.toHaveProperty('stackTrace');
  expect(JSON.stringify(body)).not.toMatch(/Exception|io\.featurix|org\.springframework/);
  return body;
}
