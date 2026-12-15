# Implementation schedule tracker

Kickoff: **Fri 11 Dec 2026** (confirmed by Ramesh). Human approver for policy exceptions and production releases: **Ramesh**.

## Phase 1: Build and demonstrate the operating model

| Week | Dates | Workstream | Lead agent | Status |
|---|---|---|---|---|
| 1 | 11 Dec – 17 Dec | Scope and authority | Coordinator + R&D | **Done** 14 Dec: roles, authority, acceptance tests agreed |
| 2 | 18 Dec – 24 Dec | Repository and work orders (T01, T02) | Repository + Coordinator | **Done early** 14 Dec: repository live; `scripts/wo.sh` creates a work order linked to its own branch, worktree and pinned base commit (tested) |
| 3 | 25 Dec – 31 Dec | CI and evidence storage (T03, T04) | Quality and Release + Repository | **Built early** 14 Dec: `.github/workflows/ci.yml` builds, tests, runs AT1–AT8 and uploads `evidence-WO-nnnn-<sha>`. First run happens when a pull request is opened |
| 4 | 1 Jan – 7 Jan | Knowledge retrieval (T06, K01–K03) | R&D + Repository | **Done early** 14 Dec: K01–K03 indexed, retrieval by source, version and institution scope passes 10/10 checks |
| 5 | 8 Jan – 14 Jan | Pilot design (W01, W02) | R&D + M08 + M09 | **Done early** 14 Dec: approved-marks contract, result versioning, traceability |
| 6–7 | 15 Jan – 28 Jan | Parallel implementation (W03) | M08 + M09 | **Done early** 14 Dec: M08 + M09 built, AT1–AT8 pass (31/31) |
| 8 | 29 Jan – 4 Feb | Staging integration (T05, W04) | Quality and Release | **Built early** 14 Dec: staging stack (`docker-compose.staging.yml`), results health and metrics, JSON logs; `scripts/staging-verify.sh` passed on a staging-configured backend (32/32 + trace). Docker run of the stack still to do on a machine with Docker |
| 9 | 5 Feb – 11 Feb | Failure recovery | Coordinator + Quality and Release | **Done early** 15 Dec: restart drill (14 Dec) and CI-failure + coordinator-restart drill on WO-0001: CI failed on the injected defect, a fresh coordinator resumed WO-0001, the fix went green. See `week09-drills.md` |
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
| 1 | n/a (no work-order registry yet) | 1 (injected, AT7) | 3 (approver, kickoff, repository) | n/a |
| 1 (to 15 Dec) | 1 of 1 (WO-0001, no manual routing) | 2 (restart drill, coordinator restart resumed WO-0001) | 6 (PR go-aheads and 4 merges) | 2 CI runs for 1 verified change (about 3 CI minutes) |

## Daily log

- **Fri 11 Dec 2026 (W1 D1):** Drafted [role registry and authority matrix](week01-roles-and-authority.md) and [M08 → M09 acceptance tests](week01-m08-m09-acceptance-tests.md). Waiting on Ramesh to confirm the human approver(s) and the kickoff date. Existing Phase 1 foundation code (master data, IAM, workflow, audit) in `erp/` is reused as the platform base.
- **Sat 12 Dec 2026 (W1 D2):** No reply yet on the human approver or kickoff date. Week 1 drafts unchanged. Week 2 (Git and work orders) needs a GitHub repository attached to the project; none is attached yet.
- **Sun 13 Dec 2026 (W1 D3):** No change. Still waiting on the human approver, kickoff date, and a GitHub repository for Week 2.
- **Mon 14 Dec 2026 (W1 D4):** No change. Still waiting on the human approver, kickoff date, and a GitHub repository for Week 2 (starts Fri 18 Dec).
- **Mon 14 Dec 2026 (W1 D4, later):** Ramesh asked to continue the remaining work and confirmed Ramesh as the approver and 11 Dec as kickoff. Built the pilot directly in `erp/`: M08 Examinations and Digital Evaluation (V3 migration, `exam` package, Examinations and My evaluation screens) and M09 Results (`result` package, Results and My results screens). `scripts/pilot-acceptance.sh` passes 31/31 checks covering AT1–AT8. Weeks 2–4 and 8 (Git, CI, knowledge retrieval, staging) need the GitHub repository and hosting; the repository `munisekharv-ai/university-erp` went live the same morning and the pilot was pushed to branch `feature/m08-m09-exams-results-pilot` for Ramesh to review.
- **Mon 14 Dec 2026 (W1 D4, Weeks 2–4):** Added the operating-model tooling on branch `feature/weeks-2-4-operating-model` (stacked on the pilot branch): agent and workflow registries (`ops/agents.yml`, `ops/operating-model.yml`), work orders with isolated worktrees (`scripts/wo.sh`), CI with evidence per work order (`.github/workflows/ci.yml`, `scripts/ci-evidence.sh`), and knowledge retrieval over K01–K03 (`ops/knowledge/`). Still open: Week 8 staging, Week 9 CI-failure and coordinator-restart drills, Weeks 10–12.
- **Mon 14 Dec 2026 (Weeks 8–9):** Branch `feature/weeks-8-9-staging-recovery` (stacked on Weeks 2–4): staging compose override, `results` health indicator and metrics, admin-only actuator, duplicate-release guard (new acceptance check, now 32), restart drill, and recovery of releases whose hand-off was lost in a crash. CI now also runs the restart drill. Pull requests wait on Ramesh's go-ahead.
- **Tue 15 Dec 2026 (W1 D5):** Week 9 CI-failure drill on work order WO-0001: injected defect failed CI run 49457200288 (evidence `evidence-WO-0001-68ed0b2a9f0c`); a fresh checkout resumed WO-0001 with `wo.sh resume` (fixed a bug in shallow clones on the way); fix passed CI run 49457484159 (`evidence-WO-0001-7854f1fb826b`). WO-0001 is VERIFIED on its branch and waits for Ramesh to approve landing it.
