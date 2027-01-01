-- Phase 2 wave 4, part 4: M19 Alumni and Convocation.
-- The registrar opens a convocation and nominates a program's active students. Each graduand is checked for
-- clearance: credits earned from CURRENT published results (M09) against the convocation's minimum, no backlogs,
-- no unpaid fee balance (M10) and no open library loans or unpaid fines (M13). A graduand is CLEARED or HELD with
-- the reasons. Conferring gives every cleared graduand a degree with a certificate number, CGPA and class, marks
-- the student GRADUATED in the SIS, grants the ALUMNI role and opens an alumni profile. Degrees can be verified by
-- certificate number. The alumni office runs events that alumni sign up for.
INSERT INTO app_role (code, name, description) VALUES
 ('ALUMNI',        'Alumnus',       'Graduate of the university'),
 ('ALUMNI_OFFICE', 'Alumni Office', 'Runs alumni relations, the directory and alumni events')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE convocation (
    id           BIGSERIAL PRIMARY KEY,
    conv_no      VARCHAR(30)   NOT NULL UNIQUE,
    title        VARCHAR(200)  NOT NULL,
    ceremony_on  DATE          NOT NULL,
    min_credits  NUMERIC(6,1)  NOT NULL CHECK (min_credits > 0),
    status       VARCHAR(20)   NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CONFERRED')),
    created_by   VARCHAR(60)   NOT NULL,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    conferred_at TIMESTAMPTZ
);

CREATE TABLE graduand (
    id              BIGSERIAL PRIMARY KEY,
    convocation_id  BIGINT        NOT NULL REFERENCES convocation(id),
    student_id      BIGINT        NOT NULL REFERENCES student_profile(student_id),
    status          VARCHAR(20)   NOT NULL DEFAULT 'NOMINATED' CHECK (status IN ('NOMINATED','CLEARED','HELD','CONFERRED')),
    hold_reasons    VARCHAR(1000),
    credits         NUMERIC(6,1),
    cgpa            NUMERIC(4,2),
    degree_class    VARCHAR(30),
    certificate_no  VARCHAR(30)   UNIQUE,
    checked_at      TIMESTAMPTZ,
    UNIQUE (convocation_id, student_id),
    CHECK ((status = 'CONFERRED') = (certificate_no IS NOT NULL))
);
CREATE UNIQUE INDEX uq_graduand_conferred ON graduand(student_id) WHERE status = 'CONFERRED';

CREATE TABLE alumni_profile (
    student_id      BIGINT        PRIMARY KEY REFERENCES student_profile(student_id),
    graduand_id     BIGINT        NOT NULL UNIQUE REFERENCES graduand(id),
    graduated_year  INT           NOT NULL,
    email           VARCHAR(200),
    employer        VARCHAR(200),
    designation     VARCHAR(100),
    city            VARCHAR(100),
    listed          BOOLEAN       NOT NULL DEFAULT FALSE,   -- shown to other alumni in the directory only with consent
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE TABLE alumni_event (
    id          BIGSERIAL PRIMARY KEY,
    title       VARCHAR(200)  NOT NULL,
    held_on     DATE          NOT NULL,
    venue       VARCHAR(200)  NOT NULL,
    capacity    INT           NOT NULL CHECK (capacity > 0),
    status      VARCHAR(20)   NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CANCELLED')),
    created_by  VARCHAR(60)   NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE TABLE alumni_rsvp (
    event_id    BIGINT       NOT NULL REFERENCES alumni_event(id),
    student_id  BIGINT       NOT NULL REFERENCES alumni_profile(student_id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (event_id, student_id)
);
