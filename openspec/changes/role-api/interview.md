# Interview — role-api

## From the repo

- `openspec/specs/` holds four capabilities: `environments`, `feature-flags`, `workflows`, `workspaces`. None covers roles or responsibilities. New capability: `roles` (specs are a flat list, one directory per capability).
- Seeded environments are `Dev`, `Test`, `Stage`, `Production` (environments spec). Environment names are unique case-sensitively; this change deliberately differs for role names.
- Environment API conventions are reused: `/api/v1`, UUID ids, RFC 7807 `application/problem+json` errors, ETag with optional `If-Match` (412 stale, 409 duplicate name, retries), 400 for malformed requests.
- The environments spec requires the Environment API to work without credentials. `docs/design/platform.md` records Auth: none, with Spring Security JWT planned. All four existing APIs are unauthenticated today.
- `docs/spec/dashboard-access.md` lists role-based access as planned (not delivered).
- The `workspaces` spec has a precedent for a protected built-in item: the seeded Global workspace cannot be renamed or deleted (409).
- "An environment used by a workflow is not deleted" (environments spec) is the precedent for in-use delete guards. Whether role grants should add the same guard is open (see Open questions).

## Questions and answers

### Q1: What is requested for this change?
**A:** "I want to create an api for role management with default role name Admin, Developer, Tester, Team Lead, Manager, Business Owner. Admin can do anything like manage enviroment, workflow, workspace and feature flags. Admin can also create a new role and assign the responsibilites or manage the existing roles and responsibilites. When creating new role, It should contain fileds, 1. Name - with required and unique and max 35 and min 3 letters with alpha numic and only - is allowed. 2 Description with not null and max 255 characters. The role will have responsibilites by environment. For example Developer can create, view or manage the feature flags in development environment but view only in test ennvironment. responsibilites are predefined with View-Flag, Manage-Falg, Edit-Flag, View-Environment, View-Workflow, View-Workspace, Manage-Workspace, Approve-Propagation. By default all roles will have View-Flag, View-Environment, View-Workspace for all the environments. Tester can Edit-Flag and Approve-Propagation for Test Environment. Team-Lead can Edit-Flag, Approve-Propagation for Test and stage Environment. Manager can Manage-Flags, Manage-Workspace, Approve-Propagation for all Environment, Business Owner can Edit-Flag, Approve-Propagation for Stage and Production. Admin should have capability to add or remove the responsibilities."

### Q2: Scope — role-management API only, or also enforcement of roles?
**A:** Option A: role-management API only (define and manage roles and their grants). No enforcement, no JWT, no authentication. The four existing APIs stay unauthenticated.

### Q3: What can Developer do?
**A:** "can have all roles with view in all the environment but in Development environment he can manage falgs". Recorded as: all View responsibilities on every environment, plus Manage-Flag on Dev.

### Q4: Are "Manage-Falg" and "Manage-Flags" the responsibility `Manage-Flag`?
**A:** Yes, both are typos for `Manage-Flag`.

### Q5: Does Manage include Edit and View?
**A:** Manage is a superset: "they can add, edit and delete". Manage-Flag covers Edit-Flag and View-Flag; Manage-Workspace likewise covers workspace view and edit. Proposed and not contradicted: only explicit grants are stored, and reading a role also reports the effective set including implied grants.

### Q6: How is Admin protected, and who gets assigned to roles?
**A:** Admin cannot be deleted or renamed and cannot lose grants. "the initial Admin can be added in DB directly and he can add other admin via API". Assigning users to roles is OUT of this change and deferred to the later JWT/user-assignment change; the initial-Admin-seeded-in-DB remark is deferred context only.

### Q7: Can seeded non-Admin roles be edited or deleted?
**A:** "it can be edit by only Admin". Editing and deleting are allowed; by Admin only once enforcement exists. No enforcement in this change.

### Q8: Role name uniqueness?
**A:** Unique case-insensitively (a deliberate difference from environments, whose names are case-sensitive).

### Q9: How are grants managed through the API?
**A:** Per-role endpoints that add or remove a single grant (one responsibility on one environment).

### Q10: Which responsibilities does every role get by default?
**A:** "keep the view-workflow for all". Every role gets View-Workflow on all environments in addition to View-Flag, View-Environment and View-Workspace: four default views across all environments.

### Q11: Field rules?
**A:** Name: required, unique, 3 to 35 characters, letters, digits and hyphen only. Description: not null, at most 255 characters.

### Q12: Which responsibilities exist?
**A:** A fixed predefined list of eight, exposed through a read-only endpoint: View-Flag, Edit-Flag, Manage-Flag, View-Environment, View-Workflow, View-Workspace, Manage-Workspace, Approve-Propagation.

### Q13: Seeded grants beyond the four default views on all environments?
**A:** Admin = all eight responsibilities on all environments. Developer = Manage-Flag on Dev. Tester = Edit-Flag and Approve-Propagation on Test. Team-Lead = the same on Test and Stage. Manager = Manage-Flag, Manage-Workspace and Approve-Propagation on all environments. Business-Owner = Edit-Flag and Approve-Propagation on Stage and Production.

### Q14: Conventions?
**A:** Follow the Environment API: REST `/api/v1`, UUID ids, RFC 7807 errors, ETag/If-Match (412 stale, 409 duplicate name).

### Q15: Risk triggers?
**A:** Hit: auth/RBAC/security (a role model, although nothing enforces it yet), persistence schema or migrations, ETag concurrency, public REST contract (new, not breaking). Review Depth: escalated.

### Q16: Acceptance?
**A:** Checkable API outcomes for create, read, update and delete; name boundaries (2, 3, 35, 36 characters) and description boundaries (255, 256); case-insensitive duplicate name returns 409; Admin protection; grant add and remove are idempotent; the seeded matrix is exactly as in Q13 on top of Q10.

## Playback

1. New `roles` capability under `/api/v1`: list, get, create, update and delete roles, plus a read-only list of the eight predefined responsibilities. Role-management only: no enforcement, JWT or authentication; existing APIs stay unauthenticated.
2. Role name: required, 3-35 characters of letters, digits and `-`, unique ignoring case (409). Description: not null, at most 255.
3. A role holds grants, each a responsibility on one environment. Per-role endpoints add or remove a single grant; both are idempotent.
4. Manage-Flag covers create, edit and delete of flags and implies Edit-Flag and View-Flag; Manage-Workspace covers create, edit and delete of workspaces and implies View-Workspace (no separate Edit-Workspace responsibility). Only explicit grants are stored; role reads also show the effective set.
5. Six roles are seeded by migration: Admin, Developer, Tester, Team-Lead, Manager, Business-Owner (hyphens, see Q20). Every role has View-Flag, View-Environment, View-Workspace and View-Workflow on all environments, plus the extra grants listed in Q13.
6. Admin is protected: it cannot be renamed or deleted and cannot lose grants. Other seeded roles may be edited or deleted (Admin-only once enforcement exists).
7. Uses ETag/If-Match (412 stale) and RFC 7807 errors like the Environment API.
8. Out of scope: enforcement, authentication, assigning users to roles, the initial-Admin bootstrap, the dashboard.
9. Risks: RBAC/security model, schema migration with seeded data, ETag concurrency, new public REST contract. Review Depth escalated.

### Playback confirmation
**A:** "Yes" — the user confirmed the playback and asked to capture.

### Q17: When an environment that role grants refer to is deleted, cascade or refuse?
**A:** "Casecade". Recorded as: deleting an environment cascade-removes the grants that reference it; the delete succeeds and the grants for that environment disappear. This modifies the existing `environments` capability ("Delete an environment"). The existing refusal when a workflow uses the environment stays.

### Q18: What happens to grants when an environment is renamed (including the seeded Dev)?
**A:** "2. rename the name and should not change grants". The user numbered this 2, but I interpreted it as the answer to the environment-rename question, which was open question 3 in the earlier list (not last-Admin protection). Recorded as: renaming an environment does not change any grants; grants are bound to the environment's id (UUID), not its name. Seeded Dev-based grants are tied to the seeded environment's id, so a rename keeps them.

### Q19: Performance test?
**A:** No response from the user; performance-test stays Excluded.

### Q20: Seeded role names with spaces conflict with the name rule (letters, digits, hyphen). Use hyphens?
**A:** "yes use - in place of space". Seeded names are `Team-Lead` and `Business-Owner`; `Admin`, `Developer`, `Tester` and `Manager` are unchanged.

### Q21: What does Manage mean for the Manage-* responsibilities?
**A:** "Manage means create, edit and delete for all the responsibilites". Recorded as: Manage-Flag and Manage-Workspace each cover create, edit and delete of that resource kind, plus the lesser responsibilities for it (view; Edit-Flag for flags). There is still no separate Edit-Workspace responsibility, so Manage-Workspace implies View-Workspace. The list of eight responsibilities is unchanged.

### Q22: Spec decisions on endpoints, error codes, new-role and new-environment grant behaviour, ETag rules, cascade/rename ETag rule, and description not-blank
**A:** "yes" to each. No spec change needed. The answer to the endpoints point also carried the extra phrase "also give option to mange the responsibilites"; the orchestrator is clarifying it with the user separately, so the responsibility endpoints are NOT changed for it and it remains unresolved.

### Q23: What does "also give option to mange the responsibilites" (Q22) mean?
**A:** "as recommendation". The eight responsibilities stay fixed; Admin manages only a role's responsibility-per-environment grants. The responsibility endpoints are unchanged.

## Open questions

Resolved by Q23: what "also give option to mange the responsibilites" means (Q22).

Resolved (owner Sambasiva Reddy):

1. Environment delete versus grants: RESOLVED by Q17 (cascade).
3. Dev identification and environment rename: RESOLVED by Q18 (grants bound to environment id; rename changes nothing). Interpretation of the user's "2." is flagged above.

Still open (owner Sambasiva Reddy):

2. Once users can be assigned to roles (a later change), is last-Admin protection needed (never leave zero Admin users)? Deferred to the user-assignment change. Not answered; the user should confirm that this deferral is right, since their "2." was read as the rename answer.
