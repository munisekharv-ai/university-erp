-- Phase 2 wave 3, part 5: M20 Transport Management.
-- Routes have ordered stops, a fee per semester and a vehicle whose seats cap the passes. When transport approves
-- a student's application, M10 raises a separate TRANSPORT fee invoice; the pass is active only once that invoice
-- is paid.
INSERT INTO app_role (code, name, description) VALUES
 ('TRANSPORT', 'Transport Officer', 'Runs routes and vehicles, approves transport passes and checks them on board')
ON CONFLICT (code) DO NOTHING;

-- M10: a student may now hold one invoice per purpose for a semester (tuition as before, plus transport).
ALTER TABLE fee_invoice ADD COLUMN purpose VARCHAR(20) NOT NULL DEFAULT 'TUITION' CHECK (purpose IN ('TUITION','TRANSPORT'));
ALTER TABLE fee_invoice DROP CONSTRAINT fee_invoice_student_id_academic_year_id_semester_key;
ALTER TABLE fee_invoice ADD CONSTRAINT fee_invoice_student_year_semester_purpose_key UNIQUE (student_id, academic_year_id, semester, purpose);

CREATE TABLE vehicle (
    id          BIGSERIAL PRIMARY KEY,
    reg_no      VARCHAR(20)  NOT NULL UNIQUE,
    seats       INT          NOT NULL CHECK (seats > 0),
    driver      VARCHAR(100),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE transport_route (
    id                BIGSERIAL PRIMARY KEY,
    code              VARCHAR(20)   NOT NULL UNIQUE,
    name              VARCHAR(200)  NOT NULL,
    fee_per_semester  NUMERIC(10,2) NOT NULL CHECK (fee_per_semester > 0),
    vehicle_id        BIGINT        REFERENCES vehicle(id),
    active            BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_vehicle_one_route ON transport_route(vehicle_id) WHERE vehicle_id IS NOT NULL AND active;

CREATE TABLE route_stop (
    id           BIGSERIAL PRIMARY KEY,
    route_id     BIGINT       NOT NULL REFERENCES transport_route(id),
    seq          INT          NOT NULL CHECK (seq > 0),
    name         VARCHAR(100) NOT NULL,
    pickup_time  TIME         NOT NULL,
    UNIQUE (route_id, seq),
    UNIQUE (route_id, name)
);

CREATE TABLE transport_pass (
    id                BIGSERIAL PRIMARY KEY,
    pass_no           VARCHAR(30)  NOT NULL UNIQUE,
    student_id        BIGINT       NOT NULL REFERENCES student_profile(student_id),
    route_id          BIGINT       NOT NULL REFERENCES transport_route(id),
    stop_id           BIGINT       NOT NULL REFERENCES route_stop(id),
    academic_year_id  BIGINT       NOT NULL REFERENCES academic_year(id),
    semester          INT          NOT NULL CHECK (semester BETWEEN 1 AND 14),
    status            VARCHAR(20)  NOT NULL DEFAULT 'APPLIED' CHECK (status IN ('APPLIED','APPROVED','REJECTED','CANCELLED')),
    invoice_id        BIGINT       REFERENCES fee_invoice(id),
    decided_by        VARCHAR(60),
    note              VARCHAR(300),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK ((status = 'APPROVED') <= (invoice_id IS NOT NULL))
);
CREATE UNIQUE INDEX uq_live_pass ON transport_pass(student_id, academic_year_id, semester) WHERE status IN ('APPLIED','APPROVED');
CREATE INDEX idx_pass_route ON transport_pass(route_id, academic_year_id, semester);
