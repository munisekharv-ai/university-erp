package edu.university.erp.alumni;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * M19 Alumni and Convocation.
 * Contract: the registrar opens a convocation with a minimum number of credits and nominates a program's ACTIVE
 * students (a student already conferred, or waiting in another open convocation, is skipped). The clearance check
 * holds a graduand, with every reason, when credits earned (CURRENT results with grade point above 0) are below the
 * minimum, when any CURRENT result is a fail, when a fee invoice has a balance, or when a library loan is open or a
 * fine is unpaid; otherwise the graduand is CLEARED. Conferring re-runs the check, then gives each cleared graduand a
 * certificate number, CGPA and class, marks the student GRADUATED, adds the ALUMNI role and opens an alumni profile.
 * Held graduands stay held and can be nominated to a later convocation. Certificates can be verified without signing
 * in; the answer says only whether the degree is valid and whose it is.
 */
@Service
public class AlumniService {
    private static final Set<String> OFFICE = Set.of("ADMIN", "ALUMNI_OFFICE");
    private final JdbcClient db;
    private final AuditService audit;

    public AlumniService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    // ---- convocation

    @Transactional
    public Map<String, Object> createConvocation(AlumniRequests.Convocation req) {
        if (req.ceremonyOn().isBefore(LocalDate.now())) throw new BusinessException("The ceremony date has already passed.");
        Long id = db.sql("SELECT nextval('convocation_id_seq')").query(Long.class).single();
        String no = "CV-%05d".formatted(id);
        db.sql("INSERT INTO convocation (id, conv_no, title, ceremony_on, min_credits, created_by) VALUES (?, ?, ?, ?, ?, ?)")
                .params(id, no, req.title().trim(), req.ceremonyOn(), req.minCredits(), CurrentUser.username()).update();
        audit.record("CREATE", "CONVOCATION", id, no + " " + req.title());
        return convocation(id);
    }

    public List<Map<String, Object>> convocations() {
        return db.sql(CONV_SQL + "\nORDER BY c.id DESC").query().listOfRows();
    }

    public Map<String, Object> convocation(Long id) {
        Map<String, Object> c = new LinkedHashMap<>(convRow(id));
        c.put("graduands", db.sql(GRADUAND_SQL + "\nWHERE g.convocation_id = ? ORDER BY sp.roll_no").param(id).query().listOfRows());
        return c;
    }

    @Transactional
    public Map<String, Object> nominate(Long id, Long programId) {
        Map<String, Object> c = lockConv(id);
        open(c);
        if (db.sql("SELECT count(*) FROM program WHERE id = ?").param(programId).query(Long.class).single() == 0) throw new NotFoundException("Program", programId);
        int added = db.sql("""
                INSERT INTO graduand (convocation_id, student_id)
                SELECT ?, sp.student_id FROM student_profile sp
                WHERE sp.program_id = ? AND sp.status = 'ACTIVE'
                  AND NOT EXISTS (SELECT 1 FROM graduand g WHERE g.student_id = sp.student_id AND g.status = 'CONFERRED')
                  AND NOT EXISTS (SELECT 1 FROM graduand g JOIN convocation o ON o.id = g.convocation_id
                                  WHERE g.student_id = sp.student_id AND o.status = 'OPEN')""").params(id, programId).update();
        audit.record("NOMINATE", "CONVOCATION", id, added + " graduands from program " + programId);
        Map<String, Object> out = convocation(id);
        out.put("nominated", added);
        return out;
    }

    @Transactional
    public Map<String, Object> check(Long id) {
        Map<String, Object> c = lockConv(id);
        open(c);
        runCheck(id, (BigDecimal) c.get("minCredits"));
        return convocation(id);
    }

    @Transactional
    public Map<String, Object> confer(Long id) {
        Map<String, Object> c = lockConv(id);
        open(c);
        runCheck(id, (BigDecimal) c.get("minCredits"));
        List<Map<String, Object>> cleared = db.sql("SELECT id, student_id, cgpa FROM graduand WHERE convocation_id = ? AND status = 'CLEARED' ORDER BY id").param(id).query().listOfRows();
        if (cleared.isEmpty()) throw new BusinessException("No graduand is cleared, so there is nothing to confer.");
        int year = db.sql("SELECT CAST(extract(year FROM ceremony_on) AS INT) FROM convocation WHERE id = ?").param(id).query(Integer.class).single();
        Long alumniRole = db.sql("SELECT id FROM app_role WHERE code = 'ALUMNI'").query(Long.class).single();
        for (Map<String, Object> g : cleared) {
            Long gid = num(g.get("id")), sid = num(g.get("student_id"));
            String cert = "DEG-%d-%06d".formatted(year, gid);
            db.sql("UPDATE graduand SET status = 'CONFERRED', certificate_no = ?, degree_class = ? WHERE id = ?").params(cert, degreeClass((BigDecimal) g.get("cgpa")), gid).update();
            db.sql("UPDATE student_profile SET status = 'GRADUATED' WHERE student_id = ?").param(sid).update();
            db.sql("INSERT INTO app_user_role (user_id, role_id) VALUES (?, ?) ON CONFLICT DO NOTHING").params(sid, alumniRole).update();
            db.sql("INSERT INTO alumni_profile (student_id, graduand_id, graduated_year, email) SELECT ?, ?, ?, email FROM app_user WHERE id = ?").params(sid, gid, year, sid).update();
        }
        db.sql("UPDATE convocation SET status = 'CONFERRED', conferred_at = now() WHERE id = ?").param(id).update();
        audit.record("CONFER", "CONVOCATION", id, cleared.size() + " degrees conferred");
        return convocation(id);
    }

    public List<Map<String, Object>> mine() {
        return db.sql(GRADUAND_SQL + "\nWHERE g.student_id = (SELECT id FROM app_user WHERE username = ?) ORDER BY g.id DESC").param(CurrentUser.username()).query().listOfRows();
    }

    public Map<String, Object> verify(String certificateNo) {
        return db.sql("""
                SELECT g.certificate_no AS "certificateNo", 'VALID' AS status, u.full_name AS "fullName", p.name AS program,
                       a.graduated_year AS "graduatedYear", g.degree_class AS "degreeClass"
                FROM graduand g JOIN app_user u ON u.id = g.student_id JOIN student_profile sp ON sp.student_id = g.student_id
                JOIN program p ON p.id = sp.program_id JOIN alumni_profile a ON a.graduand_id = g.id
                WHERE g.status = 'CONFERRED' AND g.certificate_no = ?""").param(certificateNo.trim().toUpperCase()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Certificate", certificateNo));
    }

    private void runCheck(Long id, BigDecimal minCredits) {
        List<Map<String, Object>> rows = db.sql("""
                SELECT g.id, g.student_id,
                       (SELECT COALESCE(sum(r.credits) FILTER (WHERE r.grade_point > 0), 0) FROM student_result r WHERE r.student_id = g.student_id AND r.status = 'CURRENT') AS credits,
                       (SELECT round(sum(r.grade_point * r.credits) / NULLIF(sum(r.credits), 0), 2) FROM student_result r WHERE r.student_id = g.student_id AND r.status = 'CURRENT') AS cgpa,
                       (SELECT count(*) FROM student_result r WHERE r.student_id = g.student_id AND r.status = 'CURRENT' AND r.grade_point = 0) AS backlogs,
                       (SELECT COALESCE(sum(f.total - COALESCE((SELECT sum(amount) FROM fee_concession c WHERE c.invoice_id = f.id), 0)
                                                    - COALESCE((SELECT sum(amount) FROM fee_payment p WHERE p.invoice_id = f.id), 0)), 0)
                        FROM fee_invoice f WHERE f.student_id = g.student_id) AS "feeDue",
                       (SELECT count(*) FROM library_loan l WHERE l.user_id = g.student_id AND l.returned_on IS NULL AND NOT l.lost) AS "openLoans",
                       (SELECT COALESCE(sum(fi.amount), 0) FROM library_fine fi WHERE fi.user_id = g.student_id
                          AND NOT EXISTS (SELECT 1 FROM library_fine_payment fp WHERE fp.fine_id = fi.id)) AS "finesDue",
                       (SELECT status FROM student_profile sp WHERE sp.student_id = g.student_id) AS "studentStatus"
                FROM graduand g WHERE g.convocation_id = ? AND g.status IN ('NOMINATED','CLEARED','HELD')""").param(id).query().listOfRows();
        for (Map<String, Object> r : rows) {
            List<String> why = new ArrayList<>();
            BigDecimal credits = (BigDecimal) r.get("credits");
            if (!"ACTIVE".equals(r.get("studentStatus"))) why.add("student record is " + r.get("studentStatus"));
            if (credits.compareTo(minCredits) < 0) why.add("credits " + credits.stripTrailingZeros().toPlainString() + " of " + minCredits.stripTrailingZeros().toPlainString() + " earned");
            if (((Number) r.get("backlogs")).intValue() > 0) why.add(r.get("backlogs") + " backlog(s)");
            if (((BigDecimal) r.get("feeDue")).signum() > 0) why.add("fee balance " + r.get("feeDue"));
            if (((Number) r.get("openLoans")).intValue() > 0) why.add(r.get("openLoans") + " library book(s) not returned");
            if (((BigDecimal) r.get("finesDue")).signum() > 0) why.add("library fines " + r.get("finesDue") + " unpaid");
            db.sql("UPDATE graduand SET status = ?, hold_reasons = ?, credits = ?, cgpa = ?, checked_at = now() WHERE id = ?")
                    .params(why.isEmpty() ? "CLEARED" : "HELD", why.isEmpty() ? null : String.join("; ", why), credits, r.get("cgpa"), r.get("id")).update();
        }
    }

    static String degreeClass(BigDecimal cgpa) {
        double g = cgpa == null ? 0 : cgpa.doubleValue();
        if (g >= 8.0) return "FIRST_WITH_DISTINCTION";
        if (g >= 6.5) return "FIRST";
        if (g >= 5.0) return "SECOND";
        return "PASS";
    }

    // ---- alumni

    public Map<String, Object> myProfile() {
        return db.sql(ALUMNI_SQL + "\nWHERE a.student_id = ?").param(myId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new BusinessException("There is no alumni profile for this account."));
    }

    @Transactional
    public Map<String, Object> updateProfile(AlumniRequests.Profile req) {
        myProfile();
        db.sql("UPDATE alumni_profile SET email = ?, employer = ?, designation = ?, city = ?, listed = ?, updated_at = now() WHERE student_id = ?")
                .params(req.email(), req.employer(), req.designation(), req.city(), req.listed(), myId()).update();
        return myProfile();
    }

    /** The alumni office sees everyone; alumni see only those who chose to be listed, without contact details. */
    public List<Map<String, Object>> directory(String q) {
        boolean office = CurrentUser.roles().stream().anyMatch(OFFICE::contains);
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase() + "%";
        String filter = "\nWHERE (CAST(? AS VARCHAR) IS NULL OR lower(u.full_name) LIKE ? OR lower(COALESCE(a.employer, '')) LIKE ? OR lower(COALESCE(a.city, '')) LIKE ?)";
        List<Map<String, Object>> rows = db.sql(ALUMNI_SQL + filter + (office ? "" : " AND a.listed") + " ORDER BY a.graduated_year DESC, u.full_name")
                .params(like, like, like, like).query().listOfRows();
        if (office) return rows;
        return rows.stream().map(r -> { Map<String, Object> m = new LinkedHashMap<>(r); m.remove("email"); m.remove("certificateNo"); return m; }).toList();
    }

    @Transactional
    public Map<String, Object> addEvent(AlumniRequests.Event req) {
        if (req.heldOn().isBefore(LocalDate.now())) throw new BusinessException("The event date has already passed.");
        Long id = db.sql("INSERT INTO alumni_event (title, held_on, venue, capacity, created_by) VALUES (?, ?, ?, ?, ?) RETURNING id")
                .params(req.title().trim(), req.heldOn(), req.venue().trim(), req.capacity(), CurrentUser.username()).query(Long.class).single();
        audit.record("CREATE", "ALUMNI_EVENT", id, req.title());
        return event(id);
    }

    @Transactional
    public Map<String, Object> cancelEvent(Long id) {
        Map<String, Object> e = lockEvent(id);
        if (!"OPEN".equals(e.get("status"))) throw new BusinessException("The event is already cancelled.");
        db.sql("UPDATE alumni_event SET status = 'CANCELLED' WHERE id = ?").param(id).update();
        return event(id);
    }

    @Transactional
    public Map<String, Object> rsvp(Long id) {
        Map<String, Object> e = lockEvent(id);
        myProfile();
        Long me = myId();
        if (!"OPEN".equals(e.get("status"))) throw new BusinessException("The event is cancelled.");
        if (LocalDate.parse((String) e.get("heldOn")).isBefore(LocalDate.now())) throw new BusinessException("The event has already taken place.");
        if (db.sql("SELECT count(*) FROM alumni_rsvp WHERE event_id = ? AND student_id = ?").params(id, me).query(Long.class).single() > 0)
            throw new BusinessException("You are already signed up.");
        if (((Number) e.get("going")).intValue() >= ((Number) e.get("capacity")).intValue()) throw new BusinessException("The event is full.");
        db.sql("INSERT INTO alumni_rsvp (event_id, student_id) VALUES (?, ?)").params(id, me).update();
        return event(id);
    }

    public List<Map<String, Object>> events() {
        return db.sql(EVENT_SQL + "\nORDER BY e.held_on DESC, e.id DESC").query().listOfRows();
    }

    public Map<String, Object> report() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("byYear", db.sql("""
                SELECT graduated_year AS year, count(*) AS alumni, count(*) FILTER (WHERE employer IS NOT NULL AND employer <> '') AS employed,
                       count(*) FILTER (WHERE listed) AS listed
                FROM alumni_profile GROUP BY graduated_year ORDER BY graduated_year DESC""").query().listOfRows());
        out.put("degrees", db.sql("""
                SELECT degree_class AS "degreeClass", count(*) AS count FROM graduand WHERE status = 'CONFERRED' GROUP BY degree_class ORDER BY degree_class""").query().listOfRows());
        out.put("events", db.sql(EVENT_SQL + "\nORDER BY e.held_on DESC").query().listOfRows());
        return out;
    }

    // ---- helpers

    private void open(Map<String, Object> c) {
        if (!"OPEN".equals(c.get("status"))) throw new BusinessException(c.get("convNo") + " has already been conferred.");
    }

    private Map<String, Object> lockConv(Long id) {
        db.sql("SELECT id FROM convocation WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return convRow(id);
    }

    private Map<String, Object> convRow(Long id) {
        return db.sql(CONV_SQL + "\nWHERE c.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Convocation", id));
    }

    private Map<String, Object> lockEvent(Long id) {
        db.sql("SELECT id FROM alumni_event WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return event(id);
    }

    private Map<String, Object> event(Long id) {
        return db.sql(EVENT_SQL + "\nWHERE e.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Event", id));
    }

    private Long myId() {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single();
    }

    private static Long num(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static final String CONV_SQL = """
            SELECT c.id, c.conv_no AS "convNo", c.title, to_char(c.ceremony_on, 'YYYY-MM-DD') AS "ceremonyOn", c.min_credits AS "minCredits", c.status,
                   (SELECT count(*) FROM graduand g WHERE g.convocation_id = c.id) AS "graduandCount",
                   (SELECT count(*) FROM graduand g WHERE g.convocation_id = c.id AND g.status IN ('CLEARED','CONFERRED')) AS "clearedCount",
                   (SELECT count(*) FROM graduand g WHERE g.convocation_id = c.id AND g.status = 'HELD') AS "heldCount"
            FROM convocation c""";

    private static final String GRADUAND_SQL = """
            SELECT g.id, g.convocation_id AS "convocationId", c.conv_no AS "convNo", g.student_id AS "studentId", sp.roll_no AS "rollNo", u.full_name AS "fullName",
                   p.name AS program, g.status, g.hold_reasons AS "holdReasons", g.credits, g.cgpa, g.degree_class AS "degreeClass", g.certificate_no AS "certificateNo"
            FROM graduand g JOIN convocation c ON c.id = g.convocation_id JOIN student_profile sp ON sp.student_id = g.student_id
            JOIN app_user u ON u.id = g.student_id JOIN program p ON p.id = sp.program_id""";

    private static final String ALUMNI_SQL = """
            SELECT a.student_id AS "studentId", u.full_name AS "fullName", p.name AS program, a.graduated_year AS "graduatedYear", g.degree_class AS "degreeClass",
                   g.certificate_no AS "certificateNo", a.email, a.employer, a.designation, a.city, a.listed
            FROM alumni_profile a JOIN app_user u ON u.id = a.student_id JOIN graduand g ON g.id = a.graduand_id
            JOIN student_profile sp ON sp.student_id = a.student_id JOIN program p ON p.id = sp.program_id""";

    private static final String EVENT_SQL = """
            SELECT e.id, e.title, to_char(e.held_on, 'YYYY-MM-DD') AS "heldOn", e.venue, e.capacity, e.status,
                   (SELECT count(*) FROM alumni_rsvp r WHERE r.event_id = e.id) AS going
            FROM alumni_event e""";
}
