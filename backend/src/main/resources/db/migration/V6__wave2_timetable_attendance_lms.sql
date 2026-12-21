-- Phase 2 wave 2, part 1: M05 Timetable, M06 Attendance and Mentoring, M07 LMS integration.

-- M05 Timetable and Resource Scheduling
CREATE TABLE room (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(20)  NOT NULL UNIQUE,
    name        VARCHAR(100) NOT NULL,
    capacity    INT          NOT NULL CHECK (capacity > 0),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE timetable_slot (
    id           BIGSERIAL PRIMARY KEY,
    offering_id  BIGINT      NOT NULL REFERENCES course_offering(id),
    faculty_id   BIGINT      NOT NULL REFERENCES app_user(id),
    room_id      BIGINT      NOT NULL REFERENCES room(id),
    day_of_week  INT         NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),   -- ISO: 1 = Monday
    start_time   TIME        NOT NULL,
    end_time     TIME        NOT NULL,
    created_by   VARCHAR(60) NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (end_time > start_time)
);
CREATE INDEX ix_slot_faculty ON timetable_slot(faculty_id, day_of_week);
CREATE INDEX ix_slot_room ON timetable_slot(room_id, day_of_week);

-- Backstop for the service check: no faculty or room double-booking within the same academic year.
CREATE FUNCTION forbid_timetable_clash() RETURNS trigger AS $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM timetable_slot s
        JOIN course_offering o ON o.id = s.offering_id
        JOIN course_offering n ON n.id = NEW.offering_id
        WHERE s.id <> COALESCE(NEW.id, -1) AND s.day_of_week = NEW.day_of_week
          AND o.academic_year_id = n.academic_year_id AND o.semester % 2 = n.semester % 2
          AND (s.faculty_id = NEW.faculty_id OR s.room_id = NEW.room_id)
          AND s.start_time < NEW.end_time AND NEW.start_time < s.end_time)
    THEN RAISE EXCEPTION 'timetable clash for faculty % or room % on day %', NEW.faculty_id, NEW.room_id, NEW.day_of_week; END IF;
    RETURN NEW;
END $$ LANGUAGE plpgsql;
CREATE TRIGGER trg_timetable_clash BEFORE INSERT OR UPDATE ON timetable_slot
    FOR EACH ROW EXECUTE FUNCTION forbid_timetable_clash();

-- M06 Attendance and Mentoring
CREATE TABLE class_meeting (
    id            BIGSERIAL PRIMARY KEY,
    slot_id       BIGINT      NOT NULL REFERENCES timetable_slot(id),
    meeting_date  DATE        NOT NULL,
    taken_by      VARCHAR(60) NOT NULL,
    taken_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (slot_id, meeting_date)
);

CREATE TABLE attendance_record (
    id          BIGSERIAL PRIMARY KEY,
    meeting_id  BIGINT      NOT NULL REFERENCES class_meeting(id),
    student_id  BIGINT      NOT NULL REFERENCES student_profile(student_id),
    status      VARCHAR(10) NOT NULL CHECK (status IN ('PRESENT','ABSENT','LATE','EXCUSED')),
    marked_by   VARCHAR(60) NOT NULL,
    marked_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (meeting_id, student_id)
);

CREATE TABLE mentor_assignment (
    student_id   BIGINT      PRIMARY KEY REFERENCES student_profile(student_id),
    mentor_id    BIGINT      NOT NULL REFERENCES app_user(id),
    assigned_by  VARCHAR(60) NOT NULL,
    assigned_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- M07 Learning Management Integration (the LMS is simulated in staging)
CREATE TABLE lms_course (
    id            BIGSERIAL PRIMARY KEY,
    offering_id   BIGINT      NOT NULL UNIQUE REFERENCES course_offering(id),
    external_ref  VARCHAR(60) NOT NULL UNIQUE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE lms_enrollment (
    id             BIGSERIAL PRIMARY KEY,
    lms_course_id  BIGINT      NOT NULL REFERENCES lms_course(id),
    user_id        BIGINT      NOT NULL REFERENCES app_user(id),
    lms_role       VARCHAR(12) NOT NULL CHECK (lms_role IN ('STUDENT','INSTRUCTOR')),
    status         VARCHAR(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','DROPPED')),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (lms_course_id, user_id, lms_role)
);

CREATE TABLE lms_sync_run (
    id             BIGSERIAL PRIMARY KEY,
    lms_course_id  BIGINT      NOT NULL REFERENCES lms_course(id),
    added          INT         NOT NULL,
    reactivated    INT         NOT NULL,
    dropped        INT         NOT NULL,
    unchanged      INT         NOT NULL,
    run_by         VARCHAR(60) NOT NULL,
    run_at         TIMESTAMPTZ NOT NULL DEFAULT now()
);
