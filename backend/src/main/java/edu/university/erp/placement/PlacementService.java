package edu.university.erp.placement;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * M16 Training, Internships and Placements.
 * Contract: the placement office registers companies and opens drives (placement or internship) for chosen programs,
 * with an apply-by date, a minimum semester and optionally a minimum CGPA and a maximum number of backlogs. CGPA and
 * backlogs come from the student's CURRENT published results in M09 (credit-weighted grade points; a backlog is a
 * course with grade point 0). A student without published results does not meet a CGPA rule. A student applies once
 * per drive; the office clears them round by round, and an offer can be made only after the last round. The student
 * accepts or declines. One-offer policy: after accepting a placement offer, a student may apply only to dream drives.
 * Internships are recorded by the student with a faculty mentor, who signs off completion with a grade.
 */
@Service
public class PlacementService {
    private static final Set<String> DESK = Set.of("ADMIN", "PLACEMENT");
    private static final Set<String> READERS = Set.of("ADMIN", "PLACEMENT", "DEAN", "HOD", "IQAC", "AUDITOR");
    private final JdbcClient db;
    private final AuditService audit;

    public PlacementService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    // ---- companies and drives

    @Transactional
    public Map<String, Object> addCompany(PlacementRequests.Company req) {
        if (db.sql("SELECT count(*) FROM company WHERE lower(name) = lower(?)").param(req.name().trim()).query(Long.class).single() > 0)
            throw new BusinessException(req.name() + " is already registered.");
        Long id = db.sql("INSERT INTO company (name, sector, website) VALUES (?, ?, ?) RETURNING id").params(req.name().trim(), req.sector(), req.website()).query(Long.class).single();
        audit.record("CREATE", "COMPANY", id, req.name());
        return db.sql("SELECT id, name, sector, website FROM company WHERE id = ?").param(id).query().singleRow();
    }

    public List<Map<String, Object>> companies() {
        return db.sql("SELECT id, name, sector, website FROM company ORDER BY name").query().listOfRows();
    }

    @Transactional
    public Map<String, Object> addDrive(PlacementRequests.Drive req) {
        if (db.sql("SELECT count(*) FROM company WHERE id = ?").param(req.companyId()).query(Long.class).single() == 0)
            throw new NotFoundException("Company", req.companyId());
        if (req.applyBy().isBefore(LocalDate.now())) throw new BusinessException("The apply-by date has already passed.");
        for (Long p : new LinkedHashSet<>(req.programIds()))
            if (db.sql("SELECT count(*) FROM program WHERE id = ?").param(p).query(Long.class).single() == 0) throw new NotFoundException("Program", p);
        Long id = db.sql("SELECT nextval('placement_drive_id_seq')").query(Long.class).single();
        String no = "DRV-%05d".formatted(id);
        db.sql("""
                INSERT INTO placement_drive (id, drive_no, company_id, kind, role_title, package, location, min_semester, min_cgpa, max_backlogs, apply_by, dream, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, no, req.companyId(), req.kind(), req.roleTitle().trim(), req.packageAmount(), req.location(), req.minSemester(), req.minCgpa(),
                        req.maxBacklogs(), req.applyBy(), req.dream(), CurrentUser.username()).update();
        for (Long p : new LinkedHashSet<>(req.programIds()))
            db.sql("INSERT INTO drive_program (drive_id, program_id) VALUES (?, ?)").params(id, p).update();
        int seq = 0;
        for (String r : req.rounds()) db.sql("INSERT INTO drive_round (drive_id, seq, name) VALUES (?, ?, ?)").params(id, ++seq, r.trim()).update();
        audit.record("CREATE", "PLACEMENT_DRIVE", id, no + " " + req.kind() + " " + req.roleTitle());
        return drive(id);
    }

    @Transactional
    public Map<String, Object> setDriveStatus(Long id, String status) {
        Map<String, Object> d = driveRow(id);
        String now = (String) d.get("status");
        boolean ok = status.equals("CLOSED") ? now.equals("OPEN") : !now.equals("COMPLETED");
        if (!ok) throw new BusinessException(d.get("driveNo") + " is " + now + ".");
        if (status.equals("COMPLETED")) {
            long pending = db.sql("SELECT count(*) FROM placement_application WHERE drive_id = ? AND status IN ('APPLIED','IN_PROCESS','OFFERED')").param(id).query(Long.class).single();
            if (pending > 0) throw new BusinessException(pending + " application(s) are still open; finish or reject them first.");
        }
        db.sql("UPDATE placement_drive SET status = ? WHERE id = ?").params(status, id).update();
        audit.record(status, "PLACEMENT_DRIVE", id, (String) d.get("driveNo"));
        return drive(id);
    }

    public List<Map<String, Object>> drives(String status) {
        return db.sql(DRIVE_SQL + "\nWHERE CAST(? AS VARCHAR) IS NULL OR d.status = ? ORDER BY d.apply_by DESC, d.id DESC").params(status, status).query().listOfRows();
    }

    /** A drive with its programs and rounds; for a student, also whether they are eligible and why not. */
    public Map<String, Object> drive(Long id) {
        Map<String, Object> d = new LinkedHashMap<>(driveRow(id));
        d.put("programs", db.sql("SELECT p.id, p.code, p.name FROM drive_program dp JOIN program p ON p.id = dp.program_id WHERE dp.drive_id = ? ORDER BY p.code").param(id).query().listOfRows());
        d.put("rounds", db.sql("SELECT seq, name FROM drive_round WHERE drive_id = ? ORDER BY seq").param(id).query().listOfRows());
        if (CurrentUser.roles().contains("STUDENT")) {
            Long me = myId();
            if (db.sql("SELECT count(*) FROM student_profile WHERE student_id = ?").param(me).query(Long.class).single() > 0)
                d.put("ineligibleBecause", reasons(d, standing(me)));
        }
        return d;
    }

    // ---- students

    public Map<String, Object> myStanding() {
        return standing(myId());
    }

    @Transactional
    public Map<String, Object> apply(Long driveId) {
        Long me = myId();
        db.sql("SELECT pg_advisory_xact_lock(?)").param(me).query().listOfRows();
        Map<String, Object> d = drive(driveId);
        Map<String, Object> s = standing(me);
        List<String> why = reasons(d, s);
        if (!why.isEmpty()) throw new BusinessException("You are not eligible for " + d.get("driveNo") + ": " + String.join("; ", why) + ".");
        if (db.sql("SELECT count(*) FROM placement_application WHERE drive_id = ? AND student_id = ?").params(driveId, me).query(Long.class).single() > 0)
            throw new BusinessException("You have already applied to " + d.get("driveNo") + ".");
        Long id = db.sql("INSERT INTO placement_application (drive_id, student_id, cgpa_at_apply) VALUES (?, ?, ?) RETURNING id")
                .params(driveId, me, s.get("cgpa")).query(Long.class).single();
        event(id, "APPLIED", (String) d.get("driveNo"));
        audit.record("APPLY", "PLACEMENT_APPLICATION", id, (String) d.get("driveNo"));
        return application(id);
    }

    public List<Map<String, Object>> mine() {
        return db.sql(APP_SQL + "\nWHERE a.student_id = ? ORDER BY a.id DESC").param(myId()).query().listOfRows();
    }

    @Transactional
    public Map<String, Object> respond(Long id, boolean accept) {
        Map<String, Object> a = lockOwn(id);
        if (!"OFFERED".equals(a.get("status"))) throw new BusinessException("There is no open offer on this application.");
        if (accept && "PLACEMENT".equals(a.get("kind")) && !Boolean.TRUE.equals(a.get("dream")) && hasAcceptedPlacement(num(a.get("studentId"))))
            throw new BusinessException("You have already accepted a placement offer.");
        String status = accept ? "ACCEPTED" : "DECLINED";
        db.sql("UPDATE placement_application SET status = ?, updated_at = now() WHERE id = ?").params(status, id).update();
        event(id, status, null);
        audit.record(status, "PLACEMENT_APPLICATION", id, (String) a.get("driveNo"));
        return application(id);
    }

    @Transactional
    public Map<String, Object> withdraw(Long id) {
        Map<String, Object> a = lockOwn(id);
        String s = (String) a.get("status");
        if (!s.equals("APPLIED") && !s.equals("IN_PROCESS")) throw new BusinessException("This application is " + s + " and cannot be withdrawn.");
        db.sql("UPDATE placement_application SET status = 'WITHDRAWN', updated_at = now() WHERE id = ?").param(id).update();
        event(id, "WITHDRAWN", null);
        return application(id);
    }

    // ---- placement office

    public List<Map<String, Object>> applications(Long driveId) {
        driveRow(driveId);
        return db.sql(APP_SQL + "\nWHERE a.drive_id = ? ORDER BY a.rounds_cleared DESC, a.id").param(driveId).query().listOfRows();
    }

    @Transactional
    public Map<String, Object> advance(Long id) {
        Map<String, Object> a = lock(id);
        String s = (String) a.get("status");
        if (!s.equals("APPLIED") && !s.equals("IN_PROCESS")) throw new BusinessException("This application is " + s + ".");
        int cleared = ((Number) a.get("roundsCleared")).intValue(), total = ((Number) a.get("totalRounds")).intValue();
        if (cleared >= total) throw new BusinessException("All " + total + " rounds are cleared; make an offer or reject.");
        String round = db.sql("SELECT name FROM drive_round WHERE drive_id = ? AND seq = ?").params(a.get("driveId"), cleared + 1).query(String.class).single();
        db.sql("UPDATE placement_application SET status = 'IN_PROCESS', rounds_cleared = rounds_cleared + 1, updated_at = now() WHERE id = ?").param(id).update();
        event(id, "CLEARED", "Round " + (cleared + 1) + ": " + round);
        return application(id);
    }

    @Transactional
    public Map<String, Object> reject(Long id, String note) {
        Map<String, Object> a = lock(id);
        String s = (String) a.get("status");
        if (!s.equals("APPLIED") && !s.equals("IN_PROCESS")) throw new BusinessException("This application is " + s + ".");
        db.sql("UPDATE placement_application SET status = 'REJECTED', updated_at = now() WHERE id = ?").param(id).update();
        event(id, "REJECTED", note);
        return application(id);
    }

    @Transactional
    public Map<String, Object> offer(Long id) {
        Map<String, Object> a = lock(id);
        if (!"IN_PROCESS".equals(a.get("status")) || ((Number) a.get("roundsCleared")).intValue() < ((Number) a.get("totalRounds")).intValue())
            throw new BusinessException("An offer can be made only after the student clears all " + a.get("totalRounds") + " rounds.");
        db.sql("UPDATE placement_application SET status = 'OFFERED', updated_at = now() WHERE id = ?").param(id).update();
        event(id, "OFFERED", a.get("companyName") + ", " + a.get("roleTitle") + ", " + a.get("package"));
        audit.record("OFFER", "PLACEMENT_APPLICATION", id, (String) a.get("driveNo"));
        return application(id);
    }

    // ---- internships

    @Transactional
    public Map<String, Object> addInternship(PlacementRequests.Internship req) {
        Long me = myId();
        if (db.sql("SELECT count(*) FROM student_profile WHERE student_id = ?").param(me).query(Long.class).single() == 0)
            throw new BusinessException("Only enrolled students can record internships.");
        if (!req.endsOn().isAfter(req.startsOn())) throw new BusinessException("The internship must end after it starts.");
        var m = db.sql("SELECT user_type, active FROM app_user WHERE id = ?").param(req.mentorId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Mentor", req.mentorId()));
        if (!"FACULTY".equals(m.get("user_type")) || !Boolean.TRUE.equals(m.get("active"))) throw new BusinessException("The mentor must be an active faculty member.");
        if (req.applicationId() != null) {
            Map<String, Object> a = application(req.applicationId());
            if (!Objects.equals(num(a.get("studentId")), me)) throw new BusinessException("That application is not yours.");
            if (!"INTERNSHIP".equals(a.get("kind")) || !"ACCEPTED".equals(a.get("status")))
                throw new BusinessException("Only an accepted internship offer can be linked.");
        }
        Long id = db.sql("""
                INSERT INTO internship (student_id, organisation, title, starts_on, ends_on, mentor_id, application_id) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(me, req.organisation().trim(), req.title().trim(), req.startsOn(), req.endsOn(), req.mentorId(), req.applicationId()).query(Long.class).single();
        audit.record("CREATE", "INTERNSHIP", id, req.organisation() + " " + req.title());
        return internship(id);
    }

    /** Students see their own, faculty the ones they mentor, the placement office and readers see all. */
    public List<Map<String, Object>> internships() {
        Set<String> roles = CurrentUser.roles();
        if (roles.stream().anyMatch(READERS::contains)) return db.sql(INTERNSHIP_SQL + "\nORDER BY i.starts_on DESC").query().listOfRows();
        Long me = myId();
        return db.sql(INTERNSHIP_SQL + "\nWHERE i.student_id = ? OR i.mentor_id = ? ORDER BY i.starts_on DESC").params(me, me).query().listOfRows();
    }

    @Transactional
    public Map<String, Object> completeInternship(Long id, PlacementRequests.Complete req) {
        db.sql("SELECT id FROM internship WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        Map<String, Object> i = internship(id);
        if (!Objects.equals(myId(), num(i.get("mentorId")))) throw new AccessDeniedException("Only the mentor can sign off this internship.");
        if (!"ONGOING".equals(i.get("status"))) throw new BusinessException("This internship is " + i.get("status") + ".");
        db.sql("UPDATE internship SET status = 'COMPLETED', grade = ?, mentor_remarks = ? WHERE id = ?").params(req.grade(), req.remarks(), id).update();
        audit.record("COMPLETE", "INTERNSHIP", id, "grade " + req.grade());
        return internship(id);
    }

    // ---- reporting (feeds M18 accreditation)

    public Map<String, Object> report() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("drives", db.sql("""
                SELECT d.drive_no AS "driveNo", c.name AS "companyName", d.kind, d.role_title AS "roleTitle", d.package, d.status,
                       count(a.id) AS applied,
                       count(a.id) FILTER (WHERE a.status IN ('OFFERED','ACCEPTED','DECLINED')) AS offered,
                       count(a.id) FILTER (WHERE a.status = 'ACCEPTED') AS accepted
                FROM placement_drive d JOIN company c ON c.id = d.company_id LEFT JOIN placement_application a ON a.drive_id = d.id
                GROUP BY d.id, c.name ORDER BY d.id""").query().listOfRows());
        out.put("placement", db.sql("""
                SELECT count(DISTINCT a.student_id) AS "studentsPlaced", max(d.package) AS "highestPackage",
                       percentile_cont(0.5) WITHIN GROUP (ORDER BY d.package) AS "medianPackage"
                FROM placement_application a JOIN placement_drive d ON d.id = a.drive_id
                WHERE a.status = 'ACCEPTED' AND d.kind = 'PLACEMENT'""").query().singleRow());
        out.put("internships", db.sql("""
                SELECT count(*) AS total, count(*) FILTER (WHERE status = 'COMPLETED') AS completed, count(*) FILTER (WHERE status = 'ONGOING') AS ongoing
                FROM internship""").query().singleRow());
        return out;
    }

    // ---- helpers

    /** CGPA (credit-weighted grade points) and backlogs from CURRENT published results; semester and program from the SIS. */
    private Map<String, Object> standing(Long studentId) {
        Map<String, Object> s = new LinkedHashMap<>(db.sql("""
                SELECT sp.student_id AS "studentId", sp.roll_no AS "rollNo", sp.program_id AS "programId", sp.current_semester AS "semester", sp.status AS "studentStatus",
                       (SELECT round(sum(r.grade_point * r.credits) / NULLIF(sum(r.credits), 0), 2) FROM student_result r WHERE r.student_id = sp.student_id AND r.status = 'CURRENT') AS cgpa,
                       (SELECT count(*) FROM student_result r WHERE r.student_id = sp.student_id AND r.status = 'CURRENT' AND r.grade_point = 0) AS backlogs,
                       (SELECT count(*) FROM student_result r WHERE r.student_id = sp.student_id AND r.status = 'CURRENT') AS "resultsCount"
                FROM student_profile sp WHERE sp.student_id = ?""").param(studentId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new BusinessException("Only enrolled students take part in placements.")));
        s.put("acceptedPlacement", hasAcceptedPlacement(studentId));
        return s;
    }

    @SuppressWarnings("unchecked")
    private List<String> reasons(Map<String, Object> d, Map<String, Object> s) {
        List<String> why = new ArrayList<>();
        if (!"OPEN".equals(d.get("status"))) why.add("the drive is " + d.get("status"));
        if (LocalDate.parse((String) d.get("applyBy")).isBefore(LocalDate.now())) why.add("applications closed on " + d.get("applyBy"));
        if (!"ACTIVE".equals(s.get("studentStatus"))) why.add("your student record is " + s.get("studentStatus"));
        boolean program = ((List<Map<String, Object>>) d.get("programs")).stream().anyMatch(p -> Objects.equals(num(p.get("id")), num(s.get("programId"))));
        if (!program) why.add("your program is not included");
        if (((Number) s.get("semester")).intValue() < ((Number) d.get("minSemester")).intValue()) why.add("it is open from semester " + d.get("minSemester"));
        if (d.get("minCgpa") != null) {
            if (s.get("cgpa") == null) why.add("a CGPA of " + d.get("minCgpa") + " is needed and you have no published results yet");
            else if (((BigDecimal) s.get("cgpa")).compareTo((BigDecimal) d.get("minCgpa")) < 0) why.add("a CGPA of " + d.get("minCgpa") + " is needed (yours is " + s.get("cgpa") + ")");
        }
        if (d.get("maxBacklogs") != null && ((Number) s.get("backlogs")).intValue() > ((Number) d.get("maxBacklogs")).intValue())
            why.add("at most " + d.get("maxBacklogs") + " backlog(s) allowed (you have " + s.get("backlogs") + ")");
        if ("PLACEMENT".equals(d.get("kind")) && !Boolean.TRUE.equals(d.get("dream")) && Boolean.TRUE.equals(s.get("acceptedPlacement")))
            why.add("you have accepted a placement offer, so only dream drives are open to you");
        return why;
    }

    private boolean hasAcceptedPlacement(Long studentId) {
        return db.sql("""
                SELECT count(*) FROM placement_application a JOIN placement_drive d ON d.id = a.drive_id
                WHERE a.student_id = ? AND a.status = 'ACCEPTED' AND d.kind = 'PLACEMENT'""").param(studentId).query(Long.class).single() > 0;
    }

    private Map<String, Object> driveRow(Long id) {
        return db.sql(DRIVE_SQL + "\nWHERE d.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Drive", id));
    }

    private Map<String, Object> application(Long id) {
        return db.sql(APP_SQL + "\nWHERE a.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Application", id));
    }

    private Map<String, Object> lock(Long id) {
        db.sql("SELECT id FROM placement_application WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return application(id);
    }

    private Map<String, Object> lockOwn(Long id) {
        Map<String, Object> a = lock(id);
        if (!Objects.equals(myId(), num(a.get("studentId")))) throw new AccessDeniedException("This is not your application.");
        return a;
    }

    private Map<String, Object> internship(Long id) {
        return db.sql(INTERNSHIP_SQL + "\nWHERE i.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Internship", id));
    }

    private void event(Long id, String event, String detail) {
        db.sql("INSERT INTO application_event (application_id, event, detail, created_by) VALUES (?, ?, ?, ?)").params(id, event, detail, CurrentUser.username()).update();
    }

    private Long myId() {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single();
    }

    private static Long num(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static final String DRIVE_SQL = """
            SELECT d.id, d.drive_no AS "driveNo", d.company_id AS "companyId", c.name AS "companyName", d.kind, d.role_title AS "roleTitle", d.package,
                   d.location, d.min_semester AS "minSemester", d.min_cgpa AS "minCgpa", d.max_backlogs AS "maxBacklogs", to_char(d.apply_by, 'YYYY-MM-DD') AS "applyBy",
                   d.dream, d.status, (SELECT count(*) FROM drive_round r WHERE r.drive_id = d.id) AS "totalRounds",
                   (SELECT count(*) FROM placement_application a WHERE a.drive_id = d.id) AS applicants
            FROM placement_drive d JOIN company c ON c.id = d.company_id""";

    private static final String APP_SQL = """
            SELECT a.id, a.drive_id AS "driveId", d.drive_no AS "driveNo", d.kind, d.dream, c.name AS "companyName", d.role_title AS "roleTitle", d.package,
                   a.student_id AS "studentId", sp.roll_no AS "rollNo", u.full_name AS "fullName", a.status, a.rounds_cleared AS "roundsCleared",
                   (SELECT count(*) FROM drive_round r WHERE r.drive_id = d.id) AS "totalRounds",
                   (SELECT r.name FROM drive_round r WHERE r.drive_id = d.id AND r.seq = a.rounds_cleared + 1) AS "nextRound",
                   a.cgpa_at_apply AS "cgpaAtApply"
            FROM placement_application a JOIN placement_drive d ON d.id = a.drive_id JOIN company c ON c.id = d.company_id
            JOIN student_profile sp ON sp.student_id = a.student_id JOIN app_user u ON u.id = a.student_id""";

    private static final String INTERNSHIP_SQL = """
            SELECT i.id, i.student_id AS "studentId", sp.roll_no AS "rollNo", i.organisation, i.title, to_char(i.starts_on, 'YYYY-MM-DD') AS "startsOn",
                   to_char(i.ends_on, 'YYYY-MM-DD') AS "endsOn", i.mentor_id AS "mentorId", m.full_name AS "mentorName", i.application_id AS "applicationId",
                   i.status, i.grade, i.mentor_remarks AS "mentorRemarks"
            FROM internship i JOIN student_profile sp ON sp.student_id = i.student_id JOIN app_user m ON m.id = i.mentor_id""";
}
