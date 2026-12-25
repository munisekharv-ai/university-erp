-- Phase 2 wave 3, part 3: M14 Campus Services.
-- Service requests (a helpdesk for maintenance, housekeeping, IT and hostel issues) with a due time from the SLA,
-- and bookings of campus facilities that never overlap.
INSERT INTO app_role (code, name, description) VALUES
 ('CAMPUS', 'Campus Services Officer', 'Triages and resolves service requests and approves facility bookings')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE service_sla (
    priority     VARCHAR(10) PRIMARY KEY CHECK (priority IN ('HIGH','MEDIUM','LOW')),
    hours_to_fix INT         NOT NULL CHECK (hours_to_fix > 0)
);
INSERT INTO service_sla VALUES ('HIGH', 24), ('MEDIUM', 72), ('LOW', 168);

CREATE TABLE service_request (
    id            BIGSERIAL PRIMARY KEY,
    request_no    VARCHAR(30)  NOT NULL UNIQUE,
    category      VARCHAR(20)  NOT NULL CHECK (category IN ('ELECTRICAL','PLUMBING','CARPENTRY','HOUSEKEEPING','IT','HOSTEL','OTHER')),
    priority      VARCHAR(10)  NOT NULL REFERENCES service_sla(priority),
    location      VARCHAR(100) NOT NULL,
    description   VARCHAR(1000) NOT NULL,
    asset_id      BIGINT       REFERENCES asset(id),
    raised_by     BIGINT       NOT NULL REFERENCES app_user(id),
    assigned_to   BIGINT       REFERENCES app_user(id),
    status        VARCHAR(20)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','ASSIGNED','RESOLVED','CLOSED','CANCELLED')),
    due_at        TIMESTAMPTZ  NOT NULL,
    resolved_at   TIMESTAMPTZ,
    resolution    VARCHAR(500),
    reopen_count  INT          NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (status <> 'ASSIGNED' OR assigned_to IS NOT NULL),
    CHECK (status NOT IN ('RESOLVED','CLOSED') OR (resolved_at IS NOT NULL AND resolution IS NOT NULL))
);
CREATE INDEX idx_service_request_status ON service_request(status);
CREATE INDEX idx_service_request_raised_by ON service_request(raised_by);

CREATE TABLE service_request_event (
    id          BIGSERIAL PRIMARY KEY,
    request_id  BIGINT       NOT NULL REFERENCES service_request(id),
    event       VARCHAR(20)  NOT NULL,
    detail      VARCHAR(500),
    created_by  VARCHAR(60)  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_service_event_append_only BEFORE UPDATE OR DELETE ON service_request_event FOR EACH ROW EXECUTE FUNCTION forbid_record_change();

CREATE TABLE facility (
    id        BIGSERIAL PRIMARY KEY,
    code      VARCHAR(30)  NOT NULL UNIQUE,
    name      VARCHAR(200) NOT NULL,
    kind      VARCHAR(20)  NOT NULL CHECK (kind IN ('AUDITORIUM','SEMINAR_HALL','SPORTS','GUEST_HOUSE','OTHER')),
    capacity  INT          NOT NULL CHECK (capacity > 0),
    active    BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE TABLE facility_booking (
    id            BIGSERIAL PRIMARY KEY,
    facility_id   BIGINT       NOT NULL REFERENCES facility(id),
    booked_by     BIGINT       NOT NULL REFERENCES app_user(id),
    purpose       VARCHAR(300) NOT NULL,
    attendees     INT          NOT NULL CHECK (attendees > 0),
    starts_at     TIMESTAMP    NOT NULL,
    ends_at       TIMESTAMP    NOT NULL,
    status        VARCHAR(20)  NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED','APPROVED','REJECTED','CANCELLED')),
    decided_by    VARCHAR(60),
    decision_note VARCHAR(300),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (ends_at > starts_at)
);
CREATE INDEX idx_booking_facility ON facility_booking(facility_id, starts_at);

-- A facility can hold only one live (requested or approved) booking at any moment.
CREATE OR REPLACE FUNCTION check_booking_overlap() RETURNS trigger AS $$
DECLARE clash TEXT;
BEGIN
    IF NEW.status NOT IN ('REQUESTED','APPROVED') THEN RETURN NEW; END IF;
    PERFORM pg_advisory_xact_lock(NEW.facility_id);
    SELECT to_char(b.starts_at, 'YYYY-MM-DD HH24:MI') || '–' || to_char(b.ends_at, 'HH24:MI') INTO clash
      FROM facility_booking b
     WHERE b.facility_id = NEW.facility_id AND b.id <> COALESCE(NEW.id, -1) AND b.status IN ('REQUESTED','APPROVED')
       AND b.starts_at < NEW.ends_at AND NEW.starts_at < b.ends_at
     LIMIT 1;
    IF clash IS NOT NULL THEN
        RAISE EXCEPTION 'BOOKING_CLASH: the facility is already booked %', clash USING ERRCODE = 'P0001';
    END IF;
    RETURN NEW;
END $$ LANGUAGE plpgsql;
CREATE TRIGGER trg_booking_overlap BEFORE INSERT OR UPDATE ON facility_booking FOR EACH ROW EXECUTE FUNCTION check_booking_overlap();
