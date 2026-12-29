-- Phase 2 wave 4, part 1: M16 Training, Internships and Placements.
-- Companies run drives (placement or internship) open to chosen programs, with eligibility on semester, CGPA and
-- backlogs taken from published results (M09). Applications move round by round to an offer. Under the one-offer
-- policy a student who has accepted a placement offer can apply only to drives marked as dream drives.
-- Internships are recorded with a faculty mentor who signs off completion.
INSERT INTO app_role (code, name, description) VALUES
 ('PLACEMENT', 'Training and Placement Officer', 'Runs placement and internship drives, rounds and offers')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE company (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(200) NOT NULL UNIQUE,
    sector      VARCHAR(100),
    website     VARCHAR(200),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE placement_drive (
    id            BIGSERIAL PRIMARY KEY,
    drive_no      VARCHAR(30)   NOT NULL UNIQUE,
    company_id    BIGINT        NOT NULL REFERENCES company(id),
    kind          VARCHAR(20)   NOT NULL CHECK (kind IN ('PLACEMENT','INTERNSHIP')),
    role_title    VARCHAR(200)  NOT NULL,
    package       NUMERIC(12,2) NOT NULL CHECK (package >= 0),   -- annual CTC for placements, monthly stipend for internships
    location      VARCHAR(100),
    min_semester  INT           NOT NULL DEFAULT 1 CHECK (min_semester BETWEEN 1 AND 14),
    min_cgpa      NUMERIC(4,2)  CHECK (min_cgpa BETWEEN 0 AND 10),
    max_backlogs  INT           CHECK (max_backlogs >= 0),
    apply_by      DATE          NOT NULL,
    dream         BOOLEAN       NOT NULL DEFAULT FALSE,
    status        VARCHAR(20)   NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CLOSED','COMPLETED')),
    created_by    VARCHAR(60)   NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE TABLE drive_program (
    drive_id    BIGINT NOT NULL REFERENCES placement_drive(id),
    program_id  BIGINT NOT NULL REFERENCES program(id),
    PRIMARY KEY (drive_id, program_id)
);

CREATE TABLE drive_round (
    drive_id  BIGINT       NOT NULL REFERENCES placement_drive(id),
    seq       INT          NOT NULL CHECK (seq > 0),
    name      VARCHAR(100) NOT NULL,
    PRIMARY KEY (drive_id, seq)
);

CREATE TABLE placement_application (
    id             BIGSERIAL PRIMARY KEY,
    drive_id       BIGINT       NOT NULL REFERENCES placement_drive(id),
    student_id     BIGINT       NOT NULL REFERENCES student_profile(student_id),
    status         VARCHAR(20)  NOT NULL DEFAULT 'APPLIED'
                   CHECK (status IN ('APPLIED','IN_PROCESS','REJECTED','OFFERED','ACCEPTED','DECLINED','WITHDRAWN')),
    rounds_cleared INT          NOT NULL DEFAULT 0 CHECK (rounds_cleared >= 0),
    cgpa_at_apply  NUMERIC(4,2),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (drive_id, student_id)
);
CREATE INDEX idx_application_student ON placement_application(student_id);

CREATE TABLE application_event (
    id              BIGSERIAL PRIMARY KEY,
    application_id  BIGINT       NOT NULL REFERENCES placement_application(id),
    event           VARCHAR(20)  NOT NULL,
    detail          VARCHAR(300),
    created_by      VARCHAR(60)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_application_event_append_only BEFORE UPDATE OR DELETE ON application_event FOR EACH ROW EXECUTE FUNCTION forbid_record_change();

CREATE TABLE internship (
    id              BIGSERIAL PRIMARY KEY,
    student_id      BIGINT        NOT NULL REFERENCES student_profile(student_id),
    organisation    VARCHAR(200)  NOT NULL,
    title           VARCHAR(200)  NOT NULL,
    starts_on       DATE          NOT NULL,
    ends_on         DATE          NOT NULL,
    mentor_id       BIGINT        NOT NULL REFERENCES app_user(id),
    application_id  BIGINT        UNIQUE REFERENCES placement_application(id),
    status          VARCHAR(20)   NOT NULL DEFAULT 'ONGOING' CHECK (status IN ('ONGOING','COMPLETED','ABANDONED')),
    grade           VARCHAR(4),
    mentor_remarks  VARCHAR(1000),
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (ends_on > starts_on),
    CHECK ((status = 'COMPLETED') = (grade IS NOT NULL))
);
