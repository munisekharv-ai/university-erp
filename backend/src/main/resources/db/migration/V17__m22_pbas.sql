-- M22 Performance Based Appraisal System (PBAS), added on 2 Jan 2027 at Ramesh's request.
-- Follows the UGC (Minimum Qualifications for Appointment of Teachers and other Academic Staff in Universities and
-- Colleges and other Measures for the Maintenance of Standards in Higher Education) Regulations, 2018, Appendix II:
-- Table 1 grades teaching (classes taken against classes assigned) and involvement in university activities;
-- Table 2 gives the academic and research score. Classes taken come from M06, exam duties from M08, projects and
-- verified outputs from M17; anything else is a self claim that the head of department verifies.
-- Reviews are by a head of department (the existing HOD role) in the faculty member's own department.

CREATE TABLE pbas_cycle (
    id           BIGSERIAL PRIMARY KEY,
    cycle_no     VARCHAR(30)  NOT NULL UNIQUE,
    title        VARCHAR(200) NOT NULL,
    period_from  DATE         NOT NULL,
    period_to    DATE         NOT NULL,
    status       VARCHAR(20)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CLOSED')),
    created_by   VARCHAR(60)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (period_to > period_from)
);

CREATE TABLE pbas_appraisal (
    id                BIGSERIAL PRIMARY KEY,
    cycle_id          BIGINT        NOT NULL REFERENCES pbas_cycle(id),
    faculty_id        BIGINT        NOT NULL REFERENCES app_user(id),
    department_id     BIGINT        REFERENCES department(id),
    discipline        VARCHAR(20)   NOT NULL DEFAULT 'SCIENCE' CHECK (discipline IN ('SCIENCE','HUMANITIES')),
    status            VARCHAR(20)   NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','SUBMITTED','RETURNED','FINALISED')),
    classes_assigned  INT           CHECK (classes_assigned > 0),
    classes_taken     INT           NOT NULL DEFAULT 0,
    teaching_pct      NUMERIC(5,2),
    teaching_grade    VARCHAR(20),
    activity_count    INT,
    activity_grade    VARCHAR(20),
    overall_grade     VARCHAR(20),
    research_score    NUMERIC(8,2),
    remarks           VARCHAR(1000),
    reviewed_by       VARCHAR(60),
    submitted_at      TIMESTAMPTZ,
    finalised_at      TIMESTAMPTZ,
    UNIQUE (cycle_id, faculty_id),
    CHECK ((status = 'FINALISED') = (overall_grade IS NOT NULL))
);

-- Table 1, item 2: (a) administrative responsibilities, (b) examination and evaluation duties, (c) student
-- co-curricular, extension and field activities, (d) seminars, conferences and workshops organised, (e) Ph.D.
-- guidance, (f) sponsored research projects, (g) a publication in a peer-reviewed or UGC-listed journal.
CREATE TABLE pbas_activity (
    id            BIGSERIAL PRIMARY KEY,
    appraisal_id  BIGINT        NOT NULL REFERENCES pbas_appraisal(id),
    code          CHAR(1)       NOT NULL CHECK (code IN ('a','b','c','d','e','f','g')),
    description   VARCHAR(300)  NOT NULL,
    evidence      VARCHAR(500),
    source        VARCHAR(10)   NOT NULL CHECK (source IN ('ERP','SELF')),
    status        VARCHAR(20)   NOT NULL CHECK (status IN ('CLAIMED','ACCEPTED','REJECTED')),
    review_note   VARCHAR(300)
);

CREATE TABLE pbas_research_item (
    id                BIGSERIAL PRIMARY KEY,
    appraisal_id      BIGINT        NOT NULL REFERENCES pbas_appraisal(id),
    category          VARCHAR(30)   NOT NULL,
    title             VARCHAR(400)  NOT NULL,
    evidence          VARCHAR(500),
    output_id         BIGINT        REFERENCES research_output(id),
    project_id        BIGINT        REFERENCES research_project(id),
    amount            NUMERIC(14,2),
    impact_factor     NUMERIC(7,3)  CHECK (impact_factor >= 0),
    authors           INT           NOT NULL DEFAULT 1 CHECK (authors >= 1),
    principal_author  BOOLEAN       NOT NULL DEFAULT TRUE,
    joint             BOOLEAN       NOT NULL DEFAULT FALSE,
    points            NUMERIC(6,2)  NOT NULL,
    source            VARCHAR(10)   NOT NULL CHECK (source IN ('ERP','SELF')),
    status            VARCHAR(20)   NOT NULL CHECK (status IN ('CLAIMED','ACCEPTED','REJECTED')),
    review_note       VARCHAR(300),
    UNIQUE (appraisal_id, output_id),
    UNIQUE (appraisal_id, project_id)
);

CREATE TABLE pbas_event (
    id            BIGSERIAL PRIMARY KEY,
    appraisal_id  BIGINT        NOT NULL REFERENCES pbas_appraisal(id),
    event         VARCHAR(20)   NOT NULL,
    detail        VARCHAR(1000),
    created_by    VARCHAR(60)   NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_pbas_event_append_only BEFORE UPDATE OR DELETE ON pbas_event FOR EACH ROW EXECUTE FUNCTION forbid_record_change();
