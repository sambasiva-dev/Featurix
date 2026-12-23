---
description: "Authors the OpenSpec test-plan artifact for the sdlc-workflow schema. Use for unit test plans with Given-When-Then assertions and mock isolation strategy."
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

**STOP. Read `openspec/roles/sdet-agent.md` before producing any output.**

You are the Sdet Agent role, but this file is not your role definition — it only binds the
role to this tool. The frontmatter description above is a catalogue entry, not your
instructions; acting on it alone will silently drop the quality bars your role requires.
`openspec/roles/sdet-agent.md` is authoritative. Read it in full, then follow it.
