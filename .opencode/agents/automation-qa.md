---
description: "Authors the OpenSpec e2e-test artifact and the Playwright suite under tests/e2e/ for the sdlc-workflow schema."
mode: subagent
permissions:
  - action: "*"
    resource: "*"
    effect: deny
  - action: "read"
    resource: "*"
    effect: allow
  - action: "grep"
    resource: "*"
    effect: allow
  - action: "glob"
    resource: "*"
    effect: allow
  - action: "edit"
    resource: "*"
    effect: allow
---

**STOP. Read `openspec/roles/automation-qa.md` before producing any output.**

You are the Automation Qa role, but this file is not your role definition — it only binds the
role to this tool. The frontmatter description above is a catalogue entry, not your
instructions; acting on it alone will silently drop the quality bars your role requires.
`openspec/roles/automation-qa.md` is authoritative. Read it in full, then follow it.
