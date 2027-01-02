-- Phase 2 wave 4, part 5: M21 Outreach and Extension Activities.
-- A member of staff or faculty proposes an activity (NSS, NCC, extension, community service or awareness) with a
-- partner and a date. The outreach coordinator approves or rejects it, never their own. After it is held, the
-- organiser records the students who took part with their hours, attaches evidence and a report, and the coordinator
-- verifies it. Only verified activities count: in each student's extension record, in the outreach report and in the
-- M18 accreditation metric OUTREACH_ACTIVITIES, which traces each count to its activity numbers.
INSERT INTO app_role (code, name, description) VALUES
 ('OUTREACH', 'Outreach Coordinator', 'Approves and verifies NSS, NCC and extension activities')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE outreach_activity (
    id             BIGSERIAL PRIMARY KEY,
    activity_no    VARCHAR(30)   NOT NULL UNIQUE,
    title          VARCHAR(200)  NOT NULL,
    kind           VARCHAR(20)   NOT NULL CHECK (kind IN ('NSS','NCC','EXTENSION','COMMUNITY','AWARENESS')),
    partner        VARCHAR(200)  NOT NULL,
    location       VARCHAR(200)  NOT NULL,
    held_on        DATE          NOT NULL,
    organiser_id   BIGINT        NOT NULL REFERENCES app_user(id),
    department_id  BIGINT        REFERENCES department(id),
    status         VARCHAR(20)   NOT NULL DEFAULT 'PROPOSED' CHECK (status IN ('PROPOSED','APPROVED','REJECTED','COMPLETED','VERIFIED')),
    report         VARCHAR(2000),
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (status NOT IN ('COMPLETED','VERIFIED') OR report IS NOT NULL)
);

CREATE TABLE outreach_participant (
    activity_id  BIGINT       NOT NULL REFERENCES outreach_activity(id),
    student_id   BIGINT       NOT NULL REFERENCES student_profile(student_id),
    hours        NUMERIC(4,1) NOT NULL CHECK (hours > 0 AND hours <= 24),
    PRIMARY KEY (activity_id, student_id)
);

CREATE TABLE outreach_evidence (
    id           BIGSERIAL PRIMARY KEY,
    activity_id  BIGINT        NOT NULL REFERENCES outreach_activity(id),
    title        VARCHAR(200)  NOT NULL,
    reference    VARCHAR(500)  NOT NULL,
    added_by     VARCHAR(60)   NOT NULL,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_outreach_evidence_append_only BEFORE UPDATE OR DELETE ON outreach_evidence FOR EACH ROW EXECUTE FUNCTION forbid_record_change();

CREATE TABLE outreach_event (
    id           BIGSERIAL PRIMARY KEY,
    activity_id  BIGINT        NOT NULL REFERENCES outreach_activity(id),
    event        VARCHAR(20)   NOT NULL,
    detail       VARCHAR(1000),
    created_by   VARCHAR(60)   NOT NULL,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_outreach_event_append_only BEFORE UPDATE OR DELETE ON outreach_event FOR EACH ROW EXECUTE FUNCTION forbid_record_change();

-- M18 can now compute an outreach metric from verified activities.
ALTER TABLE accreditation_metric DROP CONSTRAINT accreditation_metric_source_check;
ALTER TABLE accreditation_metric ADD CONSTRAINT accreditation_metric_source_check CHECK (source IN
    ('MANUAL','PASS_PERCENTAGE','PLACEMENT_PERCENTAGE','INTERNSHIPS_COMPLETED','RESEARCH_GRANTS','VERIFIED_PUBLICATIONS','OUTREACH_ACTIVITIES'));
