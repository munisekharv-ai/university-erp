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
| 9 | 5 Feb – 11 Feb | Failure recovery | Coordinator + Quality and Release | **Mostly done** 14 Dec: `scripts/drill-restart.sh` kills the backend mid-release; it resumes within policy, no duplicate results or releases (10/10). Lost hand-offs are recovered. Still to do: the CI-failure drill, which needs CI running on a pull request |
| 10 | 12 Feb – 18 Feb | Onboarding and support (W06, W07) | Customer Operations | **Done early** 16 Dec: Demo University onboarded into staging from a spec (WO-0002); ticket TKT-0001 raised, fixed in WO-0003, verified in staging, closed. See `week10-onboarding-support.md` |
| 11 | 19 Feb – 25 Feb | Release rehearsal and reporting (W05, W08) | Quality and Release + Business Operations | **Done early** 17 Dec (WO-0004): `scripts/release.sh` with approval gates, backup, verify and automatic rollback; staging rehearsal v0.1.0 → v0.2.0 → rollback → roll forward passed. `scripts/weekly-report.sh` produces the weekly metrics. See `week11-release-rehearsal.md` |
| 12 | 26 Feb – 4 Mar | End-to-end demonstration | Coordinator | **Done early** 18 Dec: REQ-0001 delivered request → WO-0005 → CI → release v0.3.0 in staging; TKT-0002 fixed in WO-0006 → v0.3.1, verified, closed. Completion test met in staging. See `week12-demonstration.md` |

## Phase 2: Onboard remaining module agents

| Weeks | Dates | Module agents | Status |
|---|---|---|---|
| 13–14 | 5 Mar – 18 Mar | M01–M04 | **First integration done early** 19 Dec (WO-0007): admit → student record → curriculum in force → registration → published roster; 33/33 checks in CI and on staging v0.4.0. Screens added 20 Dec (WO-0008) and checked in a browser. See `docs/design/wave1-contracts.md` |
| 15–16 | 19 Mar – 1 Apr | M05–M07, M10, M11 | **Part 1 done early** 21 Dec (WO-0009): M05–M07 schedule a class from faculty and a published roster, record attendance with mentor flags, and sync the LMS roster; 39/39 checks in CI and on staging v0.5.0. Part 2 done 22 Dec (WO-0010): fee records (21/21) and employee records (20/20) verified separately on staging v0.6.0. Screens added 23 Dec (WO-0011), staging v0.6.1. See `docs/design/wave2-contracts.md` |
| 17–18 | 2 Apr – 15 Apr | M12–M15, M20 | Not started |
| 19–20 | 16 Apr – 29 Apr | M16–M19, M21 | Not started |

## Weekly metrics

| Week | Work orders done without manual routing | Failed runs auto-recovered | Human decisions | Compute cost per verified change |
|---|---:|---:|---:|---:|
| 1 | 2 of 2 verified (WO-0002, WO-0003) | 1 CI failure fixed on its branch (WO-0001); all injected app failures auto-recovered | 7 | 3.8 runner minutes (15.1 min / 4 PRs merged) |

## Daily log

- **Fri 11 Dec 2026 (W1 D1):** Drafted [role registry and authority matrix](week01-roles-and-authority.md) and [M08 → M09 acceptance tests](week01-m08-m09-acceptance-tests.md). Waiting on Ramesh to confirm the human approver(s) and the kickoff date. Existing Phase 1 foundation code (master data, IAM, workflow, audit) in `erp/` is reused as the platform base.
- **Sat 12 Dec 2026 (W1 D2):** No reply yet on the human approver or kickoff date. Week 1 drafts unchanged. Week 2 (Git and work orders) needs a GitHub repository attached to the project; none is attached yet.
- **Sun 13 Dec 2026 (W1 D3):** No change. Still waiting on the human approver, kickoff date, and a GitHub repository for Week 2.
- **Mon 14 Dec 2026 (W1 D4):** No change. Still waiting on the human approver, kickoff date, and a GitHub repository for Week 2 (starts Fri 18 Dec).
- **Mon 14 Dec 2026 (W1 D4, later):** Ramesh asked to continue the remaining work and confirmed Ramesh as the approver and 11 Dec as kickoff. Built the pilot directly in `erp/`: M08 Examinations and Digital Evaluation (V3 migration, `exam` package, Examinations and My evaluation screens) and M09 Results (`result` package, Results and My results screens). `scripts/pilot-acceptance.sh` passes 31/31 checks covering AT1–AT8. Weeks 2–4 and 8 (Git, CI, knowledge retrieval, staging) need the GitHub repository and hosting; the repository `munisekharv-ai/university-erp` went live the same morning and the pilot was pushed to branch `feature/m08-m09-exams-results-pilot` for Ramesh to review.
- **Mon 14 Dec 2026 (W1 D4, Weeks 2–4):** Added the operating-model tooling on branch `feature/weeks-2-4-operating-model` (stacked on the pilot branch): agent and workflow registries (`ops/agents.yml`, `ops/operating-model.yml`), work orders with isolated worktrees (`scripts/wo.sh`), CI with evidence per work order (`.github/workflows/ci.yml`, `scripts/ci-evidence.sh`), and knowledge retrieval over K01–K03 (`ops/knowledge/`). Still open: Week 8 staging, Week 9 CI-failure and coordinator-restart drills, Weeks 10–12.
- **Mon 14 Dec 2026 (Weeks 8–9):** Branch `feature/weeks-8-9-staging-recovery` (stacked on Weeks 2–4): staging compose override, `results` health indicator and metrics, admin-only actuator, duplicate-release guard (new acceptance check, now 32), restart drill, and recovery of releases whose hand-off was lost in a crash. CI now also runs the restart drill. Pull requests wait on Ramesh's go-ahead.
- **Wed 16 Dec 2026 (W1 D6):** Week 10 done on work orders WO-0002 (onboarding + ticket record) and WO-0003 (fix). TKT-0001: new users could keep the shared onboarding password; now they must change it first. Verified in staging (11/11 ticket checks, 32/32 acceptance, 10/10 drill) and CI run 49712881013 green. Both work orders wait on Ramesh for landing on main.
- **Thu 17 Dec 2026 (W1 D7):** Week 11 done early on WO-0004: release tool with gates (staging approval, production only by Ramesh with a reference), backup, verification and automatic rollback. Rehearsal in staging passed: v0.1.0 baseline, release v0.2.0, roll back (data and schema restored), roll forward. First weekly report written (`docs/reports/week-01.md`). WO-0004 waits on Ramesh for landing on main.
- **Fri 18 Dec 2026 (W2 D1):** Week 12 done early. REQ-0001 (result summary per exam) went from intake to staging on WO-0005 (CI 50219360558, release v0.3.0, 37/37). TKT-0002 (bare 400 errors) was raised, fixed on WO-0006 (CI 50219644331), released as v0.3.1, verified 3/3 and closed. Phase 1 is complete in staging; WO-0004 to WO-0006 wait on Ramesh to land on main. Phase 2 (M01–M04) is next.
- **Sat 19 Dec 2026 (W2 D2):** Phase 2 wave 1 started early on WO-0007. M01–M04 built one module per commit: admissions (admit creates account and record in one transaction, no duplicates), student records, curriculum with the regulation in force, and course registration with capacity, frozen published rosters and late-admission handling. 33/33 integration checks pass in CI (run 50439723609) and on staging as release v0.4.0 (V5 migration), alongside 37/37 pilot checks. Next: screens for M01–M04.
- **Sun 20 Dec 2026 (W2 D3):** WO-0008 added the wave 1 screens (Admissions, Students, Curriculum, Course registration, My record), checked in a browser against staging: admit with a one-time temporary password, student record and curriculum, cohort registration reporting a frozen roster, and a new student's first sign-in. CI run 50577191672 green. Wave 1 (M01–M04) is complete in staging; next is wave 2 (M05–M07, M10, M11).
- **Mon 21 Dec 2026 (W2 D4):** Wave 2 part 1 on WO-0009 (kept on its branch, as Ramesh decided on 20 Dec): M05 timetable with clash and room-size checks, M06 attendance taken only by the class's teacher for its roster with 75% mentor flags, M07 LMS roster sync (re-run safe, drops rather than deletes). 39/39 in CI (run 50723534751) and on staging as v0.5.0 (V6 migration), with wave 1 and pilot checks still passing. Next: M10 fees and M11 employee records.
- **Tue 22 Dec 2026 (W2 D5):** Wave 2 part 2 on WO-0010: M10 fee structure, invoices (one per student and semester, unaffected by later structure changes), scholarship concessions and append-only payments with receipts; M11 employee records, with on-leave and exited faculty refused by the timetable. Verified separately: fees 21/21, employees 20/20, in CI (run 50966006388) and on staging as v0.6.0 (V7 migration). All earlier suites still pass. Next: screens for wave 2, then the Week 2 report on 24 Dec.
- **Wed 23 Dec 2026 (W2 D6):** WO-0011 added the wave 2 screens: Timetable (clashes explained), Attendance (faculty take attendance, mentees, class summary; students see their own), LMS sync, Fees (structure, invoices, payments, concessions; students see their own) and Employees (records, leave, exit). Checked in a browser; CI run 51240717635 green; staging v0.6.1 with every suite passing. Wave 2 (weeks 15–16) is complete in staging. Next: the Week 2 report on 24 Dec, then wave 3.
