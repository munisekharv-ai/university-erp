# Week 1: Role registry and approval authority (agreed 14 Dec 2026)

## 27 agent roles

### Company operations agents (6)

| ID | Role | Owns | Can do | Cannot do |
|---|---|---|---|---|
| C01 | Coordinator | Work-order routing, scheduling, worker capacity, retries | Create/assign work orders, restart workflows, merge to `main` after QR sign-off | Release to production, change policy |
| C02 | R&D | Architecture, cross-module contracts, K01 | Approve design (W02) and contract changes | Merge its own design changes without Coordinator |
| C03 | Repository | Git (T01), worktrees, branch rules, migrations order | Create branches/worktrees, pin commits, enforce Flyway numbering | Approve its own PRs |
| C04 | Quality and Release | CI/CD (T03), artifacts (T04), staging (T05), W04/W05 | Block or pass a PR, deploy to staging, prepare a release | Deploy to production without human approval |
| C05 | Customer Operations | W06 Onboarding, W07 Support, K03 | Open/close tickets, request fixes, run onboarding in staging | Change code |
| C06 | Business Operations | W08 Reporting, cost and metrics | Publish weekly metrics, flag budget overruns | Change capacity without Coordinator |

### ERP module agents (21)

| ID | Module | ID | Module |
|---|---|---|---|
| M01 | Admissions and Enrollment | M12 | Procurement, Inventory, and Assets |
| M02 | Student Information System | M13 | Library Management |
| M03 | Curriculum and Academic Planning | M14 | Campus Services |
| M04 | Course Registration | M15 | Student Support and Grievances |
| M05 | Timetable and Resource Scheduling | M16 | Training, Internships, and Placements |
| M06 | Attendance and Mentoring | M17 | Research and Innovation |
| M07 | Learning Management Integration | M18 | Quality Assurance and Accreditation |
| M08 | Examinations and Digital Evaluation | M19 | Alumni and Convocation |
| M09 | Results and Academic Records | M20 | Transport Management |
| M10 | Fees, Scholarships, and Finance | M21 | Outreach and Extension Activities |
| M11 | HR, Payroll, and Faculty Management | | |

Every module agent: owns its own package (`edu.university.erp.<module>`), its own Flyway migrations, and its own UI routes; reads shared master data by id; calls `AuditService.record` on every write; may only change another module through a published contract agreed in W02.

## Approval authority

| Action | Who approves |
|---|---|
| Design / cross-module contract | R&D + both affected module agents |
| Pull request merge to `main` | Quality and Release (checks green) then Coordinator |
| Staging deploy | Quality and Release |
| Policy exception (retry limit, skipped check, scope change) | **Ramesh** |
| Production release | **Ramesh** (always) |

Designated human approver: **Ramesh** (confirmed 14 Dec 2026). No backup named yet.

In the application, the policy exception "give a failed award release more attempts" is ADMIN-only (`POST /api/results/releases/{id}/reset-attempts`).
