-- Phase 2 wave 1 (weeks 13-14): M01 Admissions, M02 SIS, M03 Curriculum, M04 Course Registration.
INSERT INTO app_role (code, name, description) VALUES
 ('ADMISSIONS', 'Admissions Officer', 'Reviews applications and admits students')
ON CONFLICT (code) DO NOTHING;

-- M01 Admissions and Enrollment
CREATE TABLE admission_application (
    id                BIGSERIAL PRIMARY KEY,
    application_no    VARCHAR(30)  NOT NULL UNIQUE,
    full_name         VARCHAR(200) NOT NULL,
    email             VARCHAR(200) NOT NULL,
    date_of_birth     DATE,
    program_id        BIGINT       NOT NULL REFERENCES program(id),
    academic_year_id  BIGINT       NOT NULL REFERENCES academic_year(id),
    qualifying_score  NUMERIC(5,2) CHECK (qualifying_score BETWEEN 0 AND 100),
    status            VARCHAR(20)  NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN ('SUBMITTED','ADMITTED','REJECTED')),
    decision_reason   VARCHAR(300),
    decided_by        VARCHAR(60),
    decided_at        TIMESTAMPTZ,
    student_id        BIGINT       UNIQUE REFERENCES app_user(id),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK ((status = 'ADMITTED') = (student_id IS NOT NULL))
);

-- M02 Student Information System: one record per admitted student
CREATE TABLE student_profile (
    student_id        BIGINT      PRIMARY KEY REFERENCES app_user(id),
    roll_no           VARCHAR(30) NOT NULL UNIQUE,
    application_id    BIGINT      NOT NULL UNIQUE REFERENCES admission_application(id),
    program_id        BIGINT      NOT NULL REFERENCES program(id),
    regulation_id     BIGINT      NOT NULL REFERENCES regulation(id),
    admission_year_id BIGINT      NOT NULL REFERENCES academic_year(id),
    current_semester  INT         NOT NULL DEFAULT 1 CHECK (current_semester BETWEEN 1 AND 14),
    status            VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','ON_HOLD','WITHDRAWN','GRADUATED')),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- M03 Curriculum: courses per regulation and semester
CREATE TABLE curriculum_course (
    id             BIGSERIAL PRIMARY KEY,
    regulation_id  BIGINT      NOT NULL REFERENCES regulation(id),
    semester       INT         NOT NULL CHECK (semester BETWEEN 1 AND 14),
    course_id      BIGINT      NOT NULL REFERENCES course(id),
    category       VARCHAR(20) NOT NULL DEFAULT 'CORE' CHECK (category IN ('CORE','ELECTIVE')),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (regulation_id, course_id)
);

-- M04 Course Registration
CREATE TABLE course_offering (
    id                BIGSERIAL PRIMARY KEY,
    course_id         BIGINT      NOT NULL REFERENCES course(id),
    academic_year_id  BIGINT      NOT NULL REFERENCES academic_year(id),
    semester          INT         NOT NULL CHECK (semester BETWEEN 1 AND 14),
    section           VARCHAR(10) NOT NULL DEFAULT 'A',
    capacity          INT         NOT NULL CHECK (capacity > 0),
    status            VARCHAR(20) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','PUBLISHED')),
    published_by      VARCHAR(60),
    published_at      TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (course_id, academic_year_id, semester, section)
);

CREATE TABLE course_registration (
    id                    BIGSERIAL PRIMARY KEY,
    offering_id           BIGINT      NOT NULL REFERENCES course_offering(id),
    student_id            BIGINT      NOT NULL REFERENCES student_profile(student_id),
    curriculum_course_id  BIGINT      NOT NULL REFERENCES curriculum_course(id),
    registered_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (offering_id, student_id)
);

-- A published roster is frozen: no rows added or removed, and the offering cannot reopen.
CREATE FUNCTION forbid_change_to_published_roster() RETURNS trigger AS $$
DECLARE st VARCHAR(20);
BEGIN
    SELECT status INTO st FROM course_offering WHERE id = COALESCE(NEW.offering_id, OLD.offering_id);
    IF st = 'PUBLISHED' THEN RAISE EXCEPTION 'roster of offering % is published and frozen', COALESCE(NEW.offering_id, OLD.offering_id); END IF;
    RETURN COALESCE(NEW, OLD);
END $$ LANGUAGE plpgsql;
CREATE TRIGGER trg_roster_frozen BEFORE INSERT OR UPDATE OR DELETE ON course_registration
    FOR EACH ROW EXECUTE FUNCTION forbid_change_to_published_roster();

CREATE FUNCTION forbid_unpublish() RETURNS trigger AS $$
BEGIN
    IF OLD.status = 'PUBLISHED' AND NEW.status <> 'PUBLISHED' THEN RAISE EXCEPTION 'published offering % cannot reopen', OLD.id; END IF;
    RETURN NEW;
END $$ LANGUAGE plpgsql;
CREATE TRIGGER trg_offering_no_unpublish BEFORE UPDATE ON course_offering
    FOR EACH ROW EXECUTE FUNCTION forbid_unpublish();
