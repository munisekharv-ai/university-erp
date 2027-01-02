package edu.university.erp.outreach;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/**
 * M21 Outreach and Extension Activities.
 * Contract: faculty or staff propose an activity (not dated in the past). The outreach coordinator approves or
 * rejects it (with a reason), never their own. Once it has been held, the organiser lists the participating ACTIVE
 * students with hours (the list can be replaced until completion), adds evidence, and completes it with a report;
 * completion needs at least one participant and one piece of evidence. The coordinator then verifies it or sends it
 * back to APPROVED with a reason. Verified activities feed each student's extension record, the outreach report and
 * the M18 OUTREACH_ACTIVITIES metric.
 */
@Service
public class OutreachService {
    private static final Set<String> COORDINATORS = Set.of("ADMIN", "OUTREACH");
    private static final Set<String> READERS = Set.of("ADMIN", "OUTREACH", "IQAC", "DEAN", "AUDITOR");
    private final JdbcClient db;
    private final AuditService audit;

    public OutreachService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    @Transactional
    public Map<String, Object> propose(OutreachRequests.Activity req) {
        Long me = myId();
        String type = db.sql("SELECT user_type FROM app_user WHERE id = ?").param(me).query(String.class).single();
        if (!Set.of("FACULTY", "STAFF").contains(type)) throw new AccessDeniedException("Only faculty and staff organise outreach activities.");
        if (req.heldOn().isBefore(LocalDate.now())) throw new BusinessException("An activity is proposed before it is held.");
        Long id = db.sql("SELECT nextval('outreach_activity_id_seq')").query(Long.class).single();
        String no = "OA-%05d".formatted(id);
        db.sql("""
                INSERT INTO outreach_activity (id, activity_no, title, kind, partner, location, held_on, organiser_id, department_id)
                SELECT ?, ?, ?, ?, ?, ?, ?, id, department_id FROM app_user WHERE id = ?""")
                .params(id, no, req.title().trim(), req.kind(), req.partner().trim(), req.location().trim(), req.heldOn(), me).update();
        event(id, "PROPOSED", null);
        audit.record("CREATE", "OUTREACH_ACTIVITY", id, no + " " + req.title());
        return activity(id);
    }

    @Transactional
    public Map<String, Object> decide(Long id, OutreachRequests.Decision req) {
        Map<String, Object> a = lock(id);
        notOwn(a);
        if (!"PROPOSED".equals(a.get("status"))) throw new BusinessException(a.get("activityNo") + " is " + a.get("status") + ".");
        if (!req.approve() && blank(req.note())) throw new BusinessException("Say why the proposal is rejected.");
        String st = req.approve() ? "APPROVED" : "REJECTED";
        db.sql("UPDATE outreach_activity SET status = ? WHERE id = ?").params(st, id).update();
        event(id, st, req.note());
        return activity(id);
    }

    @Transactional
    public Map<String, Object> setParticipants(Long id, OutreachRequests.Participants req) {
        Map<String, Object> a = heldAndMine(id);
        Set<Long> seen = new HashSet<>();
        for (OutreachRequests.Participant p : req.participants()) {
            if (!seen.add(p.studentId())) throw new BusinessException("Student " + p.studentId() + " is listed twice.");
            String st = db.sql("SELECT status FROM student_profile WHERE student_id = ?").param(p.studentId()).query(String.class).optional()
                    .orElseThrow(() -> new BusinessException("Student " + p.studentId() + " is not enrolled."));
            if (!"ACTIVE".equals(st)) throw new BusinessException("Student " + p.studentId() + " is " + st + ".");
        }
        db.sql("DELETE FROM outreach_participant WHERE activity_id = ?").param(id).update();
        for (OutreachRequests.Participant p : req.participants())
            db.sql("INSERT INTO outreach_participant (activity_id, student_id, hours) VALUES (?, ?, ?)").params(id, p.studentId(), p.hours()).update();
        event(id, "PARTICIPANTS", req.participants().size() + " students");
        return activity(id);
    }

    @Transactional
    public Map<String, Object> addEvidence(Long id, OutreachRequests.Evidence req) {
        heldAndMine(id);
        db.sql("INSERT INTO outreach_evidence (activity_id, title, reference, added_by) VALUES (?, ?, ?, ?)").params(id, req.title().trim(), req.reference().trim(), CurrentUser.username()).update();
        return activity(id);
    }

    @Transactional
    public Map<String, Object> complete(Long id, String report) {
        heldAndMine(id);
        if (db.sql("SELECT count(*) FROM outreach_participant WHERE activity_id = ?").param(id).query(Long.class).single() == 0)
            throw new BusinessException("List the students who took part first.");
        if (db.sql("SELECT count(*) FROM outreach_evidence WHERE activity_id = ?").param(id).query(Long.class).single() == 0)
            throw new BusinessException("Attach at least one piece of evidence first.");
        db.sql("UPDATE outreach_activity SET status = 'COMPLETED', report = ? WHERE id = ?").params(report.trim(), id).update();
        event(id, "COMPLETED", null);
        return activity(id);
    }

    @Transactional
    public Map<String, Object> verify(Long id, OutreachRequests.Decision req) {
        Map<String, Object> a = lock(id);
        notOwn(a);
        if (!"COMPLETED".equals(a.get("status"))) throw new BusinessException("Only a completed activity can be verified; " + a.get("activityNo") + " is " + a.get("status") + ".");
        if (!req.approve() && blank(req.note())) throw new BusinessException("Say what is missing.");
        String st = req.approve() ? "VERIFIED" : "APPROVED";
        db.sql("UPDATE outreach_activity SET status = ? WHERE id = ?").params(st, id).update();
        event(id, req.approve() ? "VERIFIED" : "SENT_BACK", req.note());
        audit.record(req.approve() ? "VERIFY" : "SEND_BACK", "OUTREACH_ACTIVITY", id, (String) a.get("activityNo"));
        return activity(id);
    }

    /** Coordinators and readers see all; others see verified activities and the ones they organise. */
    public List<Map<String, Object>> activities(String status) {
        String where = "\nWHERE (CAST(? AS VARCHAR) IS NULL OR a.status = ?)";
        if (isReader()) return db.sql(SQL + where + " ORDER BY a.held_on DESC, a.id DESC").params(status, status).query().listOfRows();
        return db.sql(SQL + where + " AND (a.status = 'VERIFIED' OR a.organiser_id = ?) ORDER BY a.held_on DESC, a.id DESC").params(status, status, myId()).query().listOfRows();
    }

    public Map<String, Object> activity(Long id) {
        Map<String, Object> a = new LinkedHashMap<>(row(id));
        boolean mine = Objects.equals(num(a.get("organiserId")), myId());
        if (!mine && !isReader() && !"VERIFIED".equals(a.get("status"))) throw new AccessDeniedException("This activity is not verified yet.");
        if (mine || isReader())
            a.put("participants", db.sql("""
                    SELECT p.student_id AS "studentId", sp.roll_no AS "rollNo", u.full_name AS "fullName", p.hours
                    FROM outreach_participant p JOIN student_profile sp ON sp.student_id = p.student_id JOIN app_user u ON u.id = p.student_id
                    WHERE p.activity_id = ? ORDER BY sp.roll_no""").param(id).query().listOfRows());
        a.put("evidence", db.sql("SELECT title, reference, added_by AS \"addedBy\" FROM outreach_evidence WHERE activity_id = ? ORDER BY id").param(id).query().listOfRows());
        if (mine || isReader())
            a.put("history", db.sql("SELECT event, detail, created_by AS \"by\", created_at AS \"at\" FROM outreach_event WHERE activity_id = ? ORDER BY id").param(id).query().listOfRows());
        return a;
    }

    /** The student's extension record: verified activities and hours only. */
    public Map<String, Object> myRecord() {
        Long me = myId();
        List<Map<String, Object>> rows = db.sql("""
                SELECT a.activity_no AS "activityNo", a.title, a.kind, to_char(a.held_on, 'YYYY-MM-DD') AS "heldOn", p.hours
                FROM outreach_participant p JOIN outreach_activity a ON a.id = p.activity_id
                WHERE p.student_id = ? AND a.status = 'VERIFIED' ORDER BY a.held_on""").param(me).query().listOfRows();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("activities", rows);
        out.put("totalHours", db.sql("SELECT COALESCE(sum(p.hours), 0) FROM outreach_participant p JOIN outreach_activity a ON a.id = p.activity_id WHERE p.student_id = ? AND a.status = 'VERIFIED'")
                .param(me).query(java.math.BigDecimal.class).single());
        return out;
    }

    public Map<String, Object> report() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("byKind", db.sql("""
                SELECT a.kind, count(DISTINCT a.id) AS activities, count(DISTINCT p.student_id) AS students, COALESCE(sum(p.hours), 0) AS hours
                FROM outreach_activity a LEFT JOIN outreach_participant p ON p.activity_id = a.id
                WHERE a.status = 'VERIFIED' GROUP BY a.kind ORDER BY a.kind""").query().listOfRows());
        out.put("byDepartment", db.sql("""
                SELECT d.name AS department, count(DISTINCT a.id) AS activities, COALESCE(sum(p.hours), 0) AS hours
                FROM outreach_activity a JOIN department d ON d.id = a.department_id LEFT JOIN outreach_participant p ON p.activity_id = a.id
                WHERE a.status = 'VERIFIED' GROUP BY d.name ORDER BY d.name""").query().listOfRows());
        out.put("pending", db.sql("SELECT status, count(*) AS count FROM outreach_activity WHERE status <> 'VERIFIED' GROUP BY status ORDER BY status").query().listOfRows());
        return out;
    }

    // ---- helpers

    private Map<String, Object> heldAndMine(Long id) {
        Map<String, Object> a = lock(id);
        if (!Objects.equals(num(a.get("organiserId")), myId())) throw new AccessDeniedException("Only the organiser records this activity.");
        if (!"APPROVED".equals(a.get("status"))) throw new BusinessException(a.get("activityNo") + " is " + a.get("status") + "; only an approved activity is recorded.");
        if (LocalDate.parse((String) a.get("heldOn")).isAfter(LocalDate.now())) throw new BusinessException("The activity has not been held yet (" + a.get("heldOn") + ").");
        return a;
    }

    private void notOwn(Map<String, Object> a) {
        if (Objects.equals(num(a.get("organiserId")), myId())) throw new AccessDeniedException("You cannot approve or verify an activity you organise.");
    }

    private Map<String, Object> lock(Long id) {
        db.sql("SELECT id FROM outreach_activity WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return row(id);
    }

    private Map<String, Object> row(Long id) {
        return db.sql(SQL + "\nWHERE a.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Activity", id));
    }

    private void event(Long id, String e, String detail) {
        db.sql("INSERT INTO outreach_event (activity_id, event, detail, created_by) VALUES (?, ?, ?, ?)").params(id, e, detail, CurrentUser.username()).update();
    }

    private boolean isReader() {
        return CurrentUser.roles().stream().anyMatch(READERS::contains);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private Long myId() {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single();
    }

    private static Long num(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static final String SQL = """
            SELECT a.id, a.activity_no AS "activityNo", a.title, a.kind, a.partner, a.location, to_char(a.held_on, 'YYYY-MM-DD') AS "heldOn",
                   a.organiser_id AS "organiserId", u.full_name AS "organiserName", d.name AS department, a.status, a.report,
                   (SELECT count(*) FROM outreach_participant p WHERE p.activity_id = a.id) AS "participantCount",
                   (SELECT COALESCE(sum(hours), 0) FROM outreach_participant p WHERE p.activity_id = a.id) AS "totalHours"
            FROM outreach_activity a JOIN app_user u ON u.id = a.organiser_id LEFT JOIN department d ON d.id = a.department_id""";
}
