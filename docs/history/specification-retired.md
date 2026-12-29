# Specification — retired items
Superseded journeys, rules and feature rows. Never read for current behaviour.

## Retired by environment-api (2026-12-26)
- Platform status: "PLANNED — nothing in Featurix is built yet; every capability below is planned."
- Platform note: "All feature rows in the component files under `docs/spec/` are marked `planned`."
- Environments and pipelines status: "`planned` — nothing is built yet."
- Feature row: Environment management — Define and manage environments and their stages — planned.
- Feature row: Concurrent-update safety — Prevent silent overwrites with version checks and conflict detection — planned.

## Retired by workflow-api (2026-12-27)
- Environments and pipelines header: "Environment management is delivered; promotion pipelines, approval gates, and version history are planned and not built."
- Business rule BR-01 (amended, same ID; the environment removal part is now subject to BR-14): "A new installation starts with four environments, with these name / description pairs: Dev / Development, Test / Test, Stage / Stage, Production / Production. They can be changed or removed like any other."
- Feature row: Concurrent-update safety — "in progress — delivered for environments only, when the user states the version they saw"

## Retired by workspace-api (2026-12-28)
- Business rule BR-21 (superseded by BR-23): "A new installation starts with no workflows."

## Retired by enable-jwt-auth (2026-12-29)

- BR-07, BR-19, BR-32, BR-53 (environment, workflow, workspace, feature flag): "can currently be viewed and managed/changed without signing in; temporary / accepted risk, until access control is delivered." Replaced by sign-in for every caller (BR-68 to BR-71).
- BR-63 (role-api): "Every provided role other than Admin can be changed, given or relieved of responsibilities, or removed. Once access control is delivered, only Admin may do this; until then anyone who can reach the platform can." Replaced by BR-71.
- BR-67 (role-api): "Roles can currently be viewed and managed without signing in, and they are only recorded: no part of the platform checks them yet. Temporary, until access control is delivered." Replaced by BR-68 to BR-71.
- OQ-1 (feature-flag-api): answered as "anyone who can reach the platform can change them; an accepted risk until access control is delivered." Replaced by the answer "any signed-in caller".

## Retired by role-api (2026-12-29)
- Open question OQ-6 (answered): "The request mentioned giving 'an option to manage the responsibilities'. Should users also be able to define or change responsibilities themselves?" Answered by the user: the eight responsibilities stay fixed and Admin manages only a role's responsibilities per environment; now stated in BR-55.
- Status wording for role definitions, fixed responsibilities, responsibilities per environment, provided roles, protected Admin, and environment removal clearing role responsibilities: "in progress — specified, not yet built" (now delivered).
