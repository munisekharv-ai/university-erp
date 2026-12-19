package edu.university.erp.curriculum;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * M03 Curriculum and Academic Planning.
 * Contract: the regulation in force for a student is the program's active regulation with the latest
 * effective_from on or before the start of the admission year. It decides the student's courses per semester.
 */
@Service
public class CurriculumService {
    private final JdbcClient db;
    private final AuditService audit;

    public CurriculumService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    public Optional<Long> regulationInForce(Long programId, Long academicYearId) {
        return db.sql("""
                SELECT r.id FROM regulation r JOIN academic_year y ON y.id = ?
                WHERE r.program_id = ? AND r.active AND r.effective_from <= y.start_date
                ORDER BY r.effective_from DESC, r.id DESC LIMIT 1""")
                .params(academicYearId, programId).query(Long.class).optional();
    }

    public Map<String, Object> inForce(Long programId, Long academicYearId) {
        Long id = regulationInForce(programId, academicYearId).orElseThrow(() -> new BusinessException(
                "No active regulation of program " + programId + " is in force for academic year " + academicYearId + "."));
        return regulation(id);
    }

    @Transactional
    public Map<String, Object> addCourse(Long regulationId, CurriculumRequests.AddCourse req) {
        regulation(regulationId);
        if (db.sql("SELECT count(*) FROM course WHERE id = ? AND active").param(req.courseId()).query(Long.class).single() == 0)
            throw new BusinessException("Course " + req.courseId() + " does not exist or is inactive.");
        if (db.sql("SELECT count(*) FROM curriculum_course WHERE regulation_id = ? AND course_id = ?")
                .params(regulationId, req.courseId()).query(Long.class).single() > 0)
            throw new BusinessException("Course " + req.courseId() + " is already in this curriculum.");
        Long id = db.sql("INSERT INTO curriculum_course (regulation_id, semester, course_id, category) VALUES (?, ?, ?, ?) RETURNING id")
                .params(regulationId, req.semester(), req.courseId(), req.category() == null ? "CORE" : req.category())
                .query(Long.class).single();
        audit.record("CREATE", "CURRICULUM_COURSE", id, "regulation " + regulationId + ", semester " + req.semester() + ", course " + req.courseId());
        return regulation(regulationId);
    }

    public Map<String, Object> regulation(Long regulationId) {
        Map<String, Object> r = db.sql("""
                SELECT r.id, r.code, r.name, r.effective_from AS "effectiveFrom", r.program_id AS "programId", p.code AS "programCode"
                FROM regulation r JOIN program p ON p.id = r.program_id WHERE r.id = ?""")
                .param(regulationId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Regulation", regulationId));
        Map<String, Object> out = new LinkedHashMap<>(r);
        out.put("courses", courses(regulationId, null, null));
        return out;
    }

    /** Courses of a regulation, optionally for one semester and category. */
    public List<Map<String, Object>> courses(Long regulationId, Integer semester, String category) {
        return db.sql("""
                SELECT cc.id, cc.semester, cc.category, c.id AS "courseId", c.code AS "courseCode", c.title AS "courseTitle", c.credits
                FROM curriculum_course cc JOIN course c ON c.id = cc.course_id
                WHERE cc.regulation_id = ? AND (CAST(? AS INT) IS NULL OR cc.semester = ?) AND (CAST(? AS VARCHAR) IS NULL OR cc.category = ?)
                ORDER BY cc.semester, c.code""")
                .params(regulationId, semester, semester, category, category).query().listOfRows();
    }
}
