# Phase 2 wave 1: M01–M04 contracts

Weeks 13–14. Work order WO-0007. First integration: admit a student, create the
student record, apply the correct curriculum, publish a course roster.
Checks: `scripts/wave1-integration.sh` (33 checks, run in CI). Schema: `V5__wave1_admissions_sis_curriculum_registration.sql`.

| Agent | Package | Owns | Contract to the next module |
|---|---|---|---|
| M01 Admissions and Enrollment | `admissions` | `admission_application` | Admitting a SUBMITTED application, in one transaction: creates the STUDENT account (must change password), gets the regulation in force from M03, asks M02 to create the record. Decided once; a second admit is refused (409). Refused admits leave no account. |
| M02 Student Information System | `sis` | `student_profile` | Exactly one record per admitted application. Pins program, regulation in force, admission year, current semester. Roll number `<PROGRAM>-<YY>-<NNNN>`. Staff read all; a student reads only their own. |
| M03 Curriculum and Academic Planning | `curriculum` | `curriculum_course` | The regulation in force is the program's active regulation with the latest `effective_from` on or before the admission year's start. It lists CORE and ELECTIVE courses per semester. |
| M04 Course Registration | `registration` | `course_offering`, `course_registration` | Registers each ACTIVE student into the CORE courses of their regulation for their current semester, into the first OPEN section with free capacity. Re-running is safe. Electives are not auto-registered. Publishing freezes a roster (database trigger); later students are reported as unplaced, not added. |

## API

| Method and path | Roles |
|---|---|
| `POST /api/admissions/applications`, `POST …/{id}/admit`, `POST …/{id}/reject` | ADMIN, REGISTRAR, ADMISSIONS |
| `GET /api/admissions/applications[?status=]` | also DEAN, HOD, AUDITOR |
| `GET /api/students[?programId=]`, `GET /api/students/{id}` | staff; a student only their own |
| `GET /api/students/me` | the signed-in student |
| `GET /api/curriculum/regulations/{id}`, `GET /api/curriculum/in-force?programId=&academicYearId=` | any signed-in user |
| `POST /api/curriculum/regulations/{id}/courses` | ADMIN, REGISTRAR, HOD |
| `POST /api/registration/offerings`, `POST /api/registration/cohort`, `POST …/offerings/{id}/publish` | ADMIN, REGISTRAR, HOD |
| `GET /api/registration/offerings`, `GET …/offerings/{id}/roster` | also DEAN, FACULTY, AUDITOR, COE |

## Not yet
- ~~Screens for M01–M04~~ done in WO-0008.
- Semester promotion, elective choice, add/drop after publishing.
- Feeding published rosters into M08 exam registration.

## Screens (WO-0008, 20 Dec)
Admissions, Students, Curriculum, Course registration (staff) and My record
(students). Checked in a browser against the staging backend v0.4.0: an
application was submitted, admitted (temporary password shown once), seen in
Students with its curriculum, registered through Register cohort (a frozen
roster was reported, not changed), and the new student changed the password
and opened My record. Screenshots: `docs/screenshots/wave1/`.
