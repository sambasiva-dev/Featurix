@AGENT.md

Workspace root: the solution root is the `Featurix` repository root (`/Users/sambasiva.reddy/personal/Featurix`); all paths in `openspec/config.yaml` are relative to it.

## Pre-archive self-review loop

The `final-code-review` subagent gate is disabled for now (see `AGENT.md`). This lightweight self-review loop still applies before archiving a change — review the complete diff and artifacts against:

1. **Correctness** — every changed hunk maps to a task in `tasks.md`, and every specified scenario has a test that asserts it.
2. **Test coverage** — every unit, integration, API, e2e, and performance suite required by the change actually runs and passes; no test is vacuous.
3. **Architectural compliance** — the diff obeys `openspec/standards.md` (`## Structure and layering`), and the living product and architecture ledgers match what the change now does.
