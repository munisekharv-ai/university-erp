package edu.university.erp.research;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * M17 Research and Innovation.
 * Contract: the principal investigator (the faculty member who drafts it) owns a project. A DRAFT or REVISION
 * project can be edited and submitted by the PI only. The research office reviews a SUBMITTED project: APPROVED
 * needs a sanctioned amount for every requested head, none above what was requested; REVISION sends it back;
 * REJECTED ends it. Each decision is kept in the append-only review log. Spending on an APPROVED project is recorded
 * by the PI or a co-PI against a budget head, dated within the project, and cannot take the head past its sanction.
 * A CLOSED project takes no more spending. Research outputs are claimed by their author and count in the report only
 * once the research office verifies them; an identifier (DOI or patent number) can be claimed only once.
 */
@Service
public class ResearchService {
    private static final Set<String> READERS = Set.of("ADMIN", "RESEARCH", "DEAN", "IQAC", "AUDITOR");
    private final JdbcClient db;
    private final AuditService audit;

    public ResearchService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    // ---- projects

    @Transactional
    public Map<String, Object> create(ResearchRequests.Project req) {
        Long me = myId();
        validate(req, me);
        Long id = db.sql("SELECT nextval('research_project_id_seq')").query(Long.class).single();
        String no = "RP-%05d".formatted(id);
        db.sql("""
                INSERT INTO research_project (id, project_no, title, abstract, pi_id, department_id, funding_agency, starts_on, ends_on)
                VALUES (?, ?, ?, ?, ?, (SELECT department_id FROM app_user WHERE id = ?), ?, ?, ?)""")
                .params(id, no, req.title().trim(), req.abstractText(), me, me, req.fundingAgency().trim(), req.startsOn(), req.endsOn()).update();
        writeDetail(id, req);
        audit.record("CREATE", "RESEARCH_PROJECT", id, no + " " + req.title());
        return project(id);
    }

    @Transactional
    public Map<String, Object> revise(Long id, ResearchRequests.Project req) {
        Map<String, Object> p = lockAsPi(id);
        if (!Set.of("DRAFT", "REVISION").contains(p.get("status"))) throw new BusinessException(p.get("projectNo") + " is " + p.get("status") + " and cannot be edited.");
        validate(req, myId());
        db.sql("UPDATE research_project SET title = ?, abstract = ?, funding_agency = ?, starts_on = ?, ends_on = ? WHERE id = ?")
                .params(req.title().trim(), req.abstractText(), req.fundingAgency().trim(), req.startsOn(), req.endsOn(), id).update();
        db.sql("DELETE FROM project_member WHERE project_id = ?").param(id).update();
        db.sql("DELETE FROM budget_head WHERE project_id = ?").param(id).update();
        writeDetail(id, req);
        return project(id);
    }

    @Transactional
    public Map<String, Object> submit(Long id) {
        Map<String, Object> p = lockAsPi(id);
        if (!Set.of("DRAFT", "REVISION").contains(p.get("status"))) throw new BusinessException(p.get("projectNo") + " is " + p.get("status") + ".");
        db.sql("UPDATE research_project SET status = 'SUBMITTED' WHERE id = ?").param(id).update();
        review(id, "SUBMITTED", null);
        audit.record("SUBMIT", "RESEARCH_PROJECT", id, (String) p.get("projectNo"));
        return project(id);
    }

    @Transactional
    public Map<String, Object> review(Long id, ResearchRequests.Review req) {
        Map<String, Object> p = lock(id);
        if (!"SUBMITTED".equals(p.get("status"))) throw new BusinessException("Only a submitted proposal can be reviewed; " + p.get("projectNo") + " is " + p.get("status") + ".");
        if (Objects.equals(num(p.get("piId")), myId())) throw new AccessDeniedException("You cannot review your own proposal.");
        if (!"APPROVED".equals(req.decision()) && (req.comments() == null || req.comments().isBlank()))
            throw new BusinessException("Comments are needed to send a proposal back or reject it.");
        BigDecimal total = null;
        if ("APPROVED".equals(req.decision())) {
            Map<String, BigDecimal> requested = new LinkedHashMap<>();
            db.sql("SELECT head, requested FROM budget_head WHERE project_id = ?").param(id).query().listOfRows()
                    .forEach(r -> requested.put((String) r.get("head"), (BigDecimal) r.get("requested")));
            Map<String, BigDecimal> given = new LinkedHashMap<>();
            for (ResearchRequests.Head h : Optional.ofNullable(req.sanctioned()).orElse(List.of()))
                if (given.put(h.head(), h.amount()) != null) throw new BusinessException(h.head() + " is listed twice.");
            if (!given.keySet().equals(requested.keySet())) throw new BusinessException("Sanction every requested budget head: " + String.join(", ", requested.keySet()) + ".");
            total = BigDecimal.ZERO;
            for (var e : given.entrySet()) {
                if (e.getValue().compareTo(requested.get(e.getKey())) > 0)
                    throw new BusinessException(e.getKey() + " cannot be sanctioned above the " + requested.get(e.getKey()) + " requested.");
                db.sql("UPDATE budget_head SET sanctioned = ? WHERE project_id = ? AND head = ?").params(e.getValue(), id, e.getKey()).update();
                total = total.add(e.getValue());
            }
        }
        db.sql("UPDATE research_project SET status = ?, sanctioned = ? WHERE id = ?").params(req.decision(), total, id).update();
        review(id, req.decision(), req.comments());
        audit.record(req.decision(), "RESEARCH_PROJECT", id, p.get("projectNo") + (total == null ? "" : " sanctioned " + total));
        return project(id);
    }

    @Transactional
    public Map<String, Object> close(Long id, String comments) {
        Map<String, Object> p = lock(id);
        if (!"APPROVED".equals(p.get("status"))) throw new BusinessException("Only an approved project can be closed; " + p.get("projectNo") + " is " + p.get("status") + ".");
        db.sql("UPDATE research_project SET status = 'CLOSED' WHERE id = ?").param(id).update();
        review(id, "CLOSED", comments);
        audit.record("CLOSE", "RESEARCH_PROJECT", id, (String) p.get("projectNo"));
        return project(id);
    }

    @Transactional
    public Map<String, Object> addExpense(Long id, ResearchRequests.Expense req) {
        Map<String, Object> p = lock(id);
        Long me = myId();
        boolean investigator = Objects.equals(num(p.get("piId")), me)
                || db.sql("SELECT count(*) FROM project_member WHERE project_id = ? AND user_id = ? AND role = 'CO_PI'").params(id, me).query(Long.class).single() > 0;
        if (!investigator) throw new AccessDeniedException("Only the project's investigators record spending.");
        if (!"APPROVED".equals(p.get("status"))) throw new BusinessException("Spending can be recorded only on an approved project; " + p.get("projectNo") + " is " + p.get("status") + ".");
        if (req.spentOn().isBefore(LocalDate.parse((String) p.get("startsOn"))) || req.spentOn().isAfter(LocalDate.parse((String) p.get("endsOn"))))
            throw new BusinessException("The spending date must fall within the project, " + p.get("startsOn") + " to " + p.get("endsOn") + ".");
        Map<String, Object> h = db.sql("SELECT sanctioned, spent FROM budget_head WHERE project_id = ? AND head = ?").params(id, req.head()).query().listOfRows()
                .stream().findFirst().orElseThrow(() -> new BusinessException(req.head() + " is not a head of this project."));
        BigDecimal left = ((BigDecimal) h.get("sanctioned")).subtract((BigDecimal) h.get("spent"));
        if (req.amount().compareTo(left) > 0) throw new BusinessException(req.head() + " has " + left + " left of its sanction; " + req.amount() + " is more than that.");
        Long eid = db.sql("SELECT nextval('research_expense_id_seq')").query(Long.class).single();
        db.sql("INSERT INTO research_expense (id, expense_no, project_id, head, amount, spent_on, description, created_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
                .params(eid, "RX-%06d".formatted(eid), id, req.head(), req.amount(), req.spentOn(), req.description().trim(), CurrentUser.username()).update();
        db.sql("UPDATE budget_head SET spent = spent + ? WHERE project_id = ? AND head = ?").params(req.amount(), id, req.head()).update();
        audit.record("SPEND", "RESEARCH_PROJECT", id, req.head() + " " + req.amount());
        return project(id);
    }

    /** The research office and readers see every project; faculty see the ones they lead or belong to. */
    public List<Map<String, Object>> projects(String status) {
        String where = "\nWHERE (CAST(? AS VARCHAR) IS NULL OR p.status = ?)";
        if (isReader()) return db.sql(PROJECT_SQL + where + " ORDER BY p.id DESC").params(status, status).query().listOfRows();
        Long me = myId();
        return db.sql(PROJECT_SQL + where + " AND (p.pi_id = ? OR EXISTS (SELECT 1 FROM project_member m WHERE m.project_id = p.id AND m.user_id = ?)) ORDER BY p.id DESC")
                .params(status, status, me, me).query().listOfRows();
    }

    public Map<String, Object> project(Long id) {
        Map<String, Object> p = new LinkedHashMap<>(row(id));
        if (!isReader()) {
            Long me = myId();
            boolean mine = Objects.equals(num(p.get("piId")), me)
                    || db.sql("SELECT count(*) FROM project_member WHERE project_id = ? AND user_id = ?").params(id, me).query(Long.class).single() > 0;
            if (!mine) throw new AccessDeniedException("You are not on this project.");
        }
        p.put("members", db.sql("SELECT m.user_id AS \"userId\", u.full_name AS \"fullName\", m.role FROM project_member m JOIN app_user u ON u.id = m.user_id WHERE m.project_id = ? ORDER BY m.role, u.full_name").param(id).query().listOfRows());
        p.put("budget", db.sql("""
                SELECT head, requested, sanctioned, spent, sanctioned - spent AS balance FROM budget_head WHERE project_id = ?
                ORDER BY array_position(ARRAY['EQUIPMENT','CONSUMABLES','TRAVEL','MANPOWER','CONTINGENCY','OVERHEAD']::varchar[], head)""").param(id).query().listOfRows());
        p.put("expenses", db.sql("SELECT expense_no AS \"expenseNo\", head, amount, to_char(spent_on, 'YYYY-MM-DD') AS \"spentOn\", description, created_by AS \"createdBy\" FROM research_expense WHERE project_id = ? ORDER BY id").param(id).query().listOfRows());
        p.put("reviews", db.sql("SELECT decision, comments, created_by AS \"by\", created_at AS \"at\" FROM project_review WHERE project_id = ? ORDER BY id").param(id).query().listOfRows());
        return p;
    }

    // ---- outputs

    @Transactional
    public Map<String, Object> addOutput(ResearchRequests.Output req) {
        Long me = myId();
        String ident = req.identifier() == null || req.identifier().isBlank() ? null : req.identifier().trim();
        if (ident == null && !"BOOK_CHAPTER".equals(req.kind())) throw new BusinessException("A DOI or patent number is needed for " + req.kind().toLowerCase() + " outputs.");
        if (ident != null && db.sql("SELECT count(*) FROM research_output WHERE lower(identifier) = lower(?) AND status <> 'REJECTED'").param(ident).query(Long.class).single() > 0)
            throw new BusinessException(ident + " has already been claimed.");
        if (req.year() > LocalDate.now().getYear()) throw new BusinessException("The year cannot be in the future.");
        if (req.projectId() != null) {
            Map<String, Object> p = row(req.projectId());
            boolean onIt = Objects.equals(num(p.get("piId")), me)
                    || db.sql("SELECT count(*) FROM project_member WHERE project_id = ? AND user_id = ?").params(req.projectId(), me).query(Long.class).single() > 0;
            if (!onIt) throw new BusinessException("You can link only a project you are on.");
            if (!Set.of("APPROVED", "CLOSED").contains(p.get("status"))) throw new BusinessException("Only an approved project can be credited.");
        }
        String indexing = "PATENT".equals(req.kind()) ? "NONE" : Optional.ofNullable(req.indexing()).orElse("NONE");
        Long id = db.sql("""
                INSERT INTO research_output (author_id, kind, title, venue, year, identifier, indexing, project_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(me, req.kind(), req.title().trim(), req.venue().trim(), req.year(), ident, indexing, req.projectId()).query(Long.class).single();
        audit.record("CLAIM", "RESEARCH_OUTPUT", id, req.kind() + " " + req.title());
        return output(id);
    }

    @Transactional
    public Map<String, Object> verify(Long id, ResearchRequests.Verify req) {
        db.sql("SELECT id FROM research_output WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        Map<String, Object> o = output(id);
        if (!"CLAIMED".equals(o.get("status"))) throw new BusinessException("This output is already " + o.get("status") + ".");
        if (!req.accept() && (req.note() == null || req.note().isBlank())) throw new BusinessException("Give a reason for rejecting the claim.");
        String st = req.accept() ? "VERIFIED" : "REJECTED";
        db.sql("UPDATE research_output SET status = ?, review_note = ?, verified_by = ? WHERE id = ?").params(st, req.note(), CurrentUser.username(), id).update();
        audit.record(st, "RESEARCH_OUTPUT", id, (String) o.get("title"));
        return output(id);
    }

    public List<Map<String, Object>> outputs(String status) {
        String where = "\nWHERE (CAST(? AS VARCHAR) IS NULL OR o.status = ?)";
        if (isReader()) return db.sql(OUTPUT_SQL + where + " ORDER BY o.year DESC, o.id DESC").params(status, status).query().listOfRows();
        return db.sql(OUTPUT_SQL + where + " AND o.author_id = ? ORDER BY o.year DESC, o.id DESC").params(status, status, myId()).query().listOfRows();
    }

    // ---- reporting (feeds M18 accreditation)

    public Map<String, Object> report() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("projects", db.sql("""
                SELECT status, count(*) AS projects, COALESCE(sum(sanctioned), 0) AS sanctioned,
                       COALESCE(sum((SELECT sum(spent) FROM budget_head b WHERE b.project_id = p.id)), 0) AS spent
                FROM research_project p GROUP BY status ORDER BY status""").query().listOfRows());
        out.put("verifiedOutputs", db.sql("""
                SELECT kind, indexing, count(*) AS count FROM research_output WHERE status = 'VERIFIED' GROUP BY kind, indexing ORDER BY kind, indexing""").query().listOfRows());
        out.put("byDepartment", db.sql("""
                SELECT d.name AS department,
                       (SELECT count(*) FROM research_project p WHERE p.department_id = d.id AND p.status IN ('APPROVED','CLOSED')) AS "fundedProjects",
                       (SELECT COALESCE(sum(p.sanctioned), 0) FROM research_project p WHERE p.department_id = d.id) AS sanctioned,
                       (SELECT count(*) FROM research_output o JOIN app_user u ON u.id = o.author_id WHERE u.department_id = d.id AND o.status = 'VERIFIED') AS "verifiedOutputs"
                FROM department d
                WHERE EXISTS (SELECT 1 FROM research_project p WHERE p.department_id = d.id)
                   OR EXISTS (SELECT 1 FROM research_output o JOIN app_user u ON u.id = o.author_id WHERE u.department_id = d.id)
                ORDER BY d.name""").query().listOfRows());
        return out;
    }

    // ---- helpers

    private void validate(ResearchRequests.Project req, Long me) {
        if (!req.endsOn().isAfter(req.startsOn())) throw new BusinessException("The project must end after it starts.");
        Set<String> heads = new HashSet<>();
        for (ResearchRequests.Head h : req.budget()) if (!heads.add(h.head())) throw new BusinessException(h.head() + " is listed twice.");
        if (req.budget().stream().map(ResearchRequests.Head::amount).reduce(BigDecimal.ZERO, BigDecimal::add).signum() == 0)
            throw new BusinessException("The requested budget cannot be zero.");
        Set<Long> seen = new HashSet<>();
        for (ResearchRequests.Member m : Optional.ofNullable(req.members()).orElse(List.of())) {
            if (Objects.equals(m.userId(), me)) throw new BusinessException("You are the principal investigator already.");
            if (!seen.add(m.userId())) throw new BusinessException("A member is listed twice.");
            var u = db.sql("SELECT user_type, active FROM app_user WHERE id = ?").param(m.userId()).query().listOfRows().stream().findFirst()
                    .orElseThrow(() -> new NotFoundException("User", m.userId()));
            if (!Boolean.TRUE.equals(u.get("active"))) throw new BusinessException("Every member must be an active user.");
            if ("CO_PI".equals(m.role()) && !"FACULTY".equals(u.get("user_type"))) throw new BusinessException("A co-investigator must be a faculty member.");
            if ("SCHOLAR".equals(m.role()) && !Set.of("STUDENT", "FACULTY").contains(u.get("user_type"))) throw new BusinessException("A scholar must be a student or faculty member.");
        }
    }

    private void writeDetail(Long id, ResearchRequests.Project req) {
        for (ResearchRequests.Head h : req.budget())
            db.sql("INSERT INTO budget_head (project_id, head, requested) VALUES (?, ?, ?)").params(id, h.head(), h.amount()).update();
        for (ResearchRequests.Member m : Optional.ofNullable(req.members()).orElse(List.of()))
            db.sql("INSERT INTO project_member (project_id, user_id, role) VALUES (?, ?, ?)").params(id, m.userId(), m.role()).update();
    }

    private void review(Long id, String decision, String comments) {
        db.sql("INSERT INTO project_review (project_id, decision, comments, created_by) VALUES (?, ?, ?, ?)").params(id, decision, comments, CurrentUser.username()).update();
    }

    private Map<String, Object> lock(Long id) {
        db.sql("SELECT id FROM research_project WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return row(id);
    }

    private Map<String, Object> lockAsPi(Long id) {
        Map<String, Object> p = lock(id);
        if (!Objects.equals(num(p.get("piId")), myId())) throw new AccessDeniedException("Only the principal investigator can do this.");
        return p;
    }

    private Map<String, Object> row(Long id) {
        return db.sql(PROJECT_SQL + "\nWHERE p.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Project", id));
    }

    private Map<String, Object> output(Long id) {
        return db.sql(OUTPUT_SQL + "\nWHERE o.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Output", id));
    }

    private boolean isReader() {
        return CurrentUser.roles().stream().anyMatch(READERS::contains);
    }

    private Long myId() {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single();
    }

    private static Long num(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static final String PROJECT_SQL = """
            SELECT p.id, p.project_no AS "projectNo", p.title, p.abstract AS "abstractText", p.pi_id AS "piId", u.full_name AS "piName",
                   d.name AS department, p.funding_agency AS "fundingAgency", to_char(p.starts_on, 'YYYY-MM-DD') AS "startsOn",
                   to_char(p.ends_on, 'YYYY-MM-DD') AS "endsOn", p.status, p.sanctioned,
                   (SELECT sum(requested) FROM budget_head b WHERE b.project_id = p.id) AS requested,
                   (SELECT COALESCE(sum(spent), 0) FROM budget_head b WHERE b.project_id = p.id) AS spent
            FROM research_project p JOIN app_user u ON u.id = p.pi_id LEFT JOIN department d ON d.id = p.department_id""";

    private static final String OUTPUT_SQL = """
            SELECT o.id, o.author_id AS "authorId", u.full_name AS "authorName", o.kind, o.title, o.venue, o.year, o.identifier, o.indexing,
                   o.project_id AS "projectId", p.project_no AS "projectNo", o.status, o.review_note AS "reviewNote", o.verified_by AS "verifiedBy"
            FROM research_output o JOIN app_user u ON u.id = o.author_id LEFT JOIN research_project p ON p.id = o.project_id""";
}
