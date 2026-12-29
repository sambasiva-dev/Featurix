# Cost Report: enable-jwt-auth

- **Generated:** 2026-12-29 15:28 UTC by `phase-cost.py` -- do not edit by hand; re-run the script.
- **Pricing:** list prices as of 2026-11-11 (`tools/pricing.json`).
- **Sources:** 12 session log(s), 0 subagent log(s) attributed to this change.
- **Models:** `claude-sonnet-5-5` (199)

| Phase | Responses | Input | Output | Cache read | Cache write | Cost | of which subagents | Share | Active time |
| :-- | --: | --: | --: | --: | --: | --: | --: | --: | --: |
| `proposal` | 21 | 48 | 15.3K | 1.18M | 50.8K | $0.48 | $0.00 | 7% | 14m25s |
| `specs` | 39 | 96 | 38.6K | 4.78M | 81.3K | $1.19 | $0.00 | 17% | 19m25s |
| `design` | 48 | 106 | 69.0K | 5.81M | 117.6K | $1.74 | $0.00 | 25% | 39m01s |
| `test-plan` | 15 | 38 | 47.1K | 1.51M | 137.7K | $1.17 | $0.00 | 17% | 15m52s |
| `tasks` | 20 | 50 | 22.9K | 2.49M | 47.6K | $0.67 | $0.00 | 9% | 27m48s |
| `apply` | 15 | 34 | 11.5K | 2.57M | 26.8K | $0.48 | $0.00 | 7% | 21m59s |
| `e2e-test` | 4 | 8 | 5.5K | 434.0K | 6.7K | $0.13 | $0.00 | 2% | 1m46s |
| `performance-test` | -- | | | | | | | | |
| `business-specification` | 10 | 20 | 12.2K | 1.52M | 14.1K | $0.33 | $0.00 | 5% | 6m10s |
| `system-architecture` | 19 | 42 | 14.1K | 3.69M | 27.4K | $0.62 | $0.00 | 9% | 6m26s |
| `final-code-review` | -- | | | | | | | | |
| `review-fixes` | -- | | | | | | | | |
| `cost-report` | 4 | 12 | 3.2K | 853.4K | 4.3K | $0.13 | $0.00 | 2% | 10m07s |
| `archive` | 4 | 8 | 2.2K | 1.04M | 7.0K | $0.15 | $0.00 | 2% | 1m23s |
| **Total** | **199** | **462** | **241.6K** | **25.88M** | **521.3K** | **$7.09** | **$0.00** | 100% | **2h44m** |

`--` means no usage was attributed: the phase was excluded by the Artifact Plan or has not run.

> **How to read this.** Cost is computed at API list price from the token counts in the session logs; a subscription or negotiated rate bills differently, so compare phases with each other rather than against a single record. Subagent rows are exact. Main-session turns are attributed to the phase the session was in when they ran (see the script header for the markers), so orchestration overhead lands on the phase being orchestrated. Active time sums the gaps between responses, capping each gap at 5 minutes, so time spent waiting on a person is excluded.
