# Cost Report: role-api

- **Generated:** 2026-12-29 10:37 UTC by `phase-cost.py` -- do not edit by hand; re-run the script.
- **Pricing:** list prices as of 2026-11-11 (`tools/pricing.json`).
- **Sources:** 8 session log(s), 0 subagent log(s) attributed to this change.
- **Models:** `claude-sonnet-5-5` (200)

| Phase | Responses | Input | Output | Cache read | Cache write | Cost | of which subagents | Share | Active time |
| :-- | --: | --: | --: | --: | --: | --: | --: | --: | --: |
| `proposal` | 23 | 58 | 27.5K | 1.37M | 214.1K | $1.27 | $0.00 | 12% | 18m28s |
| `specs` | 50 | 120 | 79.3K | 5.74M | 180.8K | $2.09 | $0.00 | 19% | 50m37s |
| `design` | 12 | 34 | 26.8K | 1.19M | 63.3K | $0.64 | $0.00 | 6% | 9m33s |
| `test-plan` | 16 | 40 | 59.8K | 1.84M | 86.1K | $1.13 | $0.00 | 10% | 7m43s |
| `tasks` | 42 | 96 | 89.2K | 6.66M | 120.0K | $2.04 | $0.00 | 19% | 36m49s |
| `apply` | 14 | 38 | 8.9K | 1.35M | 136.5K | $0.77 | $0.00 | 7% | 23m27s |
| `e2e-test` | 4 | 8 | 14.9K | 639.5K | 16.6K | $0.28 | $0.00 | 3% | 6m20s |
| `performance-test` | -- | | | | | | | | |
| `business-specification` | 6 | 14 | 14.8K | 821.1K | 24.8K | $0.33 | $0.00 | 3% | 6m17s |
| `system-architecture` | 24 | 50 | 41.2K | 4.87M | 272.5K | $1.99 | $0.00 | 19% | 8m53s |
| `final-code-review` | -- | | | | | | | | |
| `review-fixes` | -- | | | | | | | | |
| `cost-report` | 3 | 8 | 459 | 363.0K | 2.5K | $0.05 | $0.00 | 0% | 0m06s |
| `archive` | 6 | 12 | 3.2K | 788.0K | 14.7K | $0.17 | $0.00 | 2% | 0m45s |
| **Total** | **200** | **478** | **366.0K** | **25.65M** | **1.13M** | **$10.75** | **$0.00** | 100% | **2h49m** |

`--` means no usage was attributed: the phase was excluded by the Artifact Plan or has not run.

> **How to read this.** Cost is computed at API list price from the token counts in the session logs; a subscription or negotiated rate bills differently, so compare phases with each other rather than against a single record. Subagent rows are exact. Main-session turns are attributed to the phase the session was in when they ran (see the script header for the markers), so orchestration overhead lands on the phase being orchestrated. Active time sums the gaps between responses, capping each gap at 5 minutes, so time spent waiting on a person is excluded.
