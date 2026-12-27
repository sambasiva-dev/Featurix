# Data Model (C4)

Three application tables: `environments`, `workflows` and `workflow_steps`. Liquibase also keeps its own bookkeeping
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
```
