# Cost Report: workspace-teams

- **Generated:** 2026-12-30 17:17 UTC by `phase-cost.py` -- do not edit by hand; re-run the script.
- **Pricing:** list prices as of 2026-11-11 (`tools/pricing.json`).
- **Sources:** 9 session log(s), 0 subagent log(s) attributed to this change.
- **Models:** `claude-sonnet-5-5` (157)

| Phase | Responses | Input | Output | Cache read | Cache write | Cost | of which subagents | Share | Active time |
| :-- | --: | --: | --: | --: | --: | --: | --: | --: | --: |
| `proposal` | 38 | 100 | 36.5K | 5.31M | 114.7K | $1.35 | $0.00 | 16% | 24m12s |
| `specs` | 16 | 42 | 36.4K | 2.66M | 51.4K | $0.83 | $0.00 | 10% | 9m52s |
| `design` | 52 | 114 | 79.9K | 13.76M | 128.3K | $2.69 | $0.00 | 32% | 27m42s |
| `test-plan` | 4 | 10 | 53.7K | 674.6K | 61.3K | $0.85 | $0.00 | 10% | 6m54s |
| `tasks` | 26 | 58 | 43.1K | 6.84M | 73.8K | $1.41 | $0.00 | 17% | 27m11s |
| `apply` | -- | | | | | | | | |
| `e2e-test` | 2 | 4 | 6.4K | 260.8K | 7.2K | $0.12 | $0.00 | 1% | 0m40s |
| `performance-test` | 2 | 4 | 9.2K | 207.8K | 17.6K | $0.18 | $0.00 | 2% | 0m50s |
| `business-specification` | 5 | 10 | 14.6K | 437.0K | 17.1K | $0.26 | $0.00 | 3% | 1m21s |
| `system-architecture` | 12 | 24 | 32.1K | 1.90M | 35.9K | $0.65 | $0.00 | 8% | 3m02s |
| `final-code-review` | -- | | | | | | | | |
| `review-fixes` | -- | | | | | | | | |
| `cost-report` | -- | | | | | | | | |
| `archive` | -- | | | | | | | | |
| **Total** | **157** | **366** | **311.9K** | **32.04M** | **507.3K** | **$8.35** | **$0.00** | 100% | **1h41m** |

`--` means no usage was attributed: the phase was excluded by the Artifact Plan or has not run.

> **How to read this.** Cost is computed at API list price from the token counts in the session logs; a subscription or negotiated rate bills differently, so compare phases with each other rather than against a single record. Subagent rows are exact. Main-session turns are attributed to the phase the session was in when they ran (see the script header for the markers), so orchestration overhead lands on the phase being orchestrated. Active time sums the gaps between responses, capping each gap at 5 minutes, so time spent waiting on a person is excluded.
