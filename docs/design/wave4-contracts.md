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

## M17 Research and Innovation (WO-0019, migration V14, package `research`)

Owner: M17 agent. New role: `RESEARCH` (Research Office, which acts as the research committee).

| Contract | Rule |
|---|---|
| Proposals | Drafted by a faculty member, who becomes the principal investigator (PI), with co-investigators (faculty) and scholars, dates, a funding agency and a requested budget by head (equipment, consumables, travel, manpower, contingency, overhead). Numbered `RP-00000`. Only the PI edits a draft or a proposal sent back, and only the PI submits. |
| Review | The research office reviews a submitted proposal. Approval sanctions every requested head at or below the amount requested; sending back for revision and rejecting need comments. Nobody reviews their own proposal. Every step is kept in the append-only `project_review` log. |
| Spending | Recorded by the PI or a co-PI on an approved project, against a sanctioned head, dated within the project. A head can never go past its sanction (checked in the service and by a table constraint). Expenses are append-only. A closed project takes no more spending. |
| Visibility | The research office, deans, IQAC and auditors see every project; faculty see the projects they lead or belong to. |
| Outputs | Journal and conference papers, book chapters and patents are claimed by their author with a DOI or patent number (optional only for book chapters), indexing (Scopus, Web of Science, UGC-CARE) and optionally a project they are on. An identifier can be held by one live claim. Outputs count only once the research office verifies them; a rejection needs a reason. |
| Reporting | `/research/report` gives projects by status with sanctioned and spent totals, verified outputs by kind and indexing, and per-department funded projects, sanctions and verified outputs. It is the research evidence that M18 Accreditation reads. |

Verification: `scripts/wave4-research.sh` (49 checks).

## M18 Quality Assurance and Accreditation (WO-0020, migration V15, package `accreditation`)

Owner: M18 agent. Uses the existing `IQAC` role; deans and auditors can read.

| Contract | Rule |
|---|---|
| Cycles | Opened by the IQAC for NAAC, NBA or NIRF, with an academic year, a reporting period and optionally one department (NBA is per program). Numbered `AC-00000`. |
| Metrics | Each has a code unique in its cycle (for example 2.6.3), a title, a source and an owner, who must be active staff or faculty. Sources: `MANUAL`, or computed from ERP records. |
| Computed sources | `PASS_PERCENTAGE`: CURRENT published results (M09) for the cycle's academic year, traced to each exam, its award release numbers and the count of approved marks (M08) behind them. `PLACEMENT_PERCENTAGE`: students placed out of students who applied to placement drives closing in the period, traced to the drives (M16). `INTERNSHIPS_COMPLETED`: completed internships ending in the period (M16). `RESEARCH_GRANTS`: sanctioned amounts of approved projects starting in the period, traced to project numbers (M17). `VERIFIED_PUBLICATIONS`: verified outputs in the period's years, by kind, with identifiers (M17). All filter by the cycle's department when it has one. A computed value cannot be typed in, and a value cannot be computed when there are no source records. |
| Workflow | The owner (or the IQAC) computes or attaches evidence; only the owner enters a manual value and submits. A manual value needs at least one piece of evidence. The IQAC approves, or returns with a comment, but never a metric it owns. Approved metrics are frozen. Every step is in the append-only `metric_event` log; evidence is append-only too. |
| Submission | A cycle is submitted only when it has metrics and every one is approved. A submitted cycle changes no further. `/accreditation/cycles/{id}/report` is the submission pack: values, units, evidence, traces and history. |

Verification: `scripts/wave4-accreditation.sh` (38 checks). It publishes real exam results, runs a placement drive and an
internship, sanctions a research project and verifies a paper, then checks that each metric's value and trace match
those records exactly.

## M19 Alumni and Convocation (WO-0021, migration V16, package `alumni`)

Owner: M19 agent. New roles: `ALUMNI` (granted at conferral) and `ALUMNI_OFFICE`. The registrar runs convocations.

| Contract | Rule |
|---|---|
| Convocation | Opened by the registrar with a ceremony date (not in the past) and a minimum number of credits. Numbered `CV-00000`. |
| Nomination | All ACTIVE students of a program. A student already conferred, or waiting in another open convocation, is skipped, so nominating twice adds nobody. A student held in a conferred convocation can be nominated to the next one. |
| Clearance | Academic: credits earned (CURRENT results with grade point above 0, from M09) at least the minimum, and no CURRENT fail. Fees: no balance on any invoice (M10), after concessions and payments. Library: no open loan and no unpaid fine (M13). A graduand is CLEARED or HELD with every reason, and can see their own status and reasons. |
| Conferral | Runs the clearance again, then for each cleared graduand: certificate `DEG-<year>-<id>`, CGPA, class (8.0 and above first with distinction, 6.5 first, 5.0 second, otherwise pass), student record GRADUATED (M02), the ALUMNI role and an alumni profile. Held graduands stay held. A conferred convocation is closed. |
| Verification | `GET /convocation/verify/{certificateNo}` works without signing in, for employers. It returns validity, name, program, year and class, and nothing else. |
| Alumni | Alumni keep their own profile (contact, employer, city) and choose whether to be listed. Other alumni see listed alumni without email; the alumni office sees everyone. The office runs events with a capacity; alumni sign up once; a full or cancelled event takes no more. `/alumni/report` gives alumni and employment by year, degree classes and event turnout. |

Verification: `scripts/wave4-alumni.sh` (43 checks). It publishes two exams, invoices and pays fees and lends a library
book, then follows four students through clearance, holds, conferral, verification and alumni life.

## M21 Outreach and Extension Activities (WO-0023, migration V18, package `outreach`)

Owner: M21 agent. New role: `OUTREACH` (outreach coordinator, for NSS, NCC and extension).

| Contract | Rule |
|---|---|
| Proposal | Faculty or staff propose an NSS, NCC, extension, community or awareness activity with a partner, place and date (not in the past). Numbered `OA-00000`. |
| Approval | The outreach coordinator approves or rejects (with a reason), never an activity they organise. |
| Recording | Once the date has come, only the organiser lists the participating ACTIVE students with hours (up to 24; each student once; the list can be replaced until completion) and attaches evidence (append-only). Completion needs a report, at least one participant and at least one piece of evidence. |
| Verification | The coordinator verifies a completed activity, or sends it back to approved with a reason. Every step is in the append-only `outreach_event` log. |
| What counts | Only verified activities: in each student's extension record (`/outreach/me`, activities and total hours), in `/outreach/report` (by kind and department, with pending counts), and in the M18 metric `OUTREACH_ACTIVITIES` (migration V18 adds it). That metric counts verified activities held in the cycle's period for its department, traced to each activity number with its students and hours. |

Verification: `scripts/wave4-outreach.sh` (31 checks), ending with an accreditation cycle whose outreach metric is
computed, approved and submitted.

## Wave 4 demonstration (weeks 19–20)

Schedule check: "Trace approved assessment and outreach evidence into reporting. Verify the initial placement,
research, and graduation workflows." Staging v0.17.0, 2 Jan 2027, all sixteen suites passing.

| Demonstration | Where it is shown | Evidence |
|---|---|---|
| Approved assessment evidence into reporting | M18 `PASS_PERCENTAGE` is computed from CURRENT results of M08 approved marks released to M09, and its trace names each exam, its award releases and the number of approved marks | `wave4-accreditation.sh`: 75.00% from 4 results, traced to the exam, release 1 and 4 approved marks |
| Outreach evidence into reporting | M18 `OUTREACH_ACTIVITIES` counts only coordinator-verified M21 activities with evidence, traced to activity numbers, students and hours | `wave4-outreach.sh`: 2 verified activities, 19 hours, the rejected and unverified ones left out, carried into a submitted cycle report |
| Placement workflow | M16 eligibility from published results, rounds, offer, one-offer rule | `wave4-placement.sh` (60 checks) |
| Research workflow | M17 proposal review, sanctioned budget heads, spending limits, verified outputs | `wave4-research.sh` (49 checks) |
| Graduation workflow | M19 clearance on credits, fails, fees and library dues, then conferral, certificate and alumni record | `wave4-alumni.sh` (43 checks) |

