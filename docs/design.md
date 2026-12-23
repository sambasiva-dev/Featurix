# Living Architecture Specification
> Authoritative structural map of the solution. Draw what EXISTS as live; draw planned components dashed and labelled PLANNED. Structural only: business behaviour lives in `docs/specification.md`.
> Split by component. Read the index, then only the files the change touches.

## Index — read only what the change touches
| File | Covers |
| :-- | :-- |
| `docs/design.md` (this file) | C1 context and C2 containers |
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
    Engineer([Engineering team]) -->|defines and promotes features| Featurix["Featurix platform - PLANNED"]
    Auditor([Auditor]) -->|reviews change history| Featurix
    App([Application using feature decisions]) -->|requests feature decisions| Featurix

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Featurix planned;
```

## 2. Containers (C2)

```mermaid
flowchart LR
    Team([Team member]) -->|uses| Dashboard["featurix-dashboard<br/>Vue 3 + Vite - PLANNED"]
    App([Application under management]) -->|uses| Starter["featurix-spring-boot-starter<br/>Auto-configuration + AOP SDK - PLANNED"]
    Dashboard -->|REST /api/v1| Api["featurix-api<br/>Spring WebFlux REST API - PLANNED"]
    Api -->|evaluates via| Core["featurix-core<br/>Evaluation engine + domain models - PLANNED"]
    Api -->|reads and writes via| Persistence["featurix-persistence<br/>R2DBC repositories + Liquibase migrations - PLANNED"]
    Persistence -->|persists to| Db[("PostgreSQL - PLANNED")]
    Starter -->|evaluates via| Core

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Dashboard,Api,Core,Persistence,Starter,Db planned;
```
