# ⚡ Featurix
<p align="center">
  <img src="https://img.shields.io/badge/Java-25%2B-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white"/>
  <img src="https://img.shields.io/badge/Spring%20Boot-4.2%2B-6DB33F?style=for-the-badge&logo=springboot&logoColor=white"/>
  <img src="https://img.shields.io/badge/Vue.js-3-4FC08D?style=for-the-badge&logo=vuedotjs&logoColor=white"/>
  <img src="https://img.shields.io/badge/License-Apache%202.0-blue?style=for-the-badge"/>
  <img src="https://img.shields.io/badge/PRs-Welcome-brightgreen?style=for-the-badge"/>
</p>

<p align="center">
  <b>Context-aware feature evaluation engine for modern applications.</b><br/>
  Multi-strategy toggles · Environment pipelines · Reactive architecture · AOP SDK
</p>

---

## What is Featurix?

**Featurix** is an open source, production-grade feature management platform built for the teams who need more than simple on/off flags.

Most feature flag tools give you a boolean. Featurix gives you an **evaluation engine** — one that inspects roles, HTTP headers, request body attributes, schedules, and user context to make intelligent, real-time decisions about what each user sees.

Pair that with multi-stage environment pipelines (Dev → Stage → Prod), a reactive Spring WebFlux backend, and a glassmorphism Vue.js dashboard, and you have a feature management platform built for modern engineering teams.


---

## ✨ Features

### 🎯 Multi-Strategy Evaluation
Go beyond boolean flags. Featurix evaluates features against rich runtime context:

| Strategy | Description |
|---|---|
| **Boolean** | Simple on/off toggle |
| **Role-Based** | Enable for specific user roles (e.g. `ADMIN`, `BETA_TESTER`) |
| **User-Based** | Target individual user IDs or groups |
| **HTTP Header** | Toggle based on request headers (e.g. `X-Beta-User: true`) |
| **Request Body** | Evaluate against JSON request body attributes |
| **Scheduled** | Automatically enable/disable on a defined time window |
| **Percentage Rollout** | Gradual rollout to a % of users via consistent hashing |

### 🔁 Workflow & Environment Pipelines
Define multi-stage propagation pipelines and promote features with confidence:

```
Dev  ──►  Stage  ──►  Prod
 ✓          ✓          ⏳
```

- Define custom pipeline stages per project
- One-click promotion between environments
- Approval gates before production promotion
- Full audit trail of every promotion event

### 🖥️ Modern Dashboard
A premium Vue.js 3 dashboard to manage everything visually:

- Glassmorphism UI built with Vue.js 3 + Vite
- Real-time flag status across all environments
- Pipeline promotion with visual stage tracking
- Audit history timeline with full change visibility
- Role-based access control for dashboard users

### 🔒 Safe Concurrent Updates
- **ETag-based optimistic concurrency** — no silent overwrites
- Conflict detection on simultaneous flag updates
- Version history per flag

### 📋 Audit History
Every change is recorded:
- Who changed it, when, and from what value
- Full promotion timeline across environments
- Exportable audit logs (JSON / CSV)

---
# 🤝 Contributing

Contributions are welcome! Please read [CONTRIBUTING.md](CONTRIBUTING.md) before submitting a pull request.

## 🛠️ Local Development Setup

This repository uses [OpenSpec](https://github.com/fission-ai/openspec) and [opencode](https://github.com/opencode-code/opencode) for Software Design Document (SDD) development. The local setup provides a standardized way to initialize and work with OpenSpec changes.

1. Install latest [Node.js](https://nodejs.org/en/download) 
2. Install OpenCode
```
npm install -g @opencode/cli
```
3. Install OpenSpec
```
npm install -g @fission-ai/openspec@latest
```


### Running the API locally (authentication)

Every `/api/v1` route needs a bearer JWT (valid signature, issuer, expiry, audience and tenant). `docker compose up --build` starts PostgreSQL, the API and a mock OAuth2 server for local development and tests. Get a token from the mock (client-credentials flow, any `client_secret` works) and send it as `Authorization: Bearer <token>`:

```
curl -s -X POST http://localhost:8081/featurix/token \
  -d grant_type=client_credentials -d client_id=featurix-admin-client -d client_secret=dev
```

| Mock client | Token |
| :-- | :-- |
| `featurix-admin-client` | valid, with the `featurix-admin` role (needed for POST, PUT and DELETE under `/api/v1/roles`) |
| `featurix-reader-client` | valid, without `featurix-admin` (403 on role writes, 200 elsewhere) |
| `featurix-wrong-audience-client`, `featurix-wrong-tenant-client` | rejected with 401 |

`GET /actuator/health` needs no token. The API refuses to start without `FEATURIX_SECURITY_ISSUER`, `FEATURIX_SECURITY_AUDIENCE`, `FEATURIX_SECURITY_TENANT_ID` and `FEATURIX_SECURITY_IDENTITY_CLAIM`; the `local` Spring profile supplies dev values that match the compose mock.

#### Users, roles and who may write

- `FEATURIX_SECURITY_IDENTITY_CLAIM` (`featurix.security.identity-claim`) is required and has no default. It names the token claim that identifies a registered user, matched exactly (case-sensitive). Use an immutable, tenant-unique claim such as `oid` or `sub`, never an editable display name or an unverified email.
- `featurix.security.bootstrap-role` (default `featurix-admin`) is permanent break-glass: a token whose roles claim is a collection containing that value always acts as an administrator, with no user lookup. Anyone who can mint that role holds it, so protect the issuer.
- First administrator: with a bootstrap token, `POST /api/v1/users` with the identity, then `PUT /api/v1/users/{id}/assignments/{adminRoleId}/environments/{environmentId}` to assign `Admin`.
- Breaking changes for callers: feature flags now require `environmentId` (responses show `environment {id, name}`), and writes return `403` without the grant: flags need `Manage-Flag` to create and `Edit-Flag` or `Manage-Flag` to update on the flag's environment; roles, users, assignments, environments and workflows need an administrator. Workspace writes now also need a grant (**breaking** for callers that wrote workspaces with an unprivileged token): create, edit and delete, and every team write, need an administrator or a direct `Manage-Workspace`; a `Manage-Workspace` held through a workspace team grants nothing. Reads stay open.
- Workspace teams: each workspace has exactly one team of (user, role, environment) assignments, read with `GET /api/v1/workspaces/{id}/team` and changed with `PUT`/`DELETE /api/v1/workspaces/{id}/team/assignments/{userId}/{roleId}/environments/{environmentId}`. A team assignment grants rights only for flags owned by that workspace (create with `Manage-Flag`, update with `Edit-Flag`); the `Admin` role cannot be assigned through a team (`409`). A team exists only to manage feature flags on specific environments: writing a team needs an administrator or a direct `Manage-Workspace`, and `GET /team` follows the user-read rule, so a team-only `Manage-Workspace` holder gets `403` on both. No new configuration is added.

### Preferred Way of Writing Code

Write code through OpenSpec, in this order: **explore → propose → apply → archive**. Do not write, modify, or delete application code without an OpenSpec change proposal.

Start OpenCode from the repository root:

```bash
opencode
```

Then run these commands inside the OpenCode session:

| Step | Command | What it does |
|---|---|---|
| 1. Explore | `/openspec-explore <idea or problem>` | Think through the idea, investigate the codebase, and clarify requirements |
| 2. Propose | `/openspec-propose <change-name or description>` | Create the change and its planning artifacts (proposal, specs, design, test plan, tasks). Review them before moving on |
| 3. Apply | `/openspec-apply-change <change-name>` | Implement the tasks, then produce the post-apply artifacts listed in the proposal's `## Artifact Plan` |
| 4. Archive | `/openspec-archive-change <change-name>` | Update `CHANGELOG.md`, then finalize and archive the completed change |

For example:

```
/openspec-explore how should percentage rollout work?
/openspec-propose add-percentage-rollout
/openspec-apply-change add-percentage-rollout
/openspec-archive-change add-percentage-rollout
```

Record decisions made during a session in the change artifacts or `openspec/config.yaml`, because subagents cannot see the conversation.

### Change Artifacts

Each change produces the following artifacts (per the proposal's `## Artifact Plan`):

- **specs** — Product specifications and feature specifications
- **design** — System architecture and design documentation
- **test-plan** — Unit, integration, and e2e test plans
- **tasks** — Implementation task list
- **e2e-test** — End-to-end test suite (Playwright)
- **performance-test** — Performance test suite (k6)
- **cost-report** — Token usage and cost tracking
- **final-code-review** — Production-readiness audit (review depth dependent; currently disabled, see [AGENT.md](AGENT.md))

### Getting Help

- Review [CONTRIBUTING.md](CONTRIBUTING.md) for contribution guidelines
- Check [openspec/standards.md](openspec/standards.md) for engineering standards
- Read [AGENT.md](AGENT.md) for the SDD lifecycle and delegation rules
- Run `openspec status --change <name>` to check change status

### Submitting a Pull Request

1. Fork the repository
2. Create your feature branch (`git checkout -b feature/amazing-feature`)
3. Commit your changes (`git commit -m 'feat: add amazing feature'`)
4. Push to the branch (`git push origin feature/amazing-feature`)
5. Open a Pull Request

Please follow [Conventional Commits](https://www.conventionalcommits.org/) for commit messages.

---

## 📋 Roadmap

- [ ] gRPC evaluation endpoint for low-latency SDK calls
- [ ] Webhook notifications on flag state changes
- [ ] OpenTelemetry tracing integration
- [ ] Kubernetes operator for GitOps-based flag management
- [ ] Multi-tenancy support
- [ ] CLI tool (`featurix-cli`) for pipeline promotion in CI/CD
- [ ] Go and Node.js SDK

See [CHANGELOG.md](CHANGELOG.md) for release history.

---

## 📄 License

Featurix is licensed under the **Apache License 2.0**.
See [LICENSE](LICENSE) for the full text.

---

<p align="center">
  Made with ❤️ by the Featurix community.<br/>
  <a href="https://github.com/featurix/featurix/issues">Report a Bug</a> · 
  <a href="https://github.com/featurix/featurix/issues">Request a Feature</a> · 
  <a href="https://featurix.io/docs">Documentation</a>
</p>
