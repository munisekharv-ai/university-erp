package edu.university.erp.registration;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * M04 Course Registration.
 * Contract: core courses are registered from the curriculum (M03) of each student's regulation for their current
 * semester (M02), into an OPEN offering with free capacity. Re-running is safe. A published roster is frozen.
 */
@Service
public class RegistrationService {
    private final JdbcClient db;
    private final AuditService audit;

    public RegistrationService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    @Transactional
    public Map<String, Object> createOffering(RegistrationRequests.Offering req) {
        if (db.sql("SELECT count(*) FROM course WHERE id = ? AND active").param(req.courseId()).query(Long.class).single() == 0)
            throw new BusinessException("Course " + req.courseId() + " does not exist or is inactive.");
        String section = req.section() == null || req.section().isBlank() ? "A" : req.section().trim().toUpperCase();
        if (db.sql("SELECT count(*) FROM course_offering WHERE course_id = ? AND academic_year_id = ? AND semester = ? AND section = ?")
                .params(req.courseId(), req.academicYearId(), req.semester(), section).query(Long.class).single() > 0)
            throw new BusinessException("Section " + section + " of course " + req.courseId() + " is already offered for that year and semester.");
        Long id = db.sql("""
                INSERT INTO course_offering (course_id, academic_year_id, semester, section, capacity) VALUES (?, ?, ?, ?, ?) RETURNING id""")
                .params(req.courseId(), req.academicYearId(), req.semester(), section, req.capacity()).query(Long.class).single();
        audit.record("CREATE", "COURSE_OFFERING", id, "course " + req.courseId() + ", semester " + req.semester() + ", section " + section);
        return offering(id);
    }

    public List<Map<String, Object>> offerings(Long academicYearId) {
        return db.sql(OFFERING_SQL + " WHERE (CAST(? AS BIGINT) IS NULL OR o.academic_year_id = ?) ORDER BY y.code, o.semester, c.code, o.section")
                .params(academicYearId, academicYearId).query().listOfRows();
    }

    public Map<String, Object> offering(Long id) {
        return db.sql(OFFERING_SQL + " WHERE o.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Offering", id));
    }

    /** Registers every ACTIVE student of the program in that semester into the core courses of their curriculum. */
    @Transactional
    public Map<String, Object> registerCohort(RegistrationRequests.Cohort req) {
        List<Map<String, Object>> needs = db.sql("""
                SELECT s.student_id AS "studentId", s.roll_no AS "rollNo", cc.id AS "curriculumCourseId",
                       cc.course_id AS "courseId", c.code AS "courseCode"
                FROM student_profile s
                JOIN curriculum_course cc ON cc.regulation_id = s.regulation_id AND cc.semester = s.current_semester AND cc.category = 'CORE'
                JOIN course c ON c.id = cc.course_id
                WHERE s.program_id = ? AND s.current_semester = ? AND s.status = 'ACTIVE'
                ORDER BY s.roll_no, c.code""")
                .params(req.programId(), req.semester()).query().listOfRows();
        int registered = 0, already = 0;
        List<Map<String, Object>> unplaced = new ArrayList<>();
        Set<Long> students = new TreeSet<>();
        for (var n : needs) {
            Long student = (Long) n.get("studentId"), course = (Long) n.get("courseId");
            students.add(student);
            if (db.sql("""
                    SELECT count(*) FROM course_registration r JOIN course_offering o ON o.id = r.offering_id
                    WHERE r.student_id = ? AND o.course_id = ? AND o.academic_year_id = ? AND o.semester = ?""")
                    .params(student, course, req.academicYearId(), req.semester()).query(Long.class).single() > 0) {
                already++;
                continue;
            }
            Optional<Long> offering = db.sql("""
                    SELECT o.id FROM course_offering o
                    WHERE o.course_id = ? AND o.academic_year_id = ? AND o.semester = ? AND o.status = 'OPEN'
                      AND (SELECT count(*) FROM course_registration r WHERE r.offering_id = o.id) < o.capacity
                    ORDER BY o.section LIMIT 1 FOR UPDATE""")
                    .params(course, req.academicYearId(), req.semester()).query(Long.class).optional();
            if (offering.isEmpty()) {
                boolean any = db.sql("SELECT count(*) FROM course_offering WHERE course_id = ? AND academic_year_id = ? AND semester = ?")
                        .params(course, req.academicYearId(), req.semester()).query(Long.class).single() > 0;
                unplaced.add(Map.of("studentId", student, "rollNo", n.get("rollNo"), "courseCode", n.get("courseCode"),
                        "reason", any ? "no open section with free capacity" : "course is not offered"));
                continue;
            }
            db.sql("INSERT INTO course_registration (offering_id, student_id, curriculum_course_id) VALUES (?, ?, ?)")
                    .params(offering.get(), student, n.get("curriculumCourseId")).update();
            registered++;
        }
        audit.record("REGISTER_COHORT", "COURSE_REGISTRATION", req.programId(),
                "program " + req.programId() + ", year " + req.academicYearId() + ", semester " + req.semester()
                        + ": " + registered + " registered, " + already + " already, " + unplaced.size() + " unplaced");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("students", students.size());
        out.put("registered", registered);
        out.put("alreadyRegistered", already);
        out.put("unplaced", unplaced);
        return out;
    }

    @Transactional
    public Map<String, Object> publish(Long id) {
        db.sql("SELECT id FROM course_offering WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        Map<String, Object> o = offering(id);
        if ("PUBLISHED".equals(o.get("status"))) throw new BusinessException("Roster of offering " + id + " is already published.");
        if (((Number) o.get("registered")).longValue() == 0) throw new BusinessException("Roster of offering " + id + " is empty.");
        db.sql("UPDATE course_offering SET status = 'PUBLISHED', published_by = ?, published_at = now() WHERE id = ?")
                .params(CurrentUser.username(), id).update();
        audit.record("PUBLISH", "COURSE_OFFERING", id, "roster of " + o.get("registered") + " students");
        return roster(id);
    }

    public Map<String, Object> roster(Long id) {
        Map<String, Object> out = new LinkedHashMap<>(offering(id));
        out.put("students", db.sql("""
                SELECT s.student_id AS "studentId", s.roll_no AS "rollNo", u.full_name AS "fullName", p.code AS "programCode",
                       g.code AS "regulationCode", r.registered_at AS "registeredAt"
                FROM course_registration r JOIN student_profile s ON s.student_id = r.student_id JOIN app_user u ON u.id = s.student_id
                JOIN program p ON p.id = s.program_id JOIN regulation g ON g.id = s.regulation_id
                WHERE r.offering_id = ? ORDER BY s.roll_no""").param(id).query().listOfRows());
        return out;
    }

    private static final String OFFERING_SQL = """
            SELECT o.id, o.course_id AS "courseId", c.code AS "courseCode", c.title AS "courseTitle", c.credits,
                   o.academic_year_id AS "academicYearId", y.code AS "academicYear", o.semester, o.section, o.capacity,
                   (SELECT count(*) FROM course_registration r WHERE r.offering_id = o.id) AS registered,
                   o.status, o.published_by AS "publishedBy", o.published_at AS "publishedAt"
            FROM course_offering o JOIN course c ON c.id = o.course_id JOIN academic_year y ON y.id = o.academic_year_id""";
}
