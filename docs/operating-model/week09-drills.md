# Week 9: failure-recovery drills

## Drill 1: backend restart mid-release (14 Dec 2026)
`scripts/drill-restart.sh` kills the backend while an award release is half processed (PARTIAL, 2 of 3 results).
After the restart the release resumed from the inbox and finished in 2 of 3 attempts, with exactly one result per
student and no second release. 10/10 checks passed; it also runs in CI on every pull request.

## Drill 2: CI failure + coordinator restart (15 Dec 2026), work order WO-0001
| Step | What happened | Evidence |
|---|---|---|
| Intake | `wo.sh new C04 "CI failure drill"` opened WO-0001 on `wo/WO-0001-ci-failure-drill`, base pinned to `main` @ 398decaf24f6 | `ops/work-orders/WO-0001.json` |
| Inject | A defect in `GradeScale` (pass mark 40 → 41) was committed | commit f81cf9b |
| CI catches it | CI run 49457200288 failed at "Backend build and unit tests" (`GradeScaleTest`); later steps were skipped, evidence still uploaded | artifact `evidence-WO-0001-68ed0b2a9f0c` |
| Coordinator restart | All local state discarded; a fresh clone listed WO-0001 as BLOCKED from `origin` and `wo.sh resume WO-0001` rebuilt its worktree on the same branch and base. No new work order or branch was created | `wo.sh list`, `wo.sh resume` output |
| Finding | `resume` failed in a shallow, single-branch clone (`--track` refused). Fixed in the same work order | `scripts/wo.sh` |
| Fix | Defect reverted; unit tests pass locally; one new CI run (retry policy: one re-run per failure) | see WO-0001 history |
| Duplicate release | Not applicable to CI; covered by Drill 1 and the release guard (AT4) | `scripts/pilot-acceptance.sh` |

Human decisions needed: none during the drill. Merging this work order's branch needs Ramesh.
