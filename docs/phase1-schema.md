# Phase 1 database schema (PostgreSQL)

Generated from the live database after Flyway migrations `V1__foundation.sql` and `V2__seed_roles_and_workflows.sql`. 15 tables.

Keys: **PK** primary key, **UQ** unique, **FK** foreign key.


## Master data


### `campus`

University campuses.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `code` | varchar(20) | yes | UQ |  |
| `name` | varchar(200) | yes |  |  |
| `address` | varchar(500) |  |  |  |
| `active` | boolean | yes |  | true |
| `created_at` | timestamptz | yes |  | now() |
| `updated_at` | timestamptz | yes |  | now() |

### `school`

Schools / faculties under a campus.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `code` | varchar(20) | yes | UQ |  |
| `name` | varchar(200) | yes |  |  |
| `campus_id` | bigint | yes | FK → campus.id |  |
| `active` | boolean | yes |  | true |
| `created_at` | timestamptz | yes |  | now() |
| `updated_at` | timestamptz | yes |  | now() |

### `department`

Departments under a school.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `code` | varchar(20) | yes | UQ |  |
| `name` | varchar(200) | yes |  |  |
| `school_id` | bigint | yes | FK → school.id |  |
| `active` | boolean | yes |  | true |
| `created_at` | timestamptz | yes |  | now() |
| `updated_at` | timestamptz | yes |  | now() |

### `program`

Degree programs (UG, PG, PhD...) offered by a department.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `code` | varchar(20) | yes | UQ |  |
| `name` | varchar(200) | yes |  |  |
| `level` | varchar(20) | yes |  |  |
| `duration_years` | integer | yes |  |  |
| `total_credits` | integer |  |  |  |
| `department_id` | bigint | yes | FK → department.id |  |
| `active` | boolean | yes |  | true |
| `created_at` | timestamptz | yes |  | now() |
| `updated_at` | timestamptz | yes |  | now() |

### `regulation`

Curriculum regulation versions per program.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `code` | varchar(20) | yes | UQ |  |
| `name` | varchar(200) | yes |  |  |
| `program_id` | bigint | yes | FK → program.id |  |
| `effective_from` | date | yes |  |  |
| `active` | boolean | yes |  | true |
| `created_at` | timestamptz | yes |  | now() |
| `updated_at` | timestamptz | yes |  | now() |

### `course`

Course catalog with credits and type.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `code` | varchar(20) | yes | UQ |  |
| `title` | varchar(200) | yes |  |  |
| `credits` | numeric | yes |  |  |
| `course_type` | varchar(20) | yes |  | 'THEORY'::character varying |
| `department_id` | bigint | yes | FK → department.id |  |
| `active` | boolean | yes |  | true |
| `created_at` | timestamptz | yes |  | now() |
| `updated_at` | timestamptz | yes |  | now() |

### `academic_year`

Academic years; exactly one is current.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `code` | varchar(20) | yes | UQ |  |
| `start_date` | date | yes |  |  |
| `end_date` | date | yes |  |  |
| `is_current` | boolean | yes |  | false |
| `active` | boolean | yes |  | true |
| `created_at` | timestamptz | yes |  | now() |
| `updated_at` | timestamptz | yes |  | now() |

## Identity and access


### `app_role`

Roles (ADMIN, REGISTRAR, DEAN, HOD, FACULTY, STUDENT, EVALUATOR, FINANCE, AUDITOR, IQAC).

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `code` | varchar(40) | yes | UQ |  |
| `name` | varchar(100) | yes |  |  |
| `description` | varchar(300) |  |  |  |

### `app_user`

Login accounts for students, faculty and staff, with university-wide unique ID.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `username` | varchar(60) | yes | UQ |  |
| `password_hash` | varchar(100) | yes |  |  |
| `full_name` | varchar(200) | yes |  |  |
| `email` | varchar(200) |  | UQ |  |
| `user_type` | varchar(20) | yes |  |  |
| `unique_id` | varchar(40) |  | UQ |  |
| `department_id` | bigint |  | FK → department.id |  |
| `active` | boolean | yes |  | true |
| `created_at` | timestamptz | yes |  | now() |
| `updated_at` | timestamptz | yes |  | now() |

### `app_user_role`

Which roles each user holds.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `user_id` | bigint | yes | PK, FK → app_user.id |  |
| `role_id` | bigint | yes | PK, FK → app_role.id |  |

## Workflow and approvals


### `workflow_definition`

A named approval process for one record type.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `code` | varchar(60) | yes | UQ |  |
| `name` | varchar(200) | yes |  |  |
| `entity_type` | varchar(60) | yes |  |  |
| `active` | boolean | yes |  | true |
| `created_at` | timestamptz | yes |  | now() |
| `updated_at` | timestamptz | yes |  | now() |

### `workflow_step`

Ordered steps; each names the approver role and SLA.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `definition_id` | bigint | yes | UQ, FK → workflow_definition.id |  |
| `step_order` | integer | yes | UQ |  |
| `name` | varchar(100) | yes |  |  |
| `approver_role` | varchar(40) | yes | FK → app_role.code |  |
| `sla_hours` | integer |  |  |  |

### `approval_request`

One record going through a workflow, with status and current step.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `definition_id` | bigint | yes | FK → workflow_definition.id |  |
| `entity_type` | varchar(60) | yes |  |  |
| `entity_id` | varchar(60) | yes |  |  |
| `title` | varchar(300) | yes |  |  |
| `status` | varchar(20) | yes |  |  |
| `current_step` | integer |  |  |  |
| `requested_by` | varchar(60) | yes |  |  |
| `step_due_at` | timestamptz |  |  |  |
| `created_at` | timestamptz | yes |  | now() |
| `updated_at` | timestamptz | yes |  | now() |

### `approval_action`

Every submit/approve/reject/cancel, with comment.

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `request_id` | bigint | yes | FK → approval_request.id |  |
| `step_order` | integer |  |  |  |
| `action` | varchar(20) | yes |  |  |
| `actor` | varchar(60) | yes |  |  |
| `comment` | varchar(1000) |  |  |  |
| `acted_at` | timestamptz | yes |  | now() |

## Audit


### `audit_log`

Append-only trail of every change and login (database blocks update/delete).

| Column | Type | Required | Key | Default |
|---|---|---|---|---|
| `id` | bigint | yes | PK | auto |
| `occurred_at` | timestamptz | yes |  | now() |
| `actor` | varchar(60) | yes |  |  |
| `action` | varchar(40) | yes |  |  |
| `entity_type` | varchar(60) | yes |  |  |
| `entity_id` | varchar(60) |  |  |  |
| `details` | text |  |  |  |
| `ip_address` | varchar(60) |  |  |  |

## Rules enforced in the database

- `program.level` must be DIPLOMA, UG, PG, PHD or CERTIFICATE; `duration_years` is 1 to 7.
- `course.course_type` must be THEORY, LAB, PROJECT, ELECTIVE or AUDIT; `credits` ≥ 0.
- `academic_year.end_date` must be after `start_date`; a partial unique index allows only one current year.
- `approval_request.status` is PENDING, APPROVED, REJECTED or CANCELLED; `approval_action.action` is SUBMIT, APPROVE, REJECT, CANCEL or COMMENT.
- `workflow_step.approver_role` must be an existing `app_role.code`; step order is unique per workflow.
- `audit_log` rejects UPDATE and DELETE through a trigger.

## Relationships

```
campus 1─* school 1─* department 1─* program 1─* regulation
                                  department 1─* course
                                  department 1─* app_user (optional)
app_user *─* app_role            (via app_user_role)
workflow_definition 1─* workflow_step
workflow_definition 1─* approval_request 1─* approval_action
```
