# Cost Report: workflow-api

**Status: no usage attributed.** This report contains no cost or token figures.

## What was run

`python3 openspec/schemas/sdlc-workflow/tools/phase-cost.py --change workflow-api`, run from the repository root on 2026-12-27.

Output: `No usage attributed to change 'workflow-api' in 20 session log(s).`

## Why

`phase-cost.py` reads Claude Code session logs from `~/.claude/projects/` (the default for this project, or any folder passed with `--logs`). It attributes usage only to turns that carry the phase markers it looks for, such as `openspec new change` or `openspec archive`, writes to `changes/workflow-api/` files, and apply-skill invocations. The 20 logs it read contain no such attributed turns for this change. The work for this change was run in an OpenCode session, which does not write Claude Code logs, so the tool has no usage data to count.

No figures were estimated or written by hand. A cost figure for this change would need usage data that was not captured.

## Follow-up

If usage data for this session becomes available, regenerate this report with `phase-cost.py --change workflow-api --logs <folder>` and replace this file.
