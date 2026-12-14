-- =========================================================
-- Phase 1 Foundation: Master Data, IAM, Workflow, Audit
-- =========================================================

-- ---------- Master data ----------
CREATE TABLE campus (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(20)  NOT NULL UNIQUE,
    name        VARCHAR(200) NOT NULL,
    address     VARCHAR(500),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE school (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(20)  NOT NULL UNIQUE,
    name        VARCHAR(200) NOT NULL,
    campus_id   BIGINT       NOT NULL REFERENCES campus(id),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE department (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(20)  NOT NULL UNIQUE,
    name        VARCHAR(200) NOT NULL,
    school_id   BIGINT       NOT NULL REFERENCES school(id),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE program (
    id              BIGSERIAL PRIMARY KEY,
    code            VARCHAR(20)  NOT NULL UNIQUE,
    name            VARCHAR(200) NOT NULL,
    level           VARCHAR(20)  NOT NULL CHECK (level IN ('DIPLOMA','UG','PG','PHD','CERTIFICATE')),
    duration_years  INT          NOT NULL CHECK (duration_years BETWEEN 1 AND 7),
    total_credits   INT,
    department_id   BIGINT       NOT NULL REFERENCES department(id),
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE regulation (
    id              BIGSERIAL PRIMARY KEY,
    code            VARCHAR(20)  NOT NULL UNIQUE,
    name            VARCHAR(200) NOT NULL,
    program_id      BIGINT       NOT NULL REFERENCES program(id),
    effective_from  DATE         NOT NULL,
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE course (
    id              BIGSERIAL PRIMARY KEY,
    code            VARCHAR(20)  NOT NULL UNIQUE,
    title           VARCHAR(200) NOT NULL,
    credits         NUMERIC(4,1) NOT NULL CHECK (credits >= 0),
    course_type     VARCHAR(20)  NOT NULL DEFAULT 'THEORY' CHECK (course_type IN ('THEORY','LAB','PROJECT','ELECTIVE','AUDIT')),
    department_id   BIGINT       NOT NULL REFERENCES department(id),
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE academic_year (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(20)  NOT NULL UNIQUE,      -- e.g. 2026-27
    start_date  DATE         NOT NULL,
    end_date    DATE         NOT NULL,
    is_current  BOOLEAN      NOT NULL DEFAULT FALSE,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (end_date > start_date)
);
CREATE UNIQUE INDEX ux_academic_year_current ON academic_year(is_current) WHERE is_current;

-- ---------- Identity and access ----------
CREATE TABLE app_role (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(40)  NOT NULL UNIQUE,
    name        VARCHAR(100) NOT NULL,
    description VARCHAR(300)
);

CREATE TABLE app_user (
    id             BIGSERIAL PRIMARY KEY,
    username       VARCHAR(60)  NOT NULL UNIQUE,
    password_hash  VARCHAR(100) NOT NULL,
    full_name      VARCHAR(200) NOT NULL,
    email          VARCHAR(200) UNIQUE,
    user_type      VARCHAR(20)  NOT NULL CHECK (user_type IN ('STUDENT','FACULTY','STAFF','EXTERNAL')),
    unique_id      VARCHAR(40)  UNIQUE,          -- university-wide student / employee ID
    department_id  BIGINT       REFERENCES department(id),
    active         BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE app_user_role (
    user_id  BIGINT NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    role_id  BIGINT NOT NULL REFERENCES app_role(id),
    PRIMARY KEY (user_id, role_id)
);

-- ---------- Workflow and approvals ----------
CREATE TABLE workflow_definition (
    id           BIGSERIAL PRIMARY KEY,
    code         VARCHAR(60)  NOT NULL UNIQUE,
    name         VARCHAR(200) NOT NULL,
    entity_type  VARCHAR(60)  NOT NULL,
    active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE workflow_step (
    id                 BIGSERIAL PRIMARY KEY,
    definition_id      BIGINT      NOT NULL REFERENCES workflow_definition(id) ON DELETE CASCADE,
    step_order         INT         NOT NULL,
    name               VARCHAR(100) NOT NULL,
    approver_role      VARCHAR(40) NOT NULL REFERENCES app_role(code),
    sla_hours          INT,
    UNIQUE (definition_id, step_order)
);

CREATE TABLE approval_request (
    id             BIGSERIAL PRIMARY KEY,
    definition_id  BIGINT       NOT NULL REFERENCES workflow_definition(id),
    entity_type    VARCHAR(60)  NOT NULL,
    entity_id      VARCHAR(60)  NOT NULL,
    title          VARCHAR(300) NOT NULL,
    status         VARCHAR(20)  NOT NULL CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED')),
    current_step   INT,
    requested_by   VARCHAR(60)  NOT NULL,
    step_due_at    TIMESTAMPTZ,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_approval_request_status ON approval_request(status);
CREATE INDEX ix_approval_request_entity ON approval_request(entity_type, entity_id);

CREATE TABLE approval_action (
    id          BIGSERIAL PRIMARY KEY,
    request_id  BIGINT       NOT NULL REFERENCES approval_request(id) ON DELETE CASCADE,
    step_order  INT,
    action      VARCHAR(20)  NOT NULL CHECK (action IN ('SUBMIT','APPROVE','REJECT','CANCEL','COMMENT')),
    actor       VARCHAR(60)  NOT NULL,
    comment     VARCHAR(1000),
    acted_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- ---------- Audit ----------
CREATE TABLE audit_log (
    id           BIGSERIAL PRIMARY KEY,
    occurred_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor        VARCHAR(60)  NOT NULL,
    action       VARCHAR(40)  NOT NULL,
    entity_type  VARCHAR(60)  NOT NULL,
    entity_id    VARCHAR(60),
    details      TEXT,
    ip_address   VARCHAR(60)
);
CREATE INDEX ix_audit_entity ON audit_log(entity_type, entity_id);
CREATE INDEX ix_audit_actor  ON audit_log(actor);
CREATE INDEX ix_audit_time   ON audit_log(occurred_at DESC);

-- Audit rows are append-only
CREATE OR REPLACE FUNCTION audit_log_immutable() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_audit_log_immutable BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION audit_log_immutable();
