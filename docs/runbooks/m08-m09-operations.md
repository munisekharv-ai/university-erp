# Runbook: Examinations to Results (M08 → M09)

## A release is PARTIAL or FAILED
1. Open **Results → Release processing**. Each failed student shows the attempt and error.
2. PARTIAL releases are retried automatically every `ERP_RESULTS_RETRY_MS` (30 s) up to `ERP_RESULTS_MAX_ATTEMPTS` (3).
3. A COE can press **Retry now**. Retrying is safe: results already created are never duplicated.
4. FAILED means attempts are used up. Fix the cause, then an ADMIN presses **Allow more attempts**. This is a policy exception and needs Ramesh's approval.

## Release is refused
The message lists scripts that are not APPROVED. Finish segmentation, evaluation and approval for those scripts, then release again. Nothing is sent to Results until every registered script is approved.

## Revaluation
COE opens the script, enters a reason and presses **Reopen for revaluation**. The evaluator re-marks, the COE approves (version 2), and a new release creates result version 2. Version 1 stays readable as SUPERSEDED.

## Failure drill (staging only)
Start the backend with `ERP_FAULT_INJECTION=true`, then `POST /api/results/fault-injection {"studentId": N, "times": 1}` as ADMIN before a release. Never enable in production.

## Staging (Week 8)
Start: `docker compose -p erp-staging -f docker-compose.yml -f docker-compose.staging.yml up -d --build` (app on http://localhost:3001, API on 8081, database on 5433, its own volume).
Verify: `API=http://localhost:8081/api bash scripts/staging-verify.sh` runs health, AT1–AT8 and metrics, and writes `evidence/staging-verification.json`.
Observe: `/actuator/health` shows a `results` component with release counts; any FAILED release turns it DOWN. `/actuator/metrics/erp.results.created`, `erp.results.failures` and `erp.results.release.attempts` need an ADMIN token. Logs are JSON lines (ECS).

## Restart drill (Week 9)
`API=http://localhost:8081/api bash scripts/drill-restart.sh` kills the backend while a release is half processed, then checks that it resumes from the inbox within the retry policy, with no duplicate results and no duplicate release. If the backend dies before handing a release to Results at all, the retry timer finds the release in `award_release` and processes it.

## Releases (Week 11)
- Release with `scripts/release.sh prepare`, `approve`, `deploy`. Production needs Ramesh's approval with a reference to where it was given.
- If verification fails after a deploy, the tool rolls back on its own. To roll back by hand: `scripts/release.sh rollback <v> <target> "<reason>"`.
- A rollback restores the database backup taken just before the deploy. Data written after the deploy is lost; export it first if it matters.
- Backups are in `backups/<target>-before-<v>-<time>.dump` and are not committed.
