-- Phase 2 wave 4, part 3: M18 Quality Assurance and Accreditation.
-- The IQAC opens an accreditation cycle (NAAC, NBA or NIRF) for a period, optionally for one department, and lists
-- the metrics it must report, each owned by a named member of staff. A metric is either entered by hand with evidence
-- or computed from the ERP's own approved records: published results (M09, which trace to approved marks in M08),
-- placements and internships (M16), research grants and verified outputs (M17). A computed value is stored with a
-- trace to the exact source records. The owner submits, the IQAC approves or returns, and the cycle can be submitted
-- only when every metric is approved. Every step is kept in an append-only log.
CREATE TABLE accreditation_cycle (
    id                BIGSERIAL PRIMARY KEY,
    cycle_no          VARCHAR(30)  NOT NULL UNIQUE,
    framework         VARCHAR(10)  NOT NULL CHECK (framework IN ('NAAC','NBA','NIRF')),
    title             VARCHAR(200) NOT NULL,
    academic_year_id  BIGINT       NOT NULL REFERENCES academic_year(id),
    department_id     BIGINT       REFERENCES department(id),
    period_from       DATE         NOT NULL,
    period_to         DATE         NOT NULL,
    status            VARCHAR(20)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','SUBMITTED')),
    created_by        VARCHAR(60)  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    submitted_at      TIMESTAMPTZ,
    CHECK (period_to > period_from)
);

CREATE TABLE accreditation_metric (
    id           BIGSERIAL PRIMARY KEY,
    cycle_id     BIGINT        NOT NULL REFERENCES accreditation_cycle(id),
    code         VARCHAR(20)   NOT NULL,
    title        VARCHAR(300)  NOT NULL,
    source       VARCHAR(30)   NOT NULL CHECK (source IN ('MANUAL','PASS_PERCENTAGE','PLACEMENT_PERCENTAGE','INTERNSHIPS_COMPLETED','RESEARCH_GRANTS','VERIFIED_PUBLICATIONS')),
    unit         VARCHAR(20)   NOT NULL,
    owner_id     BIGINT        NOT NULL REFERENCES app_user(id),
    status       VARCHAR(20)   NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','SUBMITTED','APPROVED','RETURNED')),
    value        NUMERIC(16,2),
    trace        JSONB,
    computed_at  TIMESTAMPTZ,
    UNIQUE (cycle_id, code),
    CHECK (status IN ('PENDING','RETURNED') OR value IS NOT NULL)
);

CREATE TABLE metric_evidence (
    id          BIGSERIAL PRIMARY KEY,
    metric_id   BIGINT        NOT NULL REFERENCES accreditation_metric(id),
    title       VARCHAR(200)  NOT NULL,
    reference   VARCHAR(500)  NOT NULL,
    added_by    VARCHAR(60)   NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_metric_evidence_append_only BEFORE UPDATE OR DELETE ON metric_evidence FOR EACH ROW EXECUTE FUNCTION forbid_record_change();

CREATE TABLE metric_event (
    id          BIGSERIAL PRIMARY KEY,
    metric_id   BIGINT        NOT NULL REFERENCES accreditation_metric(id),
    event       VARCHAR(20)   NOT NULL,
    value       NUMERIC(16,2),
    comment     VARCHAR(1000),
    created_by  VARCHAR(60)   NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_metric_event_append_only BEFORE UPDATE OR DELETE ON metric_event FOR EACH ROW EXECUTE FUNCTION forbid_record_change();
