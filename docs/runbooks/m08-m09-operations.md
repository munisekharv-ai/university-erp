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
