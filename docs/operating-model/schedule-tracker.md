# Implementation schedule tracker

Kickoff assumed: **Fri 11 Dec 2026** (first daily run of the Schedule routine). Change this date and the ranges below if kickoff was different.

## Phase 1: Build and demonstrate the operating model

| Week | Dates | Workstream | Lead agent | Status |
|---|---|---|---|---|
| 1 | 11 Dec – 17 Dec | Scope and authority | Coordinator + R&D | In progress: drafts ready for review |
| 2 | 18 Dec – 24 Dec | Repository and work orders (T01, T02) | Repository + Coordinator | Not started |
| 3 | 25 Dec – 31 Dec | CI and evidence storage (T03, T04) | Quality and Release + Repository | Not started |
| 4 | 1 Jan – 7 Jan | Knowledge retrieval (T06, K01–K03) | R&D + Repository | Not started |
| 5 | 8 Jan – 14 Jan | Pilot design (W01, W02) | R&D + M08 + M09 | Not started |
| 6–7 | 15 Jan – 28 Jan | Parallel implementation (W03) | M08 + M09 | Not started |
| 8 | 29 Jan – 4 Feb | Staging integration (T05, W04) | Quality and Release | Not started |
| 9 | 5 Feb – 11 Feb | Failure recovery | Coordinator + Quality and Release | Not started |
| 10 | 12 Feb – 18 Feb | Onboarding and support (W06, W07) | Customer Operations | Not started |
| 11 | 19 Feb – 25 Feb | Release rehearsal and reporting (W05, W08) | Quality and Release + Business Operations | Not started |
| 12 | 26 Feb – 4 Mar | End-to-end demonstration | Coordinator | Not started |

## Phase 2: Onboard remaining module agents

| Weeks | Dates | Module agents | Status |
|---|---|---|---|
| 13–14 | 5 Mar – 18 Mar | M01–M04 | Not started |
| 15–16 | 19 Mar – 1 Apr | M05–M07, M10, M11 | Not started |
| 17–18 | 2 Apr – 15 Apr | M12–M15, M20 | Not started |
| 19–20 | 16 Apr – 29 Apr | M16–M19, M21 | Not started |

## Weekly metrics

| Week | Work orders done without manual routing | Failed runs auto-recovered | Human decisions | Compute cost per verified change |
|---|---:|---:|---:|---:|
| 1 | n/a (no work-order registry yet) | n/a | 0 | n/a |

## Daily log

- **Fri 11 Dec 2026 (W1 D1):** Drafted [role registry and authority matrix](week01-roles-and-authority.md) and [M08 → M09 acceptance tests](week01-m08-m09-acceptance-tests.md). Waiting on Ramesh to confirm the human approver(s) and the kickoff date. Existing Phase 1 foundation code (master data, IAM, workflow, audit) in `erp/` is reused as the platform base.
- **Sat 12 Dec 2026 (W1 D2):** No reply yet on the human approver or kickoff date. Week 1 drafts unchanged. Week 2 (Git and work orders) needs a GitHub repository attached to the project; none is attached yet.
- **Sun 13 Dec 2026 (W1 D3):** No change. Still waiting on the human approver, kickoff date, and a GitHub repository for Week 2.
- **Mon 14 Dec 2026 (W1 D4):** No change. Still waiting on the human approver, kickoff date, and a GitHub repository for Week 2 (starts Fri 18 Dec).
