# Week 11: Release rehearsal (W05) and weekly reporting (W08)

Work order WO-0004, agent C04 Quality and Release, run 17 Dec 2026 on a
staging-configured backend (port 8081, database `erp_rel`, fault injection on).

## Release tool: `scripts/release.sh`

| Command | What it does | Gate |
|---|---|---|
| `prepare <v> <commit> [prev]` | Writes `ops/releases/<v>.json`: commit, merged changes, new migrations, CI result on the commit | none |
| `approve <v> staging <who> "<ref>"` | Records who approved and where | any C04 agent or Ramesh |
| `approve <v> production Ramesh "<ref>"` | Same, for production | must be Ramesh, and must cite where Ramesh approved |
| `deploy <v> <target>` | Backs up the database (pg_dump), stops the old version, starts the new jar, waits for health, runs verification; rolls back by itself if any step fails | refuses without an approval for that target |
| `rollback <v> <target> "<reason>"` | Restores the pre-deploy backup and starts the previous version | reason required |
| `show` | Lists releases and what is live | none |

## Rehearsal (all steps passed; log in `docs/reports/week11-release-rehearsal.log`)

| Step | Result |
|---|---|
| v0.1.0 (398deca, before Week 10) approved for staging, deployed, verified | 32/32; Flyway 3 |
| Demo University onboarded on v0.1.0 | 22 accounts created |
| Prepare v0.2.0 (f384461, PRs 6 and 7) | 1 new migration found (V4), CI green on commit |
| Deploy v0.2.0 without approval | refused |
| Approve production by someone other than Ramesh | refused |
| Approve production by Ramesh without a reference | refused |
| Approve v0.2.0 for staging, deploy | backup taken, 32/32 verified, Flyway 4, `must_change_password` column present |
| Roll back v0.2.0 | v0.1.0 running, Flyway back to 3, column gone, the 22 onboarded accounts intact, acceptance 32/32 |
| Roll forward: deploy v0.2.0 again | 32/32 verified, Flyway 4; live version v0.2.0, previous v0.1.0 |

## Findings
- Rollback restores the database to the moment before the deploy. Anything
  written between deploy and rollback is lost (here: the verification run's
  users and exams, as expected). For production this means a rollback must be
  decided quickly, or data written since the deploy must be exported first.
- Flyway migrations are forward-only; rollback relies on the backup, not on
  down-migrations. Every deploy therefore takes a backup before starting.
- No production target exists yet; the production gate was exercised only by
  the refusals above.

## Weekly reporting
`scripts/weekly-report.sh <from> <to>` builds the weekly metrics from GitHub
Actions runs, PRs merged to main, work-order history and `ops/decisions.md`.
First report: `docs/reports/week-01.md`.
