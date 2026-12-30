# Cost Report: user-access-control

- **Generated:** 2026-12-30 15:14 UTC by `phase-cost.py` -- do not edit by hand; re-run the script.
- **Pricing:** list prices as of 2026-11-11 (`tools/pricing.json`).
- **Sources:** 10 session log(s), 0 subagent log(s) attributed to this change.
- **Models:** `claude-sonnet-5-5` (336)

| Phase | Responses | Input | Output | Cache read | Cache write | Cost | of which subagents | Share | Active time |
| :-- | --: | --: | --: | --: | --: | --: | --: | --: | --: |
| `proposal` | 90 | 224 | 77.1K | 13.41M | 417.8K | $3.78 | $0.00 | 23% | 54m48s |
| `specs` | 58 | 128 | 117.2K | 10.38M | 196.2K | $3.00 | $0.00 | 18% | 43m05s |
| `design` | 53 | 128 | 63.3K | 9.06M | 380.2K | $3.06 | $0.00 | 19% | 36m19s |
| `test-plan` | 12 | 26 | 39.4K | 1.41M | 191.3K | $1.30 | $0.00 | 8% | 16m13s |
| `tasks` | 37 | 80 | 44.2K | 3.72M | 195.5K | $1.60 | $0.00 | 10% | 22m51s |
| `apply` | 49 | 104 | 49.7K | 10.63M | 136.5K | $2.11 | $0.00 | 13% | 24m23s |
| `e2e-test` | 6 | 12 | 8.6K | 820.4K | 9.8K | $0.21 | $0.00 | 1% | 3m48s |
| `performance-test` | 2 | 4 | 6.3K | 156.0K | 7.4K | $0.11 | $0.00 | 1% | 0m36s |
| `business-specification` | 11 | 22 | 19.6K | 1.17M | 24.5K | $0.41 | $0.00 | 3% | 6m45s |
| `system-architecture` | 15 | 30 | 26.2K | 1.71M | 30.0K | $0.55 | $0.00 | 3% | 2m33s |
| `final-code-review` | -- | | | | | | | | |
| `review-fixes` | -- | | | | | | | | |
| `cost-report` | -- | | | | | | | | |
| `archive` | 3 | 6 | 1.1K | 486.5K | 12.8K | $0.11 | $0.00 | 1% | 0m22s |
| **Total** | **336** | **764** | **452.4K** | **52.95M** | **1.60M** | **$16.23** | **$0.00** | 100% | **3h31m** |

`--` means no usage was attributed: the phase was excluded by the Artifact Plan or has not run.

> **How to read this.** Cost is computed at API list price from the token counts in the session logs; a subscription or negotiated rate bills differently, so compare phases with each other rather than against a single record. Subagent rows are exact. Main-session turns are attributed to the phase the session was in when they ran (see the script header for the markers), so orchestration overhead lands on the phase being orchestrated. Active time sums the gaps between responses, capping each gap at 5 minutes, so time spent waiting on a person is excluded.
