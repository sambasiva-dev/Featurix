## Why

Featurix has environments, workflows, workspaces and feature flags, but no definition of who may do what in which environment. A role model with per-environment responsibilities is needed before access can be enforced; this change defines and manages it, and enforcement follows later.

## What Changes

- Add a Role REST API under `/api/v1/roles`: list (ordered by name ignoring case), get, create, update and delete, with ETag and optional `If-Match` (412 on a stale tag) and RFC 7807 errors, as for environments.
- **Name:** required, 3 to 35 characters, letters, digits and `-` only, unique ignoring case (409 on duplicate). This deliberately differs from environment names, which are case-sensitive.
- **Description:** required, not null, at most 255 characters.
- **Responsibilities:** a fixed list of eight, exposed read-only: View-Flag, Edit-Flag, Manage-Flag, View-Environment, View-Workflow, View-Workspace, Manage-Workspace, Approve-Propagation. (The request's "Manage-Falg" and "Manage-Flags" are read as `Manage-Flag`.)
- **Grants:** a role holds grants, each one responsibility on one environment. Per-role endpoints add or remove a single grant; both are idempotent.
- **Implied grants:** Manage means create, edit and delete: Manage-Flag covers create, edit and delete of flags and implies Edit-Flag and View-Flag; Manage-Workspace covers create, edit and delete of workspaces and implies View-Workspace (there is no separate Edit-Workspace responsibility). Only explicit grants are stored; reading a role also reports its effective set including implied grants.
- **Seeded roles** (created by migration): Admin, Developer, Tester, Team-Lead, Manager, Business-Owner (hyphens replace spaces so the names meet the name rule). Every role has View-Flag, View-Environment, View-Workspace and View-Workflow on all environments, plus:
  - Admin: all eight responsibilities on all environments.
  - Developer: Manage-Flag on Dev.
  - Tester: Edit-Flag and Approve-Propagation on Test.
  - Team-Lead: Edit-Flag and Approve-Propagation on Test and Stage.
  - Manager: Manage-Flag, Manage-Workspace and Approve-Propagation on all environments.
  - Business-Owner: Edit-Flag and Approve-Propagation on Stage and Production.
- **Admin is protected:** it cannot be renamed or deleted and cannot lose grants (409). The other seeded roles can be edited or deleted; they are meant to be Admin-only operations once enforcement exists.
- **No enforcement:** no authentication, JWT or access checks are added. The role API and the four existing APIs stay unauthenticated, consistent with the Unauthenticated access requirement of the existing specs.
- **Out of scope:** assigning users to roles and the initial-Admin bootstrap (deferred to the later JWT/user-assignment change), enforcing grants on other APIs, the dashboard UI.
- **Grants follow the environment's id:** a grant refers to an environment by its identifier, not its name. Renaming an environment (including the seeded Dev) changes no grants.
- **Change environment deletion:** deleting an environment removes the grants that refer to it (cascade); the delete still succeeds (204). The existing rules stay: a workflow using the environment still refuses the delete with 409, a stale `If-Match` still returns 412, and an unknown id still returns 404.
- Not breaking: new endpoints only, and the environment delete keeps its existing responses; it now also removes that environment's grants.

## Capabilities

### New Capabilities
- `roles`: listing, reading, creating, updating and deleting roles; name and description rules; the predefined responsibility list; per-environment grants with add/remove; implied grants in the effective set; the seeded roles and grant matrix; Admin protection; error responses and ETag/If-Match concurrency.

### Modified Capabilities
- `environments`: "Delete an environment" now also removes every role grant that refers to the deleted environment (cascade). Its existing behavior is kept and must be regression-checked: delete returns 204 for an unused environment, 409 naming the workflows when a workflow uses it, 412 on a stale `If-Match`, and 404 when unknown.

## Impact

- **APIs:** new `/api/v1/roles` contract, a read-only responsibilities endpoint and per-role grant add/remove endpoints. `docs/api/featurix.openapi.yaml` needs all of them.
- **Code:** `featurix-core` (role rules, responsibilities and implication logic, and the environment delete path), `featurix-persistence` (roles and grants storage, and the environment delete path), `featurix-api` (controllers and error handling). Environment deletion code changes so grants are removed with the environment.
- **Data:** a new Liquibase migration creates the roles and grants tables and seeds the six roles with their grants, referencing the seeded Dev, Test, Stage and Production environments by their fixed ids, on top of existing changelogs. Grants reference environments by id with removal on environment delete.
- **Regression:** tests must show environment delete still works and still refuses (409) when a workflow uses the environment, with 412 and 404 unchanged.
- **Concurrency:** an environment delete that collides with a grant being added must end in a clear 4xx or a clean cascade, never a 500 or a grant pointing at a missing environment.
- **Product ledger:** `docs/spec/dashboard-access.md` (role-based access is listed there as planned) gains role definitions as delivered and keeps enforcement planned.
- **Risk triggers hit:** auth/RBAC/security (role model, although nothing enforces it yet), persistence schema or migrations (new tables, seeded data), ETag/version concurrency behavior, public REST contract (new, not breaking). Not hit: evaluation or rollout math, audit-trail integrity, production configuration or secrets, PII.
- **Deferred question (owner Sambasiva Reddy):** whether last-Admin protection is needed once users can be assigned to roles. Deferred to the later user-assignment change; the user is asked to confirm this deferral. See `interview.md`.
- **Review:** `final-code-review` is currently disabled in `openspec/config.yaml`, so no review runs at the depth below unless it is re-enabled.

## Artifact Plan

| Artifact | Decision | Reason |
| :-- | :-- | :-- |
| e2e-test | Include | New public REST contract, seeded roles and grants, and the changed environment delete must be checked against the running API. |
| performance-test | Exclude | Low-volume administration (a handful of roles) with no latency SLO; the RBAC trigger concerns correctness, not load. |
| business-specification | Include | Adds role definitions, the default role matrix and Admin protection to the living product ledger. |
| system-architecture | Include | New tables, seeded data and a new API surface; the role model is the base for later enforcement. |

**Review Depth:** escalated
