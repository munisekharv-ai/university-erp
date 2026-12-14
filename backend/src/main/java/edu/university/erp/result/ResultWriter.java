package edu.university.erp.result;

import edu.university.erp.audit.AuditService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;

/** Writes one student's result from one release line, in its own transaction so one failure does not block others. */
@Component
public class ResultWriter {
    public enum Outcome { CREATED, UNCHANGED, ALREADY_DONE }

    private final JdbcClient db;
    private final AuditService audit;
    private final FaultInjector faults;

    public ResultWriter(JdbcClient db, AuditService audit, FaultInjector faults) {
        this.db = db;
        this.audit = audit;
        this.faults = faults;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Outcome write(Long releaseId, Long studentId) {
        if (db.sql("SELECT count(*) FROM student_result WHERE release_id = ? AND student_id = ?")
                .params(releaseId, studentId).query(Long.class).single() > 0) return Outcome.ALREADY_DONE;

        Map<String, Object> line = db.sql("""
                SELECT l.approval_id, a.total_marks, a.max_marks, r.exam_id, e.course_id, c.credits
                FROM award_release_line l JOIN award_release r ON r.id = l.release_id
                JOIN marks_approval a ON a.id = l.approval_id JOIN exam e ON e.id = r.exam_id JOIN course c ON c.id = e.course_id
                WHERE l.release_id = ? AND l.student_id = ?""").params(releaseId, studentId).query().singleRow();
        Long examId = ((Number) line.get("exam_id")).longValue();
        Long approvalId = ((Number) line.get("approval_id")).longValue();

        // Lock the student's current result so concurrent consumers cannot both create a new version.
        var current = db.sql("""
                SELECT id, approval_id FROM student_result WHERE student_id = ? AND exam_id = ? AND status = 'CURRENT' FOR UPDATE""")
                .params(studentId, examId).query().listOfRows();
        if (!current.isEmpty() && ((Number) current.get(0).get("approval_id")).longValue() == approvalId) return Outcome.UNCHANGED;

        faults.check(studentId);
        BigDecimal total = (BigDecimal) line.get("total_marks");
        BigDecimal max = (BigDecimal) line.get("max_marks");
        BigDecimal pct = GradeScale.percentage(total, max);
        GradeScale.Grade g = GradeScale.grade(pct);

        if (!current.isEmpty())
            db.sql("UPDATE student_result SET status = 'SUPERSEDED', superseded_at = now() WHERE id = ?")
                    .param(current.get(0).get("id")).update();
        int version = db.sql("SELECT coalesce(max(version), 0) + 1 FROM student_result WHERE student_id = ? AND exam_id = ?")
                .params(studentId, examId).query(Integer.class).single();
        Long id = db.sql("""
                INSERT INTO student_result (student_id, exam_id, course_id, version, release_id, approval_id,
                    total_marks, max_marks, percentage, grade, grade_point, credits)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(studentId, examId, line.get("course_id"), version, releaseId, approvalId,
                        total, max, pct, g.letter(), g.point(), line.get("credits"))
                .query(Long.class).single();
        audit.record("CREATE", "STUDENT_RESULT", id, "student " + studentId + " exam " + examId + " v" + version + " grade " + g.letter());
        return Outcome.CREATED;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordError(Long releaseId, Long studentId, int attempt, String message) {
        db.sql("INSERT INTO result_processing_error (release_id, student_id, attempt, message) VALUES (?, ?, ?, ?)")
                .params(releaseId, studentId, attempt, truncate(message)).update();
    }

    static String truncate(String s) {
        if (s == null) return "unknown error";
        return s.length() > 1000 ? s.substring(0, 1000) : s;
    }
}
