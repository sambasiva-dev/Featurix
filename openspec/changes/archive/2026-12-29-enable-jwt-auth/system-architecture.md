# System Architecture: enable-jwt-auth

Structural impact of this change only. The merged, current picture is in `docs/design.md`, `docs/design/components.md`, `docs/design/platform.md` and `docs/design/featurix-api.md`. Facts come from `proposal.md`, `design.md` (including Spike results and JWKS observations), `tasks.md`, the code in `server/featurix-api/src/main/java/io/featurix/security/`, `docker-compose.yml`, `Dockerfile` and `docs/api/featurix.openapi.yaml`. Artifact Plan: system-architecture is **Include**. Review Depth: escalated.

## 1. System Context (C1)

Every `/api/v1` caller now presents a bearer token issued by an identity provider. The real provider is not chosen; a mock stands in for dev and test.

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP /api/v1 with Authorization Bearer token"| Featurix["Featurix platform<br/>environment, workflow, workspace, feature flag and role management live"]
    Client -->|"obtains a token, OAuth2 client credentials"| Idp(["Identity provider<br/>real provider not yet chosen"])
    Featurix -->|"fetches signing keys, JWKS over HTTP"| Idp
    Engineer([Engineering team]) -.->|"PLANNED: defines and promotes features"| Featurix
    Auditor([Auditor]) -.->|"PLANNED: reviews change history"| Featurix
    App([Application using feature decisions]) -.->|"PLANNED: requests feature decisions"| Featurix
```

## 2. Containers (C2)

New containers: the mock identity provider (dev and test only) and, in compose, the API container itself.

```mermaid
flowchart LR
    Client([API client]) -->|"HTTP /api/v1, port 8080, bearer token required"| Api
    Client -->|"GET /actuator/health, no token"| Api
    Client -->|"POST /featurix/token, host port 8081, dev and test only"| Mock
    subgraph Jvm ["featurix-api process"]
        Api["featurix-api<br/>Spring WebFlux REST API + security filter chain"]
        Persistence["featurix-persistence<br/>R2DBC repositories + Liquibase changelog"]
        Core["featurix-core<br/>Domain models"]
        Api --> Persistence
        Api --> Core
    end
    Api -->|"JWKS over HTTP, non-blocking, cached"| Mock["mock-oauth2-server 2.1.10<br/>dev and test only"]
    Persistence -->|"R2DBC, request paths"| Db[("PostgreSQL 16")]
    Api -->|"JDBC, Liquibase at startup only"| Db
    Api -.->|"production: JWKS over HTTP, PLANNED, real IdP unchosen"| RealIdp["Real identity provider - PLANNED"]

    Team([Team member]) -.-> Dashboard["featurix-dashboard<br/>Vue 3 + Vite - PLANNED"]
    Dashboard -.->|"REST /api/v1 - PLANNED"| Api
    App([Application under management]) -.-> Starter["featurix-spring-boot-starter<br/>Auto-configuration + AOP SDK - PLANNED"]
    Starter -.->|"evaluates via - PLANNED"| Core

    classDef planned stroke-dasharray:5 5,stroke:#888,fill:#fafafa;
    class Dashboard,Starter,RealIdp planned;
```

In `docker-compose.yml` the three services are `db`, `mock-oauth2-server` (host port 8081 to container 8080) and `featurix-api` (built from the new `Dockerfile`, port 8080). The API depends on `db` healthy and on the mock started; no healthcheck exists for the mock (its image has no shell) or for the API.

## 3. Components (C3)

The security filter chain sits in front of every controller.

```mermaid
flowchart TD
    subgraph ApiModule ["featurix-api"]
        Chain["SecurityConfiguration<br/>SecurityWebFilterChain, rules in order"]
        Dec["ReactiveJwtDecoder<br/>Nimbus, RS256, JWKS or discovery"]
        Val["Validators<br/>timestamp 60 s, issuer, AudienceValidator, TenantValidator"]
        Conv["RolesAuthorityConverter<br/>roles claim to authorities, exact match"]
        Props["SecurityProperties<br/>featurix.security.*, validated"]
        Entry["ProblemAuthenticationEntryPoint<br/>401"]
        Denied["ProblemAccessDeniedHandler<br/>403"]
        Writer["ProblemResponseWriter, FailureReasonMapper, FailureReason<br/>closed reason list for logs"]
        Factory["ProblemFactory<br/>unauthorized, forbidden"]
        Ctrls["Controllers<br/>environments, workflows, workspaces, features, roles, responsibilities"]
        Health["Actuator health<br/>no details"]
        Chain --> Dec
        Dec --> Val
        Chain --> Conv
        Chain -->|"no or bad token"| Entry
        Chain -->|"missing featurix-admin"| Denied
        Entry --> Writer
        Denied --> Writer
        Writer --> Factory
        Props --> Dec
        Props --> Val
        Props --> Conv
        Chain -->|"authorised"| Ctrls
        Chain -->|"GET health, open"| Health
    end
```

## 4. Data Model (C4)

No change. No table, migration, entity or messaging channel is added, changed or removed.

## 5. Inventories

### Persistence
No change.

### Messaging
No change.

### Interfaces
| Interface / endpoint | Method | Contract | Status |
| :-- | :-- | :-- | :-- |
| every `/api/v1/**` route | all | **Changed (breaking):** needs a valid bearer token; no token, or a token failing signature, issuer, `exp`/`nbf` (60 s leeway), audience or tenant, gives 401 `application/problem+json` with `WWW-Authenticate: Bearer` | live |
| `/api/v1/roles`, `/api/v1/roles/{roleId}` | POST, PUT, DELETE | **Changed:** also needs `featurix-admin` in the `roles` claim; a valid token without it gives 403 `application/problem+json` | live |
| `/api/v1/roles/{roleId}/grants/{responsibility}/environments/{environmentId}` | PUT, DELETE | **Changed:** needs `featurix-admin`; 403 otherwise | live |
| `/api/v1/roles`, `/api/v1/responsibilities` | GET | **Changed:** valid token only | live |
| `/actuator/health` | GET | **New:** open, no token, `{"status":"UP"}`, no details; 503 `DOWN` if a check fails | live |
| any other actuator path or unknown path | any | 401 without a token, then the normal 404 or 405 with one | live |
| `/v3/api-docs` | GET | not served (no springdoc): 401 without a token, 404 with one | not offered |

Checks run before body binding and lookup, so 401 and 403 precede 400, 404, 409 and 412.

### Configuration
| Setting | Required | Meaning |
| :-- | :-- | :-- |
| `featurix.security.issuer` (`FEATURIX_SECURITY_ISSUER`) | yes | exact expected `iss`; discovery base when no JWKS URI |
| `featurix.security.audience` (`FEATURIX_SECURITY_AUDIENCE`) | yes | single value the audience claim must contain |
| `featurix.security.tenant-id` (`FEATURIX_SECURITY_TENANT_ID`) | yes | single value the tenant claim must equal |
| `featurix.security.jwk-set-uri` (`FEATURIX_SECURITY_JWK_SET_URI`) | no | JWKS location; absent means OIDC discovery at the issuer |
| `tenant-claim`, `audience-claim`, `roles-claim` | no | claim names, defaults `tid`, `aud`, `roles` |

A missing required value stops start-up. Dev values live only in `application-local.yml`, compose and test configuration, never in `application.yml`.

## 6. Cross-Cutting Decisions

| Decision | Choice | Decided by |
| :-- | :-- | :-- |
| Auth | JWT resource server on Spring Security WebFlux; hand-built `NimbusReactiveJwtDecoder` with signature, issuer, timestamp, audience and tenant validators; local validation from the JWKS | design.md, Resource server with a hand-built decoder |
| Claims and settings | `featurix.security.*` record, validated, no defaults for issuer, audience, tenant; claim names configurable | design.md, Typed `featurix.security.*` properties |
| Compose issuer and JWKS split | `issuer` is the `iss` tokens carry (`http://localhost:8081/featurix`); `jwk-set-uri` is where the container reaches the keys (`http://mock-oauth2-server:8080/featurix/jwks`) | design.md, Issuer string and JWKS location are separate |
| Authorization | One ordered rule list in the filter chain, not method annotations, so 401 and 403 precede validation errors | design.md, Authorization is expressed in the filter chain |
| Roles to authorities | Empty prefix, exact case-sensitive match on `featurix-admin`; no stored-role lookup | design.md, Roles claim to authorities |
| 401 and 403 | Security handlers reuse `ProblemFactory` (`unauthorized`, `forbidden`); fixed text, no token or exception text | design.md, 401 and 403 are written by security handlers |
| Failure logging | WARN with request id, method, path and a reason from a closed set; never the token | design.md, Failure logging records a mapped reason |
| Actuator | `health` only, `show-details: never` | design.md, Actuator exposes health only |
| Package placement | `io.featurix.security` in `featurix-api`; no new module | design.md, Security code lives in a new package |
| No auth-off toggle | No `enabled` property and no profile-conditional security bean, in any profile | proposal.md (interview Q12); design.md |
| Test strategy | Testcontainers `mock-oauth2-server` 2.1.10 per JVM beside Postgres; runtime-generated RSA key set as the mock's initial key; local signing for negative cases; `AbstractApiIT` carries an admin token; contract tests on `bindToController` unchanged | design.md, Token strategy for tests |
| Local stack | Compose gains the mock and the API; new multi-stage `Dockerfile` (dev and test, not a hardened production image) | design.md, Compose adds mock-oauth2-server and featurix-api |
| Transport security | Unchanged: plain HTTP, TLS undecided; bearer tokens now cross it, so TLS in front of the API is a production precondition | Not yet decided (owner Sambasiva Reddy) |

## 7. Non-Functional Telemetry

Nothing was measured. No figure is recorded. Observed behaviour (not figures) from `JwksResilienceIT`:

- Keys cached after the first token survive an IdP outage: a token whose `kid` is cached is still accepted. No cache lifetime was measured or is claimed (about 10 s of test run observed).
- An unknown `kid` triggers a refetch. With the IdP down the caller gets 401, never 500, reason `invalid token`, and the cache is not damaged. With the IdP back, the new `kid` is accepted and the refetched set replaces the old one, so a retired `kid` then gets 401.
- The same `kid` with new key material is not refetched: 401, reason `invalid signature`. This arises only with the mock, which names its key after the issuer id.
- Cold start with the IdP down: the context starts, an authenticated route answers 401, `GET /actuator/health` answers 200 (the decoder is lazy).

## 8. Architecture Change Log

| Change | Date | Structural impact |
| :-- | :-- | :-- |
| enable-jwt-auth | 2026-12-29 | `io.featurix.security` filter chain, actuator health, mock IdP and API service in compose, new Dockerfile; every `/api/v1` route needs a bearer token; no persistence change |

## Open items

- **Real identity provider and claim shape unconfirmed** (owner: Sambasiva Reddy). Issuer, audience, tenant id and the roles claim name and shape must be confirmed before production. Claim names are configurable; Entra-style defaults are assumptions.
- **TLS in front of the API undecided** (owner: Sambasiva Reddy). Tokens travel over plain HTTP until it is decided.
