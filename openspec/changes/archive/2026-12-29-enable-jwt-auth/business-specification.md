# Business Specification: enable-jwt-auth

What this change adds to the product. The merged, living version is in `docs/spec/dashboard-access.md`.

## 1. Functional Overview

People and other systems must now prove who they are before they can use the platform. Any signed-in caller can view and manage environments, workflows, workspaces and feature flags, and can view roles and responsibilities. Only callers holding the administrator permission can create, change or delete roles and give or take away their responsibilities. Proof for the wrong organisation, the wrong audience, or that has expired is refused. The health check stays open. This is a breaking change for anyone who used the platform without signing in; there is no switch to turn it off.

Specified but not built: assigning people to roles, the dashboard sign-in screens, and enforcing per-environment responsibilities on environments, workflows, workspaces and feature flags. The platform does not look at stored roles or responsibilities when deciding access.

## 2. Active Operational Journeys

### Journey: Prove who you are
1. A person or another system presents proof of identity with each request.
2. If the proof is genuine, for the right organisation and audience, and not expired, the request proceeds.
3. If not, the request is refused as not signed in; the refusal does not say why.

### Journey: Administer roles
1. A caller holding the administrator permission creates, changes or deletes a role, or gives or takes away a responsibility.
2. A signed-in caller without it is refused as not permitted, and nothing changes.
3. Viewing roles and responsibilities needs only sign-in.

## 3. Business Rules

New: BR-68 to BR-75 (sign-in required, accepted proof, equal access for signed-in callers, administrator-only role changes, order of checks, open health check, start-up refusal when unconfigured, refusal logging). Retired: BR-07, BR-19, BR-32, BR-53, BR-63, BR-67. Full text in `docs/spec/dashboard-access.md`.

## 4. Feature Status Matrix

| Feature | Status |
| :-- | :-- |
| Role-based access for the API (sign-in, administrator-only role changes) | delivered |
| Assigning people to roles, first Admin | planned |
| Dashboard sign-in screens | planned |
| Per-environment responsibility enforcement | planned |

## 5. Open Questions

- OQ-6: the real identity provider and the shape of its proof are unconfirmed; to be confirmed before production. Owner: Sambasiva Reddy.
- OQ-7: transport security in front of the platform is undecided. Owner: Sambasiva Reddy.

## 6. Change Log

| Change | Date | What it added to the product |
| :-- | :-- | :-- |
| enable-jwt-auth | 2026-12-29 | Callers must prove who they are; only administrators change roles; health check stays open. |
