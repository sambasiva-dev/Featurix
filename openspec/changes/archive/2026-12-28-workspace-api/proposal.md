## Why

Featurix has environments and workflows but no place to group feature toggles for a team, so every toggle would share one flat space. A workspace is that grouping, each with a default workflow, and a built-in Global workspace covers the whole organization.

## What Changes

- Add a Workspace REST API under `/api/v1/workspaces`: list (all workspaces, ordered by name ignoring case, no paging), get, create, update and delete, with ETag and optional `If-Match` (412 on a stale tag) as for workflows.
- **Name:** required, 5 to 35 characters of English letters, digits, spaces and `-`, starting and ending with a letter or digit, unique ignoring case (409 on duplicate).
- **Description:** required, not blank, at most 255 characters.
- **Default workflow:** required for user-created workspaces. The request carries the workflow `id`; the response shows both its id and name. An unknown workflow id returns 400.
- **Global workspace:** one workspace named "Global", shared by the whole organization, is created by the migration and can never be created through the API. Its name is locked and it cannot be deleted (409 for either). Only its description and default workflow can be edited. Creating or renaming any workspace to "Global" (ignoring case) returns 409.
- **Seeded workflow:** the migration also creates a workflow "Standard Release" with the steps Dev, Test, Stage, Production (the existing seeded environments, in that order). It is Global's default workflow.
- Change workflow deletion: a workflow used as the default of any workspace can no longer be deleted; the response is 409 naming the workspaces. A stale `If-Match` still returns 412. This also protects Standard Release while Global uses it. Not treated as breaking, because no workflow is a workspace default today.
- Errors and malformed requests follow existing API conventions (RFC 7807 `application/problem+json`, unknown properties rejected, 256 KB request limit).
- **Out of scope:** feature toggles themselves (workspaces only prepare the grouping), the dashboard UI.

## Capabilities

### New Capabilities
- `workspaces`: listing, reading, creating, updating and deleting workspaces, including name, description and default workflow rules, the protected Global workspace, error responses and ETag/If-Match concurrency.

### Modified Capabilities
- `workflows`: "Delete a workflow" refuses with 409 when the workflow is the default workflow of a workspace. The seeded "Standard Release" workflow also changes the "no workflows are seeded" starting state.

## Impact

- **APIs:** new `/api/v1/workspaces` contract. `DELETE /api/v1/workflows/{workflowId}` gains a 409 response. `docs/api/featurix.openapi.yaml` needs both.
- **Code:** `featurix-core` (workspace rules, alongside `io.featurix.core.workflow.WorkflowRules`), `featurix-persistence` and `featurix-api` gain workspace code; workflow deletion and its error handling change.
- **Data:** a new Liquibase migration creates the workspaces table linked to workflows and seeds the "Standard Release" workflow (with its steps) and the Global workspace, using fixed identifiers, on top of changelogs 001 and 002.
- **Product ledger:** `docs/spec/environments-pipelines.md` (or a new component file) gains workspaces and the Global workspace; feature toggles stay planned.
- **Risk triggers hit:** persistence schema or migrations (new table, seeded data), ETag/version concurrency behavior, public REST contract (not breaking). Not hit: evaluation or rollout math, auth/RBAC/security, audit-trail integrity, production configuration or secrets, PII.
- **Concurrency:** a workflow delete that collides with a workspace save must end in a clear 4xx, never a 500 or a workspace pointing at a missing workflow.
- **Review:** `final-code-review` is currently disabled in `openspec/config.yaml`, so no review runs at the depth below unless it is re-enabled.

## Artifact Plan

<!-- Keep all four rows and the Review Depth line verbatim. Decision is exactly one word: Include or Exclude. Reason is one line. -->

| Artifact | Decision | Reason |
| :-- | :-- | :-- |
| e2e-test | Include | New public REST contract, a changed workflow delete response and seeded Global data need checking against the running API. |
| performance-test | Exclude | Low-volume administration (tens of workspaces) with no latency SLO and no performance risk trigger. |
| business-specification | Include | Adds workspaces, the protected Global workspace and a new workflow removal rule to the living product ledger. |
| system-architecture | Include | Schema migration with seeded data, a new API surface and a new dependency of workflow deletion on workspaces. |

**Review Depth:** escalated
