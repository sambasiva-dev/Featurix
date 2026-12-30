# Specification change log
| Date | Change | Summary |
| :-- | :-- | :-- |
| 2026-12-26 | environment-api | Environments can be listed, viewed, added, changed and removed; four provided at start. |
| 2026-12-27 | workflow-api | Workflows define an ordered path through existing environments; an environment used by a workflow cannot be removed. |
| 2026-12-28 | workspace-api | Workspaces group a team's feature toggles under a default workflow; a protected Global workspace; Standard Release is seeded; a workflow used as a workspace default cannot be removed. |
| 2026-12-28 | feature-flag-api | Feature flags are defined in a workspace, shared with others, and given a typed setting and an on/off status; a workspace in use by a flag cannot be removed. |
| 2026-12-29 | role-api | Roles with per-environment responsibilities, six provided roles and a protected Admin; removing an environment removes its responsibilities. |
| 2026-12-29 | enable-jwt-auth | Callers must prove who they are; only administrators change roles; health check stays open. Screens, role assignment, per-environment enforcement still planned. |
| 2026-12-30 | workspace-teams | Each workspace has one team giving its users role-based rights on that workspace's flags; flag moves and workspace changes now need rights (breaking). |
| 2026-12-30 | user-access-control | Users and per-environment role assignments; stored roles decide flag, environment, workflow, role and user changes; flags live in one environment. |
| 2026-12-30 | workspace-teams (correction) | A workspace team exists only to manage feature flags: workspace create, edit and delete and every team write need an administrator or a direct Manage-Workspace; Manage-Workspace held through a team grants nothing. |
