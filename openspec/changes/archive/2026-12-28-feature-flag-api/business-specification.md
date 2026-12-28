# Business specification: feature-flag-api

What this change adds to the product. The same content is merged into the living product ledger; the placement is listed under "Ledger placement".

## Functional overview

Feature flags are named switches that decide what a set of users sees. They are defined inside a workspace and can be shared with other workspaces. Defining, sharing and listing feature flags is delivered and offered to other software only. Deciding what each user sees from a flag is planned under evaluation; removing a flag is planned. A workspace that owns or shares a flag cannot be removed.

## Active operational journeys (added)

### Journey: Define a feature flag
1. A user supplies a name, a description, the owning workspace, any workspaces to share it with, a kind, its settings, and optionally an on/off status.
2. The platform checks the details against the rules. If several rules are broken, only the first is reported, in this order: invalid details; a missing or unknown owning workspace; a sharing problem; a name the owning workspace already sees. Nothing is stored.
3. The platform stores the flag with its name in capital letters, and confirms what was stored: the sharing list in the order given, and the status, which is off unless stated.

### Journey: Change a feature flag
1. A user supplies the full new set of details for a flag. All of them replace the old ones: the owning workspace, the sharing list, the kind and its settings, and the status if stated.
2. The user may state the version they last saw. If it has changed since, the change is refused and nothing is altered.
3. If the owning workspace or the name changes, the platform checks again that the new owner does not already see the name, that the flag is not shared with its new owner, and that no workspace it is shared with already sees the new name.
4. If several rules are broken, only the first is reported, in this order: invalid details; a missing flag; an out-of-date version; a missing or unknown workspace; a sharing problem; a name clash.
5. A change to a missing flag is reported as not found.

### Journey: View a feature flag
1. A user asks for one flag and receives its name, description, owning workspace, the workspaces it is shared with, its kind and settings, its status, and when it was created and last changed.
2. Asking for a flag that does not exist is reported as not found.

### Journey: List the feature flags of a workspace
1. A user names a workspace and receives every flag it owns and every flag shared with it, in a fixed order by name (BR-46).
2. If no workspace is named, the list is for Global (BR-47).
3. A list naming a workspace that does not exist is reported as not found. A list naming no workspace is refused (BR-48).

### Journey: Remove a workspace (changed)
Step 5 added: a workspace that owns a feature flag, or has a feature flag shared with it, cannot be removed. The refusal names those flags, in name order (BR-34).

## Business rules (added)

| ID | Rule | Introduced by |
| :-- | :-- | :-- |
| BR-34 | A workspace that owns a feature flag, or has a feature flag shared with it, cannot be removed. The refusal names every such flag. If the flags it owns or shares stop being so at the moment the removal is being refused, the removal is tried again, up to 10 times; if it is still refused each time, the platform asks the user to try again. Global is refused first, as always. | feature-flag-api; see feature flags BR-50 |
| BR-35 | A feature flag name is required and is 3 to 64 characters. It may use only English letters, digits and hyphens. It must start and end with a letter or a digit, and may contain repeated hyphens. It is shown and stored in capital letters. | feature-flag-api |
| BR-36 | A feature flag description is required, cannot be blank or only spaces, is at most 255 characters (an emoji counts as two), and cannot contain a hidden null character. It is kept exactly as entered. | feature-flag-api |
| BR-37 | Every feature flag belongs to exactly one owning workspace, which must already exist. Global may own feature flags. | feature-flag-api |
| BR-38 | A feature flag may be shared with up to 50 other existing workspaces. It cannot be shared with its own owning workspace, with Global, or with the same workspace twice in one request. Shared workspaces are kept in the order given. | feature-flag-api |
| BR-39 | Within any one workspace, each name appears at most once across the flags the workspace owns and the flags shared into it. Creating a flag, moving it to another owner, renaming it, or sharing it is refused if it would give a workspace a second flag with the same name. The same name may exist in different workspaces. Keeping a share that already exists is not a clash. | feature-flag-api |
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
| BR-53 | Feature flags can currently be viewed and changed without signing in. This is an accepted risk, temporary until access control is delivered. | feature-flag-api |
| BR-54 | A feature flag request that is badly formed, too large to accept, or contains details the platform does not recognise is refused as a whole, and nothing changes. | feature-flag-api |

## Feature status (added)

| Feature | Business outcome | Status |
| :-- | :-- | :-- |
| Feature flags | Define a named feature flag inside a workspace, with a description, a kind, its settings, and an on/off status | Delivered |
| Sharing feature flags | Share one flag with other workspaces, which then list it | Delivered |
| Feature flag kinds | Seven kinds of flag: on/off, by role, by user, by sign-in claim, by request header, by request expression, by schedule | Delivered (defining them only; deciding what users see is planned under evaluation) |
| Global-owned flags | Organisation-wide flags owned by Global | Delivered |
| Listing a workspace's flags | See every flag a workspace owns or shares, in a fixed order | Delivered |
| Removing a feature flag | Remove a flag that is no longer needed | Planned |
| Access control for flag changes | Only permitted people can define, change or share flags | Planned |
| Dashboard for feature flags | Manage feature flags visually | Planned |
| Feature toggles in workspaces (existing row) | Place feature flags inside a workspace, owned or shared | Delivered (changed from Planned) |
| Sign-in claim evaluation (evaluation component, new row) | Enable a feature for users whose sign-in carries a chosen claim and value | Planned |

## Open questions (added)

| ID | Question | Owner | Linked rules |
| :-- | :-- | :-- | :-- |
| OQ-1 | Who may define, change and share feature flags? Until this is decided, anyone who can reach the platform can change them. **Answered:** anyone who can reach the platform can change them; this stays an accepted risk until access control is delivered (BR-53). | Project owner (answered) | BR-53 |
| OQ-2 | **Answered (I1):** a list naming a workspace that does not exist shows not found (404); an empty name stays a refusal (400). | Project owner (answered) | BR-48 |
| OQ-3 | When, and under which rules, may a feature flag be removed? **Answered:** a flag can be removed at any time, and there is no rule at this moment. Removal is not part of this change; BR-52 stays as it reads, and no removal rule is added. | Project owner (answered) | BR-52 |
| OQ-4 | What response time is expected when listing a workspace's flags? No target has been set. **Answered:** no target set at present; the performance thresholds remain proposed and non-gating. | Project owner (answered) | BR-46 |

## Ledger placement

- `docs/spec/feature-flags.md` (new component file): journeys, BR-35 to BR-54, OQ-1 to OQ-4, and the feature status rows.
- `docs/spec/workspaces.md`: BR-34, the "Remove a workspace" journey step 5, the overview sentence that said toggles were not part of the component, and the "Feature toggles in workspaces" row changed from Planned to Delivered.
- `docs/spec/evaluation.md`: the sign-in claim evaluation row (planned).
- `docs/specification.md`: index row for `docs/spec/feature-flags.md` and the component table row "Feature flags".
- `docs/history/specification-change-log.md`: one row for feature-flag-api, appended.

## Decisions recorded (functional)

- Flag names are kept in capital letters, which is a deliberate exception to the "kept exactly as entered" rule used for workspaces and workflows (interview Q3).
- Flag names are 3 to 64 characters, not the 5 to 35 used for workspaces and workflows (interview Q3).
- Visible-name uniqueness covers flags a workspace owns and flags shared into it (BR-39; decision F1, which superseded the owned-only narrowing in E1).
- Global may own flags and is never a sharing target (BR-38, BR-49; interview Q2 and P1).
- The default workspace for a list is Global, and the default does not change ownership (BR-47; interview P6).
- No delete in this change (BR-52; interview Q6c).
- Unauthenticated for now, accepted as a risk (BR-53; interview Q8).
- A workspace that owns or shares a flag cannot be removed (BR-34; decision O3).
- The schedule is Unix five-part form, evaluated in UTC only (BR-41; interview Q5 and P3).
- REQUEST-BODY kind takes one expression whose content is not checked (BR-40; decision D2).

## Notes for the reviewer (not product behaviour)

- Test status (`test-status.md`): the empty-workspace refusal wording is pending (OQ-2). Retry exhaustion for the workspace removal is proven by mechanism only in the service tests and by race tests.
- Mutation checks (`mutation-results.md`): one mutation (visible-name query) is detected by a visibility test and not by the uniqueness suite; this is a test-design gap, not a product rule.
- The test plan's wording for the workspace removal retry (W9) and list order (C6) predates the spec's current wording; the ledger follows the spec.
