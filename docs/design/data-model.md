# Data Model (C4)

One application table. Liquibase also keeps its own bookkeeping tables (`databasechangelog`,
`databasechangeloglock`).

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
```
