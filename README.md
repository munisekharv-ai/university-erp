# University ERP: Foundation + Exams → Results pilot

React (Vite) frontend, Spring Boot 4.2 backend (Java 21), PostgreSQL 16, Flyway migrations.

Phase 1 delivers the shared platform services that every later module (Admissions, SIS, Exams, Fees, NAAC/NBA...) builds on:

| Service | What is built |
|---|---|
| Master data | Campuses, schools, departments, programs, regulations, courses, academic years (one current). Soft delete only. |
| Identity and access | Users with university-wide unique IDs, 10 roles, JWT sign-in, role checks on every endpoint, password change and reset. |
| Workflow and approvals | Configurable multi-step workflows (each step = approver role + SLA hours), inbox per role, approve / reject / cancel, full history, overdue flag, `ApprovalCompletedEvent` for modules to react to outcomes. |
| Audit | Append-only audit log of every change and sign-in (PostgreSQL trigger blocks UPDATE/DELETE), searchable by record, user. |

Table definitions: [docs/phase1-schema.md](docs/phase1-schema.md).

### Pilot: M08 Examinations and Digital Evaluation → M09 Results and Academic Records

| Module | What is built |
|---|---|
| M08 Examinations | Exams with question parts and max marks, student registration with hall tickets, answer-script scanning, question-wise segmentation into page ranges, evaluator assignment, part-by-part mark entry by the assigned evaluator only, approval by the Controller of Examinations (never the evaluator) into an immutable versioned snapshot, revaluation (reopen → re-mark → approval v2), and award release that is refused until every script is approved. |
| M09 Results | Consumes each release through an inbox (duplicate delivery is a no-op), writes one versioned result per student in its own transaction (one failure does not block others), retries failed students automatically (3 attempts by default), supersedes the old version on revaluation, 10-point grades, SGPA/CGPA, and a trace from every result to its release, approved-marks version, question-part marks and answer segments. |

New role: `COE` (Controller of Examinations). Screens: **Examinations**, **My evaluation** (evaluators), **Results** (with release processing), **My results** (students).
Approved marks and releases are append-only in the database. Acceptance tests: [docs/operating-model/week01-m08-m09-acceptance-tests.md](docs/operating-model/week01-m08-m09-acceptance-tests.md), run with `scripts/pilot-acceptance.sh` (see below).

## Run locally

### Option A: one command with Docker (recommended)

**You need:** [Docker Desktop](https://www.docker.com/products/docker-desktop/) (Windows, Mac or Linux), running. Nothing else: Java, Maven, Node and PostgreSQL all run inside containers.

| Your computer | Start | Stop |
|---|---|---|
| Windows | Double-click `start.bat` | Double-click `stop.bat` |
| Mac / Linux | `bash start.sh` (in a terminal, from this folder) | `bash stop.sh` |
| Any (by hand) | `docker compose up -d --build` | `docker compose down` |

The first start downloads images and libraries and takes 5 to 10 minutes. Later starts take under a minute. The script opens the browser when the ERP is ready.

| What | Where |
|---|---|
| ERP web app | http://localhost:3000 |
| Backend API | http://localhost:8080/api (health check: http://localhost:8080/actuator/health) |
| PostgreSQL | `localhost:5432`, database / user / password `erp` |

**Default sign-in:** username `admin`, password `Admin@123`. Change it on the Profile page after signing in. To start with a different password, set `ERP_ADMIN_PASSWORD` before the first start.

Data is kept in the Docker volume `erp-pg` between restarts. `docker compose down -v` deletes it and the next start begins with an empty database. If port 3000, 8080 or 5432 is already used on your computer, set `ERP_WEB_PORT`, `ERP_API_PORT` or `ERP_DB_PORT` before starting (`start.bat` and `start.sh` always check port 3000).

### From a Jupyter notebook

With Docker Desktop running, open `ERP.ipynb` from this folder in Jupyter and run the cells from top to bottom. It starts the same containers as Option A, shows the ERP inside the notebook or in a browser tab, and stops it again. It needs no extra Python packages. If port 3000, 8080 or 5432 is taken, it picks the next free one and tells you. The code behind the cells is `erp_local.py`.

### Option B: run each part yourself (for development)

**You need:** Java 21, Maven 3.9+, Node.js 22+, and PostgreSQL 16 (or Docker for the database only).

1. **Database**: `docker compose up -d postgres` (or use any PostgreSQL 16 with database/user/password `erp`).
2. **Backend**:
   ```bash
   cd backend
   mvn spring-boot:run
   ```
   Flyway creates the tables on first start, and the default `admin` / `Admin@123` account is created.
3. **Frontend**:
   ```bash
   cd frontend
   npm install
   npm run dev
   ```
   Open http://localhost:5173. The dev server forwards `/api` to the backend on port 8080, and code changes show up straight away.

### Settings (environment variables)

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | `jdbc:postgresql://localhost:5432/erp`, `erp`, `erp` | Database connection |
| `ERP_JWT_SECRET` | dev-only value | **Set a random 32+ character secret in every real environment** |
| `ERP_JWT_TTL` | `480` | Token lifetime in minutes |
| `ERP_ADMIN_PASSWORD` | `Admin@123` | Password for the first admin account |
| `ERP_RESULTS_MAX_ATTEMPTS` | `3` | Automatic attempts per award release before it needs a human |
| `ERP_RESULTS_RETRY_MS` | `30000` | How often unfinished releases are retried |
| `ERP_FAULT_INJECTION` | `false` | Staging-only failure drill for result generation. Never enable in production |
| `ERP_CORS_ORIGINS` | `http://localhost:5173` | Allowed frontend origins |

### Run the pilot acceptance tests

Start the backend with failure injection on (staging only), then run the script. It creates its own synthetic course, users and exam.

```bash
ERP_FAULT_INJECTION=true ERP_RESULTS_RETRY_MS=5000 mvn -f backend spring-boot:run   # or set both in docker-compose.yml
bash scripts/pilot-acceptance.sh        # needs curl and jq; expects "32 passed, 0 failed"
```

### Staging and failure drills

```bash
docker compose -p erp-staging -f docker-compose.yml -f docker-compose.staging.yml up -d --build   # app :3001, API :8081
API=http://localhost:8081/api bash scripts/staging-verify.sh   # health + acceptance + metrics -> evidence/staging-verification.json
API=http://localhost:8081/api bash scripts/drill-restart.sh     # kill the backend mid-release and check recovery
```

Operations runbook: [docs/runbooks/m08-m09-operations.md](docs/runbooks/m08-m09-operations.md). Work orders: [ops/work-orders/README.md](ops/work-orders/README.md). Knowledge search: `python3 -I ops/knowledge/retrieve.py --selftest`.

## API overview

| Area | Endpoints |
|---|---|
| Auth | `POST /api/auth/login`, `GET /api/auth/me`, `POST /api/auth/change-password` |
| Master data | `GET/POST /api/master/{campuses,schools,departments,programs,regulations,courses,academic-years}`, `GET/PUT/DELETE .../{id}`, `GET /api/master/academic-years/current`, `GET /api/master/summary` |
| Users (ADMIN) | `GET/POST /api/admin/users`, `PUT /api/admin/users/{id}`, `POST /api/admin/users/{id}/reset-password`, `GET /api/admin/roles` |
| Workflow | `GET/POST /api/workflow/definitions`, `POST /api/workflow/requests`, `GET /api/workflow/requests/{inbox,mine}`, `GET /api/workflow/requests/{id}[/history]`, `POST /api/workflow/requests/{id}/{approve,reject,cancel}` |
| Exams (COE) | `GET/POST /api/exams`, `GET /api/exams/{id}`, `GET/POST /api/exams/{id}/registrations`, `POST /api/exams/{id}/scripts`, `PUT /api/exams/scripts/{id}/segments`, `POST /api/exams/scripts/assign`, `POST /api/exams/scripts/{id}/{approve,reopen}`, `POST /api/exams/{id}/release`, `GET /api/exams/{id}/releases` |
| Evaluation (EVALUATOR) | `GET /api/exams/scripts/mine`, `GET /api/exams/scripts/{id}`, `PUT /api/exams/scripts/{id}/marks` |
| Results | `GET /api/results?examId=&includeSuperseded=`, `GET /api/results/{id}/trace`, `GET /api/results/students/{id}`, `GET /api/results/me`, `GET /api/results/releases`, `POST /api/results/releases/{id}/process`, `POST /api/results/releases/{id}/reset-attempts` (ADMIN), `POST /api/results/fault-injection` (ADMIN, staging only) |
| Audit (ADMIN, AUDITOR) | `GET /api/audit?entityType=&entityId=&actor=&page=&size=` |

Master-data writes need ADMIN or REGISTRAR. Reads need any signed-in user.

## How later modules plug in

- Add tables in a new Flyway file (`V3__admissions.sql`, ...). Never edit an applied migration.
- Reference `department`, `program`, `course`, `academic_year` and `app_user` by id.
- Call `AuditService.record(...)` inside every write transaction.
- For anything needing sign-off, seed a `workflow_definition`, call `WorkflowService.submit(...)`, and handle `ApprovalCompletedEvent` with an `@EventListener` to update the module's own record.

## Not yet in Phase 1

- Single sign-on (SAML/OIDC with the university directory). JWT login is in place and can sit behind SSO later.
- Automatic escalation when an approval passes its SLA (requests are flagged overdue; a scheduler can escalate in a later phase).
- Document management and notifications services (planned with Phase 2 modules that need them).
- Automated test suite. Phase 1 was verified with an end-to-end API run and a browser run.
