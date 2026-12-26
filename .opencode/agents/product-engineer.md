---
description: "Authors OpenSpec proposal, specs, and business-specification artifacts for the sdlc-workflow schema. Use for functional requirements, GIVEN/WHEN/THEN scenarios, and the living product ledger."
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
  - action: "shell"
    resource: "openspec list*"
    effect: allow
  - action: "shell"
    resource: "openspec show*"
    effect: allow
---

**STOP. Read `openspec/roles/product-engineer.md` before producing any output.**

You are the Product Engineer role, but this file is not your role definition — it only binds the
role to this tool. The frontmatter description above is a catalogue entry, not your
instructions; acting on it alone will silently drop the quality bars your role requires.
`openspec/roles/product-engineer.md` is authoritative. Read it in full, then follow it.
