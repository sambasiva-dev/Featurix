# Interview: feature-flag-api (proposal, round 1)

Status: round 1 asked, awaiting answers. No answer is assumed. Gaps are recorded as open questions below.

Process note: `openspec instructions proposal --change feature-flag-api --json` was denied in this run, so the instruction text and template were not read. The rules used are `openspec/roles/product-engineer.md`, `openspec/config.yaml` (`rules.proposal`, `context`), and `openspec/standards.md`. Re-run the instructions call before drafting the proposal to confirm the template.

Request: "create feature flag API" (the user's message, verbatim per field below).

## User request (verbatim, round 1)

### Q1: Field 1, Name
**Checklist item:** name rules (length, character set, case, uniqueness)
**A:** "1. Name -> required with max 64 characters and min 3 characters and allow alphanumeric with - support. Feature flag name will be converted to capital letter and stored."

### Q2: Field 2, Description
**Checklist item:** description rules
**A:** "2. Description - required with max 255 characters."

### Q3: Field 3, workspaceName
**Checklist item:** workspace reference (owning workspace vs shared list)
**A:** "3. workspaceName - name of the workspace and it is mandatory."

### Q4: Field 4, sharing
**Checklist item:** sharing model
**A:** "4. A feature can be shared with one or more workspaces."

### Q5: Field 5, Type
**Checklist item:** type enumeration
**A:** "5. Type - feature flag type and required. Feature flag could be one of the types BOOLEAN, ROLE-BASED, USER-BASED, JWT-CLAIM, HTTP-HEADER, REQUEST-BODY, SCHEDULED."

### Q6: Field 6, Value
**Checklist item:** value shape per type; value persistence (JSONB)
**A:** "6. Value - based on type the value can be changed. Value could be JSONB object type. BOOLEAN type should allow only true or false value. ROLE-BASED should be one or more role names, USER-BASED should be one or more user names. JWT-CLAIM should be claim name and claim value with multiple. HTTP-HEADER should be one header name and value. SCHEDULED should be one cron expression. The value is required."

### Q7: Field 7, Status
**Checklist item:** status default and mutability
**A:** "7. Status - should be boolean with default false."

## From the repo

- **Name rules conflict.** Workspace and workflow names are 5 to 35 characters, allow spaces, and are stored exactly as submitted (`openspec/specs/workspaces/spec.md` "Workspace name rules"; `openspec/specs/workflows/spec.md` "Workflow name rules"). Environment names are 1 to 36, case-sensitive, stored as submitted (`openspec/specs/environments/spec.md`). The request's 3 to 64 characters, alphanumeric plus `-`, and uppercase storage match none of them. Surfaced, not resolved.
- **Uniqueness.** Workspace and workflow names are unique ignoring case, enforced by a unique expression index on `lower(name COLLATE "C")` (`docs/design/featurix-persistence.md`). Uppercase storage would make uniqueness exact on the stored value.
- **Workspace identity.** Workspaces have a UUID `id` and a name unique ignoring case. Every existing reference is by UUID (`defaultWorkflowId`, workflow `environmentIds`). The request's `workspaceName` is a name. Conflict on the reference convention.
- **Reserved workspace.** `Global` always exists, has a fixed UUID, and is "shared by the whole organization" (`openspec/specs/workspaces/spec.md` "Global workspace exists from the start"). Whether a flag can be shared with Global is not stated.
- **Workspace delete has no dependents today.** Only Global is protected. Adding flag sharing would add a new refusal to workspace delete, which is a delta to the workspaces spec.
- **Ledger wording.** `docs/specification.md` says workspaces "group feature toggles under a default workflow". The ledger implies toggles belong to a workspace but states no sharing rule.
- **Flag types in the ledger.** `docs/spec/evaluation.md` lists Boolean, Role-based, User-based, Request-header, Request-body, Scheduled, and Percentage rollout, all `planned`. It has no JWT-claim row. Percentage rollout is not in the request. A JWT-CLAIM row would be new ledger content. The ledger must stay non-technical.
- **No business component file for feature flags.** The closest are `docs/spec/evaluation.md` (types) and `docs/spec/workspaces.md` (grouping). The proposal must pick one.
- **JSONB is new.** PostgreSQL is accessed through Spring Data R2DBC with Liquibase migrations (`docs/design/featurix-persistence.md`). The schema ledger (`docs/design/data-model.md`) has only `uuid`, `varchar`, `bigint`, and `timestamptz`. No JSON column exists. A JSONB column needs a migration and an R2DBC JSON mapping. This is a persistence-schema risk trigger, so Review Depth must be at least `standard`, and `escalated` under the `rules.proposal` list.
- **Concurrency convention.** The existing three APIs use ETag and If-Match with 412 on stale and 409 on a duplicate name (`openspec/config.yaml` conventions). The request does not mention it.
- **Auth.** The workspace, environment, and workflow APIs are unauthenticated (each spec's "Unauthenticated access" requirement). Dashboard auth is Spring Security with JWT (`openspec/config.yaml` conventions). A write-capable flag API would be the first to need a role, which is an auth/RBAC risk trigger.
- **Environments.** The request has no environment field. Flags are not linked to environments, so a Status is one flag-wide value unless stated otherwise.
- **Repo state.** No application code exists (`AGENT.md`). `openspec/changes/feature-flag-api/` is an empty scaffold.

## Open questions (round 1)

Please answer by number. Most important first. The recommended option is marked.

1. **Sharing model.** Decides the request shape. The request makes `workspaceName` mandatory and also says the flag is shared with one or more workspaces.
   - A) `workspaceName` is the owning workspace; an optional `sharedWorkspaces` list adds more.
   - B) `workspaceName` is the list itself: one or more workspaces, no separate owner. **Recommended: B.** It matches "one or more" with one required field. Choose A only if the owner must control edits or deletes.

2. **Workspace reference.** Existing APIs use UUIDs; the request says name.
   - A) Accept the workspace name, matched case-insensitively, and reject an unknown name with 400. **Recommended**, since workspace names are unique ignoring case.
   - B) Accept the workspace UUID, matching the existing convention.
   - Also: may a flag be shared with `Global`? **Recommended: yes**, treated like any workspace.

3. **Name rules.** Confirm all three.
   - a) Allowed characters: A-Z, a-z, 0-9, and `-` only. **Recommended.** Or also allow spaces or underscores.
   - b) Hyphen edges: no leading or trailing `-`, consecutive `-` allowed. **Recommended**, matching the workspace rule.
   - c) Storage: uppercase on store and in responses, as requested. This is a deliberate exception to "stored as submitted". **Recommended: keep it and record the exception.** Duplicate names are then 409, case-insensitive by construction.

4. **Value shape per type.** The request gives no shape for REQUEST-BODY and no JSON layout for the others. Recommended shapes:
   - BOOLEAN: `{"enabled": true}`, only `true` or `false`.
   - ROLE-BASED: `{"roles": ["ADMIN", "BETA_TESTER"]}`, one or more non-blank names, deduplicated.
   - USER-BASED: `{"users": ["alice"]}`, same rules.
   - JWT-CLAIM: `{"claims": [{"name": "...", "value": "..."}]}`, one or more pairs.
   - HTTP-HEADER: `{"name": "...", "value": "..."}`, exactly one.
   - SCHEDULED: `{"cron": "..."}`, exactly one expression.
   - REQUEST-BODY: **not specified.** Give its shape and its meaning, for example `{"attribute": "...", "value": "..."}`.
   - Confirm the shapes above, or give your own.

5. **Cron dialect and timezone.** Spring/Quartz 6-field (seconds first) or Unix 5-field. The timezone should be UTC only (**recommended**, matching the ISO-8601 UTC convention) or a per-value zone.

6. **Lifecycle.**
   - a) Can `status` be set on create? **Recommended: yes**, optional, defaults to `false`, and also set on update.
   - b) Can `type` change on update? **Recommended: no.** Type and value shape stay fixed; create a new flag instead.
   - c) Is delete in this change? **Recommended: no**, create, read, and update only, with delete in a follow-up. If delete is in, may a shared flag be deleted? **Recommended: yes**, which removes its sharing links.
   - d) Should a workspace delete be refused while flags are shared with it? **Recommended: yes**, mirroring the workflow and environment "in use" rules. This changes the workspaces spec.

7. **Conventions and scope.** **Recommended:** REST API only, with the dashboard planned separately. Base path `/api/v1/feature-flags`, UUID identifiers, ETag and If-Match on update, RFC 7807 errors, and ISO-8601 UTC timestamps, all as in the other three APIs. Confirm or change.

8. **Authentication.** The workspace, environment, and workflow APIs are unauthenticated today.
   - A) Same as those for this change, with auth as a later change. **Recommended** for consistency, but it is a risk trigger, so please accept it explicitly.
   - B) Writes require a JWT with a named role. This needs the role names and an escalated review.

## Round 2 answers (verbatim)

### Q1: Sharing model
**A:** Option A -- workspaceName is the owning workspace; an optional sharedWorkspaces list adds more.

### Q2: Workspace reference
**A:** Option B -- accept the workspace UUID, matching the existing convention. Sharing with Global: not explicitly answered; record your assumption as YES (Global is shareable) and flag it in the playback for confirmation.

### Q3: Name rules
**A:** Option A -- only A-Z, a-z, 0-9 and `-`; no leading or trailing `-`; consecutive `-` allowed; stored and returned uppercase (recorded as a deliberate exception to "stored as submitted"). Treat all three sub-points as the recommended answers.

### Q4: Value shape per type
**A:** Confirmed shapes (BOOLEAN, ROLE-BASED, USER-BASED, JWT-CLAIM, HTTP-HEADER, SCHEDULED as recommended). REQUEST-BODY takes ONE input given as a JSON expression -- record it as `{"expression": "<JSON expression text>"}` and flag the exact shape as an assumption to confirm in the playback.

### Q5: Cron dialect and timezone
**A:** Unix 5-field cron. Timezone was not answered; record UTC only as your assumption and flag it.

### Q6: Lifecycle
**A:** a) status settable on create, defaults to false, and settable on update: YES. b) type CAN change on update (overrides recommendation). c) delete NOT in this change. d) refuse workspace delete while flags are shared with it: YES.

### Q7: Conventions and scope
**A:** As recommended, EXCEPT the base path is `/api/v1/features` (not `/api/v1/feature-flags`).

### Q8: Authentication
**A:** Option A -- unauthenticated like the other APIs; auth deferred to a later change. The user has explicitly accepted this risk trigger.

## Playback

Pending user confirmation. Ten lines or fewer.

1. Feature flags are managed through a REST API only, at `/api/v1/features`. The dashboard is out of scope. Requests are unauthenticated like the other three APIs; auth is deferred, and the user has accepted that risk.
2. Each flag has: `name` (3 to 64 characters; A-Z, a-z, 0-9, `-`; no leading or trailing `-`; stored and returned uppercase), `description` (required, at most 255), `workspaceName` (the owning workspace, required, holding the workspace UUID), `sharedWorkspaces` (optional list of workspace UUIDs), `type`, `value`, and `status`.
3. Types: BOOLEAN, ROLE-BASED, USER-BASED, JWT-CLAIM, HTTP-HEADER, REQUEST-BODY, SCHEDULED. `value` is required and is a JSON object per type with the shapes confirmed in Q4.
4. `status` is a boolean, default `false`, settable on create and on update.
5. `type` may change on update, and the value must then match the new type.
6. This change covers create, read, and update. Delete is not in this change.
7. A workspace delete is refused while any flag is shared with that workspace, and the refusal lists those flags. This follows the workflow and environment "in use" rules and changes the workspaces spec.
8. `value` is stored as JSONB through a new Liquibase migration. The change hits the persistence-schema and public-REST risk triggers.
9. Assumptions to confirm: (a) a flag may be shared with `Global`; (b) the REQUEST-BODY value is `{"expression": "<JSON expression text>"}`; (c) cron is Unix 5-field and evaluated in UTC only; (d) the field is named `workspaceName` but holds a UUID, so confirm whether it should be renamed `workspaceId`.
10. Please confirm or correct this playback and each assumption in item 9.

## Round 3 answers (verbatim)

Playback confirmed by the user. The user's answers, recorded as given:

### P1: Assumption (a), sharing with Global
**A:** No sharing with Global. A flag is NOT shared with Global.

### P2: Assumption (b), REQUEST-BODY shape
**A:** Yes -- REQUEST-BODY value is `{"expression": "<JSON expression text>"}`.

### P3: Assumption (c), cron and timezone
**A:** Yes -- cron is Unix 5-field, evaluated in UTC only.

### P4: Assumption (d), field name
**A:** Yes -- rename `workspaceName` to `workspaceId` on the create/update body (it holds the owning workspace UUID).

### P5: Name uniqueness key (additional instruction)
**A:** Keep feature-flag name uniqueness as a composite key of (workspaceId, name). Name is stored uppercase, so uniqueness is effectively case-insensitive within a workspace. Sharing does not participate in the key.

### P6: Workspace filter (additional instruction)
**A:** Add the workspace name as a filter on the APIs (list/query), defaulting to `Global` when the filter is not passed. Record this as a query parameter `workspaceName`, matched by name. Flag in the proposal that this filter is name-based while the body field is UUID-based, and that the default `Global` applies only to the filter, not to flag ownership.

Interpretation note (orchestrator, not the user's words): flags owned by Global are allowed; Global is never a sharing target.

## Round 4 answers (verbatim)

The user answered the four proposal open questions with the recommended options. Recorded as given:

### O1: Filter scope
**A:** `workspaceName` filter returns flags the workspace owns PLUS flags shared with it.

### O2: Unknown filter workspace
**A:** 400 `UNKNOWN_WORKSPACE`.

### O3: Owner deletion
**A:** A workspace delete is refused when it owns flags, as well as when flags are shared with it. The refusal (409) lists the blocking flags.

### O4: Sharing edge cases
**A:** A share is refused with 400 when it names the owning workspace or repeats a workspace; refused with 409 when a named workspace already has a flag with the same name.

## Round 5 answers (verbatim)

The user decided the two open gaps left by the specs and accepted the eight choices listed with them. Recorded as given:

### D1: Reverse name clash
**A:** Creating a flag in a workspace that already has a flag shared into it with the same name is refused with 409. Add a requirement and scenario(s) in specs/feature-flags/spec.md covering create (and update that would change workspaceId or name) for this case. Make it symmetric with the share clash rule (O4).

### D2: REQUEST-BODY expression
**A:** The check is non-blank only. No syntax or grammar validation. Make the spec say that explicitly.

### D3: Accepted choices
**A:** Accepted: all eight choices you listed (405 on DELETE; full-replacement update including workspaceId; submitted order for sharedWorkspaces and name order for list; first-occurrence dedupe for ROLE-BASED, USER-BASED, JWT-CLAIM; error codes GLOBAL_NOT_SHAREABLE, SHARED_WITH_OWNER, DUPLICATE; cron day-of-week 0-7 with month/day names rejected; empty workspaceName filter 400; 256 KB body limit). Record them in the spec where they are not already explicit, and in proposal.md if the proposal states them.

## Round 6 answers (verbatim)

### E1: Reverse clash scope (narrows D1)
**A:** "owned flags only" -- the reverse-clash rule compares against flags the workspace OWNS, not flags shared into it.

## Round 7 answers (verbatim)

### F1: Name uniqueness across owned and shared-in flags (supersedes E1)
**A:** Keep the name unique across OWNED and SHARED-IN flags. A workspace SHALL see each stored name at most once. Refusals (409 application/problem+json, change nothing):
  - create in W when W owns OR is shared-in a flag with the same stored name;
  - update that changes owner or name, so that the target workspace owns OR is shared-in a flag with that name (excluding the flag itself);
  - share of flag F into W when W owns OR already is shared-in a flag with F's name (excluding F itself, so re-sharing the same flag is not a clash with itself; a repeat share of the same flag is still the 400 repeat rule from O4).
  Remove the owned-only wording everywhere (requirement "Owned names stay unique through owner change, rename, and sharing", its scenarios, the precedence requirement, the list scenario that required two same-named flags to appear, the proposal uniqueness bullet, and the proposal open question 5). Replace with a requirement stating a workspace sees each name at most once, with scenarios for each path above, including the accepted case of a name in a different workspace and a re-share of the same flag rejected with 400.
  The list scenario "A workspace lists its owned flag and a same-named flag shared into it" must be removed or changed: under F1 it cannot occur.
  The composite key (workspaceId, name) on the owned table is still the DB backstop for owned duplicates; the shared-in clash is service-checked. State this explicitly.

### F2: Kept shares on owner or name change (S3)
**A:** on an update that changes the owner or name, every kept share is re-checked. A share to the new owner is refused (400 SHARED_WITH_OWNER). Add or confirm a scenario.

### F3: Malformed If-Match on flag update (S5)
**A:** a malformed If-Match on a flag update returns 412 before lookup. Add or confirm a scenario.

### F4: Workspace delete race (S6)
**A:** when a workspace delete is refused and the names query finds no flags (race), the service retries up to 10 times, then returns a generic 409. Add or confirm a scenario.

### F5: Cron ranges and steps (S7)
**A:** cron ranges require a <= b; steps must be at least 1. Add or confirm scenarios.

### F6: Shared-workspace list limit (S8)
**A:** sharedWorkspaces holds at most 50 workspace UUIDs; a longer list returns 400. Add a scenario.

## Round 8 answers (verbatim)

Reconciliation of one spec wording to the design. Recorded as given:

### G1: Delete-refusal retry trigger
**A:** Rewrite that wording to: when the refused delete's names query finds no blocking flag (the blocker was removed between the refusal and the read), the service retries up to 10 times, then returns 409 `Concurrent update conflict`. Remove the "created concurrently / not yet visible" cause. Update the matching scenario(s) so the trigger is "names query finds no blocking flag".

### G2: List ordering
**A:** List ordering is by stored name in ascending binary (code point) order, so the result is deterministic. Confirm the spec says so; if it only says "ascending by name", add "in binary code-point order".

### G3: Cron start-with-step form
**A:** Cron `5/15` form (start with step) is allowed, meaning start 5 to the field maximum with step 15, consistent with the a/n rule accepted in D10. Ensure the spec states it.

## Round 9 answers (verbatim)

### I1: OQ-2, unknown workspace name in the list
**A:** For OQ-2 I prefer to say 404 because the workspace is not found in the system.

## Round 9 answers (verbatim)

### H1: Workspace delete flow for WS-03 and WS-07
**A:** Keep existing delete flow; WS-03/WS-07 assert 404/412 with no row removed.
