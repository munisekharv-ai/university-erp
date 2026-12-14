# University ERP: Phase 1 Foundation

React (Vite) frontend, Spring Boot 4.2 backend (Java 21), PostgreSQL 16, Flyway migrations.

Phase 1 delivers the shared platform services that every later module (Admissions, SIS, Exams, Fees, NAAC/NBA...) builds on:

| Service | What is built |
|---|---|
| Master data | Campuses, schools, departments, programs, regulations, courses, academic years (one current). Soft delete only. |
| Identity and access | Users with university-wide unique IDs, 10 roles, JWT sign-in, role checks on every endpoint, password change and reset. |
| Workflow and approvals | Configurable multi-step workflows (each step = approver role + SLA hours), inbox per role, approve / reject / cancel, full history, overdue flag, `ApprovalCompletedEvent` for modules to react to outcomes. |
| Audit | Append-only audit log of every change and sign-in (PostgreSQL trigger blocks UPDATE/DELETE), searchable by record, user. |

Table definitions: [docs/phase1-schema.md](docs/phase1-schema.md).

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

Data is kept in the Docker volume `erp-pg` between restarts. `docker compose down -v` deletes it and the next start begins with an empty database. If port 3000, 8080 or 5432 is already used on your computer, change the left-hand number of that port in `docker-compose.yml`.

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
| `ERP_CORS_ORIGINS` | `http://localhost:5173` | Allowed frontend origins |

## API overview

| Area | Endpoints |
|---|---|
| Auth | `POST /api/auth/login`, `GET /api/auth/me`, `POST /api/auth/change-password` |
| Master data | `GET/POST /api/master/{campuses,schools,departments,programs,regulations,courses,academic-years}`, `GET/PUT/DELETE .../{id}`, `GET /api/master/academic-years/current`, `GET /api/master/summary` |
| Users (ADMIN) | `GET/POST /api/admin/users`, `PUT /api/admin/users/{id}`, `POST /api/admin/users/{id}/reset-password`, `GET /api/admin/roles` |
| Workflow | `GET/POST /api/workflow/definitions`, `POST /api/workflow/requests`, `GET /api/workflow/requests/{inbox,mine}`, `GET /api/workflow/requests/{id}[/history]`, `POST /api/workflow/requests/{id}/{approve,reject,cancel}` |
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
