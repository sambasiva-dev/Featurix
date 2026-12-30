# Design — retired items
Removed or superseded inventory rows. Never read for current structure.

| Retired | Change | File | Row |
| :-- | :-- | :-- | :-- |
| 2026-12-26 | environment-api | `featurix-core.md` | Evaluation engine and domain models — planned |
| 2026-12-26 | environment-api | `featurix-persistence.md` | R2DBC entities, repositories, and Liquibase migrations — planned |
| 2026-12-26 | environment-api | `featurix-api.md` | Spring WebFlux REST API — planned |
| 2026-12-26 | environment-api | `featurix-persistence.md` | `EnvironmentRepositoryCustom` / `Impl` — `DatabaseClient` SQL insert, conditional update and delete |
| 2026-12-26 | environment-api | `docs/design.md` | Module dependency `featurix-persistence` → `featurix-core` |
| 2026-12-29 | enable-jwt-auth | `platform.md` | Auth: "None: environment, workflow, workspace and feature flag endpoints are unauthenticated, and so are the role endpoints. Roles and per-environment grants are defined and recorded by role-api (live) but nothing enforces them. Spring Security with JWT and user-to-role assignment are PLANNED" (decided by environment-api, workflow-api, feature-flag-api, role-api) |
| 2026-12-29 | enable-jwt-auth | `platform.md` | Transport security: "Plain HTTP; no TLS configured in the application" (reworded; still undecided) |
| 2026-12-29 | enable-jwt-auth | `featurix-api.md` | Accepted: unauthenticated writes (FIT-ANON-01, FIT-ANON-02); any caller could create, rename, share or move a flag |
| 2026-12-29 | enable-jwt-auth | `featurix-api.md` | Authentication (feature-flag-api, proposal.md, accepted risk): feature flag endpoints are unauthenticated |
| 2026-12-29 | enable-jwt-auth | `docs/design.md` | C1 edges "unauthenticated" and "recorded only, not enforced" without a token; C2 had no identity provider or API compose service |
| 2026-12-30 | user-access-control | `platform.md` | Auth: "POST, PUT and DELETE under `/api/v1/roles/**` also need authority `featurix-admin` from the `roles` claim ... Stored roles and per-environment grants are still not consulted by tokens; user-to-role assignment is PLANNED" (decided by enable-jwt-auth) |
| 2026-12-30 | user-access-control | `platform.md` | Security settings: only `issuer`, `audience`, `tenant-id` required; claim names `tenant-claim`, `audience-claim`, `roles-claim` (no `identity-claim`, no `bootstrap-role`) |
| 2026-12-30 | user-access-control | `platform.md`, `data-model.md` | Feature flag name uniqueness `UNIQUE (workspace_id, name)` as `ux_feature_flags_workspace_name` (replaced by `ux_feature_flags_workspace_env_name`) |
| 2026-12-30 | user-access-control | `featurix-api.md` | Security rule "POST, PUT, DELETE on `/api/v1/roles/**` need authority `featurix-admin`" and known gap "Any valid token may call any non-role API" |
| 2026-12-30 | user-access-control | `docs/design.md`, `components.md` | C1 and C2 edge text "role writes need featurix-admin"; C3 edge "missing featurix-admin" to `ProblemAccessDeniedHandler` |
| 2026-12-30 | workspace-teams | `components.md`, `featurix-api.md`, `platform.md` | `FlagUpdateAccessManager` (chain manager for `PUT /features/{id}`, read `FeatureFlagRepository.findEnvironmentIdById`) and the chain rule `PUT /api/v1/features/{id}`, replaced by `FlagUpdateGuardFilter` and `AccessAuthorizer.placement` |
| 2026-12-30 | workspace-teams | `featurix-persistence.md` | `FeatureFlagRepository.findEnvironmentIdById` (replaced by `findPlacementById`) |
| 2026-12-30 | workspace-teams | `featurix-api.md`, `platform.md` | "Workspace writes are still open to any valid token"; Auth rule "workspace writes and every other read need only a valid token" |
