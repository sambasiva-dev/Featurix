# Data Model (C4)

Eleven application tables: `environments`, `workflows`, `workflow_steps`, `workspaces`, `feature_flags`, `feature_flag_shares`, `roles`, `role_grants`, `users`, `user_role_assignments` and `workspace_team_assignments`. Liquibase also keeps its own bookkeeping
tables (`databasechangelog`, `databasechangeloglock`).

```mermaid
erDiagram
    ENVIRONMENTS {
        uuid id PK "UUIDv7 from the application, no default"
        varchar name UK "max 36, not null, case-sensitive"
        varchar description "max 500, nullable"
        bigint version "not null, default 1"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    WORKFLOWS {
        uuid id PK "UUIDv7 from the application, no default"
        varchar name "5 to 35 characters, not null, CHECK ck_workflows_name, unique ignoring case via lower(name COLLATE C) index"
        varchar description "max 255, not null, CHECK ck_workflows_description (not blank)"
        bigint version "not null, default 1"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    WORKFLOW_STEPS {
        uuid workflow_id PK, FK "cascade from workflows"
        integer position PK "not null, check position >= 0"
        uuid environment_id FK "not null, NO ACTION, unique with workflow_id"
    }
    WORKFLOWS ||--o{ WORKFLOW_STEPS : "ordered steps, deleted with workflow"
    ENVIRONMENTS ||--o{ WORKFLOW_STEPS : "used by, delete refused while referenced"
    WORKSPACES {
        uuid id PK "UUIDv7 from the application, no default; the Global row has a fixed id"
        varchar name "5 to 35 characters, not null, CHECK ck_workspaces_name, unique ignoring case; CHECK ck_workspaces_global_name reserves Global"
        varchar description "max 255, not null, CHECK ck_workspaces_description (not blank)"
        uuid default_workflow_id FK "not null, NO ACTION, indexed"
        bigint version "not null, default 1"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    WORKFLOWS ||--o{ WORKSPACES : "default of, delete refused while referenced"
    FEATURE_FLAGS {
        uuid id PK "UUIDv7 from the application, no default"
        uuid workspace_id FK "not null, NO ACTION; owning workspace"
        uuid environment_id FK "not null, NO ACTION, indexed (ix_feature_flags_environment); immutable through the API"
        varchar name "3 to 64 characters stored uppercase, not null, CHECK ck_feature_flags_name, UNIQUE with workspace_id and environment_id (ux_feature_flags_workspace_env_name)"
        varchar description "max 255, not null, CHECK ck_feature_flags_description (not blank)"
        varchar type "not null, CHECK ck_feature_flags_type (seven type names)"
        jsonb value "not null, CHECK ck_feature_flags_value (JSON object); per-type shape checked by core"
        boolean status "not null, default false"
        bigint version "not null, default 1"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    FEATURE_FLAG_SHARES {
        uuid feature_flag_id PK, FK "cascade from feature_flags"
        integer position PK "not null, CHECK ck_feature_flag_shares_position (zero or more)"
        uuid workspace_id FK "not null, NO ACTION; UNIQUE with feature_flag_id; CHECK ck_feature_flag_shares_not_global"
    }
    WORKSPACES ||--o{ FEATURE_FLAGS : "owns, delete refused while referenced"
    WORKSPACES ||--o{ FEATURE_FLAG_SHARES : "shared into, delete refused while referenced"
    FEATURE_FLAGS ||--o{ FEATURE_FLAG_SHARES : "shared as, cascade from flag"
    ROLES {
        uuid id PK "UUIDv7 from the application, no default; the six seeded roles have pinned ids; Admin has a fixed id"
        varchar name "3 to 35 characters, not null, CHECK ck_roles_name (A-Z a-z 0-9 hyphen), unique ignoring case via lower(name COLLATE C) index"
        varchar description "max 255, not null, CHECK ck_roles_description (not blank)"
        bigint version "not null, default 1"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    ROLE_GRANTS {
        uuid role_id PK, FK "cascade from roles"
        varchar responsibility PK "max 32, CHECK ck_role_grants_responsibility (eight names)"
        uuid environment_id PK, FK "cascade from environments, indexed"
    }
    ROLES ||--o{ ROLE_GRANTS : "explicit grants, deleted with role"
    ENVIRONMENTS ||--o{ ROLE_GRANTS : "granted on, grants deleted with environment"
    ENVIRONMENTS ||--o{ FEATURE_FLAGS : "flag lives in, delete refused while referenced"
    USERS {
        uuid id PK "UUIDv7 from the application, no default"
        varchar identity UK "max 255, not null, CHECK ck_users_identity (not blank), unique ux_users_identity, exact case-sensitive match; no version column"
        timestamptz created_at "not null"
        timestamptz updated_at "not null"
    }
    USER_ROLE_ASSIGNMENTS {
        uuid user_id PK, FK "cascade from users"
        uuid role_id PK, FK "cascade from roles, indexed"
        uuid environment_id PK, FK "cascade from environments, indexed"
    }
    USERS ||--o{ USER_ROLE_ASSIGNMENTS : "assigned, deleted with user"
    ROLES ||--o{ USER_ROLE_ASSIGNMENTS : "held as, deleted with role"
    ENVIRONMENTS ||--o{ USER_ROLE_ASSIGNMENTS : "scoped to, deleted with environment"
    WORKSPACE_TEAM_ASSIGNMENTS {
        uuid workspace_id PK, FK "cascade from workspaces"
        uuid user_id PK, FK "cascade from users, indexed"
        uuid role_id PK, FK "cascade from roles, indexed; CHECK ck_workspace_team_assignments_not_admin"
        uuid environment_id PK, FK "cascade from environments, indexed"
    }
    WORKSPACES ||--o{ WORKSPACE_TEAM_ASSIGNMENTS : "team of, deleted with workspace"
    USERS ||--o{ WORKSPACE_TEAM_ASSIGNMENTS : "member, deleted with user"
    ROLES ||--o{ WORKSPACE_TEAM_ASSIGNMENTS : "held as, deleted with role"
    ENVIRONMENTS ||--o{ WORKSPACE_TEAM_ASSIGNMENTS : "scoped to, deleted with environment"
```

**workspace-teams (live):** `workspace_team_assignments` is created by changelog `008-create-workspace-team-assignments.yaml`, one changeset `018-create-workspace-team-assignments` (rollback drops the table and every team assignment; no data migration). A workspace's team has no row, id or name: it is the set of rows for that `workspace_id`, so every existing workspace, `Global` included, starts with an empty team. All four foreign keys (`fk_workspace_team_assignments_workspace`, `_user`, `_role`, `_environment`) cascade, so deleting a workspace, user, role or environment removes exactly its team rows in the same statement. A workspace delete refused by the flag foreign keys (`NO ACTION`, SQLSTATE 23503) aborts the statement and keeps the team rows; the cascade keys never raise 23503, so the 409 mapping is unchanged. `ck_workspace_team_assignments_not_admin` refuses the fixed `Admin` id `fb7de667-1ce0-42a8-9cf3-1f6b48bde174` (written now in core `RoleRules.ADMIN_ID` and changesets 012, 013, 014 and 018). Indexes on `user_id` (access query and user cascade), `role_id` and `environment_id` (cascade scans); the key leads with `workspace_id`. A team row never changes `workspaces` or `users` (no version or timestamp moves).

**user-access-control (live):** `users` and `user_role_assignments` are created by changelog `006-create-users.yaml`: `015-create-users` and `016-create-user-role-assignments`, each with a rollback (016 then 015 drops both tables and every user and assignment). All three assignment foreign keys (`fk_user_role_assignments_user`, `_role`, `_environment`) cascade, so deleting a user, a role or an environment removes its assignments in the same statement; an environment delete refused by `fk_workflow_steps_environment` or `fk_feature_flags_environment` aborts the statement and removes none. `Admin` is recognised by role id (`RoleRules.ADMIN_ID`), never by grants, so the assignment's environment has no narrowing effect for it. Changelog `007-feature-flag-environment.yaml`, changeset `017-place-feature-flags-in-environments`, is one atomic changeset: `HALT` precondition (seeded `Dev`, id `01a2afa5-ac00-7000-9573-f3341b7b3b4e`, exists or no flag exists, message says nothing was changed), add nullable `environment_id`, set every flag to `Dev`, set NOT NULL, add FK and index, drop `ux_feature_flags_workspace_name` and add `ux_feature_flags_workspace_env_name`. Rollback restores the old key and fails, changing nothing, if one workspace now holds the same name in two environments; it discards each flag's environment.

**role-api (live):** `roles` and `role_grants` are created by changelog `005-create-roles.yaml`: `010-create-roles`, `011-create-role-grants`, `012-seed-roles` (six roles, pinned ids, `2026-12-29T00:00:00Z`, `HALT` precondition on the four pinned environment ids), `013-seed-role-grants` (96 default views and 39 further grants, set-based, 135 rows) and `014-guard-admin-role` (trigger `trg_roles_guard_admin`, SQLSTATE 23001, on the `roles` row only). Only explicit grants are stored; implied grants are computed. `role_grants` has no trigger: one would block the environment cascade, so refusing the loss of an Admin grant is a service rule only. That known gap is pinned by `RoleDatabaseRulesIT.databaseAllowsDeletingAnAdminGrant`: a SQL writer can delete an Admin grant. Both foreign keys cascade, so deleting an environment or a role removes its grants in the same statement; a delete refused by `fk_workflow_steps_environment` aborts the statement and removes none. Seeds reference the seeded environments by pinned id, never by name, so a rename of `Dev` keeps its grants. The Admin id `fb7de667-1ce0-42a8-9cf3-1f6b48bde174` is written in core `RoleRules.ADMIN_ID` and changesets 012, 013 and 014; `RoleMigrationIT` checks that all agree. Rollback runs 014, 013, 012, 011, 010 and drops every role and grant, including ones users created.

`workspaces` is created by changeset `004-create-workspaces` (file `003-create-workspaces.yaml`). Changeset `005` seeds the
`Standard Release` workflow (with its four steps) and changeset `006` seeds the `Global` workspace, both with fixed
identifiers and the timestamp `2026-12-28T00:00:00Z`. Changeset `007` adds the guard trigger last. The `Global` row
cannot be deleted or re-identified by any writer: `trg_workspaces_guard_global` raises SQLSTATE 23001. Its name is
exactly `Global`, and every other row's name is refused if it equals `global` ignoring ASCII case
(`ck_workspaces_global_name`). `TRUNCATE` is not a row delete and bypasses the trigger; the test fixtures reset with it.
The foreign key to `workflows` is `NO ACTION`, so a workflow named by a workspace cannot be deleted.

Feature flag tables are created by changelog `004-create-feature-flags.yaml`: changeset `008-create-feature-flags` (table, owner foreign key, `UNIQUE (workspace_id, name)`, CHECKs) and changeset `009-create-feature-flag-shares` (join table, its keys and CHECKs). Rollback runs 009, then 008, and deletes every flag and share.

- A flag belongs to exactly one owner and one environment. `UNIQUE (workspace_id, environment_id, name)` (since user-access-control; it replaced `UNIQUE (workspace_id, name)`) covers owned duplicates within an environment only. A flag shared into a workspace is not in that key, so the database does not refuse a shared-in clash (PIT-KEY-01).
- `feature_flag_shares` is the join table. Its primary key `(feature_flag_id, position)` keeps the submitted order. Its foreign key to `feature_flags` cascades; its foreign key to `workspaces` is NO ACTION, so the database refuses a workspace delete while a share exists.
- The owner-not-in-list rule, the 50-entry cap and the visible-name rule are service checks. A database check cannot reference other rows without a trigger.
