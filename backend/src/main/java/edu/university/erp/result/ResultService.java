package edu.university.erp.result;

import edu.university.erp.common.NotFoundException;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * M09 Results and Academic Records. Consumes M08 award releases through an inbox:
 * receiving the same release twice is a no-op (AT4), and one student's failure is recorded
 * and retried without blocking the rest (AT7).
 */
@Service
public class ResultService {
    private static final Logger log = LoggerFactory.getLogger(ResultService.class);

    private final JdbcClient db;
    private final ResultWriter writer;
    private final int maxAttempts;
    private final MeterRegistry metrics;

    public ResultService(JdbcClient db, ResultWriter writer, @Value("${erp.results.max-attempts:3}") int maxAttempts, MeterRegistry metrics) {
        this.db = db;
        this.writer = writer;
        this.maxAttempts = maxAttempts;
        this.metrics = metrics;
    }

    public void receive(Long releaseId) {
        db.sql("INSERT INTO result_release_inbox (release_id) VALUES (?) ON CONFLICT (release_id) DO NOTHING").param(releaseId).update();
    }

    /** Processes a release. Safe to call any number of times. */
    public Map<String, Object> process(Long releaseId) {
        receive(releaseId);
        Map<String, Object> inbox = inbox(releaseId);
        if ("PROCESSED".equals(inbox.get("status"))) return inbox;
        int attempt = ((Number) inbox.get("attempts")).intValue() + 1;

        List<Long> students = db.sql("SELECT student_id FROM award_release_line WHERE release_id = ? ORDER BY student_id")
                .param(releaseId).query(Long.class).list();
        int created = 0, unchanged = 0, failed = 0;
        String lastError = null;
        for (Long sid : students) {
            try {
                switch (writer.write(releaseId, sid)) {
                    case CREATED -> created++;
                    default -> unchanged++;
                }
            } catch (RuntimeException e) {
                failed++;
                lastError = "student " + sid + ": " + e.getMessage();
                log.warn("Result generation failed for release {} student {} (attempt {}): {}", releaseId, sid, attempt, e.getMessage());
                writer.recordError(releaseId, sid, attempt, e.getMessage());
            }
        }
        String status = failed == 0 ? "PROCESSED" : attempt >= maxAttempts ? "FAILED" : "PARTIAL";
        db.sql("""
                UPDATE result_release_inbox SET status = ?, attempts = ?, last_error = ?,
                    processed_at = CASE WHEN ? = 'PROCESSED' THEN now() ELSE processed_at END
                WHERE release_id = ?""")
                .params(status, attempt, lastError == null ? null : ResultWriter.truncate(lastError), status, releaseId).update();
        metrics.counter("erp.results.created").increment(created);
        metrics.counter("erp.results.failures").increment(failed);
        metrics.counter("erp.results.release.attempts", "outcome", status).increment();
        log.info("Release {} attempt {}: {} created, {} unchanged, {} failed -> {}", releaseId, attempt, created, unchanged, failed, status);
        Map<String, Object> out = inbox(releaseId);
        out.put("created", created);
        out.put("unchanged", unchanged);
        out.put("failed", failed);
        return out;
    }

    /** Releases that still need work and have attempts left. */
    public List<Long> retryable() {
        // A release committed by M08 whose hand-off was lost (process died before the after-commit listener ran)
        // has no inbox row yet: the award_release table itself acts as the outbox.
        db.sql("""
                INSERT INTO result_release_inbox (release_id)
                SELECT a.id FROM award_release a WHERE NOT EXISTS (SELECT 1 FROM result_release_inbox i WHERE i.release_id = a.id)
                ON CONFLICT (release_id) DO NOTHING""").update();
        return db.sql("SELECT release_id FROM result_release_inbox WHERE status IN ('RECEIVED','PARTIAL') AND attempts < ? ORDER BY release_id")
                .param(maxAttempts).query(Long.class).list();
    }

    /** Lets an operator give a FAILED release another round of attempts (a policy exception). */
    public Map<String, Object> resetAttempts(Long releaseId) {
        inbox(releaseId);
        db.sql("UPDATE result_release_inbox SET attempts = 0, status = 'PARTIAL' WHERE release_id = ? AND status = 'FAILED'").param(releaseId).update();
        return process(releaseId);
    }

    // ---------------------------------------------------------------- queries

    public Map<String, Object> inbox(Long releaseId) {
        return db.sql(INBOX_SQL + " WHERE i.release_id = ?").param(releaseId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Release", releaseId));
    }

    public List<Map<String, Object>> inboxAll() {
        List<Map<String, Object>> rows = db.sql(INBOX_SQL + " ORDER BY i.release_id DESC").query().listOfRows();
        for (var r : rows)
            r.put("errors", db.sql("""
                    SELECT student_id AS "studentId", attempt, message, occurred_at AS "occurredAt"
                    FROM result_processing_error WHERE release_id = ? ORDER BY id""").param(r.get("releaseId")).query().listOfRows());
        return rows;
    }

    public List<Map<String, Object>> results(Long examId, boolean includeSuperseded) {
        return db.sql(RESULT_SQL + " WHERE r.exam_id = ? AND (? OR r.status = 'CURRENT') ORDER BY u.unique_id, r.version")
                .params(examId, includeSuperseded).query().listOfRows();
    }

    /** REQ-0001: per-exam summary for the COE. Counts CURRENT results only, so revaluations are not double-counted. */
    public Map<String, Object> summary(Long examId) {
        Map<String, Object> exam = db.sql("SELECT id AS \"examId\", code AS \"examCode\" FROM exam WHERE id = ?")
                .param(examId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Exam", examId));
        Map<String, Object> totals = db.sql("""
                SELECT count(*) AS students,
                       count(*) FILTER (WHERE grade <> 'F') AS passed,
                       count(*) FILTER (WHERE grade = 'F') AS failed,
                       coalesce(round(avg(percentage), 2), 0) AS "averagePercentage"
                FROM student_result WHERE exam_id = ? AND status = 'CURRENT'""").param(examId).query().singleRow();
        List<Map<String, Object>> grades = db.sql("""
                SELECT grade, count(*) AS count FROM student_result
                WHERE exam_id = ? AND status = 'CURRENT' GROUP BY grade ORDER BY max(grade_point) DESC, grade""")
                .param(examId).query().listOfRows();
        long students = ((Number) totals.get("students")).longValue();
        long passed = ((Number) totals.get("passed")).longValue();
        Map<String, Object> out = new LinkedHashMap<>(exam);
        out.putAll(totals);
        out.put("passRate", students == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(passed * 100).divide(BigDecimal.valueOf(students), 2, RoundingMode.HALF_UP));
        out.put("grades", grades);
        return out;
    }

    /** Current results for a student plus SGPA per academic year (credit-weighted grade points). */
    public Map<String, Object> studentRecord(Long studentId) {
        Map<String, Object> student = db.sql("""
                SELECT id, full_name AS "fullName", unique_id AS "uniqueId" FROM app_user WHERE id = ?""")
                .param(studentId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Student", studentId));
        List<Map<String, Object>> rows = db.sql(RESULT_SQL + " WHERE r.student_id = ? AND r.status = 'CURRENT' ORDER BY y.code, c.code")
                .param(studentId).query().listOfRows();
        Map<String, BigDecimal[]> byYear = new TreeMap<>();
        BigDecimal pts = BigDecimal.ZERO, cr = BigDecimal.ZERO;
        for (var r : rows) {
            BigDecimal credits = (BigDecimal) r.get("credits");
            BigDecimal gp = (BigDecimal) r.get("gradePoint");
            var acc = byYear.computeIfAbsent((String) r.get("academicYear"), k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            acc[0] = acc[0].add(gp.multiply(credits));
            acc[1] = acc[1].add(credits);
            pts = pts.add(gp.multiply(credits));
            cr = cr.add(credits);
        }
        List<Map<String, Object>> sgpa = new ArrayList<>();
        byYear.forEach((y, a) -> sgpa.add(Map.of("academicYear", y, "credits", a[1], "sgpa", ratio(a[0], a[1]))));
        Map<String, Object> out = new LinkedHashMap<>(student);
        out.put("results", rows);
        out.put("sgpa", sgpa);
        out.put("cgpa", ratio(pts, cr));
        return out;
    }

    /** AT5: result -> release -> approved-marks version -> question-part marks -> answer segments. */
    public Map<String, Object> trace(Long resultId) {
        Map<String, Object> r = db.sql(RESULT_SQL + " WHERE r.id = ?").param(resultId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Result", resultId));
        r.put("release", db.sql("""
                SELECT a.id, a.release_no AS "releaseNo", a.released_by AS "releasedBy", a.released_at AS "releasedAt", a.reason
                FROM award_release a WHERE a.id = ?""").param(r.get("releaseId")).query().singleRow());
        r.put("approval", db.sql("""
                SELECT a.id, a.version, a.total_marks AS "totalMarks", a.max_marks AS "maxMarks", a.approved_by AS "approvedBy",
                       a.approved_at AS "approvedAt", a.reason, s.id AS "scriptId", s.barcode
                FROM marks_approval a JOIN answer_script s ON s.id = a.script_id WHERE a.id = ?""").param(r.get("approvalId")).query().singleRow());
        r.put("parts", db.sql("""
                SELECT p.part_code AS "partCode", ap.marks, ap.max_marks AS "maxMarks", ap.evaluator,
                       g.id AS "segmentId", g.page_from AS "pageFrom", g.page_to AS "pageTo", g.image_ref AS "imageRef"
                FROM marks_approval_part ap JOIN exam_question_part p ON p.id = ap.question_part_id
                JOIN answer_segment g ON g.id = ap.segment_id WHERE ap.approval_id = ? ORDER BY p.seq""")
                .param(r.get("approvalId")).query().listOfRows());
        return r;
    }

    public Long studentIdOf(Long resultId) {
        return db.sql("SELECT student_id FROM student_result WHERE id = ?").param(resultId).query(Long.class).optional()
                .orElseThrow(() -> new NotFoundException("Result", resultId));
    }

    public Long userIdOf(String username) {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(username).query(Long.class).single();
    }

    private static BigDecimal ratio(BigDecimal a, BigDecimal b) {
        return b.signum() == 0 ? BigDecimal.ZERO : a.divide(b, 2, RoundingMode.HALF_UP);
    }

    private static final String INBOX_SQL = """
            SELECT i.release_id AS "releaseId", a.exam_id AS "examId", e.code AS "examCode", a.release_no AS "releaseNo",
                   i.status, i.attempts, i.last_error AS "lastError", i.received_at AS "receivedAt", i.processed_at AS "processedAt",
                   (SELECT count(*) FROM award_release_line l WHERE l.release_id = i.release_id) AS "students",
                   (SELECT count(*) FROM student_result s WHERE s.release_id = i.release_id) AS "resultsCreated"
            FROM result_release_inbox i JOIN award_release a ON a.id = i.release_id JOIN exam e ON e.id = a.exam_id""";

    private static final String RESULT_SQL = """
            SELECT r.id, r.student_id AS "studentId", u.full_name AS "studentName", u.unique_id AS "studentUid",
                   r.exam_id AS "examId", e.code AS "examCode", r.course_id AS "courseId", c.code AS "courseCode", c.title AS "courseTitle",
                   y.code AS "academicYear", r.version, r.status, r.release_id AS "releaseId", r.approval_id AS "approvalId",
                   r.total_marks AS "totalMarks", r.max_marks AS "maxMarks", r.percentage, r.grade, r.grade_point AS "gradePoint",
                   r.credits, r.created_at AS "createdAt", r.superseded_at AS "supersededAt"
            FROM student_result r JOIN app_user u ON u.id = r.student_id JOIN exam e ON e.id = r.exam_id
            JOIN course c ON c.id = r.course_id JOIN academic_year y ON y.id = e.academic_year_id""";
}
