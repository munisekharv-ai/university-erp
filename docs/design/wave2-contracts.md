# Phase 2 wave 2: M05–M07 contracts (part 1)

Weeks 15–16. Work order WO-0009. First integration: use faculty and registration
records to schedule a class, record attendance and sync the LMS roster.
Checks: `scripts/wave2-integration.sh` (39 checks, run in CI). Schema: `V6__wave2_timetable_attendance_lms.sql`.
M10 Finance and M11 HR are in part 2 below.

| Agent | Package | Owns | Contract |
|---|---|---|---|
| M05 Timetable and Resource Scheduling | `timetable` | `room`, `timetable_slot` | A class is scheduled only for a published roster (M04), taught by an active FACULTY user, in an active room that seats the roster. No faculty member or room is booked at overlapping times on the same weekday in the same academic year and term (odd or even semesters). Checked by the service with a clear message; a database trigger is the backstop. A class with attendance cannot be removed. |
| M06 Attendance and Mentoring | `attendance` | `class_meeting`, `attendance_record`, `mentor_assignment` | Attendance is taken once per class and date, on the class's weekday, not in the future, by the faculty member who teaches it (or ADMIN), marking every roster student and nobody else. PRESENT and LATE count as attended; EXCUSED is left out. Below `erp.attendance.threshold` (75%) a student is flagged to their mentor (a faculty member). |
| M07 Learning Management Integration | `lms` | `lms_course`, `lms_enrollment`, `lms_sync_run` | Only a published roster is synced. The LMS course (simulated in staging) holds the roster students as STUDENT and the scheduled teachers as INSTRUCTOR. Sync adds, reactivates or drops to match, never deletes, logs every run, and is a no-op when nothing changed. |

## API

| Method and path | Roles |
|---|---|
| `GET/POST /api/timetable/rooms` | read: staff and faculty; create: ADMIN, REGISTRAR |
| `GET /api/timetable/slots[?offeringId=&facultyId=]`, `POST /api/timetable/slots`, `DELETE /api/timetable/slots/{id}` | read: staff and faculty; change: ADMIN, REGISTRAR, HOD |
| `GET /api/timetable/me` | faculty: classes they teach; students: their classes |
| `POST /api/attendance/slots/{slotId}` `{date, entries:[{studentId,status}]}` | the class's faculty member, or ADMIN |
| `GET /api/attendance/offerings/{offeringId}` | staff and faculty |
| `GET /api/attendance/me`, `GET /api/attendance/mentees` | student; mentor (FACULTY) |
| `POST /api/attendance/mentors` `{studentId, mentorId}` | ADMIN, REGISTRAR, HOD |
| `POST /api/lms/offerings/{id}/sync`, `GET /api/lms/offerings/{id}` | sync: ADMIN, REGISTRAR, HOD; read: staff and faculty |

## Not yet
- Screens for M05–M07.
- Attendance corrections after the class (with a reason and audit).
- A real LMS connector; staging uses the simulated tables.

# Part 2: M10 and M11 (WO-0010, 22 Dec)

"Verify fee and employee records separately": `scripts/wave2-fees.sh` (21 checks) and
`scripts/wave2-employees.sh` (20 checks), each its own CI step. Schema: `V7__wave2_finance_hr.sql`.

| Agent | Package | Owns | Contract |
|---|---|---|---|
| M10 Fees, Scholarships and Finance | `finance` | `fee_structure_item`, `fee_invoice`, `fee_invoice_line`, `fee_concession`, `fee_payment` | One invoice per student, year and semester, copied from the fee structure when issued; later structure changes do not alter it. Re-running generation is safe. Invoices, lines, concessions and payments are append-only (database triggers). Balance = total − concessions − payments; nothing may exceed it; a payment reference is used once; each payment gets a receipt number. Status UNPAID, PARTIAL or PAID is derived, never stored. Students see only their own invoices. |
| M11 HR, Payroll and Faculty Management | `hr` | `employee_record` | One record per FACULTY or STAFF account, unique employee number. Status ACTIVE, ON_LEAVE or EXITED; EXITED is final and lists the classes that need a new teacher. M05 refuses to schedule a faculty member whose record is not ACTIVE (faculty without a record are still allowed, so existing data keeps working). Employees see only their own record. New role HR. |

| Method and path | Roles |
|---|---|
| `GET/POST /api/finance/structure` | read: ADMIN, FINANCE, REGISTRAR, AUDITOR; change: ADMIN, FINANCE |
| `POST /api/finance/invoices/generate`, `POST /api/finance/invoices/{id}/payments`, `POST …/{id}/concessions` | ADMIN, FINANCE |
| `GET /api/finance/invoices[?programId=&academicYearId=&status=]` | ADMIN, FINANCE, REGISTRAR, AUDITOR |
| `GET /api/finance/invoices/{id}`, `GET /api/finance/invoices/me` | staff above; a student only their own |
| `POST /api/hr/employees`, `POST …/{userId}/status`, `POST …/{userId}/exit` | ADMIN, HR |
| `GET /api/hr/employees`, `GET /api/hr/employees/{userId}` | ADMIN, HR, HOD, DEAN, AUDITOR |
| `GET /api/hr/employees/me` | the employee |

Not yet: payroll, payment gateway, refunds (as new negative-entry rows). Screens: done in WO-0011.

## Screens (WO-0011, 23 Dec)
Timetable (schedule a class, rooms, clashes explained), Attendance (faculty take
attendance for their classes, mentees, class summary, mentor assignment; students
see My attendance), LMS sync, Fees (structure, issue invoices, payments and
concessions; students see My fees) and Employees (records, leave, exit). Two small
read endpoints were added for the forms: `GET /api/timetable/faculty` and
`GET /api/hr/employees/candidates`. Checked in a browser against a staging-configured
backend; screenshots in `docs/screenshots/wave2/`.
