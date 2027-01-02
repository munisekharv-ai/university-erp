package edu.university.erp.pbas;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * M22 Performance Based Appraisal System, per the UGC Regulations, 2018, Appendix II (see {@link UgcScoring}).
 * Contract: the IQAC opens a cycle for a period. A faculty member starts their own appraisal, which imports from the
 * ERP: classes taken (M06 class meetings on their timetable slots), examination and evaluation duty (M08 scripts they
 * evaluated), sponsored projects they lead or co-lead (M17) and verified outputs (M17). ERP records count as verified;
 * the faculty member adds classes assigned, their discipline, author details for papers, and self claims with evidence.
 * They submit; the head of their own department (never themselves) accepts or rejects each self claim, then finalises
 * or returns the appraisal. Finalising computes the Table 1 grades and the Table 2 research score, with policy
 * documents and lectures capped at 30% of it. Every step is in the append-only pbas_event log.
 */
@Service
public class PbasService {
    private static final Set<String> READERS = Set.of("ADMIN", "IQAC", "DEAN", "AUDITOR");
    private final JdbcClient db;
    private final AuditService audit;

    public PbasService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    // ---- cycles

    @Transactional
    public Map<String, Object> createCycle(PbasRequests.Cycle req) {
        if (!req.periodTo().isAfter(req.periodFrom())) throw new BusinessException("The period must end after it starts.");
        Long id = db.sql("SELECT nextval('pbas_cycle_id_seq')").query(Long.class).single();
        String no = "PB-%05d".formatted(id);
        db.sql("INSERT INTO pbas_cycle (id, cycle_no, title, period_from, period_to, created_by) VALUES (?, ?, ?, ?, ?, ?)")
                .params(id, no, req.title().trim(), req.periodFrom(), req.periodTo(), CurrentUser.username()).update();
        audit.record("CREATE", "PBAS_CYCLE", id, no);
        return cycleRow(id);
    }

    @Transactional
    public Map<String, Object> closeCycle(Long id) {
        Map<String, Object> c = cycleRow(id);
        if (!"OPEN".equals(c.get("status"))) throw new BusinessException(c.get("cycleNo") + " is already closed.");
        db.sql("UPDATE pbas_cycle SET status = 'CLOSED' WHERE id = ?").param(id).update();
        return cycleRow(id);
    }

    public List<Map<String, Object>> cycles() {
        return db.sql(CYCLE_SQL + "\nORDER BY c.id DESC").query().listOfRows();
    }

    public Map<String, Object> report(Long id) {
        Map<String, Object> out = new LinkedHashMap<>(cycleRow(id));
        out.put("appraisals", db.sql(APPRAISAL_SQL + "\nWHERE a.cycle_id = ? ORDER BY d.name, u.full_name").param(id).query().listOfRows());
        out.put("byGrade", db.sql("SELECT overall_grade AS grade, count(*) AS count FROM pbas_appraisal WHERE cycle_id = ? AND status = 'FINALISED' GROUP BY overall_grade ORDER BY overall_grade").param(id).query().listOfRows());
        return out;
    }

    /** Submitted appraisals waiting for this head of department. */
    public List<Map<String, Object>> queue(Long cycleId) {
        return db.sql(APPRAISAL_SQL + "\nWHERE a.cycle_id = ? AND a.status = 'SUBMITTED' AND a.department_id = (SELECT department_id FROM app_user WHERE id = ?) AND a.faculty_id <> ? ORDER BY a.submitted_at")
                .params(cycleId, myId(), myId()).query().listOfRows();
    }

    // ---- the faculty member's appraisal

    @Transactional
    public Map<String, Object> start(Long cycleId) {
        Map<String, Object> c = cycleRow(cycleId);
        if (!"OPEN".equals(c.get("status"))) throw new BusinessException(c.get("cycleNo") + " is closed.");
        Long me = myId();
        if (!"FACULTY".equals(db.sql("SELECT user_type FROM app_user WHERE id = ?").param(me).query(String.class).single()))
            throw new BusinessException("Only faculty members are appraised under PBAS.");
        if (db.sql("SELECT count(*) FROM pbas_appraisal WHERE cycle_id = ? AND faculty_id = ?").params(cycleId, me).query(Long.class).single() > 0)
            throw new BusinessException("You have already started your appraisal for " + c.get("cycleNo") + ".");
        Long id = db.sql("INSERT INTO pbas_appraisal (cycle_id, faculty_id, department_id) SELECT ?, id, department_id FROM app_user WHERE id = ? RETURNING id")
                .params(cycleId, me).query(Long.class).single();
        importErp(id);
        event(id, "STARTED", null);
        return appraisal(id);
    }

    public List<Map<String, Object>> mine() {
        return db.sql(APPRAISAL_SQL + "\nWHERE a.faculty_id = ? ORDER BY a.id DESC").param(myId()).query().listOfRows();
    }

    public Map<String, Object> appraisal(Long id) {
        Map<String, Object> a = new LinkedHashMap<>(row(id));
        Long me = myId();
        boolean owner = Objects.equals(num(a.get("facultyId")), me);
        if (!owner && !isReader() && !isHodOf(a)) throw new AccessDeniedException("You cannot open this appraisal.");
        a.put("activities", db.sql("SELECT id, code, description, evidence, source, status, review_note AS \"reviewNote\" FROM pbas_activity WHERE appraisal_id = ? ORDER BY code, id").param(id).query().listOfRows());
        a.put("research", db.sql("""
                SELECT id, category, title, evidence, output_id AS "outputId", project_id AS "projectId", amount, impact_factor AS "impactFactor", authors,
                       principal_author AS "principalAuthor", joint, points, source, status, review_note AS "reviewNote"
                FROM pbas_research_item WHERE appraisal_id = ? ORDER BY category, id""").param(id).query().listOfRows());
        a.put("score", score(id));
        a.put("history", db.sql("SELECT event, detail, created_by AS \"by\", created_at AS \"at\" FROM pbas_event WHERE appraisal_id = ? ORDER BY id").param(id).query().listOfRows());
        return a;
    }

    @Transactional
    public Map<String, Object> setTeaching(Long id, PbasRequests.Teaching req) {
        editable(id);
        db.sql("UPDATE pbas_appraisal SET discipline = ?, classes_assigned = ? WHERE id = ?").params(req.discipline(), req.classesAssigned(), id).update();
        rescorePapers(id);
        return appraisal(id);
    }

    @Transactional
    public Map<String, Object> refresh(Long id) {
        editable(id);
        importErp(id);
        event(id, "REFRESHED", null);
        return appraisal(id);
    }

    @Transactional
    public Map<String, Object> addActivity(Long id, PbasRequests.Activity req) {
        editable(id);
        db.sql("INSERT INTO pbas_activity (appraisal_id, code, description, evidence, source, status) VALUES (?, ?, ?, ?, 'SELF', 'CLAIMED')")
                .params(id, req.code(), req.description().trim(), req.evidence().trim()).update();
        return appraisal(id);
    }

    @Transactional
    public Map<String, Object> addResearch(Long id, PbasRequests.Research req) {
        Map<String, Object> a = editable(id);
        String cat = req.category().trim().toUpperCase();
        if (!UgcScoring.CATEGORIES.contains(cat)) throw new BusinessException("Unknown Table 2 category " + req.category() + ".");
        if (cat.startsWith("PROJECT_") && req.amount() == null) throw new BusinessException("Give the project's sanctioned amount.");
        int authors = Optional.ofNullable(req.authors()).orElse(1);
        boolean principal = Optional.ofNullable(req.principalAuthor()).orElse(true);
        boolean joint = Boolean.TRUE.equals(req.joint());
        BigDecimal pts = UgcScoring.points(cat, (String) a.get("discipline"), req.impactFactor(), authors, principal, joint, req.amount());
        db.sql("""
                INSERT INTO pbas_research_item (appraisal_id, category, title, evidence, amount, impact_factor, authors, principal_author, joint, points, source, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SELF', 'CLAIMED')""")
                .params(id, cat, req.title().trim(), req.evidence().trim(), req.amount(), req.impactFactor(), authors, principal, joint, pts).update();
        return appraisal(id);
    }

    /** Author details (and a patent's level) for items imported from M17, which M17 does not record. */
    @Transactional
    public Map<String, Object> setDetails(Long itemId, PbasRequests.PaperDetails req) {
        Map<String, Object> it = item("pbas_research_item", itemId);
        Long aid = num(it.get("appraisal_id"));
        Map<String, Object> a = editable(aid);
        String cat = (String) it.get("category");
        if (cat.startsWith("PATENT_") && req.patentLevel() != null) cat = req.patentLevel();
        else if (!cat.equals("PAPER")) throw new BusinessException("Author details apply to papers; a patent can only change its level.");
        BigDecimal pts = UgcScoring.points(cat, (String) a.get("discipline"), req.impactFactor(), req.authors(), req.principalAuthor(), false, null);
        db.sql("UPDATE pbas_research_item SET category = ?, impact_factor = ?, authors = ?, principal_author = ?, points = ? WHERE id = ?")
                .params(cat, req.impactFactor(), req.authors(), req.principalAuthor(), pts, itemId).update();
        return appraisal(aid);
    }

    @Transactional
    public Map<String, Object> submit(Long id) {
        Map<String, Object> a = editable(id);
        if (a.get("classesAssigned") == null) throw new BusinessException("Enter the number of classes assigned to you in the period.");
        importErp(id);
        db.sql("UPDATE pbas_appraisal SET status = 'SUBMITTED', submitted_at = now() WHERE id = ?").param(id).update();
        event(id, "SUBMITTED", null);
        audit.record("SUBMIT", "PBAS_APPRAISAL", id, (String) a.get("cycleNo"));
        return appraisal(id);
    }

    // ---- head of department

    @Transactional
    public Map<String, Object> verdict(String table, Long itemId, PbasRequests.Verdict req) {
        Map<String, Object> it = item(table, itemId);
        Long aid = num(it.get("appraisal_id"));
        reviewable(aid);
        if (!"SELF".equals(it.get("source"))) throw new BusinessException("ERP records are already verified at source.");
        if (!req.accept() && (req.note() == null || req.note().isBlank())) throw new BusinessException("Say why the claim is rejected.");
        db.sql("UPDATE " + table + " SET status = ?, review_note = ? WHERE id = ?").params(req.accept() ? "ACCEPTED" : "REJECTED", req.note(), itemId).update();
        event(aid, req.accept() ? "ACCEPTED" : "REJECTED", it.get("description") != null ? (String) it.get("description") : (String) it.get("title"));
        return appraisal(aid);
    }

    @Transactional
    public Map<String, Object> sendBack(Long id, String remarks) {
        reviewable(id);
        if (remarks == null || remarks.isBlank()) throw new BusinessException("Say what needs to change.");
        db.sql("UPDATE pbas_appraisal SET status = 'RETURNED', remarks = ? WHERE id = ?").params(remarks, id).update();
        event(id, "RETURNED", remarks);
        return appraisal(id);
    }

    @Transactional
    public Map<String, Object> finalise(Long id, String remarks) {
        Map<String, Object> a = reviewable(id);
        long open = db.sql("SELECT (SELECT count(*) FROM pbas_activity WHERE appraisal_id = ? AND status = 'CLAIMED') + (SELECT count(*) FROM pbas_research_item WHERE appraisal_id = ? AND status = 'CLAIMED')")
                .params(id, id).query(Long.class).single();
        if (open > 0) throw new BusinessException(open + " self claim(s) still need a decision.");
        int assigned = ((Number) a.get("classesAssigned")).intValue(), taken = ((Number) a.get("classesTaken")).intValue();
        BigDecimal pct = BigDecimal.valueOf(Math.min(taken, assigned) * 100L).divide(BigDecimal.valueOf(assigned), 2, RoundingMode.HALF_UP);
        int activities = db.sql("SELECT count(DISTINCT code) FROM pbas_activity WHERE appraisal_id = ? AND status = 'ACCEPTED'").param(id).query(Integer.class).single();
        String tg = UgcScoring.teachingGrade(pct), ag = UgcScoring.activityGrade(activities), og = UgcScoring.overallGrade(tg, ag);
        BigDecimal research = (BigDecimal) score(id).get("researchScore");
        db.sql("""
                UPDATE pbas_appraisal SET status = 'FINALISED', teaching_pct = ?, teaching_grade = ?, activity_count = ?, activity_grade = ?, overall_grade = ?,
                       research_score = ?, remarks = ?, reviewed_by = ?, finalised_at = now() WHERE id = ?""")
                .params(pct, tg, activities, ag, og, research, remarks, CurrentUser.username(), id).update();
        event(id, "FINALISED", og + ", research score " + research);
        audit.record("FINALISE", "PBAS_APPRAISAL", id, og + " " + research);
        return appraisal(id);
    }

    // ---- ERP import

    private void importErp(Long id) {
        Map<String, Object> a = row(id);
        Long fac = num(a.get("facultyId"));
        LocalDate from = LocalDate.parse((String) a.get("periodFrom")), to = LocalDate.parse((String) a.get("periodTo"));
        String user = db.sql("SELECT username FROM app_user WHERE id = ?").param(fac).query(String.class).single();
        int taken = db.sql("SELECT count(*) FROM class_meeting m JOIN timetable_slot s ON s.id = m.slot_id WHERE s.faculty_id = ? AND m.meeting_date BETWEEN ? AND ?")
                .params(fac, from, to).query(Integer.class).single();
        db.sql("UPDATE pbas_appraisal SET classes_taken = ? WHERE id = ?").params(taken, id).update();

        db.sql("DELETE FROM pbas_activity WHERE appraisal_id = ? AND source = 'ERP'").param(id).update();
        long scripts = db.sql("SELECT count(*) FROM answer_script WHERE evaluator = ? AND status IN ('EVALUATED','APPROVED') AND updated_at::date BETWEEN ? AND ?")
                .params(user, from, to).query(Long.class).single();
        if (scripts > 0) erpActivity(id, "b", "Evaluated " + scripts + " answer script(s) (M08)");
        List<String> projects = db.sql("""
                SELECT p.project_no FROM research_project p
                WHERE p.status IN ('APPROVED','CLOSED') AND p.starts_on <= ? AND p.ends_on >= ?
                  AND (p.pi_id = ? OR EXISTS (SELECT 1 FROM project_member m WHERE m.project_id = p.id AND m.user_id = ? AND m.role = 'CO_PI'))
                ORDER BY p.project_no""").params(to, from, fac, fac).query(String.class).list();
        if (!projects.isEmpty()) erpActivity(id, "f", "Investigator on sponsored project(s) " + String.join(", ", projects) + " (M17)");
        long papers = db.sql("SELECT count(*) FROM research_output WHERE author_id = ? AND status = 'VERIFIED' AND kind = 'JOURNAL' AND year BETWEEN ? AND ?")
                .params(fac, from.getYear(), to.getYear()).query(Long.class).single();
        if (papers > 0) erpActivity(id, "g", papers + " verified journal paper(s) (M17)");

        String discipline = (String) a.get("discipline");
        for (Map<String, Object> o : db.sql("""
                SELECT id, kind, title, identifier FROM research_output
                WHERE author_id = ? AND status = 'VERIFIED' AND kind IN ('JOURNAL','BOOK_CHAPTER','PATENT') AND year BETWEEN ? AND ?""")
                .params(fac, from.getYear(), to.getYear()).query().listOfRows()) {
            String cat = switch ((String) o.get("kind")) { case "JOURNAL" -> "PAPER"; case "BOOK_CHAPTER" -> "CHAPTER"; default -> "PATENT_NATIONAL"; };
            db.sql("""
                    INSERT INTO pbas_research_item (appraisal_id, category, title, evidence, output_id, points, source, status)
                    VALUES (?, ?, ?, ?, ?, ?, 'ERP', 'ACCEPTED') ON CONFLICT (appraisal_id, output_id) DO NOTHING""")
                    .params(id, cat, o.get("title"), "M17 verified output " + Optional.ofNullable(o.get("identifier")).orElse("#" + o.get("id")), o.get("id"),
                            UgcScoring.points(cat, discipline, null, 1, true, false, null)).update();
        }
        for (Map<String, Object> p : db.sql("""
                SELECT p.id, p.project_no, p.title, p.status, p.sanctioned, p.pi_id,
                       EXISTS (SELECT 1 FROM project_member m WHERE m.project_id = p.id AND m.role = 'CO_PI') AS has_co
                FROM research_project p
                WHERE p.status IN ('APPROVED','CLOSED') AND p.starts_on <= ? AND p.ends_on >= ?
                  AND (p.pi_id = ? OR EXISTS (SELECT 1 FROM project_member m WHERE m.project_id = p.id AND m.user_id = ? AND m.role = 'CO_PI'))""")
                .params(to, from, fac, fac).query().listOfRows()) {
            String cat = "CLOSED".equals(p.get("status")) ? "PROJECT_COMPLETED" : "PROJECT_ONGOING";
            boolean joint = Boolean.TRUE.equals(p.get("has_co")) || !Objects.equals(num(p.get("pi_id")), fac);
            BigDecimal pts = UgcScoring.points(cat, discipline, null, 1, true, joint, (BigDecimal) p.get("sanctioned"));
            db.sql("""
                    INSERT INTO pbas_research_item (appraisal_id, category, title, evidence, project_id, amount, joint, points, source, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ERP', 'ACCEPTED')
                    ON CONFLICT (appraisal_id, project_id) DO UPDATE SET category = EXCLUDED.category, amount = EXCLUDED.amount, joint = EXCLUDED.joint, points = EXCLUDED.points""")
                    .params(id, cat, p.get("title"), "M17 project " + p.get("project_no"), p.get("id"), p.get("sanctioned"), joint, pts).update();
        }
    }

    private void erpActivity(Long id, String code, String text) {
        db.sql("INSERT INTO pbas_activity (appraisal_id, code, description, source, status) VALUES (?, ?, ?, 'ERP', 'ACCEPTED')").params(id, code, text).update();
    }

    private void rescorePapers(Long id) {
        String discipline = (String) row(id).get("discipline");
        for (Map<String, Object> it : db.sql("SELECT id, impact_factor, authors, principal_author FROM pbas_research_item WHERE appraisal_id = ? AND category = 'PAPER'").param(id).query().listOfRows())
            db.sql("UPDATE pbas_research_item SET points = ? WHERE id = ?").params(UgcScoring.points("PAPER", discipline, (BigDecimal) it.get("impact_factor"),
                    ((Number) it.get("authors")).intValue(), Boolean.TRUE.equals(it.get("principal_author")), false, null), it.get("id")).update();
    }

    /** Research score from accepted items, with policy documents and lectures held to 30% of the total. */
    private Map<String, Object> score(Long id) {
        List<Map<String, Object>> items = db.sql("SELECT category, points, status FROM pbas_research_item WHERE appraisal_id = ?").param(id).query().listOfRows();
        BigDecimal other = BigDecimal.ZERO, capped = BigDecimal.ZERO, claimed = BigDecimal.ZERO;
        Set<String> headings = new TreeSet<>();
        for (Map<String, Object> it : items) {
            BigDecimal p = (BigDecimal) it.get("points");
            String cat = (String) it.get("category");
            if ("CLAIMED".equals(it.get("status"))) claimed = claimed.add(p);
            if (!"ACCEPTED".equals(it.get("status"))) continue;
            headings.add(UgcScoring.heading(cat));
            if (UgcScoring.cappedGroup(cat)) capped = capped.add(p); else other = other.add(p);
        }
        BigDecimal limit = other.multiply(BigDecimal.valueOf(3)).divide(BigDecimal.valueOf(7), 2, RoundingMode.DOWN);
        boolean cut = capped.compareTo(limit) > 0;
        BigDecimal total = other.add(cut ? limit : capped).setScale(2, RoundingMode.HALF_UP);
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("researchScore", total);
        s.put("lecturesAndPolicyCapped", cut);
        s.put("awaitingReview", claimed);
        s.put("headings", headings);
        s.put("meetsThreeHeadings", headings.size() >= 3);
        return s;
    }

    // ---- helpers

    private Map<String, Object> editable(Long id) {
        db.sql("SELECT id FROM pbas_appraisal WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        Map<String, Object> a = row(id);
        if (!Objects.equals(num(a.get("facultyId")), myId())) throw new AccessDeniedException("Only the faculty member can change their appraisal.");
        if (!"OPEN".equals(a.get("cycleStatus"))) throw new BusinessException(a.get("cycleNo") + " is closed.");
        if (!Set.of("DRAFT", "RETURNED").contains(a.get("status"))) throw new BusinessException("The appraisal is " + a.get("status") + " and cannot be changed.");
        return a;
    }

    private Map<String, Object> reviewable(Long id) {
        db.sql("SELECT id FROM pbas_appraisal WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        Map<String, Object> a = row(id);
        if (Objects.equals(num(a.get("facultyId")), myId())) throw new AccessDeniedException("You cannot review your own appraisal.");
        if (!isHodOf(a)) throw new AccessDeniedException("Only the head of the faculty member's department reviews this appraisal.");
        if (!"SUBMITTED".equals(a.get("status"))) throw new BusinessException("The appraisal is " + a.get("status") + ", not submitted.");
        return a;
    }

    private boolean isHodOf(Map<String, Object> a) {
        if (!CurrentUser.roles().contains("HOD")) return false;
        Long dept = db.sql("SELECT department_id FROM app_user WHERE id = ?").param(myId()).query(Long.class).optional().orElse(null);
        return dept != null && Objects.equals(dept, num(a.get("departmentId")));
    }

    private Map<String, Object> item(String table, Long id) {
        return db.sql("SELECT * FROM " + table + " WHERE id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Item", id));
    }

    private Map<String, Object> cycleRow(Long id) {
        return db.sql(CYCLE_SQL + "\nWHERE c.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Cycle", id));
    }

    private Map<String, Object> row(Long id) {
        return db.sql(APPRAISAL_SQL + "\nWHERE a.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Appraisal", id));
    }

    private void event(Long id, String event, String detail) {
        db.sql("INSERT INTO pbas_event (appraisal_id, event, detail, created_by) VALUES (?, ?, ?, ?)").params(id, event, detail, CurrentUser.username()).update();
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

    private static final String CYCLE_SQL = """
            SELECT c.id, c.cycle_no AS "cycleNo", c.title, to_char(c.period_from, 'YYYY-MM-DD') AS "periodFrom", to_char(c.period_to, 'YYYY-MM-DD') AS "periodTo", c.status,
                   (SELECT count(*) FROM pbas_appraisal a WHERE a.cycle_id = c.id) AS "appraisalCount",
                   (SELECT count(*) FROM pbas_appraisal a WHERE a.cycle_id = c.id AND a.status = 'FINALISED') AS "finalisedCount"
            FROM pbas_cycle c""";

    private static final String APPRAISAL_SQL = """
            SELECT a.id, a.cycle_id AS "cycleId", c.cycle_no AS "cycleNo", c.status AS "cycleStatus", to_char(c.period_from, 'YYYY-MM-DD') AS "periodFrom",
                   to_char(c.period_to, 'YYYY-MM-DD') AS "periodTo", a.faculty_id AS "facultyId", u.full_name AS "facultyName", a.department_id AS "departmentId",
                   d.name AS department, a.discipline, a.status, a.classes_assigned AS "classesAssigned", a.classes_taken AS "classesTaken",
                   a.teaching_pct AS "teachingPct", a.teaching_grade AS "teachingGrade", a.activity_count AS "activityCount", a.activity_grade AS "activityGrade",
                   a.overall_grade AS "overallGrade", a.research_score AS "researchScore", a.remarks, a.reviewed_by AS "reviewedBy"
            FROM pbas_appraisal a JOIN pbas_cycle c ON c.id = a.cycle_id JOIN app_user u ON u.id = a.faculty_id LEFT JOIN department d ON d.id = a.department_id""";
}
