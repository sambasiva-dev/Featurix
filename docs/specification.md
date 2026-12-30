# Living Product Specification
> Rolling, cumulative product ledger, split by business component. Blend each change into the component file it touches.
> ENTIRELY NON-TECHNICAL: never name a datastore, service, endpoint, table, queue, or topic here.
> Retire, don't mark: a superseded item moves to `docs/history/specification-retired.md` and leaves the live file.

## Index — read only the component you touch
| File | Covers |
| :-- | :-- |
| `docs/specification.md` (this file) | Platform overview and shared planned work |
| `docs/spec/evaluation.md` | Multi-strategy feature evaluation |
| `docs/spec/environments-pipelines.md` | Environments, workflows, promotion pipelines, and approval gates |
| `docs/spec/workspaces.md` | Team workspaces, their default workflows, and the protected Global workspace |
| `docs/spec/feature-flags.md` | Feature flags defined inside workspaces, shared between them, and listed by workspace |
| `docs/spec/audit-history.md` | Change and promotion history with export |
| `docs/spec/dashboard-access.md` | Dashboard, roles and their per-environment responsibilities, and role-based access |
| `docs/spec/sdk.md` | In-application evaluation integration |
| `docs/history/specification-change-log.md` | One row per change. Never read for current behaviour |
| `docs/history/specification-retired.md` | Superseded items. Never read for current behaviour |

Business-rule and open-question IDs are global (BR-nn, OQ-n) and stay stable across files.

## 1. Platform Overview

**Status: IN PROGRESS** — environment management, workflows, workspaces, feature flags and role definitions, sign-in, a user register and per-environment role assignments for other software (callers must prove who they are; stored roles decide who changes flags, environments, workflows, roles, users and workspaces) and a team for each workspace that gives its users roles on that workspace's flags are delivered, while dashboard screens, team names, several teams per workspace and a record of who changed what are planned and not built; other capabilities are planned unless their component file says otherwise.

Featurix is a feature-management platform that helps teams decide what each user sees. A feature can be switched on or off, targeted by role, individual user, request header, request data attribute, or time window, or released gradually to a percentage of users. Teams organise releases across environments with promotion pipelines and approval gates, keep a full audit history of changes and promotions with export, and manage everything from a dashboard with role-based access. An in-application integration lets applications obtain feature decisions directly. The roadmap items listed in the README are out of scope for v1.

| Business component | Covers |
| :-- | :-- |
| Evaluation | Multi-strategy feature evaluation |
| Environments and pipelines | Environments, workflows, promotion pipelines, and approval gates |
| Workspaces | Team workspaces that group feature toggles under a default workflow, and the shared Global workspace |
| Feature flags | Defining, sharing and listing feature flags inside workspaces, with their kinds and on/off status |
| Audit history | Change and promotion history with export |
| Dashboard and access | Dashboard experience and role-based access |
| Application integration kit | In-application evaluation integration |

Each component file under `docs/spec/` marks the status of its features.
