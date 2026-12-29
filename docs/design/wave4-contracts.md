# Phase 2 wave 4 contracts (weeks 19-20: M16-M19, M21)

Schedule exit check for the wave: trace approved assessment and outreach evidence into reporting, and verify the
initial placement, research, and graduation workflows. Each module below is built by its own module agent under one
work order, verified in CI and released to staging before the next one starts. Synthetic data only.

## M16 Training, Internships and Placements (WO-0018, migration V13, package `placement`)

Owner: M16 agent. New role: `PLACEMENT` (Training and Placement Officer).

| Contract | Rule |
|---|---|
| Companies | Registered by the placement office; names are unique without regard to case. |
| Drives | `PLACEMENT` (package is annual CTC) or `INTERNSHIP` (monthly stipend). Open to chosen programs, with an apply-by date (not in the past), a minimum semester, an optional minimum CGPA and maximum backlogs, a dream flag, and at least one named round. Numbered `DRV-00000`. |
| Eligibility | CGPA is the credit-weighted grade point over the student's CURRENT published results (M09); a backlog is a CURRENT result with grade point 0. A student with no published results does not meet a CGPA rule. The student sees every reason they are not eligible before applying. Only ACTIVE students take part. |
| Applications | One per student per drive. The office clears rounds one at a time or rejects; an offer is possible only after the last round. The student accepts or declines, or withdraws before an offer. Every step is written to the append-only `application_event` log. |
| One-offer policy | After accepting a placement offer, a student can apply only to dream drives (and to internship drives). |
| Drive closure | A drive can be completed only when no application is still applied, in process or offered. |
| Internships | Recorded by the student with an active faculty mentor; may link an accepted internship offer. Only the mentor signs off completion, with a grade on the university scale. |
| Reporting | `/placement/report` gives per-drive applied, offered and accepted counts, students placed, highest and median accepted package, and internship completion. It is the placement evidence that M18 Accreditation reads. |

Verification: `scripts/wave4-placement.sh` (60 checks), which publishes real M09 results through the exam pipeline
before testing eligibility.
