# Data Model (C4)

Four application tables: `environments`, `workflows`, `workflow_steps` and `workspaces`. Liquibase also keeps its own bookkeeping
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
```

`workspaces` is created by changeset `004-create-workspaces` (file `003-create-workspaces.yaml`). Changeset `005` seeds the
`Standard Release` workflow (with its four steps) and changeset `006` seeds the `Global` workspace, both with fixed
identifiers and the timestamp `2026-12-28T00:00:00Z`. Changeset `007` adds the guard trigger last. The `Global` row
cannot be deleted or re-identified by any writer: `trg_workspaces_guard_global` raises SQLSTATE 23001. Its name is
exactly `Global`, and every other row's name is refused if it equals `global` ignoring ASCII case
(`ck_workspaces_global_name`). `TRUNCATE` is not a row delete and bypasses the trigger; the test fixtures reset with it.
The foreign key to `workflows` is `NO ACTION`, so a workflow named by a workspace cannot be deleted.
