package edu.university.erp.admissions;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import edu.university.erp.curriculum.CurriculumService;
import edu.university.erp.sis.StudentService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M01 Admissions and Enrollment.
 * Contract: admitting a SUBMITTED application, in one transaction, creates the student's account (STUDENT role,
 * must change password), asks M03 for the regulation in force and asks M02 to create the student record.
 * An application can be decided once; a second admit is refused, so no duplicate students.
 */
@Service
public class AdmissionService {
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789";
    private final JdbcClient db;
    private final AuditService audit;
    private final CurriculumService curriculum;
    private final StudentService students;
    private final PasswordEncoder encoder;
    private final SecureRandom random = new SecureRandom();

    public AdmissionService(JdbcClient db, AuditService audit, CurriculumService curriculum, StudentService students, PasswordEncoder encoder) {
        this.db = db;
        this.audit = audit;
        this.curriculum = curriculum;
        this.students = students;
        this.encoder = encoder;
    }

    @Transactional
    public Map<String, Object> apply(AdmissionRequests.Apply req) {
        if (db.sql("SELECT count(*) FROM program WHERE id = ? AND active").param(req.programId()).query(Long.class).single() == 0)
            throw new BusinessException("Program " + req.programId() + " does not exist or is inactive.");
        String year = db.sql("SELECT code FROM academic_year WHERE id = ?").param(req.academicYearId()).query(String.class).optional()
                .orElseThrow(() -> new BusinessException("Academic year " + req.academicYearId() + " does not exist."));
        db.sql("SELECT pg_advisory_xact_lock(hashtext('admission_application_no'))").query().listOfRows();
        long n = db.sql("SELECT count(*) FROM admission_application WHERE academic_year_id = ?").param(req.academicYearId()).query(Long.class).single();
        String no = "APP-" + year + "-" + String.format("%05d", n + 1);
        Long id = db.sql("""
                INSERT INTO admission_application (application_no, full_name, email, date_of_birth, program_id, academic_year_id, qualifying_score)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(no, req.fullName().trim(), req.email().trim().toLowerCase(), req.dateOfBirth(), req.programId(),
                        req.academicYearId(), req.qualifyingScore())
                .query(Long.class).single();
        audit.record("CREATE", "ADMISSION_APPLICATION", id, no + " for program " + req.programId());
        return application(id);
    }

    public List<Map<String, Object>> list(String status) {
        return db.sql(APP_SQL + " WHERE (CAST(? AS VARCHAR) IS NULL OR a.status = ?) ORDER BY a.id")
                .params(status, status).query().listOfRows();
    }

    public Map<String, Object> application(Long id) {
        return db.sql(APP_SQL + " WHERE a.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Application", id));
    }

    @Transactional
    public Map<String, Object> admit(Long id, String reason) {
        Map<String, Object> app = lockSubmitted(id);
        Long programId = (Long) app.get("programId"), yearId = (Long) app.get("academicYearId");
        Long regulationId = curriculum.regulationInForce(programId, yearId).orElseThrow(() -> new BusinessException(
                "Cannot admit: no regulation of program " + app.get("programCode") + " is in force for " + app.get("academicYear") + "."));
        String email = (String) app.get("email");
        if (db.sql("SELECT count(*) FROM app_user WHERE lower(email) = ?").param(email).query(Long.class).single() > 0)
            throw new BusinessException("Cannot admit: an account with email " + email + " already exists.");

        // Roll number: <PROGRAM>-<YY>-<NNNN>, serialised per program.
        db.sql("SELECT id FROM program WHERE id = ? FOR UPDATE").param(programId).query().listOfRows();
        LocalDate start = db.sql("SELECT start_date FROM academic_year WHERE id = ?").param(yearId).query(LocalDate.class).single();
        long seq = db.sql("SELECT count(*) FROM student_profile WHERE program_id = ? AND admission_year_id = ?")
                .params(programId, yearId).query(Long.class).single() + 1;
        String rollNo = String.format("%s-%02d-%04d", app.get("programCode"), start.getYear() % 100, seq);
        String username = rollNo.toLowerCase();
        String password = temporaryPassword();

        Long deptId = db.sql("SELECT department_id FROM program WHERE id = ?").param(programId).query(Long.class).single();
        Long userId = db.sql("""
                INSERT INTO app_user (username, password_hash, full_name, email, user_type, unique_id, department_id, must_change_password)
                VALUES (?, ?, ?, ?, 'STUDENT', ?, ?, TRUE) RETURNING id""")
                .params(username, encoder.encode(password), app.get("fullName"), email, rollNo, deptId).query(Long.class).single();
        db.sql("INSERT INTO app_user_role (user_id, role_id) SELECT ?, id FROM app_role WHERE code = 'STUDENT'").param(userId).update();
        audit.record("CREATE", "USER", userId, "username=" + username + ", roles=[STUDENT] (admission " + app.get("applicationNo") + ")");

        students.createRecord(userId, id, rollNo, programId, regulationId, yearId);
        db.sql("UPDATE admission_application SET status = 'ADMITTED', student_id = ?, decision_reason = ?, decided_by = ?, decided_at = now() WHERE id = ?")
                .params(userId, reason, CurrentUser.username(), id).update();
        audit.record("ADMIT", "ADMISSION_APPLICATION", id, app.get("applicationNo") + " -> " + rollNo + ": " + reason);

        Map<String, Object> out = new LinkedHashMap<>(application(id));
        out.put("student", Map.of("studentId", userId, "rollNo", rollNo, "username", username,
                "temporaryPassword", password, "regulationId", regulationId));
        return out;
    }

    @Transactional
    public Map<String, Object> reject(Long id, String reason) {
        Map<String, Object> app = lockSubmitted(id);
        db.sql("UPDATE admission_application SET status = 'REJECTED', decision_reason = ?, decided_by = ?, decided_at = now() WHERE id = ?")
                .params(reason, CurrentUser.username(), id).update();
        audit.record("REJECT", "ADMISSION_APPLICATION", id, app.get("applicationNo") + ": " + reason);
        return application(id);
    }

    private Map<String, Object> lockSubmitted(Long id) {
        db.sql("SELECT id FROM admission_application WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        Map<String, Object> app = application(id);
        if (!"SUBMITTED".equals(app.get("status")))
            throw new BusinessException("Application " + app.get("applicationNo") + " is already " + app.get("status") + ".");
        return app;
    }

    private String temporaryPassword() {
        StringBuilder sb = new StringBuilder("Adm-");
        for (int i = 0; i < 10; i++) sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        return sb.append("#7").toString();
    }

    private static final String APP_SQL = """
            SELECT a.id, a.application_no AS "applicationNo", a.full_name AS "fullName", a.email, a.date_of_birth AS "dateOfBirth",
                   a.program_id AS "programId", p.code AS "programCode", a.academic_year_id AS "academicYearId", y.code AS "academicYear",
                   a.qualifying_score AS "qualifyingScore", a.status, a.decision_reason AS "decisionReason",
                   a.decided_by AS "decidedBy", a.decided_at AS "decidedAt", a.student_id AS "studentId", a.created_at AS "createdAt"
            FROM admission_application a JOIN program p ON p.id = a.program_id JOIN academic_year y ON y.id = a.academic_year_id""";
}
