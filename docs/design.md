# Living Architecture Specification
> Authoritative structural map of the solution. Draw what EXISTS as live; draw planned components dashed and labelled PLANNED. Structural only: business behaviour lives in `docs/specification.md`.
> Split by component. Read the index, then only the files the change touches.

## Index — read only what the change touches
| File | Covers |
| :-- | :-- |
| `docs/design.md` (this file) | C1 context and C2 containers |
| `docs/design/components.md` | C3 component diagram |
| `docs/design/data-model.md` | C4 data model |
| `docs/design/platform.md` | Shared inventory and cross-cutting decisions |
| `docs/design/telemetry.md` | Non-functional telemetry |
| `docs/design/featurix-core.md` | featurix-core: evaluation engine and domain models |
| `docs/design/featurix-persistence.md` | featurix-persistence: R2DBC entities, repositories, and Liquibase migrations |
| `docs/design/featurix-api.md` | featurix-api: Spring WebFlux REST API |
| `docs/design/featurix-spring-boot-starter.md` | featurix-spring-boot-starter: auto-configuration and AOP SDK |
| `docs/design/featurix-dashboard.md` | featurix-dashboard: Vue 3 + Vite dashboard |
| `docs/history/design-change-log.md` | One row per change. Never read for current structure |
| `docs/history/design-retired.md` | Removed inventory. Never read for current structure |

## 1. System Context (C1)

```mermaid
flowchart LR
    Client([API client]) -->|"manages environments, workflows, workspaces and feature flags over HTTP, unauthenticated"| Featurix["Featurix platform<br/>environment, workflow, workspace and feature flag management live"]
    Client -.->|"PLANNED (role-api, not built): defines roles and per-environment responsibilities, recorded only, not enforced"| Featurix
    Engineer([Engineering team]) -.->|"PLANNED: defines and promotes features"| Featurix
    Auditor([Auditor]) -.->|"PLANNED: reviews change history"| Featurix
    App([Application using feature decisions]) -.->|"PLANNED: requests feature decisions"| Featurix
```

## 2. Containers (C2)

`featurix-core` and `featurix-persistence` are libraries inside the `featurix-api` process.

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP /api/v1/environments, /api/v1/workflows, /api/v1/workspaces and /api/v1/features, port 8080"| Api
    subgraph Jvm ["featurix-api process"]
        Api["featurix-api<br/>Spring WebFlux REST API"]
        Persistence["featurix-persistence<br/>R2DBC repositories + Liquibase changelog"]
        Core["featurix-core<br/>Domain models"]
        Api --> Persistence
        Api --> Core
    end
    Client -.->|"PLANNED (role-api, not built): HTTP /api/v1/roles and /api/v1/responsibilities"| Api
    Persistence -->|"R2DBC, request paths"| Db[("PostgreSQL 16")]
    Api -->|"JDBC, Liquibase at startup only"| Db

    Team([Team member]) -.-> Dashboard["featurix-dashboard<br/>Vue 3 + Vite - PLANNED"]
    Dashboard -.->|"REST /api/v1 - PLANNED"| Api
    App([Application under management]) -.-> Starter["featurix-spring-boot-starter<br/>Auto-configuration + AOP SDK - PLANNED"]
    Starter -.->|"evaluates via - PLANNED"| Core

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Dashboard,Starter planned;
```
