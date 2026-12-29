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
