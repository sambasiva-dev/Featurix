## Why

Featurix can define environments but not the order in which a release moves through them, so there is no propagation path. A workflow records that path as a named, ordered sequence of existing environments.

## What Changes

- Add a Workflow REST API under `/api/v1/workflows`: list (all workflows, ordered by name, no paging), get, create, update (replaces name, description and the whole sequence) and delete, with ETag and optional `If-Match` (412 on a stale tag) as for environments.
- **Name:** required, 5 to 35 characters of English letters, digits, spaces and `-`, starting and ending with a letter or digit, unique ignoring case (409 on duplicate), stored as sent. Consecutive inner spaces or hyphens are allowed.
- **Description:** required, not blank, at most 255 characters, stored as sent.
- **Sequence:** an ordered list of two to ten environment IDs, no repeats. An unknown environment ID returns 400 pointing at that entry. Responses show each step's environment ID and current name, in order.
- An environment can appear in many workflows. Deleting a workflow deletes no environment.
- Errors and malformed requests follow the existing API conventions (RFC 7807 `application/problem+json`, unknown properties rejected).
- Change environment deletion: an environment used by any workflow can no longer be deleted; the response is 409 naming the workflows. A stale `If-Match` still returns 412. This is not treated as breaking, because no existing environment is in a workflow.
- An environment deletion that collides with a workflow save ends in a clear 4xx, never a 500 or a broken sequence. A workflow is saved completely or not at all.
- No sign-in or permission check, and no default workflow.
- Expected volume is low (tens of workflows), with no latency SLO. Sub-second p95 on local hardware is a target, not a measurement.
- **Out of scope:** promoting anything along a workflow, approval gates, per-project pipelines, audit history, dashboard and starter SDK.

## Capabilities

### New Capabilities
- `workflows`: listing, reading, creating, updating and deleting workflows, including name, description and sequence rules, error responses and ETag/If-Match concurrency.

### Modified Capabilities
- `environments`: "Delete an environment" refuses with 409 when the environment is used by a workflow.

## Impact

- **APIs:** new `/api/v1/workflows` contract. `DELETE /api/v1/environments/{environmentId}` gains a 409 response. `docs/api/featurix.openapi.yaml` needs both.
- **Code:** `featurix-core`, `featurix-persistence` and `featurix-api` gain workflow code; environment deletion and its error handling change.
- **Data:** a new Liquibase migration for workflows and their ordered steps, linked to the existing environments.
- **Product ledger:** `docs/spec/environments-pipelines.md` gains workflow definition; actual promotion and approval gates stay planned. BR-01 (seeded environments can be removed like any other) is now subject to the in-use refusal.
- **Risk triggers hit:** persistence schema or migrations, ETag/version concurrency behavior, public REST contract (not breaking). Not hit: evaluation or rollout math, auth/RBAC/security, audit-trail integrity, production configuration or secrets, PII.
- **Review:** `final-code-review` is currently disabled in `openspec/config.yaml`, so no review runs at the depth below unless it is re-enabled.

## Artifact Plan

<!-- Keep all four rows and the Review Depth line verbatim. Decision is exactly one word: Include or Exclude. Reason is one line. -->

| Artifact | Decision | Reason |
| :-- | :-- | :-- |
| e2e-test | Include | New public REST contract and a changed environment delete response need checking against the running API. |
| performance-test | Exclude | Low-volume administration with no latency SLO and no performance risk trigger. |
| business-specification | Include | Adds workflow definition and a new environment removal rule to the living product ledger. |
| system-architecture | Include | Schema migration, a new API surface and a new dependency of environment deletion on workflows. |

**Review Depth:** escalated
