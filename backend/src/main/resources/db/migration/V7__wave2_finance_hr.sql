-- Phase 2 wave 2, part 2: M10 Fees, Scholarships and Finance; M11 HR, Payroll and Faculty Management.
INSERT INTO app_role (code, name, description) VALUES
 ('HR', 'HR Officer', 'Maintains employee records')
ON CONFLICT (code) DO NOTHING;

-- M11 HR: one employee record per staff or faculty account
CREATE TABLE employee_record (
    user_id          BIGINT       PRIMARY KEY REFERENCES app_user(id),
    employee_no      VARCHAR(30)  NOT NULL UNIQUE,
    department_id    BIGINT       NOT NULL REFERENCES department(id),
    designation      VARCHAR(100) NOT NULL,
    employment_type  VARCHAR(20)  NOT NULL CHECK (employment_type IN ('PERMANENT','CONTRACT','VISITING')),
    joined_on        DATE         NOT NULL,
    status           VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','ON_LEAVE','EXITED')),
    exited_on        DATE,
    exit_reason      VARCHAR(300),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK ((status = 'EXITED') = (exited_on IS NOT NULL)),
    CHECK (exited_on IS NULL OR exited_on >= joined_on)
);

-- M10 Finance: fee structure per program, year and semester
CREATE TABLE fee_structure_item (
    id                BIGSERIAL PRIMARY KEY,
    program_id        BIGINT        NOT NULL REFERENCES program(id),
    academic_year_id  BIGINT        NOT NULL REFERENCES academic_year(id),
    semester          INT           NOT NULL CHECK (semester BETWEEN 1 AND 14),
    component         VARCHAR(40)   NOT NULL,
    amount            NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (program_id, academic_year_id, semester, component)
);

CREATE TABLE fee_invoice (
    id                BIGSERIAL PRIMARY KEY,
    invoice_no        VARCHAR(40)   NOT NULL UNIQUE,
    student_id        BIGINT        NOT NULL REFERENCES student_profile(student_id),
    academic_year_id  BIGINT        NOT NULL REFERENCES academic_year(id),
    semester          INT           NOT NULL,
    total             NUMERIC(12,2) NOT NULL CHECK (total >= 0),
    created_by        VARCHAR(60)   NOT NULL,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    UNIQUE (student_id, academic_year_id, semester)
);

CREATE TABLE fee_invoice_line (
    id          BIGSERIAL PRIMARY KEY,
    invoice_id  BIGINT        NOT NULL REFERENCES fee_invoice(id),
    component   VARCHAR(40)   NOT NULL,
    amount      NUMERIC(12,2) NOT NULL CHECK (amount > 0)
);

CREATE TABLE fee_concession (
    id           BIGSERIAL PRIMARY KEY,
    invoice_id   BIGINT        NOT NULL REFERENCES fee_invoice(id),
    amount       NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    reason       VARCHAR(300)  NOT NULL,
    approved_by  VARCHAR(60)   NOT NULL,
    approved_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE TABLE fee_payment (
    id           BIGSERIAL PRIMARY KEY,
    invoice_id   BIGINT        NOT NULL REFERENCES fee_invoice(id),
    amount       NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    mode         VARCHAR(20)   NOT NULL CHECK (mode IN ('CASH','BANK_TRANSFER','CARD','UPI','DD')),
    reference    VARCHAR(60)   NOT NULL UNIQUE,
    receipt_no   VARCHAR(40)   NOT NULL UNIQUE,
    received_by  VARCHAR(60)   NOT NULL,
    received_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- Money records are append-only: corrections are new rows, never edits.
CREATE FUNCTION forbid_money_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME;
END $$ LANGUAGE plpgsql;
CREATE TRIGGER trg_payment_append_only BEFORE UPDATE OR DELETE ON fee_payment FOR EACH ROW EXECUTE FUNCTION forbid_money_change();
CREATE TRIGGER trg_concession_append_only BEFORE UPDATE OR DELETE ON fee_concession FOR EACH ROW EXECUTE FUNCTION forbid_money_change();
CREATE TRIGGER trg_invoice_line_append_only BEFORE UPDATE OR DELETE ON fee_invoice_line FOR EACH ROW EXECUTE FUNCTION forbid_money_change();
CREATE TRIGGER trg_invoice_append_only BEFORE UPDATE OR DELETE ON fee_invoice FOR EACH ROW EXECUTE FUNCTION forbid_money_change();
