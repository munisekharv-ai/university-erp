package edu.university.erp.accreditation;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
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
 * M18 Quality Assurance and Accreditation.
 * Contract: the IQAC opens a cycle and lists its metrics, each with an owner. While the cycle is OPEN and a metric is
 * PENDING or RETURNED, its owner (or the IQAC) computes it from ERP records, or the owner enters a MANUAL value.
 * Computed values carry a trace naming the source records: results trace to their exams, award releases and the
 * number of approved marks behind them; placements to their drives; grants to their projects; outputs to their
 * identifiers. The owner submits (a MANUAL value needs at least one piece of evidence); the IQAC approves or returns
 * it with a comment, but not for a metric it owns. An approved metric is frozen. The cycle is submitted only when
 * every metric is approved, and nothing in it changes after that.
 */
@Service
public class AccreditationService {
    private static final Set<String> READERS = Set.of("ADMIN", "IQAC", "DEAN", "AUDITOR");
    private static final Set<String> IQAC = Set.of("ADMIN", "IQAC");
    private static final Map<String, String> UNITS = Map.of("PASS_PERCENTAGE", "%", "PLACEMENT_PERCENTAGE", "%", "INTERNSHIPS_COMPLETED", "count",
            "RESEARCH_GRANTS", "INR", "VERIFIED_PUBLICATIONS", "count", "OUTREACH_ACTIVITIES", "count");
    private final JdbcClient db;
    private final AuditService audit;
    private final ObjectMapper json;

    public AccreditationService(JdbcClient db, AuditService audit, ObjectMapper json) {
        this.db = db;
        this.audit = audit;
        this.json = json;
    }

    // ---- cycles

    @Transactional
    public Map<String, Object> createCycle(AccreditationRequests.Cycle req) {
        if (!req.periodTo().isAfter(req.periodFrom())) throw new BusinessException("The period must end after it starts.");
        if (db.sql("SELECT count(*) FROM academic_year WHERE id = ?").param(req.academicYearId()).query(Long.class).single() == 0)
            throw new NotFoundException("Academic year", req.academicYearId());
        if (req.departmentId() != null && db.sql("SELECT count(*) FROM department WHERE id = ?").param(req.departmentId()).query(Long.class).single() == 0)
            throw new NotFoundException("Department", req.departmentId());
        Long id = db.sql("SELECT nextval('accreditation_cycle_id_seq')").query(Long.class).single();
        String no = "AC-%05d".formatted(id);
        db.sql("""
                INSERT INTO accreditation_cycle (id, cycle_no, framework, title, academic_year_id, department_id, period_from, period_to, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, no, req.framework(), req.title().trim(), req.academicYearId(), req.departmentId(), req.periodFrom(), req.periodTo(), CurrentUser.username()).update();
        audit.record("CREATE", "ACCREDITATION_CYCLE", id, no + " " + req.framework());
        return cycle(id);
    }

    public List<Map<String, Object>> cycles() {
        return db.sql(CYCLE_SQL + "\nORDER BY c.id DESC").query().listOfRows();
    }

    public Map<String, Object> cycle(Long id) {
        Map<String, Object> c = new LinkedHashMap<>(cycleRow(id));
        c.put("metrics", db.sql(METRIC_SQL + "\nWHERE m.cycle_id = ? ORDER BY m.code").param(id).query().listOfRows().stream().map(this::withTrace).toList());
        return c;
    }

    @Transactional
    public Map<String, Object> addMetric(Long cycleId, AccreditationRequests.Metric req) {
        Map<String, Object> c = lockCycle(cycleId);
        open(c);
        var owner = db.sql("SELECT user_type, active FROM app_user WHERE id = ?").param(req.ownerId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("User", req.ownerId()));
        if (!Boolean.TRUE.equals(owner.get("active")) || "STUDENT".equals(owner.get("user_type")) || "EXTERNAL".equals(owner.get("user_type")))
            throw new BusinessException("A metric owner must be an active member of staff or faculty.");
        if (db.sql("SELECT count(*) FROM accreditation_metric WHERE cycle_id = ? AND upper(code) = upper(?)").params(cycleId, req.code().trim()).query(Long.class).single() > 0)
            throw new BusinessException("Metric " + req.code() + " is already in this cycle.");
        String unit = "MANUAL".equals(req.source()) ? Optional.ofNullable(req.unit()).filter(u -> !u.isBlank()).orElse("count") : UNITS.get(req.source());
        Long id = db.sql("INSERT INTO accreditation_metric (cycle_id, code, title, source, unit, owner_id) VALUES (?, ?, ?, ?, ?, ?) RETURNING id")
                .params(cycleId, req.code().trim(), req.title().trim(), req.source(), unit, req.ownerId()).query(Long.class).single();
        event(id, "ADDED", null, req.source());
        return metric(id);
    }

    @Transactional
    public Map<String, Object> submitCycle(Long id) {
        Map<String, Object> c = lockCycle(id);
        open(c);
        var counts = db.sql("SELECT count(*) AS total, count(*) FILTER (WHERE status = 'APPROVED') AS approved FROM accreditation_metric WHERE cycle_id = ?").param(id).query().singleRow();
        long total = ((Number) counts.get("total")).longValue(), approved = ((Number) counts.get("approved")).longValue();
        if (total == 0) throw new BusinessException("The cycle has no metrics.");
        if (approved < total) throw new BusinessException((total - approved) + " of " + total + " metrics are not approved yet.");
        db.sql("UPDATE accreditation_cycle SET status = 'SUBMITTED', submitted_at = now() WHERE id = ?").param(id).update();
        audit.record("SUBMIT", "ACCREDITATION_CYCLE", id, (String) c.get("cycleNo"));
        return cycle(id);
    }

    /** The submission pack: every metric with its value, evidence, trace and approval history. */
    public Map<String, Object> report(Long id) {
        Map<String, Object> c = cycle(id);
        List<Map<String, Object>> metrics = new ArrayList<>();
        for (Object o : (List<?>) c.get("metrics")) {
            @SuppressWarnings("unchecked") Map<String, Object> m = new LinkedHashMap<>((Map<String, Object>) o);
            Long mid = num(m.get("id"));
            m.put("evidence", evidence(mid));
            m.put("history", history(mid));
            metrics.add(m);
        }
        c.put("metrics", metrics);
        return c;
    }

    // ---- metrics

    public List<Map<String, Object>> mine() {
        return db.sql(METRIC_SQL + "\nWHERE m.owner_id = ? ORDER BY c.id DESC, m.code").param(myId()).query().listOfRows().stream().map(this::withTrace).toList();
    }

    public Map<String, Object> metric(Long id) {
        Map<String, Object> m = withTrace(row(id));
        if (!isReader() && !Objects.equals(num(m.get("ownerId")), myId())) throw new AccessDeniedException("You do not own this metric.");
        m.put("evidence", evidence(id));
        m.put("history", history(id));
        return m;
    }

    @Transactional
    public Map<String, Object> compute(Long id) {
        Map<String, Object> m = lockEditable(id, true);
        String source = (String) m.get("source");
        if ("MANUAL".equals(source)) throw new BusinessException("A manual metric is entered by its owner, not computed.");
        Map<String, Object> c = cycleRow(num(m.get("cycleId")));
        Map<String, Object> r = calculate(source, c);
        if (r.get("value") == null) throw new BusinessException(noData(source));
        db.sql("UPDATE accreditation_metric SET value = ?, trace = CAST(? AS jsonb), computed_at = now() WHERE id = ?").params(r.get("value"), r.get("trace"), id).update();
        event(id, "COMPUTED", (BigDecimal) r.get("value"), null);
        return metric(id);
    }

    @Transactional
    public Map<String, Object> enter(Long id, AccreditationRequests.Value req) {
        Map<String, Object> m = lockEditable(id, false);
        if (!"MANUAL".equals(m.get("source"))) throw new BusinessException("This metric is computed from ERP records; its value cannot be typed in.");
        if ("%".equals(m.get("unit")) && req.value().compareTo(BigDecimal.valueOf(100)) > 0) throw new BusinessException("A percentage cannot exceed 100.");
        db.sql("UPDATE accreditation_metric SET value = ?, computed_at = now() WHERE id = ?").params(req.value(), id).update();
        event(id, "ENTERED", req.value(), req.note());
        return metric(id);
    }

    @Transactional
    public Map<String, Object> addEvidence(Long id, AccreditationRequests.Evidence req) {
        lockEditable(id, true);
        db.sql("INSERT INTO metric_evidence (metric_id, title, reference, added_by) VALUES (?, ?, ?, ?)").params(id, req.title().trim(), req.reference().trim(), CurrentUser.username()).update();
        event(id, "EVIDENCE", null, req.title());
        return metric(id);
    }

    @Transactional
    public Map<String, Object> submitMetric(Long id) {
        Map<String, Object> m = lockEditable(id, false);
        if (m.get("value") == null) throw new BusinessException("Compute or enter a value before submitting.");
        if ("MANUAL".equals(m.get("source")) && evidence(id).isEmpty()) throw new BusinessException("A manual value needs at least one piece of evidence.");
        db.sql("UPDATE accreditation_metric SET status = 'SUBMITTED' WHERE id = ?").param(id).update();
        event(id, "SUBMITTED", (BigDecimal) m.get("value"), null);
        return metric(id);
    }

    @Transactional
    public Map<String, Object> review(Long id, AccreditationRequests.Review req) {
        Map<String, Object> m = lock(id);
        open(cycleRow(num(m.get("cycleId"))));
        if (!"SUBMITTED".equals(m.get("status"))) throw new BusinessException("Only a submitted metric can be reviewed; " + m.get("code") + " is " + m.get("status") + ".");
        if (Objects.equals(num(m.get("ownerId")), myId())) throw new AccessDeniedException("You cannot review a metric you own.");
        if (!req.approve() && (req.comment() == null || req.comment().isBlank())) throw new BusinessException("Say why the metric is returned.");
        String st = req.approve() ? "APPROVED" : "RETURNED";
        db.sql("UPDATE accreditation_metric SET status = ? WHERE id = ?").params(st, id).update();
        event(id, st, (BigDecimal) m.get("value"), req.comment());
        audit.record(st, "ACCREDITATION_METRIC", id, m.get("code") + " " + m.get("value"));
        return metric(id);
    }

    // ---- computations from ERP records

    private Map<String, Object> calculate(String source, Map<String, Object> c) {
        Object ay = c.get("academicYearId"), dept = c.get("departmentId");
        LocalDate from = LocalDate.parse((String) c.get("periodFrom")), to = LocalDate.parse((String) c.get("periodTo"));
        return switch (source) {
            case "PASS_PERCENTAGE" -> db.sql("""
                    WITH r AS (
                        SELECT r.id, r.grade_point, r.approval_id, e.code AS exam, ar.release_no
                        FROM student_result r JOIN exam e ON e.id = r.exam_id JOIN course co ON co.id = r.course_id JOIN award_release ar ON ar.id = r.release_id
                        WHERE r.status = 'CURRENT' AND e.academic_year_id = ? AND (CAST(? AS BIGINT) IS NULL OR co.department_id = ?))
                    SELECT CASE WHEN count(*) = 0 THEN NULL ELSE round(100.0 * count(*) FILTER (WHERE grade_point > 0) / count(*), 2) END AS value,
                           json_build_object('results', count(*), 'passed', count(*) FILTER (WHERE grade_point > 0), 'approvedMarks', count(DISTINCT approval_id),
                               'exams', (SELECT COALESCE(json_agg(x ORDER BY x.exam), '[]'::json) FROM
                                   (SELECT exam, count(*) AS results, array_agg(DISTINCT release_no) AS releases FROM r GROUP BY exam) x))::text AS trace
                    FROM r""").params(ay, dept, dept).query().singleRow();
            case "PLACEMENT_PERCENTAGE" -> db.sql("""
                    WITH a AS (
                        SELECT a.student_id, a.status, d.drive_no
                        FROM placement_application a JOIN placement_drive d ON d.id = a.drive_id
                        JOIN student_profile sp ON sp.student_id = a.student_id JOIN program p ON p.id = sp.program_id
                        WHERE d.kind = 'PLACEMENT' AND d.apply_by BETWEEN ? AND ? AND (CAST(? AS BIGINT) IS NULL OR p.department_id = ?))
                    SELECT round(100.0 * count(DISTINCT student_id) FILTER (WHERE status = 'ACCEPTED') / NULLIF(count(DISTINCT student_id), 0), 2) AS value,
                           json_build_object('applicants', count(DISTINCT student_id), 'placed', count(DISTINCT student_id) FILTER (WHERE status = 'ACCEPTED'),
                               'drives', (SELECT COALESCE(json_agg(x ORDER BY x.drive), '[]'::json) FROM
                                   (SELECT drive_no AS drive, count(*) AS applied, count(*) FILTER (WHERE status = 'ACCEPTED') AS accepted FROM a GROUP BY drive_no) x))::text AS trace
                    FROM a""").params(from, to, dept, dept).query().singleRow();
            case "INTERNSHIPS_COMPLETED" -> db.sql("""
                    WITH i AS (
                        SELECT i.id, i.organisation, sp.roll_no, i.grade
                        FROM internship i JOIN student_profile sp ON sp.student_id = i.student_id JOIN program p ON p.id = sp.program_id
                        WHERE i.status = 'COMPLETED' AND i.ends_on BETWEEN ? AND ? AND (CAST(? AS BIGINT) IS NULL OR p.department_id = ?))
                    SELECT CAST(count(*) AS NUMERIC(16,2)) AS value,
                           json_build_object('internships', (SELECT COALESCE(json_agg(json_build_object('id', id, 'organisation', organisation, 'rollNo', roll_no, 'grade', grade) ORDER BY id), '[]'::json) FROM i))::text AS trace
                    FROM i""").params(from, to, dept, dept).query().singleRow();
            case "RESEARCH_GRANTS" -> db.sql("""
                    WITH p AS (
                        SELECT p.project_no, p.sanctioned, p.funding_agency, (SELECT COALESCE(sum(spent), 0) FROM budget_head b WHERE b.project_id = p.id) AS spent
                        FROM research_project p
                        WHERE p.status IN ('APPROVED','CLOSED') AND p.starts_on BETWEEN ? AND ? AND (CAST(? AS BIGINT) IS NULL OR p.department_id = ?))
                    SELECT CAST(COALESCE(sum(sanctioned), 0) AS NUMERIC(16,2)) AS value,
                           json_build_object('projects', (SELECT COALESCE(json_agg(json_build_object('projectNo', project_no, 'agency', funding_agency, 'sanctioned', sanctioned, 'spent', spent) ORDER BY project_no), '[]'::json) FROM p))::text AS trace
                    FROM p""").params(from, to, dept, dept).query().singleRow();
            case "VERIFIED_PUBLICATIONS" -> db.sql("""
                    WITH o AS (
                        SELECT o.kind, o.indexing, o.identifier
                        FROM research_output o JOIN app_user u ON u.id = o.author_id
                        WHERE o.status = 'VERIFIED' AND o.year BETWEEN ? AND ? AND (CAST(? AS BIGINT) IS NULL OR u.department_id = ?))
                    SELECT CAST(count(*) AS NUMERIC(16,2)) AS value,
                           json_build_object('byKind', (SELECT COALESCE(json_object_agg(kind, n), '{}'::json) FROM (SELECT kind, count(*) AS n FROM o GROUP BY kind) k),
                               'identifiers', (SELECT COALESCE(json_agg(identifier ORDER BY identifier), '[]'::json) FROM o WHERE identifier IS NOT NULL))::text AS trace
                    FROM o""").params(from.getYear(), to.getYear(), dept, dept).query().singleRow();
            case "OUTREACH_ACTIVITIES" -> db.sql("""
                    WITH a AS (
                        SELECT a.id, a.activity_no, a.kind, (SELECT count(*) FROM outreach_participant p WHERE p.activity_id = a.id) AS students,
                               (SELECT COALESCE(sum(hours), 0) FROM outreach_participant p WHERE p.activity_id = a.id) AS hours
                        FROM outreach_activity a
                        WHERE a.status = 'VERIFIED' AND a.held_on BETWEEN ? AND ? AND (CAST(? AS BIGINT) IS NULL OR a.department_id = ?))
                    SELECT CAST(count(*) AS NUMERIC(16,2)) AS value,
                           json_build_object('participations', COALESCE(sum(students), 0), 'hours', COALESCE(sum(hours), 0),
                               'activities', (SELECT COALESCE(json_agg(json_build_object('activityNo', activity_no, 'kind', kind, 'students', students, 'hours', hours) ORDER BY activity_no), '[]'::json) FROM a))::text AS trace
                    FROM a""").params(from, to, dept, dept).query().singleRow();
            default -> throw new BusinessException("Unknown source " + source);
        };
    }

    private static String noData(String source) {
        return switch (source) {
            case "PASS_PERCENTAGE" -> "There are no published results for this academic year yet.";
            case "PLACEMENT_PERCENTAGE" -> "No student applied to a placement drive in this period.";
            default -> "There is nothing to compute yet.";
        };
    }

    // ---- helpers

    private Map<String, Object> lockEditable(Long id, boolean iqacMayAct) {
        Map<String, Object> m = lock(id);
        open(cycleRow(num(m.get("cycleId"))));
        boolean owner = Objects.equals(num(m.get("ownerId")), myId());
        boolean iqac = iqacMayAct && CurrentUser.roles().stream().anyMatch(IQAC::contains);
        if (!owner && !iqac) throw new AccessDeniedException("Only the metric's owner can do this.");
        if (!Set.of("PENDING", "RETURNED").contains(m.get("status"))) throw new BusinessException("Metric " + m.get("code") + " is " + m.get("status") + " and cannot be changed.");
        return m;
    }

    private void open(Map<String, Object> c) {
        if (!"OPEN".equals(c.get("status"))) throw new BusinessException(c.get("cycleNo") + " has been submitted; nothing in it can change.");
    }

    private Map<String, Object> lock(Long id) {
        db.sql("SELECT id FROM accreditation_metric WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return row(id);
    }

    private Map<String, Object> lockCycle(Long id) {
        db.sql("SELECT id FROM accreditation_cycle WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return cycleRow(id);
    }

    private Map<String, Object> cycleRow(Long id) {
        return db.sql(CYCLE_SQL + "\nWHERE c.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Cycle", id));
    }

    private Map<String, Object> row(Long id) {
        return db.sql(METRIC_SQL + "\nWHERE m.id = ?").param(id).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Metric", id));
    }

    private Map<String, Object> withTrace(Map<String, Object> m) {
        Map<String, Object> out = new LinkedHashMap<>(m);
        Object t = out.get("trace");
        try {
            out.put("trace", t == null ? null : json.readValue(t.toString(), new TypeReference<Map<String, Object>>() {}));
        } catch (Exception e) {
            out.put("trace", null);
        }
        return out;
    }

    private List<Map<String, Object>> evidence(Long id) {
        return db.sql("SELECT title, reference, added_by AS \"addedBy\", created_at AS \"at\" FROM metric_evidence WHERE metric_id = ? ORDER BY id").param(id).query().listOfRows();
    }

    private List<Map<String, Object>> history(Long id) {
        return db.sql("SELECT event, value, comment, created_by AS \"by\", created_at AS \"at\" FROM metric_event WHERE metric_id = ? ORDER BY id").param(id).query().listOfRows();
    }

    private void event(Long id, String event, BigDecimal value, String comment) {
        db.sql("INSERT INTO metric_event (metric_id, event, value, comment, created_by) VALUES (?, ?, ?, ?, ?)").params(id, event, value, comment, CurrentUser.username()).update();
    }

    private boolean isReader() {
        return CurrentUser.roles().stream().anyMatch(READERS::contains);
    }

    private Long myId() {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single();
    }

    private static Long num(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static final String CYCLE_SQL = """
            SELECT c.id, c.cycle_no AS "cycleNo", c.framework, c.title, c.academic_year_id AS "academicYearId", ay.code AS "academicYear",
                   c.department_id AS "departmentId", d.name AS department, to_char(c.period_from, 'YYYY-MM-DD') AS "periodFrom",
                   to_char(c.period_to, 'YYYY-MM-DD') AS "periodTo", c.status, c.submitted_at AS "submittedAt",
                   (SELECT count(*) FROM accreditation_metric m WHERE m.cycle_id = c.id) AS "metricCount",
                   (SELECT count(*) FROM accreditation_metric m WHERE m.cycle_id = c.id AND m.status = 'APPROVED') AS "approvedCount"
            FROM accreditation_cycle c JOIN academic_year ay ON ay.id = c.academic_year_id LEFT JOIN department d ON d.id = c.department_id""";

    private static final String METRIC_SQL = """
            SELECT m.id, m.cycle_id AS "cycleId", c.cycle_no AS "cycleNo", m.code, m.title, m.source, m.unit, m.owner_id AS "ownerId", u.full_name AS "ownerName",
                   m.status, m.value, m.trace::text AS trace, m.computed_at AS "computedAt",
                   (SELECT count(*) FROM metric_evidence e WHERE e.metric_id = m.id) AS "evidenceCount"
            FROM accreditation_metric m JOIN accreditation_cycle c ON c.id = m.cycle_id JOIN app_user u ON u.id = m.owner_id""";
}
