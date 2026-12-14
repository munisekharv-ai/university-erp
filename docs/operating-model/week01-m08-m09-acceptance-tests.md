# Week 1: M08 → M09 pilot acceptance tests (agreed; all passing 14 Dec 2026)

All data is synthetic. The pilot ends in staging.

| # | Given | When | Then |
|---|---|---|---|
| AT1 | A script segmented into question parts, each marked by an evaluator | The approver approves marks for every part | M08 stores an immutable approved-marks record with version 1, approver, timestamp, and the segment ids |
| AT2 | Some parts are still unmarked or unapproved | Someone tries to release awards | Release is refused with a clear reason; nothing reaches M09 |
| AT3 | Approved marks for a course exam | M08 releases awards | M09 receives one release event and creates result version 1 for each student |
| AT4 | The same release event is delivered twice | M09 processes it | Only one result version exists (idempotent) |
| AT5 | A result in M09 | An auditor opens its trace | It links to the release, the approved-marks version, each question-part mark, and the answer-segment id |
| AT6 | Marks are revised after revaluation and re-approved | M08 releases again | M09 creates result version 2; version 1 stays readable and marked superseded |
| AT7 | M09 grade computation fails for one student | The release is processed | Other students' results are created; the failure is logged and retried within policy, with no duplicate results |
| AT8 | Any step above | It changes data | An audit-log row exists for the change |

Contract fields to agree in Week 5: `releaseId`, `examId`, `courseId`, `studentId`, `marksVersion`, `parts[{questionPartId, segmentId, marks, maxMarks}]`, `approvedBy`, `approvedAt`.

## Status

Implemented and automated in `scripts/pilot-acceptance.sh` (31 checks, all passing on 14 Dec 2026 against PostgreSQL 16).
AT1–AT8 each have at least one check; extra checks cover role rules (evaluator cannot approve, students see only their own records) and marks above a part maximum.
The contract fields above are implemented as `award_release` + `award_release_line` (release → student → approved-marks version) and `marks_approval_part` (question part → segment → marks).
