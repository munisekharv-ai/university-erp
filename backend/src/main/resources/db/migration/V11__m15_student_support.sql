-- Phase 2 wave 3, part 4: M15 Student Support and Grievances.
-- Grievances are routed by category to the office that handles them; harassment complaints go only to the
-- grievance cell and stay confidential. A student accepts a resolution or appeals once to the grievance cell,
-- whose decision is final. Counselling appointments are booked against counsellors' slots; session notes are
-- private to the counsellor.
INSERT INTO app_role (code, name, description) VALUES
 ('GRIEVANCE', 'Grievance Redressal Cell', 'Handles confidential complaints and decides appeals'),
 ('COUNSELLOR', 'Student Counsellor', 'Offers counselling slots and keeps private session notes')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE grievance_route (
    category      VARCHAR(20) PRIMARY KEY,
    handler_role  VARCHAR(30) NOT NULL REFERENCES app_role(code),
    confidential  BOOLEAN     NOT NULL DEFAULT FALSE
);
INSERT INTO grievance_route VALUES
 ('ACADEMIC', 'HOD', FALSE), ('EXAMINATION', 'COE', FALSE), ('FEES', 'FINANCE', FALSE),
 ('HOSTEL', 'CAMPUS', FALSE), ('HARASSMENT', 'GRIEVANCE', TRUE), ('OTHER', 'GRIEVANCE', FALSE);

CREATE TABLE grievance (
    id              BIGSERIAL PRIMARY KEY,
    grievance_no    VARCHAR(30)   NOT NULL UNIQUE,
    student_id      BIGINT        NOT NULL REFERENCES student_profile(student_id),
    department_id   BIGINT        NOT NULL REFERENCES department(id),
    category        VARCHAR(20)   NOT NULL REFERENCES grievance_route(category),
    handler_role    VARCHAR(30)   NOT NULL,
    confidential    BOOLEAN       NOT NULL,
    subject         VARCHAR(200)  NOT NULL,
    details         VARCHAR(4000) NOT NULL,
    invoice_id      BIGINT        REFERENCES fee_invoice(id),
    status          VARCHAR(20)   NOT NULL DEFAULT 'SUBMITTED'
                    CHECK (status IN ('SUBMITTED','IN_REVIEW','RESOLVED','CLOSED','ESCALATED','DECIDED','WITHDRAWN')),
    handled_by      BIGINT        REFERENCES app_user(id),
    resolution      VARCHAR(2000),
    appeal_reason   VARCHAR(2000),
    decided_by      BIGINT        REFERENCES app_user(id),
    final_decision  VARCHAR(2000),
    due_on          DATE          NOT NULL,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (invoice_id IS NULL OR category = 'FEES'),
    CHECK (decided_by IS NULL OR handled_by IS NULL OR decided_by <> handled_by)
);
CREATE INDEX idx_grievance_student ON grievance(student_id);
CREATE INDEX idx_grievance_handler ON grievance(handler_role, status);

CREATE TABLE grievance_event (
    id            BIGSERIAL PRIMARY KEY,
    grievance_id  BIGINT        NOT NULL REFERENCES grievance(id),
    event         VARCHAR(20)   NOT NULL,
    detail        VARCHAR(2000),
    created_by    VARCHAR(60)   NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_grievance_event_append_only BEFORE UPDATE OR DELETE ON grievance_event FOR EACH ROW EXECUTE FUNCTION forbid_record_change();

CREATE TABLE counselling_slot (
    id             BIGSERIAL PRIMARY KEY,
    counsellor_id  BIGINT      NOT NULL REFERENCES app_user(id),
    starts_at      TIMESTAMP   NOT NULL,
    minutes        INT         NOT NULL CHECK (minutes BETWEEN 15 AND 120),
    mode           VARCHAR(20) NOT NULL CHECK (mode IN ('IN_PERSON','ONLINE')),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (counsellor_id, starts_at)
);

CREATE TABLE counselling_appointment (
    id          BIGSERIAL PRIMARY KEY,
    slot_id     BIGINT       NOT NULL REFERENCES counselling_slot(id),
    student_id  BIGINT       NOT NULL REFERENCES student_profile(student_id),
    concern     VARCHAR(500),
    status      VARCHAR(20)  NOT NULL DEFAULT 'BOOKED' CHECK (status IN ('BOOKED','CANCELLED','COMPLETED','NO_SHOW')),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_live_appointment_per_slot ON counselling_appointment(slot_id) WHERE status <> 'CANCELLED';

-- Notes are kept apart so that no list or report query can pick them up by accident.
CREATE TABLE counselling_note (
    appointment_id  BIGINT        PRIMARY KEY REFERENCES counselling_appointment(id),
    counsellor_id   BIGINT        NOT NULL REFERENCES app_user(id),
    note            VARCHAR(4000) NOT NULL,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);
