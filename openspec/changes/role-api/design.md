# Design

## Context

Motivation and scope are in `proposal.md`; behaviour is fixed by `specs/roles/spec.md` and the modified `specs/environments/spec.md`. This design only decides how to build it. Everything below describes planned code: none of the role components exist yet.

What exists today and shapes the approach (read from code, not assumed):

- Modules `featurix-core` (framework-free domain), `featurix-persistence` (R2DBC + Liquibase; main sources depend on no other Featurix module, core is test-scope only), `featurix-api` (WebFlux controllers, services, `ApiExceptionHandler`). Packages are `io.featurix.<feature>`; the workspace feature is the closest template (`WorkspaceController`, `service/WorkspaceService`, `model/`, `WorkspaceMapper`; core `io.featurix.core.workspace`; persistence `workspace/{entity,repository}`).
- Concurrency pattern: `@Version` entities (version 0 = new row, stored as 1), `IfMatchHeader.parseVersion`, optimistic retry up to 10 without `If-Match`, `missingOrStale` to tell 404 from 412, `TransactionalOperator` per attempt, and row locks taken in a fixed order (`EnvironmentRepository.lockAllByIdIn`, `FOR KEY SHARE`, ascending id).
- Case-insensitive names: unique expression index `lower(name COLLATE "C")` plus CHECK constraints (workflows, workspaces); the service maps `DuplicateKeyException` to a 409 exception.
- Environment delete today is one statement (`removeById` / `deleteByIdAndVersion`); the `fk_workflow_steps_environment` foreign key (`NO ACTION`) refuses an in-use environment, and `WorkflowStepForeignKey.isViolatedBy` turns that into the 409 naming workflows.
- Liquibase: master includes `001`..`004-*.yaml`; the last changeset id used is `009-create-feature-flag-shares`. Seeded environments have pinned ids; changeset `005-seed-standard-release-workflow` already references them by pinned id behind a `HALT` precondition.
- Request bodies are strict (`FAIL_ON_UNKNOWN_PROPERTIES`), validation errors become RFC 7807 with an `errors` array, and an unmapped `ResponseStatusException` (for example 405) is rendered as `application/problem+json`.

## Goals / Non-Goals

**Goals:**
- Deliver every requirement in `specs/roles/spec.md` and the changed environment delete, with the guarantees (idempotent grants, atomic cascade, no 5xx under the grant-versus-environment-delete race) held by the database and locks, not by timing.
- Keep role rules (names, implications, Admin identity, default views) in `featurix-core`, so a later enforcement change can reuse them without Spring.
- Reuse the existing conventions unchanged: ETag/`If-Match`, retries, problem mapping, Liquibase style.

**Non-Goals:**
- Enforcement, JWT, user-to-role assignment, last-Admin protection, dashboard (all out of scope per the proposal).
- A user-manageable responsibility list. Settled (interview Q22, confirmed as option A): "manage the responsibilities" means an Admin adds and removes a role's grants, which the grant endpoints already cover. The eight responsibilities stay fixed and cannot be created, changed or deleted through the API.
- Paging, or caching of effective grants.
- A shared "named resource" abstraction across environments, workflows, workspaces and roles. The existing features deliberately copy their rules; roles do the same (a second and third caller of a shared base do not exist yet that would justify one).

## Decisions

### Decision: Responsibilities and implication logic live in `featurix-core`
- **Choice:** `io.featurix.core.role.Responsibility` is an enum of the eight names, declared in the spec's list order (which is also ascending ignoring case), each with `name()`-as-wire-string and `implies()` returning an immutable ordered list (`Manage-Flag` -> `[Edit-Flag, View-Flag]`, `Manage-Workspace` -> `[View-Workspace]`, others empty). `fromName(String)` matches exactly and case-sensitively and returns empty for anything else. The domain record `Role` (id, name, description, `List<RoleGrant>` grants, timestamps, version) exposes `effectiveGrants()`: explicit grants plus each grant's implied responsibilities on the same environment id, de-duplicated, sorted by responsibility name ignoring case, then environment name, then environment id (a total order, so output is deterministic). `RoleRules` holds name and description limits, the name pattern, `ADMIN_ID`, `ADMIN_NAME` and `DEFAULT_RESPONSIBILITIES` (the four views a new role starts with).
- **Rationale:** the implication table is a business rule, so it belongs in core (standards: persistence MUST NOT hold business rules; core MUST NOT depend on Spring). A later enforcement change can call `effectiveGrants()` or a `Responsibility.implies()` check directly. Implications are stated as direct and flat in the spec (`Edit-Flag` implies nothing); expansion is one step. A core unit test pins the table, so adding a nested implication later cannot pass unnoticed.
- **Alternatives considered:** store implied rows in the database (rejected: the user decided only explicit grants are stored; derived rows would have to be kept in step on every add and remove and would make "remove Manage-Flag keeps explicit Edit-Flag" ambiguous); compute effective grants in SQL (rejected: puts the rule in persistence and cannot be unit tested without a database); a database table of responsibilities (rejected: the list is fixed and read-only by decision, so a table adds a write path and a join for no caller).

### Decision: Case-insensitive name uniqueness by unique index, not by read-then-write
- **Choice:** `CREATE UNIQUE INDEX ux_roles_name_lower ON roles (lower(name COLLATE "C"))`, the same form as `ux_workflows_name_lower` and `ux_workspaces_name_lower`. A CHECK `ck_roles_name` (`char_length(name) BETWEEN 3 AND 35 AND name ~ '^[A-Za-z0-9-]+$'`) restricts names to ASCII, so `lower(... COLLATE "C")` is exactly case-insensitive equality for every storable name. The service does not pre-check; it maps `DuplicateKeyException` on `save` to `DuplicateRoleNameException` (409). A change of case on a role's own name updates the same row and does not collide with itself.
- **Rationale:** a read-then-write check loses the `Canary` / `canary` race the spec requires to give exactly one 201 and one 409; a unique index serialises them. ASCII-only names make the C-collation `lower()` exact, so there is no locale-dependent comparison to disagree with Java.
- **Alternatives considered:** `citext` (rejected: adds an extension to a database that uses none, and the other two features already settled on the index); a unique constraint on `lower(name)` under the default collation (rejected: collation-dependent); service-level `existsByNameIgnoreCase` (rejected: racy).

### Decision: Environment delete cascades grants through the foreign key
- **Choice:** `role_grants.environment_id` references `environments(id)` with `ON DELETE CASCADE`, and `role_grants.role_id` references `roles(id)` with `ON DELETE CASCADE`. `EnvironmentService.delete` and `EnvironmentRepository`'s delete methods are not changed.
- **Rationale:** the environment delete is one statement. PostgreSQL runs the cascade inside that statement, so removing the environment and its grants is atomic, and it covers any writer. It composes correctly with the existing refusal: if `fk_workflow_steps_environment` refuses the delete, the whole statement aborts and no grant is removed (spec scenario "Delete of an environment in use by a workflow still keeps its grants"); a stale `If-Match` or unknown id deletes zero environment rows, so the cascade never fires (412 and 404 unchanged). `WorkflowStepForeignKey.isViolatedBy` matches on the constraint name, so a cascade-related FK never masquerades as the workflow conflict.
- **Alternatives considered:** a service-level `DELETE FROM role_grants WHERE environment_id = ?` before the environment delete (rejected: two statements, so a grant added between them leaves a dangling grant or a 500, and a refused delete would have already removed grants unless wrapped in a transaction that also holds locks; more code in a path that is currently simple); a database trigger (rejected: a foreign key already expresses this declaratively); `NO ACTION` with a refusal (rejected: the user chose cascade, Q17).
- **Deviation from the proposal's Impact list, for the reviewer:** the proposal expects the environment delete path in core and persistence to change. With the foreign key cascade, no environment code changes. The behaviour change is carried entirely by the new table. The work for the environment capability is regression and cascade tests, not code. This does not conflict with the specs (they assert behaviour only).

### Decision: Grant-add versus environment-delete race ends in 404 or a clean cascade
- **Choice:** the add runs in one transaction with a fixed lock order: (1) lock the role row `FOR NO KEY UPDATE` (new `RoleRepository.lockById`); empty means 404 role; (2) lock the environment row `FOR KEY SHARE` through the existing `EnvironmentRepository.lockAllByIdIn` with one id; empty means 404 environment; (3) `INSERT ... ON CONFLICT DO NOTHING`. Create-role takes `KEY SHARE` on all environments (new `EnvironmentRepository.lockAll`, ascending id) before inserting default grants. As a backstop, a foreign key violation on `fk_role_grants_environment` (SQLSTATE 23503, recognised with the existing `ForeignKeyViolation.isViolationOf`) is mapped to the same 404 environment.
- **Rationale:** an environment delete needs a lock that conflicts with `KEY SHARE`. So either the delete waits for the add to commit, then cascades the committed grant away (delete 204, add 200, no grant left), or the delete commits first and the add's lock query finds no row (add 404). A 500 needs a path that reaches the insert without the lock; the foreign key catches even that. Lock order is role, then environments ascending, then grant rows; the delete paths take the environment (or role) row and then grant rows, and nothing takes grant rows first, so there is no lock cycle.
- **Alternatives considered:** rely on the foreign key alone and map 23503 (rejected as the only defence: it works, but turns the add into a failed statement inside a transaction instead of a clean lookup, and hides the 404/404 ordering the spec's removal precedence lists); `SERIALIZABLE` isolation with retries (rejected: not used anywhere else in the codebase, and broader than the one conflict that exists); advisory locks (rejected: do not cover the delete, which takes no advisory lock).

### Decision: The role version moves only when the stored grant rows change
- **Choice:** grant add and remove are rows-affected driven. `INSERT ... ON CONFLICT DO NOTHING` and `DELETE` return the count of rows they touched. Count 0 means a no-op: no save, `ETag` and `updatedAt` unchanged, current body returned (idempotent). Count 1 means the role is saved with a new `updatedAt` through the ordinary `@Version` `save`, which increments the version in the same transaction. The role row is already locked from step (1) above, so the save cannot lose to another grant writer; a concurrent role update that read earlier fails its version check afterwards and retries (no `If-Match`) or returns 412 (`If-Match`).
- **Rationale:** the spec says the version increments for "every grant addition or removal that changes the grants" and that a repeat leaves `ETag` unchanged. Row counts are the exact signal and need no pre-read diff. `If-Match` is compared against the locked row's version after the unknown-role, unknown-responsibility and unknown-environment checks and before the Admin refusal, which is the spec's removal precedence.
- **Interpretation to confirm:** "changes the grants" is read as the explicit `grants` array. Adding an already-implied responsibility changes `grants` (it records a new explicit row) while `effectiveGrants` stays equal, so its `ETag` still increments: the `ETag` must change whenever the returned representation does. This is not "only when `effectiveGrants` changes". The spec scenario "Adding an implied grant records it explicitly" is silent on the tag and is satisfied either way.
- **Alternatives considered:** version bump via a trigger on `role_grants` (rejected: hides the bump from the `@Version` mapping and from tests); always bump on any add or remove (rejected: breaks the idempotency scenarios); compare before and after effective sets (rejected: weaker as an `ETag` rule, see above).

### Decision: Seeding references environments by pinned id, set-based, behind a HALT precondition
- **Choice:** the seed changesets never look an environment up by name. They name the four seeded ids from changeset `002-seed-environments` in a `VALUES` list labelled Dev, Test, Stage, Production (the label exists only to keep the SQL readable), and the grant matrix is written as set-based `INSERT ... SELECT` joining that list. The roles seed changeset carries a `HALT` precondition `SELECT count(*) FROM environments WHERE id IN (<four pinned ids>)` expecting 4, with a message telling the operator to restore the missing seeded environment, as `005-seed-standard-release-workflow` does. Seeded roles have pinned UUID ids (generated once, then fixed in the changelog, never regenerated), fixed `created_at` and `updated_at` of `2026-12-29T00:00:00Z`, and version 1.
- **Rationale:** names are not stable. `Dev` can be renamed, or deleted and re-created with a new id, before this migration runs on an existing database; a name lookup would then seed grants onto the wrong environment or none. Pinned ids honour Q18 (grants are bound to the id) and match the precedent. Default views are one cross join (6 roles x 4 views x 4 environments = 96 rows); extra grants are an explicit list (39 rows: Admin 16, Developer 1, Tester 2, Team-Lead 4, Manager 12, Business-Owner 4). The totals 32, 17, 18, 20, 28, 20 match the spec scenarios and are asserted by a migration test.
- **Alternatives considered:** `SELECT id FROM environments WHERE name = 'Dev'` (rejected: unstable as above); one literal `INSERT` of 135 rows (rejected: error-prone and unreadable; the set-based form makes "every role has the four views everywhere" visible); seeding from application code at startup (rejected: the spec says seeded by migration and "fresh system" must be deterministic).

### Decision: Role delete cascades its own grants through `role_id`
- **Choice:** `fk_role_grants_role` is `ON DELETE CASCADE`. `RoleService.delete` runs `deleteByIdAndVersion` or `removeById` and the database removes the grant rows in the same statement. There is no explicit grant delete in the service.
- **Rationale:** same atomicity argument as the environment cascade, and the same shape as `fk_workflow_steps_workflow`. A grant add racing a role delete is covered by the role-row lock: the delete waits for the add transaction, then cascades; an add that starts after the delete finds no role (404).
- **Alternatives considered:** delete grants first in the service (rejected: two statements and no benefit); soft delete (rejected: no requirement, and unique names would then need partial indexes).

### Decision: Admin is protected by the service (messages, error order) and by a database trigger on the role row
- **Choice:** the service enforces the spec's precedence. Update: body 400, unknown 404, stale 412, Admin name changed 409 (exact match on `Admin`; `ADMIN` is refused), duplicate 409. Delete: 404, 412, Admin 409 (modelled on `WorkspaceService.refuseGlobalDeletion`: find, compare version, then refuse without issuing a delete). Grant removal: path 400, role 404, responsibility 404, environment 404, 412, Admin 409, applied even when the grant is not held. Admin is identified by the fixed id `RoleRules.ADMIN_ID`. A `BEFORE UPDATE OR DELETE` trigger on `roles` raises SQLSTATE 23001 for a delete of the Admin row, a change of its id, or a change of its name away from exactly `Admin`, as `trg_workspaces_guard_global` does.
- **Rationale:** the API is the only intended writer, but this is an RBAC model (escalated review depth), and the workspace feature already set the precedent of a row-level backstop. The trigger is on the `roles` row only, not on `role_grants`: environment deletion must be able to cascade away Admin's grants on that environment, so a grant-delete trigger would break the specified cascade. Removal protection for grants is therefore service-only; this is stated as a known gap.
- **Alternatives considered:** service checks only (rejected: weaker for a security-relevant row, and cheap to back with a trigger given the template); a trigger on `role_grants` (rejected: conflicts with the environment cascade); a `protected` boolean column (rejected: a second source of truth for the single protected row, and it would let an API write unprotect it).

### Decision: Grants have no entity; roles are read as one flat joined projection
- **Choice:** `role_grants` has a composite key and no R2DBC entity. A `RoleGrantWriter` (a `@Component` over `DatabaseClient`, like `WorkflowStepWriter` and `FeatureFlagShareWriter`) offers `insertAll(roleId, rows)` (create), `insert(roleId, responsibility, environmentId)` and `delete(...)` each returning the rows affected. `RoleRepository` extends `ReactiveCrudRepository<RoleEntity, UUID>` and adds `findAllJoined()` and `findJoinedById()` returning `RoleGrantRow`: the role columns plus nullable `responsibility`, `environment_id`, `environment_name`, from `roles r LEFT JOIN role_grants g ... LEFT JOIN environments e`, ordered by `lower(r.name COLLATE "C"), r.id`. The service folds rows into core `Role`; core sorts grants. The default-view list comes from core (`RoleRules.DEFAULT_RESPONSIBILITIES`) and is passed to the writer, so persistence holds no rule.
- **Rationale:** one statement reads names and grants from one snapshot, so a list is internally consistent and every `environment.id` in it exists in that snapshot (the spec's "no dangling grant" check). Joining for the environment name means an environment rename writes no role row and cannot change a role's `ETag` (spec: "A rename does not change the role's version"). Same shape as `WorkflowStepRow`.
- **Alternatives considered:** a `RoleGrantEntity` with a composite id class (rejected: Spring Data R2DBC does not support composite keys cleanly, which is why steps and shares use writers); storing the environment name on the grant (rejected: breaks rename and Q18); two queries per role (rejected: N+1 and two snapshots).

### Decision: Unknown responsibility is a 404, parsed in the service
- **Choice:** `{responsibility}` binds as a `String`. The service calls `Responsibility.fromName` and throws `UnknownResponsibilityException` (404 `application/problem+json`, resource `responsibility`). `{roleId}` and `{environmentId}` bind as `UUID`, so a malformed value is a 400 from the existing input-error mapping before any service code runs, which is the first item in the spec's precedence. Unknown environment reuses `EnvironmentNotFoundException`.
- **Rationale:** an enum path converter would answer an unknown or wrong-case name with 400; the spec requires 404 and exact case (`manage-flag` is 404).
- **Alternatives considered:** `Converter<String, Responsibility>` (rejected: wrong status); `equalsIgnoreCase` parsing (rejected: the spec says case-sensitive).

### Decision: Responsibilities endpoint is a static controller; the 256 KB limit rests on the WebFlux codec limit, pinned and tested
- **Choice:** `GET /api/v1/responsibilities` is served by a `ResponsibilityController` that maps `Responsibility.values()` to `{name, implies}`. No service, no storage. A `POST` gets 405 from WebFlux, rendered as problem JSON by the existing `ResponseStatusException` handler. The body limit is the codec in-memory limit: no explicit setting exists in the repo today (the framework default is 256 KB), so `spring.codec.max-in-memory-size` is set explicitly to `256KB` in `application.yml` and a contract test sends an oversize body.
- **Rationale:** the list is constants; a service would be an abstraction with one trivial caller. Pinning the limit makes the contract visible and stops a future framework default change from altering it. The limit is global, so for the existing APIs it equals today's default and changes nothing.
- **Unverified:** the exact status and problem shape the framework returns for an over-limit body is not confirmed by reading the code. The contract test must assert a 4xx `application/problem+json`; if the framework raises something the handler does not map (a 500 would fail the spec), a mapping for the limit exception to 413 is added to `ApiExceptionHandler` in the same task.
- **Alternatives considered:** a per-route size filter (rejected: custom code for what the codec already does); a `Content-Length` check (rejected: absent on chunked requests).

## Structure

New code, all unbuilt until the apply phase. Dashed nodes are new components; solid nodes already exist.

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP /api/v1/roles, /api/v1/responsibilities"| RC
    subgraph Api ["featurix-api"]
        RC["RoleController + ResponsibilityController<br/>NEW"]
        RS["RoleService<br/>NEW"]
        EH["ApiExceptionHandler<br/>extended"]
        ES["EnvironmentService<br/>unchanged"]
        RC --> RS
        RC --> EH
    end
    subgraph Core ["featurix-core"]
        Resp["Responsibility, Role, RoleGrant, RoleRules<br/>NEW"]
    end
    subgraph Persist ["featurix-persistence"]
        RR["RoleRepository + RoleGrantWriter<br/>NEW"]
        ER["EnvironmentRepository<br/>adds lockAll"]
        Cl["changelog 005-create-roles.yaml<br/>NEW"]
    end
    RS --> Resp
    RS --> RR
    RS --> ER
    ES --> ER
    RR --> Db[("PostgreSQL")]
    ER --> Db
    Cl -->|"Liquibase at startup"| Db
    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class RC,RS,Resp,RR,Cl planned;
```

Package layout follows the workspace feature: `io.featurix.core.role` (core); `io.featurix.role.entity` and `io.featurix.role.repository` (persistence); `io.featurix.role.RoleController`, `ResponsibilityController`, `RoleMapper`, `io.featurix.role.model` (`RoleRequest`, `RoleResponse`, `GrantResponse`, `ResponsibilityResponse`) and `io.featurix.role.service.RoleService` (api). Calls obey the layering rules: api calls core and the repositories; persistence imports no api or core code in main sources; core imports no Spring.

The grant add transaction and its two possible outcomes against a concurrent environment delete:

```mermaid
sequenceDiagram
    participant A as Add grant
    participant DB as PostgreSQL
    participant D as Delete environment
    A->>DB: lock role row (NO KEY UPDATE)
    A->>DB: lock environment row (KEY SHARE)
    D->>DB: DELETE environment (needs a stronger lock)
    Note over D,DB: waits for the add transaction
    A->>DB: INSERT grant ON CONFLICT DO NOTHING
    A->>DB: save role (version + 1), commit
    DB-->>A: 200 role with the grant
    DB->>DB: delete proceeds, cascade removes the grant
    DB-->>D: 204
```

The other outcome: the delete commits first, the add's environment lock finds no row, and the add returns 404 with nothing written.

Per-operation flow in `RoleService` (each write is one `TransactionalOperator` transaction):

- **Create:** insert role (`DuplicateKeyException` -> 409) -> `lockAll` environments -> `insertAll` default views for the locked ids -> joined read -> 201 with `ETag "1"`.
- **Update:** find (404) -> `If-Match` compare (412) -> Admin name check (409) -> `save` with the current version (`DuplicateKeyException` -> 409) -> joined read. Without `If-Match`, `OptimisticLockingFailureException` retries up to 10 times, then `ConcurrentRoleUpdateException` (409, title `Concurrent update conflict`, via the existing `ProblemFactory.concurrentUpdate`). With `If-Match`, the same exception resolves through `missingOrStale` to 412 or 404.
- **Delete:** find (404) -> `If-Match` compare (412) -> Admin refusal (409) -> `removeById` or `deleteByIdAndVersion`; zero rows resolve through `missingOrStale`. No retry loop is needed: there is no in-use refusal that can disappear mid-delete.
- **Add and remove grant:** lock role -> parse responsibility -> environment lookup (add: `KEY SHARE` lock; remove: existence check) -> `If-Match` compare -> (remove only) Admin refusal -> rows-affected write -> save role if rows > 0 -> joined read -> 200 with the current `ETag`.
- **List and get:** one joined statement; core folds, sorts and computes `effectiveGrants`.

## Data & Contracts

**Schema** (new file `db/changelog/005-create-roles.yaml`, included last in the master; changeset ids continue the global sequence after `009`):

| Changeset | Content |
| :-- | :-- |
| `010-create-roles` | `roles(id uuid pk pk_roles, name varchar(35) not null, description varchar(255) not null, version bigint default 1 not null, created_at timestamptz, updated_at timestamptz)`; unique expression index `ux_roles_name_lower`; CHECKs `ck_roles_name` (3 to 35, `^[A-Za-z0-9-]+$`) and `ck_roles_description` (`description ~ '[^[:space:]]'`) |
| `011-create-role-grants` | `role_grants(role_id uuid, responsibility varchar(32), environment_id uuid)`; primary key `pk_role_grants (role_id, responsibility, environment_id)`; `fk_role_grants_role` -> `roles` `ON DELETE CASCADE`; `fk_role_grants_environment` -> `environments` `ON DELETE CASCADE`; index `ix_role_grants_environment (environment_id)` (serves the cascade scan); CHECK `ck_role_grants_responsibility` (the eight names) |
| `012-seed-roles` | `HALT` precondition (four pinned environment ids present); inserts the six roles with pinned ids, descriptions, version 1 |
| `013-seed-role-grants` | set-based inserts of the 96 default views and 39 extra grants |
| `014-guard-admin-role` | function `guard_admin_role()` and trigger `trg_roles_guard_admin` (`BEFORE UPDATE OR DELETE`, SQLSTATE 23001) |

The Admin id is written in four places that must stay equal: core `RoleRules.ADMIN_ID`, the `012` seed, the `013` seed and the `014` trigger. A persistence test compares them (core is a test-scope dependency there). The eight names appear in core and in `ck_role_grants_responsibility`; a test asserts the sets are equal.

**Endpoints** (all unauthenticated, `application/json`, errors `application/problem+json`):

| Method and path | Success | Notes |
| :-- | :-- | :-- |
| `GET /api/v1/responsibilities` | 200 array of `{name, implies}` | ordered by name ignoring case; any write method gets 405 |
| `GET /api/v1/roles` | 200 array of role bodies | ordered by name ignoring case, unpaged |
| `POST /api/v1/roles` | 201, `Location`, `ETag "1"` | body `{name, description}` only; `grants` or any extra property is a 400 with an `errors` entry |
| `GET /api/v1/roles/{roleId}` | 200 + `ETag` | 404 unknown |
| `PUT /api/v1/roles/{roleId}` | 200 + new `ETag` | optional `If-Match`; leaves grants untouched |
| `DELETE /api/v1/roles/{roleId}` | 204 | optional `If-Match`; Admin 409 |
| `PUT /api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}` | 200 role body | no request body; optional `If-Match`; idempotent |
| `DELETE /api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}` | 200 role body | optional `If-Match`; idempotent; Admin 409 |

**Role body:** `id`, `name`, `description`, `grants`, `effectiveGrants`, `createdAt`, `updatedAt`; each grant `{responsibility, environment: {id, name}}`. The version appears only as the quoted-decimal `ETag`. `RoleRequest` uses `@NotBlank`, `@Size(min = 3, max = 35)` and `@Pattern` from `RoleRules` for `name`, and `@NotBlank`, `@Size(max = 255)` and the NUL exclusion for `description`, as `WorkspaceRequest` does.

**Error mapping** added to `ApiExceptionHandler` (each a new core exception, a handler method and a `ProblemFactory` helper): `RoleNotFoundException` and `UnknownResponsibilityException` -> 404; `DuplicateRoleNameException`, `AdminRoleNameLockedException`, `AdminRoleDeletionException`, `AdminRoleGrantRemovalException` -> 409 with the `detail` text the spec names ("Admin cannot be deleted", "the name of Admin cannot be changed", "Admin cannot lose grants"); `ConcurrentRoleUpdateException` -> 409 `Concurrent update conflict`; precondition failures reuse `PreconditionFailedException("role")`.

**Repository additions in existing code:** `EnvironmentRepository.lockAll()` (`SELECT * FROM environments ORDER BY id FOR KEY SHARE`). No other existing code changes, apart from the `ApiExceptionHandler` extension, the `application.yml` codec limit and `docs/api/featurix.openapi.yaml`.

## Risks / Trade-offs

- [A grant added during an environment delete is lost silently on 200] -> Specified: the spec accepts delete 204 with add 200 or 404, and "no role holds a grant on that environment" afterwards. The collision test asserts both outcomes and the empty end state; clients that care re-read the role.
- [Grant removal protection for Admin is service-only, so a SQL writer can delete an Admin grant] -> A trigger on `role_grants` would block the specified environment cascade. Recorded as a known gap; the `roles` row itself is trigger-guarded. Revisit with enforcement.
- [Responsibility names exist in code and in a CHECK, so adding a ninth needs a migration] -> Intentional for a fixed list; a test compares the two sets so they cannot drift silently.
- [Pinned seed ids make the migration halt where a seeded environment was deleted before upgrade] -> The `HALT` message states the cause and that nothing was changed, as `005` does. Preferable to seeding wrong grants.
- [Roles read with a `LEFT JOIN` repeats the role columns per grant row] -> Volume is a handful of roles with at most a few dozen grants each; no paging is specified and none is added.
- [Create-role locks every environment `KEY SHARE`] -> Held for one short transaction; it blocks only a concurrent environment delete, which then cascades the new grants. Environment create and rename are not blocked.
- [The 256 KB behaviour is not yet verified] -> See the request-limit decision; a contract test is a task gate.
- [Interview Q22 left one phrase unresolved] -> See Open Questions.
- [Malformed `If-Match` is classified 412 before the unknown-role 404, because the shared `IfMatchHeader` parse runs first] -> Matches the existing three features; the spec's precedence scenarios use well-formed tags. Not changed here.

## Migration Plan

Deploy: ship the application with `005-create-roles.yaml` included; Liquibase applies `010` to `014` at startup in one run, each changeset in its own transaction. No data of the existing tables is altered. Existing environments keep working; roles are new endpoints only. If a seeded environment is missing, `012` halts before any role row is written and names the cause; fix and restart.

Rollback (each changeset has an explicit rollback, run in reverse order): `014` drops the trigger, then the function; `013` deletes the grants of the six pinned role ids; `012` deletes the six roles by pinned id (the trigger is already gone, so Admin can be deleted); `011` drops `role_grants`; `010` drops `roles`. The order matters: dropping the trigger first is what lets `012`'s rollback remove Admin. Rolling back drops every role and grant created after release, including user-made roles and edited seeded roles; that data loss is inherent to dropping the tables and is acceptable only because roles are not yet enforced or assigned anywhere. The rollback of `013`/`012` is by pinned id, so it is correct even if a seeded role was renamed. Rolling back the application version without the migration leaves tables that older code ignores; environment delete then still cascades, which older code does not depend on.

## Open Questions

1. **Last-Admin protection (owner Sambasiva Reddy):** deferred to the user-assignment change, as the proposal states. The user's confirmation of that deferral is still outstanding; it does not affect this design.
