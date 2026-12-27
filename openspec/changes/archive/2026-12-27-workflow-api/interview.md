# Interview — workflow-api

## From the repo

- `openspec/specs/` holds one capability, `environments`. No capability covers workflows or pipelines.
- "Delete an environment" (`openspec/specs/environments/spec.md`) succeeds for any existing environment, subject to `If-Match`. `EnvironmentService.delete` has no in-use check. Refusing a delete therefore changes a requirement of `environments`.
- Environment names are 1 to 36 characters and unique case-sensitively; descriptions are optional, at most 500 characters.
- The existing API uses `/api/v1`, UUID identifiers, ISO-8601 UTC timestamps, RFC 7807 errors, ETag with optional `If-Match` (412 stale, 409 duplicate name), strict rejection of unknown properties, and no authentication (temporary, BR-07).
- The environments table is created by Liquibase changelog `001-create-environments.yaml`.
- `docs/spec/environments-pipelines.md` lists "Promotion pipelines" (promote a feature through environments) as planned. BR-01 says seeded environments can be removed like any other.
- README "Workflow & Environment Pipelines" mentions per-project pipeline stages, promotion, approval gates and promotion audit. No project concept exists in the code.
- `openspec/config.yaml`: final-code-review is currently disabled.

## Questions and answers

### Q1: What is requested for this change?
**A:** create workflow api. This workflow is used to create the propagation path. It required workflow name and description as mandatory. Workflow name should be unique and accept alpha numeric with space or - symbals with max 35 characters and min 5 characters. description field could be upto max 255 characters and required field. Also need required workflow sequence of environments to find the propagation path. These environments should line to environments and encironment should be unique in the sequence.

### Q2: What happens when someone deletes an environment that a workflow uses? 1. Refuse with 409 (recommended), response names the workflows. 2. Remove it from the workflows. Which do you want, and are any of the defaults wrong?

Defaults shown with the question:
- Environment delete currently always succeeds (if it exists and version matches); a DB foreign key alone would probably surface as a 500. Workflow writes are multi-row and need a transaction.
- Operations: list, get, create, update, delete at /api/v1/workflows with ETag/If-Match like environments.
- Name: English letters, digits, spaces and `-`; 5-35; must start and end with a letter or digit.
- Name uniqueness: ignores case (note environment names are case-sensitive).
- Description: required, not blank, at most 255.
- Sequence: ordered list of environment IDs, at least 2, no repeats.
- Unknown environment ID: 400 pointing at that entry.
- Response: each step shows environment ID and name, in order.
- An environment can appear in many workflows.
- Out of scope: actual promotion, approval gates, per-project pipelines mentioned in README.

**A:** 1

### Q3: The 409 refusal modifies the `environments` capability; `workflows` is a new capability; a concurrent environment delete vs workflow save must give a clear 4xx not 500. You didn't mention changes to the defaults, so I'd write them into the proposal as listed, including case-insensitive names and a minimum of 2 environments. Shall I create the workflow-api change and write proposal.md?
**A:** yes

## Recommended values, not yet confirmed

Not asked individually. Each follows the `environments` precedent or is a proposed default. They become confirmed only if the playback is confirmed.

- R1 Security: no sign-in or permission check, as for environments.
- R2 Audit: no change history; it belongs to the audit-history change.
- R3 Volume and latency: low-volume administration (tens of workflows); no latency SLO; sub-second p95 locally is an unmeasured target.
- R4 Sequence size: no maximum.
- R5 Seed data: no default workflow.
- R6 Listing: all workflows, ordered by name, no paging.
- R7 Update: replaces name, description and the whole sequence.
- R8 Text: name and description are stored as submitted; consecutive inner spaces or hyphens are allowed.
- R9 Environment delete: a stale `If-Match` still returns 412; otherwise an environment in use returns 409. Renaming an environment in use is allowed and workflows show the new name. Deleting a workflow frees its environments and deletes none.
- R10 Compatibility: the new 409 is not treated as breaking, because no existing environment is in a workflow.
- R11 Risk triggers: persistence schema or migrations, ETag/version concurrency, public REST contract. Not hit: evaluation or rollout math, auth, audit trail, production configuration or secrets, PII.
- R12 Artifact Plan: e2e-test Include, performance-test Exclude, business-specification Include, system-architecture Include. Review Depth escalated.

## Playback

1. New `workflows` capability: list (by name, no paging), get, create, update (full replace), delete at `/api/v1/workflows`, with ETag and optional `If-Match` as for environments.
2. Name: required, 5-35 of English letters, digits, spaces, `-`; starts and ends with a letter or digit; unique ignoring case; stored as sent.
3. Description: required, not blank, at most 255. No history, no seeded workflow, no sign-in.
4. Sequence: ordered environment IDs, at least 2, no maximum, no repeats; unknown ID gives 400 on that entry; responses show ID and current name per step.
5. Environments can be shared by workflows. Deleting one in use gives 409 naming the workflows (stale `If-Match` still 412); not treated as breaking.
6. A concurrent environment delete and workflow save ends in a clear 4xx, never a 500 or a broken sequence.
7. Out of scope: promotion, approval gates, per-project pipelines, audit history, dashboard, SDK.
8. Low volume, tens of workflows; no latency SLO.
9. Risks: schema migration, ETag concurrency, public API. Plan: e2e, business spec, architecture Include; performance Exclude.
10. Review Depth escalated (the final code review is currently disabled, so no review runs unless you re-enable it).

### Playback confirmation
**A:** confirm

The playback relayed to the user matched the one above, with the items not previously discussed marked as new, and stated that the final code review is disabled and will not run unless re-enabled. The recommended values R1-R12 are treated as confirmed to the extent the playback states them.

## Open questions

None open.

### Q4: (OQ1, raised while writing specs) Should renaming an environment change the `ETag` and `updatedAt` of workflows that use it?
The user was told the consequence: a workflow can show the new environment name under an unchanged `ETag`. Recommended: no.

**A:** no

OQ1 is closed. The other spec additions were listed to the user, who asked for no changes.

### Q5: Do you accept these points raised by the design, beyond the specs?
1. U+0000 in a description is rejected with 400.
2. The default 256 KB request limit caps the "no maximum" sequence at several thousand entries, to be tested (an oversized body gets 4xx, never 500).
3. Supplementary characters such as emoji may count as 2 of the 255 description characters.
4. An environment delete that keeps colliding with workflow saves gets, after 10 retries, a concurrent-update 409 naming no workflow.
5. Update error precedence: invalid body, unknown workflow, stale ETag, bad environment, duplicate name.

Also shown, the rollback risk: while the new tables remain, the previous build returns 500 when deleting an environment that a workflow uses.

**A:** accept all

Points 1-5 are written into the spec deltas. The rollback risk is a deployment matter and stays in design.md (Migration Plan).

### Q6: The test plan found gaps. Do you accept these four?
1. An update with a malformed `If-Match` on an unknown workflow returns 412, as environments do (an exception to the error precedence).
2. A workflow deleted while an update with `If-Match` is running returns 404.
3. An unknown environment ID listed twice: the first entry is reported as unknown environment, the later one as duplicate.
4. Add a scenario where a write fails partway and nothing is saved ("saved completely or not at all").

**A:** yes

All four are written into `specs/workflows/spec.md`.

Note: the spec also states that deleting an unknown workflow with a malformed `If-Match` returns 412. This was not asked separately; it follows from accepted point 1, the design, and existing environment behaviour. The user is being told.
