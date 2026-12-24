-- Phase 2 wave 3, part 2: M13 Library Management.
-- Titles have copies (one accession number each). Copies are lent to students and staff under a loan policy;
-- late returns raise a fine, and unpaid fines block new loans. When no copy is free, borrowers queue a hold, and
-- a returned copy is kept for the first person in the queue.
INSERT INTO app_role (code, name, description) VALUES
 ('LIBRARIAN', 'Librarian', 'Catalogues books, issues and receives loans, and settles fines')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE library_policy (
    borrower_type  VARCHAR(20)   PRIMARY KEY CHECK (borrower_type IN ('STUDENT','FACULTY','STAFF')),
    max_loans      INT           NOT NULL CHECK (max_loans > 0),
    loan_days      INT           NOT NULL CHECK (loan_days > 0),
    fine_per_day   NUMERIC(8,2)  NOT NULL CHECK (fine_per_day >= 0)
);
INSERT INTO library_policy VALUES ('STUDENT', 4, 14, 2.00), ('FACULTY', 10, 30, 0.00), ('STAFF', 4, 21, 1.00);

CREATE TABLE book_title (
    id          BIGSERIAL PRIMARY KEY,
    isbn        VARCHAR(20)  NOT NULL UNIQUE,
    title       VARCHAR(300) NOT NULL,
    authors     VARCHAR(300) NOT NULL,
    publisher   VARCHAR(200),
    year        INT          CHECK (year BETWEEN 1450 AND 2100),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE book_copy (
    id            BIGSERIAL PRIMARY KEY,
    accession_no  VARCHAR(30)  NOT NULL UNIQUE,
    title_id      BIGINT       NOT NULL REFERENCES book_title(id),
    shelf         VARCHAR(40),
    status        VARCHAR(20)  NOT NULL DEFAULT 'AVAILABLE' CHECK (status IN ('AVAILABLE','ON_LOAN','ON_HOLD','LOST','WITHDRAWN')),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE library_loan (
    id           BIGSERIAL PRIMARY KEY,
    copy_id      BIGINT       NOT NULL REFERENCES book_copy(id),
    user_id      BIGINT       NOT NULL REFERENCES app_user(id),
    issued_on    DATE         NOT NULL,
    due_on       DATE         NOT NULL,
    renewed      BOOLEAN      NOT NULL DEFAULT FALSE,
    returned_on  DATE,
    lost         BOOLEAN      NOT NULL DEFAULT FALSE,
    issued_by    VARCHAR(60)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (due_on > issued_on),
    CHECK (returned_on IS NULL OR returned_on >= issued_on)
);
CREATE UNIQUE INDEX uq_open_loan_per_copy ON library_loan(copy_id) WHERE returned_on IS NULL;
CREATE INDEX idx_loan_user ON library_loan(user_id);

CREATE TABLE library_hold (
    id          BIGSERIAL PRIMARY KEY,
    title_id    BIGINT       NOT NULL REFERENCES book_title(id),
    user_id     BIGINT       NOT NULL REFERENCES app_user(id),
    status      VARCHAR(20)  NOT NULL DEFAULT 'WAITING' CHECK (status IN ('WAITING','READY','FULFILLED','CANCELLED')),
    copy_id     BIGINT       REFERENCES book_copy(id),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (status <> 'READY' OR copy_id IS NOT NULL)
);
CREATE UNIQUE INDEX uq_active_hold ON library_hold(title_id, user_id) WHERE status IN ('WAITING','READY');

-- Fines are append-only; a payment is a separate row.
CREATE TABLE library_fine (
    id          BIGSERIAL PRIMARY KEY,
    loan_id     BIGINT        NOT NULL UNIQUE REFERENCES library_loan(id),
    user_id     BIGINT        NOT NULL REFERENCES app_user(id),
    amount      NUMERIC(10,2) NOT NULL CHECK (amount > 0),
    reason      VARCHAR(200)  NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TABLE library_fine_payment (
    id           BIGSERIAL PRIMARY KEY,
    fine_id      BIGINT        NOT NULL UNIQUE REFERENCES library_fine(id),
    receipt_no   VARCHAR(30)   NOT NULL UNIQUE,
    amount       NUMERIC(10,2) NOT NULL CHECK (amount > 0),
    received_by  VARCHAR(60)   NOT NULL,
    paid_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_fine_append_only BEFORE UPDATE OR DELETE ON library_fine FOR EACH ROW EXECUTE FUNCTION forbid_record_change();
CREATE TRIGGER trg_fine_payment_append_only BEFORE UPDATE OR DELETE ON library_fine_payment FOR EACH ROW EXECUTE FUNCTION forbid_record_change();
