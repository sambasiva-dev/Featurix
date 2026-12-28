# Interview — workspace-api

## From the repo

- `openspec/specs/` holds two capabilities: `environments` and `workflows`. No capability covers workspaces.
- The Workflow API conventions apply and are reused: `/api/v1`, UUID ids, ETag with optional `If-Match` (412 stale, 409 duplicate name, retries), RFC 7807 errors, name 5-35 characters unique ignoring case with letters, digits, space and hyphen, starting and ending with a letter or digit, description required, not blank, at most 255, 256 KB request body limit, list ordered by name ignoring case.
- Persistence is Liquibase: `001-create-environments` (seeds Dev, Test, Stage, Production with fixed UUIDs) and `002-create-workflows`. No workflows are seeded today.
- The prior change "refuse deleting environments in use" is the pattern for an in-use delete guard.
- Workflow rules live in `featurix-core`, `io.featurix.core.workflow.WorkflowRules`.
- `openspec/specs/workflows/spec.md` has "Delete a workflow", which currently has no in-use check; refusing a delete changes a requirement of `workflows`.

## Questions and answers

### Q1: What is requested for this change?
**A:** create workspace api. user can create multiple workspaces which can be used to manage set of feature toggles for user. The allowed fields are - 1. workspace name - must be unique with max 35 characters and min 5 characters and allowed only space. 2. Description - with max 255 characters and should not be null. 3. Default workflow - one the workflow name. There should be one default workspace called Global which is common for entire organization. We can edit or update or delete the workspace created but not Global workspace can't be deleted or created

### Q2: How should Global behave (edit options)?
**A:** option 2

Option 2 = Global's name is locked and it cannot be deleted; only its description and default workflow can be edited.

### Q3: What default workflow should Global have?
**A:** Create a default workflow called Standered with propagation page Dev->Test->Stage->Production and assign this to Global workspace

Corrected afterwards:

**A:** Keep the name as Standard Release

So a workflow named "Standard Release" with steps Dev, Test, Stage, Production (the existing seeded environments) is seeded by migration and is Global's default workflow.

### Q4: Accepted defaults (stated to the user; not changed by them, and they said "yes" to capture)
**A:** yes (no changes to the defaults)

- Workspace name characters: letters, digits, spaces and hyphen (same as workflows).
- The request carries the default workflow `id`; the response returns both id and name.
- Deleting a workflow used as a workspace's default is refused with 409 (this also protects Standard Release).
- Creating or renaming a workspace to "Global" (ignoring case) is refused with 409.
- Renaming or deleting Global returns 409.
- A default workflow is required for user-created workspaces.
- Global is seeded by migration and can never be created through the API.

### Q5: Purpose and scope
**A:** A workspace manages a set of feature toggles. Feature toggles themselves are OUT of scope; only the workspace API is in scope. The dashboard UI is out of scope.

### Q6: Risk triggers
**A:** Hit: persistence schema or migrations (new table, seeded data), public REST contract (new endpoints plus a new 409 on workflow delete, a modification to the `workflows` capability), ETag concurrency. Modified capability: `workflows`. New capability: `workspaces`. Migrations make Review Depth escalated.

## Playback

1. New `workspaces` capability at `/api/v1/workspaces`: list (by name ignoring case), get, create, update, delete, with ETag and optional `If-Match` as for workflows.
2. Name: required, 5-35 of letters, digits, spaces and `-`; starts and ends with a letter or digit; unique ignoring case.
3. Description: required, not blank, at most 255.
4. Default workflow: required for user-created workspaces; the request carries its id; responses show id and name.
5. Global is seeded by migration, can never be created through the API; its name is locked and it cannot be deleted (409); only its description and default workflow can be edited. Creating or renaming a workspace to "Global" (ignoring case) is 409.
6. A workflow "Standard Release" (Dev, Test, Stage, Production) is seeded and is Global's default workflow.
7. Deleting a workflow used as any workspace's default is refused with 409; this modifies `workflows`.
8. Out of scope: feature toggles, dashboard.
9. Risks: schema migration with seeded data, public API, ETag concurrency. Review Depth escalated.

### Playback confirmation
**A:** CONFIRMED by the user, who then asked to capture the change.

## Open questions

None open.
