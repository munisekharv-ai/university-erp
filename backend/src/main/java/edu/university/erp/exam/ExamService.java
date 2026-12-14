package edu.university.erp.exam;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.NotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * M08 Examinations and Digital Evaluation.
 * Flow per answer script: SCANNED -> SEGMENTED -> ASSIGNED -> EVALUATED -> APPROVED.
 * Approval writes an immutable, versioned snapshot of question-part marks; release pins one snapshot per student.
 */
@Service
public class ExamService {
    private final JdbcClient db;
    private final AuditService audit;
    private final ApplicationEventPublisher events;

    public ExamService(JdbcClient db, AuditService audit, ApplicationEventPublisher events) {
        this.db = db;
        this.audit = audit;
        this.events = events;
    }

    // ---------------------------------------------------------------- setup

    @Transactional
    public Map<String, Object> createExam(ExamRequests.CreateExam req) {
        if (db.sql("SELECT count(*) FROM course WHERE id = ? AND active").param(req.courseId()).query(Long.class).single() == 0)
            throw new BusinessException("Course " + req.courseId() + " does not exist or is inactive.");
        if (db.sql("SELECT count(*) FROM academic_year WHERE id = ?").param(req.academicYearId()).query(Long.class).single() == 0)
            throw new BusinessException("Academic year " + req.academicYearId() + " does not exist.");
        Set<String> codes = new HashSet<>();
        for (var p : req.parts())
            if (!codes.add(p.partCode().trim().toUpperCase())) throw new BusinessException("Question part " + p.partCode() + " is listed twice.");

        Long id = db.sql("""
                INSERT INTO exam (code, name, course_id, academic_year_id, exam_type, exam_date)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(req.code().trim().toUpperCase(), req.name().trim(), req.courseId(), req.academicYearId(),
                        req.examType() == null ? "END_SEMESTER" : req.examType(), req.examDate())
                .query(Long.class).single();
        int seq = 1;
        for (var p : req.parts())
            db.sql("INSERT INTO exam_question_part (exam_id, part_code, seq, max_marks) VALUES (?, ?, ?, ?)")
                    .params(id, p.partCode().trim().toUpperCase(), seq++, p.maxMarks()).update();
        audit.record("CREATE", "EXAM", id, req.code() + " with " + req.parts().size() + " question parts");
        return exam(id);
    }

    @Transactional
    public List<Map<String, Object>> register(Long examId, List<Long> studentIds) {
        Map<String, Object> exam = exam(examId);
        if ("RELEASED".equals(exam.get("status")))
            throw new BusinessException("Awards for this exam are already released; registrations are closed.");
        for (Long sid : new LinkedHashSet<>(studentIds)) {
            String type = db.sql("SELECT user_type FROM app_user WHERE id = ? AND active").param(sid).query(String.class).optional()
                    .orElseThrow(() -> new BusinessException("User " + sid + " does not exist or is inactive."));
            if (!"STUDENT".equals(type)) throw new BusinessException("User " + sid + " is not a student.");
            boolean exists = db.sql("SELECT count(*) FROM exam_registration WHERE exam_id = ? AND student_id = ?")
                    .params(examId, sid).query(Long.class).single() > 0;
            if (exists) continue;
            long n = db.sql("SELECT count(*) FROM exam_registration WHERE exam_id = ?").param(examId).query(Long.class).single() + 1;
            Long regId = db.sql("INSERT INTO exam_registration (exam_id, student_id, hall_ticket_no) VALUES (?, ?, ?) RETURNING id")
                    .params(examId, sid, exam.get("code") + "-" + String.format("%04d", n)).query(Long.class).single();
            audit.record("REGISTER", "EXAM_REGISTRATION", regId, "student " + sid + " for exam " + exam.get("code"));
        }
        return registrations(examId);
    }

    // ---------------------------------------------------------------- digital evaluation

    @Transactional
    public Map<String, Object> scan(Long examId, ExamRequests.Scan req) {
        exam(examId);
        Long regExam = db.sql("SELECT exam_id FROM exam_registration WHERE id = ?").param(req.registrationId())
                .query(Long.class).optional().orElseThrow(() -> new NotFoundException("Registration", req.registrationId()));
        if (!regExam.equals(examId)) throw new BusinessException("Registration belongs to a different exam.");
        if (db.sql("SELECT count(*) FROM answer_script WHERE registration_id = ?").param(req.registrationId()).query(Long.class).single() > 0)
            throw new BusinessException("An answer script is already scanned for this registration.");
        Long id = db.sql("INSERT INTO answer_script (registration_id, barcode, page_count) VALUES (?, ?, ?) RETURNING id")
                .params(req.registrationId(), req.barcode().trim(), req.pageCount()).query(Long.class).single();
        db.sql("UPDATE exam SET status = 'EVALUATION', updated_at = now() WHERE id = ? AND status = 'DRAFT'").param(examId).update();
        audit.record("SCAN", "ANSWER_SCRIPT", id, "barcode " + req.barcode() + ", " + req.pageCount() + " pages");
        return script(id);
    }

    @Transactional
    public Map<String, Object> segment(Long scriptId, List<ExamRequests.Segment> segments) {
        Map<String, Object> s = script(scriptId);
        if (!"SCANNED".equals(s.get("status")) && !"SEGMENTED".equals(s.get("status")))
            throw new BusinessException("Segments can only be set before evaluator assignment (script is " + s.get("status") + ").");
        Long examId = ((Number) s.get("examId")).longValue();
        int pages = ((Number) s.get("pageCount")).intValue();
        Set<Long> partIds = new HashSet<>(db.sql("SELECT id FROM exam_question_part WHERE exam_id = ?").param(examId).query(Long.class).list());
        Set<Long> given = new HashSet<>();
        for (var seg : segments) {
            if (!partIds.contains(seg.questionPartId())) throw new BusinessException("Question part " + seg.questionPartId() + " is not part of this exam.");
            if (!given.add(seg.questionPartId())) throw new BusinessException("Question part " + seg.questionPartId() + " is segmented twice.");
            if (seg.pageTo() < seg.pageFrom() || seg.pageTo() > pages)
                throw new BusinessException("Pages " + seg.pageFrom() + "-" + seg.pageTo() + " are outside the script's " + pages + " pages.");
        }
        if (!given.equals(partIds)) throw new BusinessException("Every question part needs exactly one segment (" + partIds.size() + " parts, " + given.size() + " given).");
        db.sql("DELETE FROM answer_segment WHERE script_id = ?").param(scriptId).update();
        for (var seg : segments)
            db.sql("INSERT INTO answer_segment (script_id, question_part_id, page_from, page_to, image_ref) VALUES (?, ?, ?, ?, ?)")
                    .params(scriptId, seg.questionPartId(), seg.pageFrom(), seg.pageTo(),
                            seg.imageRef() == null ? "scripts/" + s.get("barcode") + "/p" + seg.pageFrom() + "-" + seg.pageTo() : seg.imageRef())
                    .update();
        setStatus(scriptId, "SEGMENTED");
        audit.record("SEGMENT", "ANSWER_SCRIPT", scriptId, segments.size() + " segments");
        return script(scriptId);
    }

    @Transactional
    public List<Map<String, Object>> assign(List<Long> scriptIds, String evaluator) {
        boolean isEvaluator = db.sql("""
                SELECT count(*) FROM app_user u JOIN app_user_role ur ON ur.user_id = u.id JOIN app_role r ON r.id = ur.role_id
                WHERE u.username = ? AND u.active AND r.code = 'EVALUATOR'""").param(evaluator).query(Long.class).single() > 0;
        if (!isEvaluator) throw new BusinessException(evaluator + " is not an active user with the EVALUATOR role.");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Long id : scriptIds) {
            Map<String, Object> s = script(id);
            String st = (String) s.get("status");
            if (!st.equals("SEGMENTED") && !st.equals("ASSIGNED"))
                throw new BusinessException("Script " + id + " is " + st + "; only segmented scripts can be assigned.");
            db.sql("UPDATE answer_script SET evaluator = ?, status = 'ASSIGNED', updated_at = now() WHERE id = ?").params(evaluator, id).update();
            audit.record("ASSIGN", "ANSWER_SCRIPT", id, "evaluator " + evaluator);
            out.add(script(id));
        }
        return out;
    }

    @Transactional
    public Map<String, Object> enterMarks(Long scriptId, List<ExamRequests.Mark> marks, String actor) {
        Map<String, Object> s = script(scriptId);
        String st = (String) s.get("status");
        if (!st.equals("ASSIGNED") && !st.equals("EVALUATED"))
            throw new BusinessException("Marks can only be entered on an assigned script (script is " + st + ").");
        if (!actor.equals(s.get("evaluator"))) throw new BusinessException("Only the assigned evaluator (" + s.get("evaluator") + ") can enter marks.");
        for (var m : marks) {
            BigDecimal max = db.sql("""
                    SELECT p.max_marks FROM answer_segment g JOIN exam_question_part p ON p.id = g.question_part_id
                    WHERE g.id = ? AND g.script_id = ?""").params(m.segmentId(), scriptId).query(BigDecimal.class).optional()
                    .orElseThrow(() -> new BusinessException("Segment " + m.segmentId() + " is not part of script " + scriptId + "."));
            if (m.marks().compareTo(max) > 0) throw new BusinessException("Segment " + m.segmentId() + ": " + m.marks() + " exceeds the maximum of " + max + ".");
            db.sql("""
                    INSERT INTO segment_mark (segment_id, marks, evaluator, remark) VALUES (?, ?, ?, ?)
                    ON CONFLICT (segment_id) DO UPDATE SET marks = EXCLUDED.marks, evaluator = EXCLUDED.evaluator,
                        remark = EXCLUDED.remark, evaluated_at = now()""")
                    .params(m.segmentId(), m.marks(), actor, m.remark()).update();
        }
        long unmarked = db.sql("""
                SELECT count(*) FROM answer_segment g LEFT JOIN segment_mark m ON m.segment_id = g.id
                WHERE g.script_id = ? AND m.id IS NULL""").param(scriptId).query(Long.class).single();
        setStatus(scriptId, unmarked == 0 ? "EVALUATED" : "ASSIGNED");
        audit.record("MARKS", "ANSWER_SCRIPT", scriptId, marks.size() + " segment marks by " + actor);
        return script(scriptId);
    }

    /** Freezes the current question-part marks as a new approval version (AT1, AT6). */
    @Transactional
    public Map<String, Object> approve(Long scriptId, String actor, String reason) {
        Map<String, Object> s = script(scriptId);
        if (!"EVALUATED".equals(s.get("status")))
            throw new BusinessException("Only fully evaluated scripts can be approved (script is " + s.get("status") + ").");
        if (actor.equals(s.get("evaluator"))) throw new BusinessException("The evaluator cannot approve their own marks.");
        List<Map<String, Object>> parts = db.sql("""
                SELECT p.id AS part_id, g.id AS segment_id, m.marks, p.max_marks, m.evaluator
                FROM answer_segment g JOIN exam_question_part p ON p.id = g.question_part_id JOIN segment_mark m ON m.segment_id = g.id
                WHERE g.script_id = ? ORDER BY p.seq""").param(scriptId).query().listOfRows();
        BigDecimal total = parts.stream().map(r -> (BigDecimal) r.get("marks")).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal max = parts.stream().map(r -> (BigDecimal) r.get("max_marks")).reduce(BigDecimal.ZERO, BigDecimal::add);
        int version = db.sql("SELECT coalesce(max(version), 0) + 1 FROM marks_approval WHERE script_id = ?").param(scriptId).query(Integer.class).single();
        Long approvalId = db.sql("""
                INSERT INTO marks_approval (script_id, version, total_marks, max_marks, approved_by, reason)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id""").params(scriptId, version, total, max, actor, reason).query(Long.class).single();
        for (var r : parts)
            db.sql("""
                    INSERT INTO marks_approval_part (approval_id, question_part_id, segment_id, marks, max_marks, evaluator)
                    VALUES (?, ?, ?, ?, ?, ?)""")
                    .params(approvalId, r.get("part_id"), r.get("segment_id"), r.get("marks"), r.get("max_marks"), r.get("evaluator")).update();
        setStatus(scriptId, "APPROVED");
        audit.record("APPROVE_MARKS", "ANSWER_SCRIPT", scriptId, "version " + version + ", total " + total + "/" + max);
        return script(scriptId);
    }

    /** Revaluation: sends an approved script back to its evaluator. The approved versions stay unchanged. */
    @Transactional
    public Map<String, Object> reopen(Long scriptId, String reason) {
        Map<String, Object> s = script(scriptId);
        if (!"APPROVED".equals(s.get("status"))) throw new BusinessException("Only approved scripts can be reopened for revaluation.");
        if (reason == null || reason.isBlank()) throw new BusinessException("A reason is required to reopen approved marks.");
        setStatus(scriptId, "ASSIGNED");
        audit.record("REOPEN", "ANSWER_SCRIPT", scriptId, reason);
        return script(scriptId);
    }

    /** Releases the latest approved marks of every registered student (AT2, AT3). */
    @Transactional
    public Map<String, Object> release(Long examId, String actor, String reason) {
        exam(examId);
        db.sql("SELECT id FROM exam WHERE id = ? FOR UPDATE").param(examId).query(Long.class).single();
        List<Map<String, Object>> pending = db.sql("""
                SELECT r.hall_ticket_no, coalesce(s.status, 'NOT_SCANNED') AS status
                FROM exam_registration r LEFT JOIN answer_script s ON s.registration_id = r.id
                WHERE r.exam_id = ? AND coalesce(s.status, 'NOT_SCANNED') <> 'APPROVED' ORDER BY r.hall_ticket_no""")
                .param(examId).query().listOfRows();
        long registered = db.sql("SELECT count(*) FROM exam_registration WHERE exam_id = ?").param(examId).query(Long.class).single();
        if (registered == 0) throw new BusinessException("No students are registered for this exam.");
        if (!pending.isEmpty()) {
            String sample = pending.stream().limit(5).map(r -> r.get("hall_ticket_no") + " (" + r.get("status") + ")").collect(Collectors.joining(", "));
            throw new BusinessException(pending.size() + " of " + registered + " scripts are not approved yet: " + sample + ". Nothing was released.");
        }
        // Duplicate-release guard: a release must carry at least one approval version not already released.
        long changed = db.sql("""
                SELECT count(*) FROM exam_registration r JOIN answer_script s ON s.registration_id = r.id
                JOIN marks_approval a ON a.script_id = s.id
                 AND a.version = (SELECT max(version) FROM marks_approval WHERE script_id = s.id)
                WHERE r.exam_id = ? AND NOT EXISTS (
                    SELECT 1 FROM award_release_line l JOIN award_release ar ON ar.id = l.release_id
                    WHERE ar.exam_id = r.exam_id AND l.approval_id = a.id)""").param(examId).query(Long.class).single();
        if (changed == 0)
            throw new BusinessException("Nothing has changed since the last release of this exam; no new release was created.");
        int releaseNo = db.sql("SELECT coalesce(max(release_no), 0) + 1 FROM award_release WHERE exam_id = ?").param(examId).query(Integer.class).single();
        Long releaseId = db.sql("INSERT INTO award_release (exam_id, release_no, released_by, reason) VALUES (?, ?, ?, ?) RETURNING id")
                .params(examId, releaseNo, actor, reason).query(Long.class).single();
        int lines = db.sql("""
                INSERT INTO award_release_line (release_id, student_id, approval_id)
                SELECT ?, r.student_id, a.id
                FROM exam_registration r JOIN answer_script s ON s.registration_id = r.id
                JOIN marks_approval a ON a.script_id = s.id
                 AND a.version = (SELECT max(version) FROM marks_approval WHERE script_id = s.id)
                WHERE r.exam_id = ?""").params(releaseId, examId).update();
        db.sql("UPDATE exam SET status = 'RELEASED', updated_at = now() WHERE id = ?").param(examId).update();
        audit.record("RELEASE_AWARDS", "EXAM", examId, "release " + releaseNo + " with " + lines + " students");
        events.publishEvent(new AwardsReleasedEvent(releaseId, examId, releaseNo));
        return release(releaseId);
    }

    // ---------------------------------------------------------------- queries

    public List<Map<String, Object>> exams() {
        return db.sql(EXAM_SQL + " ORDER BY e.id DESC").query().listOfRows();
    }

    public Map<String, Object> exam(Long id) {
        Map<String, Object> e = db.sql(EXAM_SQL + " WHERE e.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Exam", id));
        e.put("parts", db.sql("""
                SELECT id, part_code AS "partCode", seq, max_marks AS "maxMarks" FROM exam_question_part
                WHERE exam_id = ? ORDER BY seq""").param(id).query().listOfRows());
        return e;
    }

    public List<Map<String, Object>> registrations(Long examId) {
        return db.sql("""
                SELECT r.id, r.hall_ticket_no AS "hallTicketNo", r.student_id AS "studentId", u.full_name AS "studentName",
                       u.unique_id AS "studentUid", s.id AS "scriptId", s.barcode, s.status AS "scriptStatus", s.evaluator,
                       (SELECT max(version) FROM marks_approval a WHERE a.script_id = s.id) AS "approvedVersion",
                       (SELECT total_marks FROM marks_approval a WHERE a.script_id = s.id ORDER BY version DESC LIMIT 1) AS "approvedTotal"
                FROM exam_registration r JOIN app_user u ON u.id = r.student_id
                LEFT JOIN answer_script s ON s.registration_id = r.id
                WHERE r.exam_id = ? ORDER BY r.hall_ticket_no""").param(examId).query().listOfRows();
    }

    public Map<String, Object> script(Long id) {
        Map<String, Object> s = db.sql("""
                SELECT s.id, s.barcode, s.page_count AS "pageCount", s.status, s.evaluator, s.registration_id AS "registrationId",
                       r.exam_id AS "examId", r.hall_ticket_no AS "hallTicketNo", r.student_id AS "studentId"
                FROM answer_script s JOIN exam_registration r ON r.id = s.registration_id WHERE s.id = ?""")
                .param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Answer script", id));
        s.put("segments", db.sql("""
                SELECT g.id, g.question_part_id AS "questionPartId", p.part_code AS "partCode", p.max_marks AS "maxMarks",
                       g.page_from AS "pageFrom", g.page_to AS "pageTo", g.image_ref AS "imageRef",
                       m.marks, m.evaluator, m.remark
                FROM answer_segment g JOIN exam_question_part p ON p.id = g.question_part_id
                LEFT JOIN segment_mark m ON m.segment_id = g.id WHERE g.script_id = ? ORDER BY p.seq""").param(id).query().listOfRows());
        s.put("approvals", db.sql("""
                SELECT id, version, total_marks AS "totalMarks", max_marks AS "maxMarks", approved_by AS "approvedBy",
                       approved_at AS "approvedAt", reason FROM marks_approval WHERE script_id = ? ORDER BY version""")
                .param(id).query().listOfRows());
        return s;
    }

    public List<Map<String, Object>> scriptsForEvaluator(String evaluator) {
        return db.sql("""
                SELECT s.id, s.barcode, s.status, e.code AS "examCode", e.name AS "examName", r.hall_ticket_no AS "hallTicketNo"
                FROM answer_script s JOIN exam_registration r ON r.id = s.registration_id JOIN exam e ON e.id = r.exam_id
                WHERE s.evaluator = ? AND s.status IN ('ASSIGNED','EVALUATED') ORDER BY s.id""").param(evaluator).query().listOfRows();
    }

    public List<Map<String, Object>> releases(Long examId) {
        return db.sql(RELEASE_SQL + " WHERE a.exam_id = ? ORDER BY a.release_no").param(examId).query().listOfRows();
    }

    public Map<String, Object> release(Long releaseId) {
        return db.sql(RELEASE_SQL + " WHERE a.id = ?").param(releaseId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Release", releaseId));
    }

    public List<Map<String, Object>> people(String kind) {
        String where = "STUDENT".equals(kind) ? "u.user_type = 'STUDENT'"
                : "EXISTS (SELECT 1 FROM app_user_role ur JOIN app_role r ON r.id = ur.role_id WHERE ur.user_id = u.id AND r.code = 'EVALUATOR')";
        return db.sql("SELECT u.id, u.username, u.full_name AS \"fullName\", u.unique_id AS \"uniqueId\" FROM app_user u WHERE u.active AND "
                + where + " ORDER BY u.unique_id NULLS LAST, u.username").query().listOfRows();
    }

    private void setStatus(Long scriptId, String status) {
        db.sql("UPDATE answer_script SET status = ?, updated_at = now() WHERE id = ?").params(status, scriptId).update();
    }

    private static final String EXAM_SQL = """
            SELECT e.id, e.code, e.name, e.exam_type AS "examType", to_char(e.exam_date, 'YYYY-MM-DD') AS "examDate", e.status,
                   e.course_id AS "courseId", c.code AS "courseCode", c.title AS "courseTitle",
                   e.academic_year_id AS "academicYearId", y.code AS "academicYear",
                   (SELECT count(*) FROM exam_registration r WHERE r.exam_id = e.id) AS "registered",
                   (SELECT count(*) FROM exam_registration r JOIN answer_script s ON s.registration_id = r.id
                     WHERE r.exam_id = e.id AND s.status = 'APPROVED') AS "approved"
            FROM exam e JOIN course c ON c.id = e.course_id JOIN academic_year y ON y.id = e.academic_year_id""";

    private static final String RELEASE_SQL = """
            SELECT a.id, a.exam_id AS "examId", a.release_no AS "releaseNo", a.released_by AS "releasedBy",
                   a.released_at AS "releasedAt", a.reason,
                   (SELECT count(*) FROM award_release_line l WHERE l.release_id = a.id) AS "students"
            FROM award_release a""";
}
