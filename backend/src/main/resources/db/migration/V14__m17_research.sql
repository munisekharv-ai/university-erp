-- Phase 2 wave 4, part 2: M17 Research and Innovation.
-- A faculty member (the principal investigator) drafts a project proposal with co-investigators and a requested
-- budget by head, and submits it. The research committee approves it with a sanctioned amount split across budget
-- heads, sends it back for revision, or rejects it; every decision is kept. Spending is recorded against a budget head
-- and can never exceed what was sanctioned for that head. Publications and patents are claimed by faculty and
-- verified by the research office before they count in reporting (M18 reads that report).
INSERT INTO app_role (code, name, description) VALUES
 ('RESEARCH', 'Research Office', 'Reviews research proposals, sanctions budgets and verifies publications')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE research_project (
    id              BIGSERIAL PRIMARY KEY,
    project_no      VARCHAR(30)   NOT NULL UNIQUE,
    title           VARCHAR(300)  NOT NULL,
    abstract        VARCHAR(4000),
    pi_id           BIGINT        NOT NULL REFERENCES app_user(id),
    department_id   BIGINT        REFERENCES department(id),
    funding_agency  VARCHAR(200)  NOT NULL,
    starts_on       DATE          NOT NULL,
    ends_on         DATE          NOT NULL,
    status          VARCHAR(20)   NOT NULL DEFAULT 'DRAFT'
                    CHECK (status IN ('DRAFT','SUBMITTED','REVISION','APPROVED','REJECTED','CLOSED')),
    sanctioned      NUMERIC(14,2) CHECK (sanctioned >= 0),
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (ends_on > starts_on),
    CHECK ((status IN ('APPROVED','CLOSED')) = (sanctioned IS NOT NULL))
);

CREATE TABLE project_member (
    project_id  BIGINT      NOT NULL REFERENCES research_project(id),
    user_id     BIGINT      NOT NULL REFERENCES app_user(id),
    role        VARCHAR(20) NOT NULL CHECK (role IN ('CO_PI','SCHOLAR')),
    PRIMARY KEY (project_id, user_id)
);

CREATE TABLE budget_head (
    project_id  BIGINT        NOT NULL REFERENCES research_project(id),
    head        VARCHAR(20)   NOT NULL CHECK (head IN ('EQUIPMENT','CONSUMABLES','TRAVEL','MANPOWER','CONTINGENCY','OVERHEAD')),
    requested   NUMERIC(14,2) NOT NULL CHECK (requested >= 0),
    sanctioned  NUMERIC(14,2) CHECK (sanctioned >= 0),
    spent       NUMERIC(14,2) NOT NULL DEFAULT 0,
    PRIMARY KEY (project_id, head),
    CHECK (spent >= 0 AND spent <= COALESCE(sanctioned, 0))
);

CREATE TABLE project_review (
    id          BIGSERIAL PRIMARY KEY,
    project_id  BIGINT        NOT NULL REFERENCES research_project(id),
    decision    VARCHAR(20)   NOT NULL CHECK (decision IN ('SUBMITTED','REVISION','APPROVED','REJECTED','CLOSED')),
    comments    VARCHAR(2000),
    created_by  VARCHAR(60)   NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_project_review_append_only BEFORE UPDATE OR DELETE ON project_review FOR EACH ROW EXECUTE FUNCTION forbid_record_change();

CREATE TABLE research_expense (
    id           BIGSERIAL PRIMARY KEY,
    expense_no   VARCHAR(30)   NOT NULL UNIQUE,
    project_id   BIGINT        NOT NULL REFERENCES research_project(id),
    head         VARCHAR(20)   NOT NULL,
    amount       NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    spent_on     DATE          NOT NULL,
    description  VARCHAR(300)  NOT NULL,
    created_by   VARCHAR(60)   NOT NULL,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    FOREIGN KEY (project_id, head) REFERENCES budget_head(project_id, head)
);
CREATE TRIGGER trg_research_expense_append_only BEFORE UPDATE OR DELETE ON research_expense FOR EACH ROW EXECUTE FUNCTION forbid_record_change();

CREATE TABLE research_output (
    id            BIGSERIAL PRIMARY KEY,
    author_id     BIGINT        NOT NULL REFERENCES app_user(id),
    kind          VARCHAR(20)   NOT NULL CHECK (kind IN ('JOURNAL','CONFERENCE','BOOK_CHAPTER','PATENT')),
    title         VARCHAR(400)  NOT NULL,
    venue         VARCHAR(300)  NOT NULL,     -- journal, conference, publisher or patent office
    year          INT           NOT NULL CHECK (year BETWEEN 1950 AND 2100),
    identifier    VARCHAR(100),               -- DOI for publications, application or grant number for patents
    indexing      VARCHAR(20)   NOT NULL DEFAULT 'NONE' CHECK (indexing IN ('SCOPUS','WOS','UGC_CARE','NONE')),
    project_id    BIGINT        REFERENCES research_project(id),
    status        VARCHAR(20)   NOT NULL DEFAULT 'CLAIMED' CHECK (status IN ('CLAIMED','VERIFIED','REJECTED')),
    review_note   VARCHAR(500),
    verified_by   VARCHAR(60),
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_research_output_identifier ON research_output (lower(identifier)) WHERE identifier IS NOT NULL AND status <> 'REJECTED';
