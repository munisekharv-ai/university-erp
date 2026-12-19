package edu.university.erp.sis;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.NotFoundException;
import edu.university.erp.curriculum.CurriculumService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M02 Student Information System.
 * Contract: exactly one student record per admitted application (unique application_id and student_id);
 * it pins the program, the regulation in force at admission, and the current semester.
 */
@Service
public class StudentService {
    private final JdbcClient db;
    private final AuditService audit;
    private final CurriculumService curriculum;

    public StudentService(JdbcClient db, AuditService audit, CurriculumService curriculum) {
        this.db = db;
        this.audit = audit;
        this.curriculum = curriculum;
    }

    /** Called by M01 inside the admission transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void createRecord(Long studentId, Long applicationId, String rollNo, Long programId, Long regulationId, Long admissionYearId) {
        db.sql("""
                INSERT INTO student_profile (student_id, roll_no, application_id, program_id, regulation_id, admission_year_id)
                VALUES (?, ?, ?, ?, ?, ?)""")
                .params(studentId, rollNo, applicationId, programId, regulationId, admissionYearId).update();
        audit.record("CREATE", "STUDENT_PROFILE", studentId, rollNo + " from application " + applicationId + ", regulation " + regulationId);
    }

    public List<Map<String, Object>> list(Long programId) {
        return db.sql(PROFILE_SQL + " WHERE (CAST(? AS BIGINT) IS NULL OR s.program_id = ?) ORDER BY s.roll_no")
                .params(programId, programId).query().listOfRows();
    }

    public Map<String, Object> record(Long studentId) {
        Map<String, Object> p = db.sql(PROFILE_SQL + " WHERE s.student_id = ?").param(studentId).query().listOfRows()
                .stream().findFirst().orElseThrow(() -> new NotFoundException("Student record", studentId));
        Map<String, Object> out = new LinkedHashMap<>(p);
        out.put("curriculum", curriculum.courses((Long) p.get("regulationId"), (Integer) p.get("currentSemester"), null));
        out.put("registrations", db.sql("""
                SELECT r.id, o.id AS "offeringId", c.code AS "courseCode", c.title AS "courseTitle", o.semester, o.section,
                       y.code AS "academicYear", o.status AS "rosterStatus"
                FROM course_registration r JOIN course_offering o ON o.id = r.offering_id JOIN course c ON c.id = o.course_id
                JOIN academic_year y ON y.id = o.academic_year_id WHERE r.student_id = ? ORDER BY y.code, o.semester, c.code""")
                .param(studentId).query().listOfRows());
        return out;
    }

    public Long userIdOf(String username) {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(username).query(Long.class).single();
    }

    private static final String PROFILE_SQL = """
            SELECT s.student_id AS "studentId", s.roll_no AS "rollNo", u.full_name AS "fullName", u.username, u.email,
                   s.program_id AS "programId", p.code AS "programCode", p.name AS "programName",
                   s.regulation_id AS "regulationId", g.code AS "regulationCode",
                   s.admission_year_id AS "admissionYearId", y.code AS "admissionYear",
                   s.current_semester AS "currentSemester", s.status, s.application_id AS "applicationId", s.created_at AS "createdAt"
            FROM student_profile s JOIN app_user u ON u.id = s.student_id JOIN program p ON p.id = s.program_id
            JOIN regulation g ON g.id = s.regulation_id JOIN academic_year y ON y.id = s.admission_year_id""";
}
