# Feature Flags

Named switches that decide what a set of users sees, kept inside workspaces and shared between them. Defining, sharing and listing feature flags is delivered and offered to other software only: there are no screens yet. Any signed-in caller can view flags; defining and changing them needs the right role on the flag's environment, held directly or through the owning workspace's team (see BR-53, BR-80, BR-91). Deciding what each user sees from a flag is planned under evaluation. Removing a flag is planned, but no rule governs it yet and it is not part of this change (see BR-52 and OQ-3).

## Overview

Each feature flag has a name, a description, one owning workspace, one environment it lives in (never changed afterwards, BR-85), optionally other workspaces it is shared with, a kind with its settings, and an on/off status that starts off. The owning workspace always sees its flag. A flag shared with another workspace appears in that workspace's list. Global can own flags, but no flag is ever shared with Global.

Flag names are kept in capital letters, so `payments-api` and `PAYMENTS-API` are the same name. Flag names follow their own length rule (3 to 64 characters), which is deliberately different from the 5 to 35 characters used for workspace and workflow names.

## Journeys

### Journey: Define a feature flag
1. A user supplies a name, a description, the owning workspace, the environment, any workspaces to share it with, a kind, its settings, and optionally an on/off status.
2. The user needs Manage-Flag on that environment, held directly or through the owning workspace's team, or must be an administrator. Anyone else is refused as not permitted before anything else is checked (BR-80).
3. The platform checks the details against the rules. If several rules are broken, only the first is reported, in this order: invalid details (including a missing or unreadable environment); a missing or unknown owning workspace; an unknown environment; a sharing problem; a name the owning workspace already sees in that environment. Nothing is stored.
4. The platform stores the flag with its name in capital letters, and confirms what was stored: its environment (identifier and name), the sharing list in the order given, and the status, which is off unless stated.

### Journey: Change a feature flag
1. A user supplies the full new set of details for a flag, naming the flag's own environment. All of them replace the old ones: the owning workspace, the sharing list, the kind and its settings, and the status if stated. Naming a different environment is refused.
1a. The user needs Edit-Flag or Manage-Flag on the flag's environment, held directly or through the flag's owning workspace's team, or must be an administrator; anyone else is refused as not permitted, even for a flag that does not exist (BR-80). A team of another workspace, even one the flag is shared with, does not count (BR-91).
1b. A change that gives the flag a new owning workspace also needs Edit-Flag or Manage-Flag on the flag's environment in the new workspace, held directly or through the new workspace's team; without it the change is refused as not permitted before details are checked or the flag looked up (BR-92).
2. The user may state the version they last saw. If it has changed since, the change is refused and nothing is altered.
3. If the owning workspace or the name changes, the platform checks again that the new owner does not already see the name, that the flag is not shared with its new owner, and that no workspace it is shared with already sees the new name.
4. If several rules are broken, only the first is reported, in this order: invalid details; a missing flag; an out-of-date version; a different environment; a missing or unknown workspace; a sharing problem; a name clash.
5. A change to a missing flag is reported as not found.

### Journey: View a feature flag
1. A user asks for one flag and receives its name, description, owning workspace, environment, the workspaces it is shared with, its kind and settings, its status, and when it was created and last changed.
2. Asking for a flag that does not exist is reported as not found.

### Journey: List the feature flags of a workspace
1. A user names a workspace and receives every flag it owns and every flag shared with it, in a fixed order by name (BR-46).
2. If no workspace is named, the list is for Global (BR-47).
3. A list naming a workspace that does not exist is reported as not found. A list naming no workspace is refused (BR-48).

## Business rules

| ID | Rule | Introduced by |
| :-- | :-- | :-- |
| BR-35 | A feature flag name is required and is 3 to 64 characters. It may use only English letters, digits and hyphens. It must start and end with a letter or a digit, and may contain repeated hyphens. It is shown and stored in capital letters. | feature-flag-api |
| BR-36 | A feature flag description is required, cannot be blank or only spaces, is at most 255 characters (an emoji counts as two), and cannot contain a hidden null character. It is kept exactly as entered. | feature-flag-api |
| BR-37 | Every feature flag belongs to exactly one owning workspace, which must already exist. Global may own feature flags. | feature-flag-api |
| BR-38 | A feature flag may be shared with up to 50 other existing workspaces. It cannot be shared with its own owning workspace, with Global, or with the same workspace twice in one request. Shared workspaces are kept in the order given. | feature-flag-api |
| BR-39 | Within any one workspace and environment, each name appears at most once across the flags the workspace owns and the flags shared into it. Creating a flag, moving it to another owner, renaming it, or sharing it is refused if it would give a workspace a second flag with the same name in that environment. The same name may exist in different workspaces and in different environments. Keeping a share that already exists is not a clash. | feature-flag-api; amended by user-access-control |
| BR-40 | A feature flag has one of seven kinds: on/off; by role; by user; by sign-in claim; by request header; by request expression; by schedule. On/off takes only on or off. By role and by user take one or more non-blank names, with duplicates dropped. By sign-in claim takes one or more name and value pairs, with duplicates dropped. By request header takes exactly one header name and value. By request expression takes exactly one expression text, which must not be blank; its content is not checked. By schedule takes exactly one schedule. Settings that are missing, extra, or of the wrong kind are refused. | feature-flag-api |
| BR-41 | A schedule is written as five parts: minute, hour, day of month, month, and day of week. Each part accepts `*`, lists, ranges and steps. A range must start at or before its end, and a step must be at least 1. A start followed by a step, such as `5/15` in the minute part, runs from that start to the end of the part. Names such as MON or JAN are not accepted, and Sunday is 0 or 7. Schedules are evaluated in UTC only; no other time zone can be set. | feature-flag-api |
| BR-42 | A change to a flag can change its kind. Its settings must then match the new kind. | feature-flag-api |
| BR-43 | A flag's status is on or off. It starts off unless stated otherwise, can be set when the flag is defined or changed, and a change that states no status keeps the current one. | feature-flag-api |
| BR-44 | A change to a flag that states an out-of-date version is refused and changes nothing. A change that states no version goes ahead, but if other changes to the same flag keep getting in its way, the platform gives up and asks the user to try again. | feature-flag-api |
| BR-45 | When a change moves a flag to another owning workspace or renames it, the flag cannot be shared with its new owner, and no workspace it is shared with may already see the new name. Keeping a share that is already in place is re-checked the same way. | feature-flag-api |
| BR-46 | A list of a workspace's flags shows every flag it owns and every flag shared with it, ordered by name, comparing exact characters so that the order is the same every time. A workspace is named by its name, matched ignoring capital letters. | feature-flag-api |
| BR-47 | When a list names no workspace, it is for Global. This default applies only to the list; it does not decide who owns a flag. | feature-flag-api |
| BR-48 | A list that names a workspace that does not exist is reported as not found. A list that names no workspace at all is refused. | feature-flag-api |
| BR-49 | Flags owned by Global appear in Global's list and can be changed like any other flag. Global is never a workspace a flag is shared with. | feature-flag-api |
| BR-50 | If a flag is defined, changed or shared at the same moment that its workspace is being removed, one of two things happens: the flag is saved and the removal is refused, or the removal completes and the flag change is refused. A flag never refers to a removed workspace. | feature-flag-api; amends workspace removal |
| BR-51 | When two requests would give one workspace the same name at the same moment, exactly one succeeds and the other is refused. | feature-flag-api |
| BR-52 | A feature flag cannot be removed in this change. | feature-flag-api |
| BR-53 | Feature flags can be viewed by any signed-in caller. Defining and changing them is decided by stored roles on the flag's environment, direct or through the owning workspace's team (BR-80, BR-91). See BR-68 to BR-84 in `docs/spec/dashboard-access.md`. | enable-jwt-auth; amended by user-access-control |
| BR-54 | A feature flag request that is badly formed, too large to accept, or contains details the platform does not recognise is refused as a whole, and nothing changes. | feature-flag-api |
| BR-85 | A feature flag lives in exactly one existing environment, required when defining or changing it, and never changes afterwards. A missing or unreadable environment is refused as invalid, an unknown one as unknown, and naming a different one on a change is refused. Flags that existed before this change were placed in Dev. The flag shows its environment's identifier and current name, so a rename shows at once. | user-access-control |
| BR-86 | A flag name is unique within one workspace and one environment; the same name may exist in other environments. A workspace sees each name once per environment, and sharing clashes only with a same-named flag in the same environment (see BR-39). | user-access-control |
| BR-91 | Through a workspace's team, a user holds the effective responsibilities of the assigned role on the assigned environment, only on decisions about flags owned by that workspace (and on changing that workspace, BR-93). Team and direct rights are added together. A flag owned by another workspace, including one shared with the team's workspace, is not decided by that team, and neither is another environment. Full team rules are in `docs/spec/dashboard-access.md`. | workspace-teams |
| BR-92 | Moving a flag to another owning workspace also needs Edit-Flag or Manage-Flag on the flag's environment in the new workspace, held directly or through the new workspace's team; administrators are always allowed. Anyone else is refused as not permitted before details are checked and before the flag or workspace is looked up. A caller who holds the right directly is unaffected. A caller who holds it only through teams and names no readable new workspace is also refused. | workspace-teams |

## Open questions

| ID | Question | Owner | Linked rules |
| :-- | :-- | :-- | :-- |
| OQ-1 | Who may define, change and share feature flags? **Answered:** those holding the right role on the flag's environment, and administrators (BR-80). | Project owner (answered) | BR-53, BR-80 |
| OQ-2 | **Answered (I1):** a list naming a workspace that does not exist shows not found (404); an empty name stays a refusal (400). | Project owner (answered) | BR-48 |
| OQ-3 | When, and under which rules, may a feature flag be removed? **Answered:** a flag can be removed at any time, and there is no rule at this moment. Removal is not part of this change; BR-52 stays as it reads, and no removal rule is added. | Project owner (answered) | BR-52 |
| OQ-4 | What response time is expected when listing a workspace's flags? No target has been set. **Answered:** no target set at present; the performance thresholds remain proposed and non-gating. | Project owner (answered) | BR-46 |

## Feature status

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| Feature flags | Define a named feature flag inside a workspace, with a description, a kind, its settings, and an on/off status | Delivered |
| Sharing feature flags | Share one flag with other workspaces, which then list it | Delivered |
| Feature flag kinds | Seven kinds of flag: on/off, by role, by user, by sign-in claim, by request header, by request expression, by schedule | Delivered (defining them only; deciding what users see is planned under evaluation) |
| Global-owned flags | Organisation-wide flags owned by Global | Delivered |
| Listing a workspace's flags | See every flag a workspace owns or shares, in a fixed order | Delivered |
| Removing a feature flag | Remove a flag that is no longer needed | Planned |
| Flags live in an environment | Each flag belongs to one environment, shown with the flag, and names are unique per workspace and environment | Delivered |
| Access control for flag changes | Only people holding the right role on the flag's environment, or administrators, can define or change flags | Delivered (for other software; no screens) |
| Team rights on flags | Members of a workspace's team define and change that workspace's flags with the role they were given; moving a flag needs a write right in the new workspace too | Delivered (for other software; no screens) |
| Dashboard for feature flags | Manage feature flags visually | Planned |
