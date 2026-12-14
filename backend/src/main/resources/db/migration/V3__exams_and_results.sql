-- =====================================================================
-- M08 Examinations and Digital Evaluation  +  M09 Results and Academic Records
-- Pilot: question-part marks approval -> award release -> versioned results,
-- with traceability from every result back to evaluated answer segments.
-- =====================================================================

INSERT INTO app_role (code, name, description) VALUES
 ('COE', 'Controller of Examinations', 'Sets up exams, approves marks and releases awards');

-- ---------- M08: exam setup ----------
CREATE TABLE exam (
    id               BIGSERIAL PRIMARY KEY,
    code             VARCHAR(40)  NOT NULL UNIQUE,
    name             VARCHAR(200) NOT NULL,
    course_id        BIGINT       NOT NULL REFERENCES course(id),
    academic_year_id BIGINT       NOT NULL REFERENCES academic_year(id),
    exam_type        VARCHAR(20)  NOT NULL DEFAULT 'END_SEMESTER' CHECK (exam_type IN ('END_SEMESTER','MID_SEMESTER','SUPPLEMENTARY')),
    exam_date        DATE,
    status           VARCHAR(20)  NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','EVALUATION','RELEASED')),
    active           BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE exam_question_part (
    id          BIGSERIAL PRIMARY KEY,
    exam_id     BIGINT        NOT NULL REFERENCES exam(id) ON DELETE CASCADE,
    part_code   VARCHAR(20)   NOT NULL,            -- e.g. Q1a
    seq         INT           NOT NULL,
    max_marks   NUMERIC(6,2)  NOT NULL CHECK (max_marks > 0),
    UNIQUE (exam_id, part_code),
    UNIQUE (exam_id, seq)
);

CREATE TABLE exam_registration (
    id              BIGSERIAL PRIMARY KEY,
    exam_id         BIGINT      NOT NULL REFERENCES exam(id),
    student_id      BIGINT      NOT NULL REFERENCES app_user(id),
    hall_ticket_no  VARCHAR(40) NOT NULL UNIQUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (exam_id, student_id)
);

-- ---------- M08: digital evaluation ----------
CREATE TABLE answer_script (
    id               BIGSERIAL PRIMARY KEY,
    registration_id  BIGINT      NOT NULL UNIQUE REFERENCES exam_registration(id),
    barcode          VARCHAR(60) NOT NULL UNIQUE,
    page_count       INT         NOT NULL CHECK (page_count > 0),
    evaluator        VARCHAR(60),                  -- username of the assigned evaluator
    status           VARCHAR(20) NOT NULL DEFAULT 'SCANNED'
                     CHECK (status IN ('SCANNED','SEGMENTED','ASSIGNED','EVALUATED','APPROVED')),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE answer_segment (
    id                BIGSERIAL PRIMARY KEY,
    script_id         BIGINT      NOT NULL REFERENCES answer_script(id),
    question_part_id  BIGINT      NOT NULL REFERENCES exam_question_part(id),
    page_from         INT         NOT NULL,
    page_to           INT         NOT NULL,
    image_ref         VARCHAR(300),                -- pointer into document storage
    UNIQUE (script_id, question_part_id),
    CHECK (page_to >= page_from)
);

CREATE TABLE segment_mark (
    id            BIGSERIAL PRIMARY KEY,
    segment_id    BIGINT       NOT NULL UNIQUE REFERENCES answer_segment(id),
    marks         NUMERIC(6,2) NOT NULL CHECK (marks >= 0),
    evaluator     VARCHAR(60)  NOT NULL,
    remark        VARCHAR(300),
    evaluated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Immutable snapshot of approved marks. A revaluation adds a new version; old versions stay.
CREATE TABLE marks_approval (
    id           BIGSERIAL PRIMARY KEY,
    script_id    BIGINT       NOT NULL REFERENCES answer_script(id),
    version      INT          NOT NULL,
    total_marks  NUMERIC(7,2) NOT NULL,
    max_marks    NUMERIC(7,2) NOT NULL,
    approved_by  VARCHAR(60)  NOT NULL,
    approved_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    reason       VARCHAR(300),
    UNIQUE (script_id, version)
);

CREATE TABLE marks_approval_part (
    id                BIGSERIAL PRIMARY KEY,
    approval_id       BIGINT       NOT NULL REFERENCES marks_approval(id),
    question_part_id  BIGINT       NOT NULL REFERENCES exam_question_part(id),
    segment_id        BIGINT       NOT NULL REFERENCES answer_segment(id),
    marks             NUMERIC(6,2) NOT NULL,
    max_marks         NUMERIC(6,2) NOT NULL,
    evaluator         VARCHAR(60)  NOT NULL,
    UNIQUE (approval_id, question_part_id)
);

-- One award release per exam per release number. Each line pins one approval version.
CREATE TABLE award_release (
    id           BIGSERIAL PRIMARY KEY,
    exam_id      BIGINT      NOT NULL REFERENCES exam(id),
    release_no   INT         NOT NULL,
    released_by  VARCHAR(60) NOT NULL,
    released_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    reason       VARCHAR(300),
    UNIQUE (exam_id, release_no)
);

CREATE TABLE award_release_line (
    id           BIGSERIAL PRIMARY KEY,
    release_id   BIGINT NOT NULL REFERENCES award_release(id),
    student_id   BIGINT NOT NULL REFERENCES app_user(id),
    approval_id  BIGINT NOT NULL REFERENCES marks_approval(id),
    UNIQUE (release_id, student_id)
);

-- Approved snapshots and releases are append-only.
CREATE OR REPLACE FUNCTION forbid_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_marks_approval_ro      BEFORE UPDATE OR DELETE ON marks_approval      FOR EACH ROW EXECUTE FUNCTION forbid_change();
CREATE TRIGGER trg_marks_approval_part_ro BEFORE UPDATE OR DELETE ON marks_approval_part FOR EACH ROW EXECUTE FUNCTION forbid_change();
CREATE TRIGGER trg_award_release_ro       BEFORE UPDATE OR DELETE ON award_release       FOR EACH ROW EXECUTE FUNCTION forbid_change();
CREATE TRIGGER trg_award_release_line_ro  BEFORE UPDATE OR DELETE ON award_release_line  FOR EACH ROW EXECUTE FUNCTION forbid_change();

-- ---------- M09: results ----------
-- Inbox makes release consumption idempotent and retryable.
CREATE TABLE result_release_inbox (
    release_id    BIGINT       PRIMARY KEY REFERENCES award_release(id),
    status        VARCHAR(20)  NOT NULL DEFAULT 'RECEIVED' CHECK (status IN ('RECEIVED','PROCESSED','PARTIAL','FAILED')),
    attempts      INT          NOT NULL DEFAULT 0,
    last_error    VARCHAR(1000),
    received_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    processed_at  TIMESTAMPTZ
);

CREATE TABLE student_result (
    id             BIGSERIAL PRIMARY KEY,
    student_id     BIGINT       NOT NULL REFERENCES app_user(id),
    exam_id        BIGINT       NOT NULL REFERENCES exam(id),
    course_id      BIGINT       NOT NULL REFERENCES course(id),
    version        INT          NOT NULL,
    release_id     BIGINT       NOT NULL REFERENCES award_release(id),
    approval_id    BIGINT       NOT NULL REFERENCES marks_approval(id),
    total_marks    NUMERIC(7,2) NOT NULL,
    max_marks      NUMERIC(7,2) NOT NULL,
    percentage     NUMERIC(5,2) NOT NULL,
    grade          VARCHAR(4)   NOT NULL,
    grade_point    NUMERIC(4,1) NOT NULL,
    credits        NUMERIC(4,1) NOT NULL,
    status         VARCHAR(20)  NOT NULL DEFAULT 'CURRENT' CHECK (status IN ('CURRENT','SUPERSEDED')),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    superseded_at  TIMESTAMPTZ,
    UNIQUE (student_id, exam_id, version),
    UNIQUE (release_id, student_id)
);
CREATE UNIQUE INDEX ux_student_result_current ON student_result(student_id, exam_id) WHERE status = 'CURRENT';

CREATE TABLE result_processing_error (
    id           BIGSERIAL PRIMARY KEY,
    release_id   BIGINT        NOT NULL REFERENCES award_release(id),
    student_id   BIGINT        NOT NULL REFERENCES app_user(id),
    attempt      INT           NOT NULL,
    message      VARCHAR(1000) NOT NULL,
    occurred_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
