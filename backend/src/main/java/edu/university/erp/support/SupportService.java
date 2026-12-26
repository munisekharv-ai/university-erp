package edu.university.erp.support;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * M15 Student Support and Grievances.
 * Contract, grievances: a student raises a grievance; its category routes it to the handling office (academic to the
 * HOD of the student's department, examination to the COE, fees to finance, hostel to campus services, harassment and
 * other matters to the grievance cell). Harassment complaints are confidential: only the grievance cell can see them,
 * not admins or auditors. A fee grievance may cite an invoice, but only the student's own. A handler takes the case and
 * resolves it within 15 days; the student accepts (closed) or appeals once to the grievance cell, and a cell member who
 * did not handle the case gives the final decision. Every step is an append-only event.
 * Contract, counselling: counsellors publish slots; a student books a free future slot, at most one per day; session
 * notes are readable only by the counsellor who wrote them.
 */
@Service
public class SupportService {
    private static final int DAYS_TO_RESOLVE = 15;
    private final JdbcClient db;
    private final AuditService audit;

    public SupportService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    // ---- grievances

    @Transactional
    public Map<String, Object> raise(SupportRequests.NewGrievance req) {
        Long me = myId();
        Long dept = db.sql("SELECT p.department_id FROM student_profile s JOIN program p ON p.id = s.program_id WHERE s.student_id = ?")
                .param(me).query(Long.class).optional().orElseThrow(() -> new BusinessException("Only enrolled students can raise a grievance."));
        if (req.invoiceId() != null) {
            if (!"FEES".equals(req.category())) throw new BusinessException("Only a fee grievance can cite an invoice.");
            Long owner = db.sql("SELECT student_id FROM fee_invoice WHERE id = ?").param(req.invoiceId()).query(Long.class).optional()
                    .orElseThrow(() -> new NotFoundException("Invoice", req.invoiceId()));
            if (!owner.equals(me)) throw new BusinessException("Invoice " + req.invoiceId() + " is not yours.");
        }
        Long id = db.sql("SELECT nextval('grievance_id_seq')").query(Long.class).single();
        String no = "GRV-%06d".formatted(id);
        db.sql("""
                INSERT INTO grievance (id, grievance_no, student_id, department_id, category, handler_role, confidential, subject, details, invoice_id, due_on)
                SELECT ?, ?, ?, ?, r.category, r.handler_role, r.confidential, ?, ?, ?, CURRENT_DATE + ? FROM grievance_route r WHERE r.category = ?""")
                .params(id, no, me, dept, req.subject().trim(), req.details().trim(), req.invoiceId(), DAYS_TO_RESOLVE, req.category()).update();
        event(id, "SUBMITTED", req.category());
        audit.record("CREATE", "GRIEVANCE", id, no + " " + req.category());
        return grievance(id);
    }

    @Transactional
    public Map<String, Object> take(Long id) {
        Map<String, Object> g = lock(id);
        mustHandle(g);
        if (!"SUBMITTED".equals(g.get("status"))) throw new BusinessException(g.get("grievanceNo") + " is " + g.get("status") + ".");
        db.sql("UPDATE grievance SET status = 'IN_REVIEW', handled_by = ?, updated_at = now() WHERE id = ?").params(myId(), id).update();
        event(id, "IN_REVIEW", "taken by " + CurrentUser.username());
        audit.record("TAKE", "GRIEVANCE", id, (String) g.get("grievanceNo"));
        return grievance(id);
    }

    @Transactional
    public Map<String, Object> resolve(Long id, String text) {
        Map<String, Object> g = lock(id);
        mustHandle(g);
        if (!"IN_REVIEW".equals(g.get("status"))) throw new BusinessException(g.get("grievanceNo") + " is " + g.get("status") + "; take it before resolving.");
        if (!Objects.equals(myId(), num(g.get("handledBy")))) throw new AccessDeniedException("Only the person who took " + g.get("grievanceNo") + " can resolve it.");
        db.sql("UPDATE grievance SET status = 'RESOLVED', resolution = ?, updated_at = now() WHERE id = ?").params(text, id).update();
        event(id, "RESOLVED", text);
        audit.record("RESOLVE", "GRIEVANCE", id, (String) g.get("grievanceNo"));
        return grievance(id);
    }

    @Transactional
    public Map<String, Object> accept(Long id) {
        Map<String, Object> g = lockOwn(id);
        if (!"RESOLVED".equals(g.get("status"))) throw new BusinessException(g.get("grievanceNo") + " is " + g.get("status") + ", not resolved.");
        db.sql("UPDATE grievance SET status = 'CLOSED', updated_at = now() WHERE id = ?").param(id).update();
        event(id, "CLOSED", "resolution accepted by the student");
        audit.record("CLOSE", "GRIEVANCE", id, (String) g.get("grievanceNo"));
        return grievance(id);
    }

    @Transactional
    public Map<String, Object> appeal(Long id, String reason) {
        Map<String, Object> g = lockOwn(id);
        if (!"RESOLVED".equals(g.get("status"))) throw new BusinessException(g.get("grievanceNo") + " is " + g.get("status") + "; only a resolution can be appealed.");
        db.sql("UPDATE grievance SET status = 'ESCALATED', appeal_reason = ?, due_on = CURRENT_DATE + ?, updated_at = now() WHERE id = ?")
                .params(reason, DAYS_TO_RESOLVE, id).update();
        event(id, "ESCALATED", reason);
        audit.record("APPEAL", "GRIEVANCE", id, (String) g.get("grievanceNo"));
        return grievance(id);
    }

    @Transactional
    public Map<String, Object> decide(Long id, String decision) {
        Map<String, Object> g = lock(id);
        if (!"ESCALATED".equals(g.get("status"))) throw new BusinessException(g.get("grievanceNo") + " is " + g.get("status") + "; only an appeal can be decided.");
        if (Objects.equals(myId(), num(g.get("handledBy"))))
            throw new BusinessException("You handled " + g.get("grievanceNo") + "; another member of the grievance cell must decide the appeal.");
        db.sql("UPDATE grievance SET status = 'DECIDED', decided_by = ?, final_decision = ?, updated_at = now() WHERE id = ?").params(myId(), decision, id).update();
        event(id, "DECIDED", decision);
        audit.record("DECIDE", "GRIEVANCE", id, (String) g.get("grievanceNo"));
        return grievance(id);
    }

    @Transactional
    public Map<String, Object> withdraw(Long id, String reason) {
        Map<String, Object> g = lockOwn(id);
        String s = (String) g.get("status");
        if (!s.equals("SUBMITTED") && !s.equals("IN_REVIEW")) throw new BusinessException(g.get("grievanceNo") + " is " + s + " and cannot be withdrawn.");
        db.sql("UPDATE grievance SET status = 'WITHDRAWN', updated_at = now() WHERE id = ?").param(id).update();
        event(id, "WITHDRAWN", reason);
        audit.record("WITHDRAW", "GRIEVANCE", id, (String) g.get("grievanceNo"));
        return grievance(id);
    }

    public List<Map<String, Object>> mine() {
        return db.sql(GRIEVANCE_SQL + "\nWHERE g.student_id = ? ORDER BY g.id DESC").param(myId()).query().listOfRows();
    }

    /** What the caller may see as a handler, admin or auditor. Confidential cases appear only for the grievance cell. */
    public List<Map<String, Object>> queue(String status, boolean overdue) {
        Set<String> roles = CurrentUser.roles();
        String scope;
        if (roles.contains("GRIEVANCE")) scope = "TRUE";
        else {
            String handled = roles.stream().filter(r -> r.matches("[A-Z_]+") && !r.equals("HOD")).map(r -> "'" + r + "'").collect(Collectors.joining(","));
            List<String> parts = new ArrayList<>();
            if (roles.contains("ADMIN") || roles.contains("AUDITOR")) parts.add("TRUE");
            if (!handled.isEmpty()) parts.add("g.handler_role IN (" + handled + ")");
            Long dept = myDepartment();
            if (roles.contains("HOD") && dept != null) parts.add("(g.handler_role = 'HOD' AND g.department_id = " + dept + ")");
            scope = "NOT g.confidential AND (" + (parts.isEmpty() ? "FALSE" : String.join(" OR ", parts)) + ")";
        }
        return db.sql(GRIEVANCE_SQL + "\nWHERE " + scope + " AND (CAST(? AS VARCHAR) IS NULL OR g.status = ?)"
                        + " AND (NOT ? OR (g.status IN ('SUBMITTED','IN_REVIEW','ESCALATED') AND g.due_on < CURRENT_DATE)) ORDER BY g.due_on, g.id")
                .params(status, status, overdue).query().listOfRows();
    }

    public Map<String, Object> grievance(Long id) {
        Map<String, Object> g = new LinkedHashMap<>(row(id));
        Set<String> roles = CurrentUser.roles();
        boolean own = Objects.equals(myId(), num(g.get("studentId")));
        boolean oversight = !Boolean.TRUE.equals(g.get("confidential")) && (roles.contains("ADMIN") || roles.contains("AUDITOR"));
        if (!own && !oversight && !canHandle(g)) throw new AccessDeniedException("You cannot see this grievance.");
        g.put("history", db.sql("SELECT event, detail, created_by AS \"createdBy\", created_at AS \"createdAt\" FROM grievance_event WHERE grievance_id = ? ORDER BY id")
                .param(id).query().listOfRows());
        return g;
    }

    // ---- counselling

    @Transactional
    public Map<String, Object> addSlot(SupportRequests.Slot req) {
        if (!req.startsAt().isAfter(LocalDateTime.now())) throw new BusinessException("A slot must be in the future.");
        Long me = myId();
        db.sql("SELECT pg_advisory_xact_lock(?)").param(me).query().listOfRows();
        LocalDateTime end = req.startsAt().plusMinutes(req.minutes());
        if (db.sql("SELECT count(*) FROM counselling_slot WHERE counsellor_id = ? AND starts_at < ? AND ? < starts_at + make_interval(mins => minutes)")
                .params(me, end, req.startsAt()).query(Long.class).single() > 0)
            throw new BusinessException("This slot overlaps one of your other slots.");
        Long id = db.sql("INSERT INTO counselling_slot (counsellor_id, starts_at, minutes, mode) VALUES (?, ?, ?, ?) RETURNING id")
                .params(me, req.startsAt(), req.minutes(), req.mode()).query(Long.class).single();
        audit.record("CREATE", "COUNSELLING_SLOT", id, req.startsAt() + " " + req.minutes() + " min " + req.mode());
        return db.sql(SLOT_SQL + "\nWHERE s.id = ?").param(id).query().singleRow();
    }

    public List<Map<String, Object>> openSlots() {
        return db.sql(SLOT_SQL + """

                WHERE s.starts_at > now()::timestamp
                  AND NOT EXISTS (SELECT 1 FROM counselling_appointment a WHERE a.slot_id = s.id AND a.status <> 'CANCELLED')
                ORDER BY s.starts_at""").query().listOfRows();
    }

    @Transactional
    public Map<String, Object> book(SupportRequests.Book req) {
        Long me = myId();
        if (db.sql("SELECT count(*) FROM student_profile WHERE student_id = ?").param(me).query(Long.class).single() == 0)
            throw new BusinessException("Only enrolled students can book counselling.");
        var s = db.sql("SELECT id, starts_at FROM counselling_slot WHERE id = ? FOR UPDATE").param(req.slotId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Slot", req.slotId()));
        LocalDateTime start = ((java.sql.Timestamp) s.get("starts_at")).toLocalDateTime();
        if (!start.isAfter(LocalDateTime.now())) throw new BusinessException("This slot has already started.");
        if (db.sql("SELECT count(*) FROM counselling_appointment WHERE slot_id = ? AND status <> 'CANCELLED'").param(req.slotId()).query(Long.class).single() > 0)
            throw new BusinessException("This slot is already booked.");
        if (db.sql("""
                SELECT count(*) FROM counselling_appointment a JOIN counselling_slot s ON s.id = a.slot_id
                WHERE a.student_id = ? AND a.status = 'BOOKED' AND s.starts_at::date = ?::date""").params(me, start).query(Long.class).single() > 0)
            throw new BusinessException("You already have a counselling appointment that day.");
        Long id = db.sql("INSERT INTO counselling_appointment (slot_id, student_id, concern) VALUES (?, ?, ?) RETURNING id")
                .params(req.slotId(), me, req.concern()).query(Long.class).single();
        audit.record("BOOK", "COUNSELLING_APPOINTMENT", id, "slot " + req.slotId());
        return appointment(id);
    }

    /** A student's own appointments, or a counsellor's appointments on their slots. Never includes notes. */
    public List<Map<String, Object>> myAppointments() {
        Long me = myId();
        return db.sql(APPOINTMENT_SQL + "\nWHERE a.student_id = ? OR s.counsellor_id = ? ORDER BY s.starts_at").params(me, me).query().listOfRows();
    }

    @Transactional
    public Map<String, Object> cancelAppointment(Long id) {
        Map<String, Object> a = lockAppointment(id);
        Long me = myId();
        if (!Objects.equals(me, num(a.get("studentId"))) && !Objects.equals(me, num(a.get("counsellorId"))))
            throw new AccessDeniedException("You can cancel only your own appointments.");
        if (!"BOOKED".equals(a.get("status"))) throw new BusinessException("This appointment is " + a.get("status") + ".");
        db.sql("UPDATE counselling_appointment SET status = 'CANCELLED' WHERE id = ?").param(id).update();
        audit.record("CANCEL", "COUNSELLING_APPOINTMENT", id, "");
        return appointment(id);
    }

    @Transactional
    public Map<String, Object> complete(Long id, SupportRequests.Complete req) {
        Map<String, Object> a = lockAppointment(id);
        Long me = myId();
        if (!Objects.equals(me, num(a.get("counsellorId")))) throw new AccessDeniedException("Only the counsellor for this appointment can close it.");
        if (!"BOOKED".equals(a.get("status"))) throw new BusinessException("This appointment is " + a.get("status") + ".");
        db.sql("UPDATE counselling_appointment SET status = ? WHERE id = ?").params(req.outcome(), id).update();
        if (req.note() != null && !req.note().isBlank())
            db.sql("INSERT INTO counselling_note (appointment_id, counsellor_id, note) VALUES (?, ?, ?)").params(id, me, req.note().trim()).update();
        audit.record(req.outcome(), "COUNSELLING_APPOINTMENT", id, "note kept privately: " + (req.note() != null && !req.note().isBlank()));
        return appointment(id);
    }

    public Map<String, Object> note(Long appointmentId) {
        var n = db.sql("SELECT appointment_id AS \"appointmentId\", counsellor_id AS \"counsellorId\", note, created_at AS \"createdAt\" FROM counselling_note WHERE appointment_id = ?")
                .param(appointmentId).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Note", appointmentId));
        if (!Objects.equals(myId(), num(n.get("counsellorId")))) throw new AccessDeniedException("Session notes are private to the counsellor who wrote them.");
        return n;
    }

    // ---- helpers

    private boolean canHandle(Map<String, Object> g) {
        Set<String> roles = CurrentUser.roles();
        if (roles.contains("GRIEVANCE")) return true;
        if (Boolean.TRUE.equals(g.get("confidential"))) return false;
        String role = (String) g.get("handlerRole");
        if (!roles.contains(role)) return false;
        return !role.equals("HOD") || Objects.equals(myDepartment(), num(g.get("departmentId")));
    }

    private void mustHandle(Map<String, Object> g) {
        if (!canHandle(g)) throw new AccessDeniedException(g.get("grievanceNo") + " is handled by " + g.get("handlerRole") + ".");
    }

    private Map<String, Object> lock(Long id) {
        db.sql("SELECT id FROM grievance WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return row(id);
    }

    private Map<String, Object> lockOwn(Long id) {
        Map<String, Object> g = lock(id);
        if (!Objects.equals(myId(), num(g.get("studentId")))) throw new AccessDeniedException("This is not your grievance.");
        return g;
    }

    private Map<String, Object> row(Long id) {
        return db.sql(GRIEVANCE_SQL + "\nWHERE g.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Grievance", id));
    }

    private Map<String, Object> lockAppointment(Long id) {
        db.sql("SELECT id FROM counselling_appointment WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return appointment(id);
    }

    private Map<String, Object> appointment(Long id) {
        return db.sql(APPOINTMENT_SQL + "\nWHERE a.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Appointment", id));
    }

    private void event(Long id, String event, String detail) {
        db.sql("INSERT INTO grievance_event (grievance_id, event, detail, created_by) VALUES (?, ?, ?, ?)").params(id, event, detail, CurrentUser.username()).update();
    }

    private Long myId() {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single();
    }

    private Long myDepartment() {
        return db.sql("SELECT department_id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).optional().orElse(null);
    }

    private static Long num(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static final String GRIEVANCE_SQL = """
            SELECT g.id, g.grievance_no AS "grievanceNo", g.student_id AS "studentId", sp.roll_no AS "rollNo", g.department_id AS "departmentId",
                   g.category, g.handler_role AS "handlerRole", g.confidential, g.subject, g.details, g.invoice_id AS "invoiceId", i.invoice_no AS "invoiceNo",
                   g.status, g.handled_by AS "handledBy", hu.full_name AS "handledByName", g.resolution, g.appeal_reason AS "appealReason",
                   g.decided_by AS "decidedBy", g.final_decision AS "finalDecision", to_char(g.due_on, 'YYYY-MM-DD') AS "dueOn",
                   (g.due_on - g.created_at::date) AS "daysAllowed", g.created_at AS "createdAt"
            FROM grievance g JOIN student_profile sp ON sp.student_id = g.student_id LEFT JOIN fee_invoice i ON i.id = g.invoice_id
            LEFT JOIN app_user hu ON hu.id = g.handled_by""";

    private static final String SLOT_SQL = """
            SELECT s.id, s.counsellor_id AS "counsellorId", u.full_name AS "counsellorName", to_char(s.starts_at, 'YYYY-MM-DD"T"HH24:MI') AS "startsAt",
                   s.minutes, s.mode
            FROM counselling_slot s JOIN app_user u ON u.id = s.counsellor_id""";

    private static final String APPOINTMENT_SQL = """
            SELECT a.id, a.slot_id AS "slotId", s.counsellor_id AS "counsellorId", cu.full_name AS "counsellorName", a.student_id AS "studentId",
                   to_char(s.starts_at, 'YYYY-MM-DD"T"HH24:MI') AS "startsAt", s.minutes, s.mode, a.concern, a.status,
                   EXISTS (SELECT 1 FROM counselling_note n WHERE n.appointment_id = a.id) AS "hasNote"
            FROM counselling_appointment a JOIN counselling_slot s ON s.id = a.slot_id JOIN app_user cu ON cu.id = s.counsellor_id""";
}
