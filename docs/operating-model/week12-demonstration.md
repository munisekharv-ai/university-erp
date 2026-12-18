# Week 12: End-to-end demonstration

Run 18 Dec 2026 on the staging-configured backend (port 8081, database
`erp_rel`, Demo University onboarded, synthetic data only). Raw log:
`docs/reports/week12-demo.log`.

## 1. Request to staging: REQ-0001

| Step | Workflow | Record |
|---|---|---|
| Request from Demo University's Controller of Examinations: per-exam students, passes, pass rate, grade spread, no double counting after revaluation | W01 Intake | `ops/requests/REQ-0001.json` |
| Routed to M09 by knowledge retrieval (K01 match on the `student_result` table); no person routed it | W01 + T06 | `routing.manual: false` |
| Design: `GET /api/results/summary?examId=`, staff only, CURRENT results only | W02 Design | same file |
| Work order WO-0005, branch `wo/WO-0005-result-summary-per-exam-for-the-coe`, base 7e1580c | T02 | `ops/work-orders/WO-0005.json` |
| Commit e45647c: endpoint, Results screen strip, 5 new acceptance checks (now 37) | W03 Implementation | Git |
| CI run [50219360558](https://github.com/munisekharv-ai/university-erp/actions/runs/50219360558) green, evidence `evidence-WO-0005-e45647c5b50f` | T03, T04 | GitHub Actions |
| Release v0.3.0 prepared from e45647c, approved for staging by C04, backup taken, deployed, 37/37 verified | W04, W05, T05 | `ops/releases/v0.3.0.json` |
| Deployed result: exam ES034551 summary served from staging: 3 students, 3 passed, pass rate 100%, grades O 2, P 1 | W04 | log |
| Result 14 traced on staging to release 7, approved marks v1 (approval 14) and answer segments 41–44 | W04 | log |

## 2. Verified support resolution: TKT-0002

| Step | Workflow | Record |
|---|---|---|
| Raised for Demo University: bad requests return a bare "Bad Request" with no reason; reproduced on staging v0.2.0, and 0/3 checks pass on v0.3.0 | W07 Support | `ops/support/TKT-0002.json` |
| Routed by C05 to C02 R&D (shared API error contract) as WO-0006 | W07, T02 | `ops/work-orders/WO-0006.json` |
| Fix b6c29d6: 400 responses name the missing or wrongly typed parameter, or say the JSON is invalid; `scripts/tkt-0002-checks.sh` added to CI | W03 | Git |
| CI run [50219644331](https://github.com/munisekharv-ai/university-erp/actions/runs/50219644331) green, evidence `evidence-WO-0006-036e52dc5559` | T03, T04 | GitHub Actions |
| Release v0.3.1 approved for staging, deployed, 37/37 verified; ticket checks 3/3 | W05, T05 | `ops/releases/v0.3.1.json` |
| Ticket VERIFIED, then CLOSED | W07 | ticket history |

## Week 12 completion test

| Criterion | Result |
|---|---|
| Agents route and complete routine work without manual hand-offs | Met in staging. REQ-0001 was routed by retrieval and TKT-0002 by C05; both went from intake through CI, release and verification without a person moving the work |
| A designated human authorises policy exceptions and any production release | Met. Production approval accepts only Ramesh with a reference (refusals shown in Week 11). Resetting a failed release's attempts is ADMIN only. Landing on main also waits on Ramesh |
| Pilot uses synthetic records and ends in staging | Met. No production target exists |
| Traceability from request to commit, tests and deployed result | Met, see the tables above |

## Known gaps
- Staging is a local staging-configured backend, not the Docker stack (no Docker in this environment). The frontend was built and linted in CI but not deployed to staging.
- Work orders WO-0004 to WO-0006 are on stacked branches and wait on Ramesh to land on main.
