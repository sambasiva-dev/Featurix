## Why

Featurix has environments, workflows, and workspaces, but no way to define the feature flags that the evaluation and dashboard work depends on. Teams need to create, find, and change flags that belong to a workspace and can be shared with other workspaces.

## What Changes

- **New Feature Flag API** at `/api/v1/features`: create, list (with a workspace filter), retrieve, and update. Delete is not in this change.
- **Fields:** `name` (3 to 64 characters; A-Z, a-z, 0-9, and `-`; no leading or trailing `-`; consecutive `-` allowed; stored and returned in uppercase), `description` (required, at most 255 characters), `workspaceId` (required; the owning workspace's UUID), `sharedWorkspaces` (optional list of workspace UUIDs), `type`, `value` (required), and `status` (boolean, default `false`).
- **Types:** BOOLEAN, ROLE-BASED, USER-BASED, JWT-CLAIM, HTTP-HEADER, REQUEST-BODY, and SCHEDULED. `value` is a required JSON object whose shape depends on the type:
  - BOOLEAN: `{"enabled": true|false}`.
  - ROLE-BASED: `{"roles": [...]}`, one or more non-blank names, deduplicated.
  - USER-BASED: `{"users": [...]}`, one or more non-blank names, deduplicated.
  - JWT-CLAIM: `{"claims": [{"name": "...", "value": "..."}]}`, one or more pairs.
  - HTTP-HEADER: `{"name": "...", "value": "..."}`, exactly one.
  - REQUEST-BODY: `{"expression": "<JSON expression text>"}`, exactly one. The only check is that it is non-blank; its syntax is not validated (decision D2).
  - SCHEDULED: `{"cron": "..."}`, one Unix 5-field cron expression, evaluated in UTC.
- **Uniqueness:** a flag name is unique within its owning workspace, enforced as the composite key `(workspaceId, name)`. Because names are stored in uppercase, this is effectively case-insensitive. The database key covers owned duplicates; the shared-in clash is checked by the service, so sharing does not take part in the database key. The same name may exist in different workspaces. A workspace sees each stored name at most once, across the flags it owns and the flags shared into it: a create, an owner change, a rename, or a share is refused with 409 when it would give the target workspace a second flag with that name (decision F1, superseding the owned-only narrowing of E1).
- **Type change:** `type` may change on update; the value must then match the new type.
- **Status:** settable on create and on update, defaults to `false`.
- **Workspace filter:** list accepts a `workspaceName` query parameter, matched by name, defaulting to `Global` when it is not passed. The filter is name-based while the body field is UUID-based. The default applies only to the filter and never to flag ownership. A `workspaceName` that matches no workspace returns 404 `UNKNOWN_WORKSPACE` (decision I1); an empty one returns 400.
- **Global:** a flag may be owned by Global. A flag is never shared with Global.
- **Workspace delete refusal:** a workspace delete is refused while any flag is shared with that workspace, and the refusal lists those flags. This mirrors the existing "in use" rules for workflows and environments.
- **Accepted choices (decision D3):** `DELETE /api/v1/features/{id}` returns 405; update is a full replacement including `workspaceId`, and an omitted `status` keeps its value; `sharedWorkspaces` keeps submitted order, and the list is ordered by name; ROLE-BASED, USER-BASED, and JWT-CLAIM arrays drop duplicates, keeping the first occurrence; error codes `GLOBAL_NOT_SHAREABLE`, `SHARED_WITH_OWNER`, and `DUPLICATE` are used for sharing rules; SCHEDULED cron is five fields with day of week 0 to 7, and month and day names are rejected; an empty `workspaceName` filter returns 400; request bodies are limited to 256 KB.
- **Round 7 decisions (F2 to F6):** an update that changes the owner or name re-checks every kept share, and a share to the new owner is refused with 400 `SHARED_WITH_OWNER`; a malformed `If-Match` on a flag update returns 412 before lookup; a workspace delete refused with no visible flag is retried up to 10 times, then returns 409 `Concurrent update conflict`; SCHEDULED cron ranges require start at or before end, and steps are at least 1; `sharedWorkspaces` holds at most 50 identifiers.
- **BREAKING:** none. Existing workspace and workflow contracts are unchanged, and no flags exist before this change, so the new delete refusal changes no existing data.

## Capabilities

### New Capabilities
- `feature-flags`: creating, listing, retrieving, and updating feature flags, including field and value validation per type, workspace ownership and sharing, name uniqueness per workspace, and the workspace filter.

### Modified Capabilities
- `workspaces`: a workspace delete is refused while the workspace owns or has shared with it any feature flag, with a 409 that lists those flags, and is retried up to 10 times on a concurrent race before a generic 409.

## Impact

- **Public REST contract:** new `/api/v1/features` endpoints (risk trigger). The update endpoint uses ETag and If-Match like the other APIs. The workspace delete path gains a 409 refusal.
- **Persistence (risk trigger):** a new Liquibase changeset adds a flag table with a JSONB `value` column, a join table for `sharedWorkspaces`, the `(workspaceId, name)` unique constraint, and CHECK constraints. The join table has foreign keys to workspaces with NO ACTION, so the database also refuses a workspace delete while a share exists. Mapping JSONB through R2DBC is new.
- **Modules:** `featurix-core` (flag model and per-type validation), `featurix-persistence` (entities, repository, migration), and `featurix-api` (controller, mapper, service). The dashboard is not touched.
- **Ledgers:** `docs/spec/` gains feature-flag rows; `docs/spec/workspaces.md` gains the delete refusal; `docs/spec/evaluation.md` gains a JWT-CLAIM row, which the ledger does not yet have.
- **Accepted risk (auth, RBAC, security):** the API is unauthenticated, matching the workspace, environment, and workflow APIs. Authentication is deferred to a later change. The user has explicitly accepted this risk trigger. Flag writes are therefore open to any caller until that change lands.

## Open Questions

These gaps were raised in the interview and are now answered (round 4, O1 to O4). Each decision is recorded below.

1. **Filter scope.** Does `workspaceName` return only flags owned by that workspace, or owned plus shared? **Answered (O1):** owned plus shared. The `workspaceName` filter returns flags the workspace owns plus flags shared with it.
2. **Unknown filter workspace.** Does a `workspaceName` that matches no workspace return 400 `UNKNOWN_WORKSPACE`, or an empty list? **Answered (O2), revised by I1:** 404 `UNKNOWN_WORKSPACE` on field `workspaceName`, not 400. An empty `workspaceName` stays 400.
3. **Owner deletion.** Is a workspace delete refused when it owns flags, as well as when flags are shared with it? The playback covered sharing only. **Answered (O3):** refused. A workspace that owns flags, or has flags shared with it, cannot be deleted; the 409 lists the blocking flags.
4. **Sharing edge rules.** Should a share be refused when it names the owning workspace, repeats a workspace, or names a workspace that already has a flag with the same name? **Answered (O4):** a share naming the owning workspace or repeating a workspace is refused with 400; a share into a workspace that already owns a flag with the same name is refused with 409.
5. **Reverse clash scope (D1, narrowed by E1, superseded by F1).** **Answered (F1, round 7):** a workspace sees each stored name at most once across its owned and shared-in flags. The composite key `(workspaceId, name)` covers owned duplicates in the database; the shared-in clash is checked by the service.

## Artifact Plan

<!-- Which post-apply artifacts this change produces. Keep all four rows and the Review Depth
     line verbatim -- downstream agents grep them. Decision is exactly one word: Include or
     Exclude. Reason is one line naming the risk trigger hit, or why none applies. Exclude means
     NO file is written at all, so that line is the entire record of the decision.
     final-code-review is not listed: it always runs, at the depth set below. -->

| Artifact | Decision | Reason |
| :-- | :-- | :-- |
| e2e-test | Include | Public REST contract change (risk trigger); journeys run against a deployed instance over HTTP. |
| performance-test | Include | Unpaged list with a new workspace filter over a new table with JSONB values; no latency target is stated yet, so SLIs must be set in the artifact. |
| business-specification | Include | New feature-flag capability and a workspace delete rule change; the living product ledger needs both. |
| system-architecture | Include | New table, JSONB column, join table, and migration (persistence risk trigger); the living architecture ledger needs the new inventory. |

**Review Depth:** escalated

<!-- focused   = diff-scope audit only (hunk-to-task, plan conformance, cited validation exists)
     standard  = full production-readiness review
     escalated = full review on the escalated (Opus) reviewer -->

Reason for `escalated`: the project rules require escalated depth for persistence schema or migrations (`openspec/config.yaml` rules, `proposal`). This change adds a Liquibase migration with a JSONB column and a join table. The accepted deferral of authentication also falls under the auth/RBAC/security escalated trigger. The user's acceptance of that risk does not lower the depth. Note: `final-code-review` is currently disabled (`AGENT.md`); its escalated run is deferred until the gate is re-enabled.
