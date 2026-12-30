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
    Client([API client]) -->|"manages environments, workflows, workspaces and feature flags over HTTP, bearer token required"| Featurix["Featurix platform<br/>environment, workflow, workspace, feature flag and role management live"]
    Client -->|"defines roles and per-environment responsibilities over HTTP, bearer token required"| Featurix
    Admin([Administrator or bootstrap token]) -->|"registers users, assigns roles per environment, writes environments, workflows, workspaces and workspace teams over HTTP; stored roles decide who may write; a workspace team only grants flag rights on its own workspace's flags"| Featurix
    Client -->|"obtains a token, OAuth2 client credentials"| Idp(["Identity provider<br/>real provider not yet chosen, mock in dev and test"])
    Featurix -->|"fetches signing keys, JWKS over HTTP"| Idp
    Engineer([Engineering team]) -.->|"PLANNED: defines and promotes features"| Featurix
    Auditor([Auditor]) -.->|"PLANNED: reviews change history"| Featurix
    App([Application using feature decisions]) -.->|"PLANNED: requests feature decisions"| Featurix
```

## 2. Containers (C2)

`featurix-core` and `featurix-persistence` are libraries inside the `featurix-api` process. In `docker-compose.yml` the services are `db`, `mock-oauth2-server` (host port 8081) and `featurix-api` (built from `Dockerfile`).

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP /api/v1/environments, /api/v1/workflows, /api/v1/workspaces and /api/v1/features, port 8080, bearer token required"| Api
    Client -->|"GET /actuator/health, no token"| Api
    Client -->|"POST /featurix/token, host port 8081, dev and test only"| Mock
    subgraph Jvm ["featurix-api process"]
        Api["featurix-api<br/>Spring WebFlux REST API + security filter chain, access managers, flag-create and flag-update guard filters, workspace team API"]
        Persistence["featurix-persistence<br/>R2DBC repositories + Liquibase changelog 001 to 008"]
        Core["featurix-core<br/>Domain models"]
        Api --> Persistence
        Api --> Core
    end
    Client -->|"HTTP /api/v1/roles, /api/v1/responsibilities and /api/v1/users, bearer token required; role, user, environment and workflow writes need an administrator; workspace writes need an administrator or Manage-Workspace"| Api
    Api -->|"JWKS over HTTP, non-blocking, cached"| Mock["mock-oauth2-server 2.1.10<br/>dev and test only"]
    Api -.->|"production JWKS over HTTP - PLANNED"| RealIdp["Real identity provider - PLANNED"]
    Persistence -->|"R2DBC, request paths, one access lookup per guarded request"| Db[("PostgreSQL 16")]
    Api -->|"JDBC, Liquibase at startup only"| Db

    Team([Team member]) -.-> Dashboard["featurix-dashboard<br/>Vue 3 + Vite - PLANNED"]
    Dashboard -.->|"REST /api/v1 - PLANNED"| Api
    App([Application under management]) -.-> Starter["featurix-spring-boot-starter<br/>Auto-configuration + AOP SDK - PLANNED"]
    Starter -.->|"evaluates via - PLANNED"| Core

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Dashboard,Starter,RealIdp planned;
```
