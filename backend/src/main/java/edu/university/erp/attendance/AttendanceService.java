package edu.university.erp.attendance;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * M06 Attendance and Mentoring.
 * Contract: attendance is taken once per scheduled class (M05) and date, on the slot's weekday, by the faculty
 * member who teaches it, for exactly the students on the published roster (M04). Attendance % counts PRESENT and
 * LATE as attended and leaves EXCUSED out. Students below the threshold (default 75%) are flagged to their mentor.
 */
@Service
public class AttendanceService {
    private final JdbcClient db;
    private final AuditService audit;
    private final BigDecimal threshold;

    public AttendanceService(JdbcClient db, AuditService audit, @Value("${erp.attendance.threshold:75}") BigDecimal threshold) {
        this.db = db;
        this.audit = audit;
        this.threshold = threshold;
    }

    @Transactional
    public Map<String, Object> take(Long slotId, AttendanceRequests.Take req) {
        Map<String, Object> slot = db.sql("""
                SELECT s.id, s.offering_id AS "offeringId", s.day_of_week AS "dayOfWeek", u.username AS faculty, c.code AS "courseCode"
                FROM timetable_slot s JOIN app_user u ON u.id = s.faculty_id
                JOIN course_offering o ON o.id = s.offering_id JOIN course c ON c.id = o.course_id WHERE s.id = ?""")
                .param(slotId).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Timetable slot", slotId));
        String me = CurrentUser.username();
        if (!me.equals(slot.get("faculty")) && !CurrentUser.roles().contains("ADMIN"))
            throw new AccessDeniedException("Only the faculty member who teaches this class can take attendance.");
        if (req.date().isAfter(LocalDate.now())) throw new BusinessException("Attendance cannot be taken for a future date.");
        if (req.date().getDayOfWeek().getValue() != (Integer) slot.get("dayOfWeek"))
            throw new BusinessException(slot.get("courseCode") + " is not scheduled on " + req.date() + " (" + req.date().getDayOfWeek() + ").");
        if (db.sql("SELECT count(*) FROM class_meeting WHERE slot_id = ? AND meeting_date = ?").params(slotId, req.date()).query(Long.class).single() > 0)
            throw new BusinessException("Attendance for " + slot.get("courseCode") + " on " + req.date() + " is already recorded.");

        Set<Long> roster = new HashSet<>(db.sql("SELECT student_id FROM course_registration WHERE offering_id = ?")
                .param(slot.get("offeringId")).query(Long.class).list());
        Map<Long, String> marks = new LinkedHashMap<>();
        for (var e : req.entries())
            if (marks.put(e.studentId(), e.status()) != null) throw new BusinessException("Student " + e.studentId() + " is listed twice.");
        Set<Long> extra = new TreeSet<>(marks.keySet()); extra.removeAll(roster);
        if (!extra.isEmpty()) throw new BusinessException("Not on the roster of " + slot.get("courseCode") + ": " + extra + ".");
        Set<Long> missing = new TreeSet<>(roster); missing.removeAll(marks.keySet());
        if (!missing.isEmpty()) throw new BusinessException("Mark every student on the roster; missing: " + missing + ".");

        Long meeting = db.sql("INSERT INTO class_meeting (slot_id, meeting_date, taken_by) VALUES (?, ?, ?) RETURNING id")
                .params(slotId, req.date(), me).query(Long.class).single();
        marks.forEach((student, status) -> db.sql("INSERT INTO attendance_record (meeting_id, student_id, status, marked_by) VALUES (?, ?, ?, ?)")
                .params(meeting, student, status, me).update());
        Map<String, Long> counts = marks.values().stream().collect(Collectors.groupingBy(s -> s, TreeMap::new, Collectors.counting()));
        audit.record("TAKE", "ATTENDANCE", meeting, slot.get("courseCode") + " " + req.date() + " " + counts);
        return Map.of("meetingId", meeting, "slotId", slotId, "date", req.date(), "counts", counts);
    }

    /** Per roster student: classes held, attended, percentage, below-threshold flag and mentor. */
    public Map<String, Object> summary(Long offeringId) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("offeringId", offeringId);
        out.put("threshold", threshold);
        out.put("classesHeld", db.sql("SELECT count(*) FROM class_meeting m JOIN timetable_slot s ON s.id = m.slot_id WHERE s.offering_id = ?")
                .param(offeringId).query(Long.class).single());
        out.put("students", flag(db.sql(STATS_SQL.formatted("WHERE r.offering_id = ?") + " ORDER BY sp.roll_no").param(offeringId).query().listOfRows()));
        return out;
    }

    /** The signed-in student's attendance per course. */
    public List<Map<String, Object>> mine() {
        return flag(db.sql(STATS_SQL.formatted("WHERE r.student_id = (SELECT id FROM app_user WHERE username = ?)") + " ORDER BY c.code")
                .param(CurrentUser.username()).query().listOfRows());
    }

    /** The signed-in mentor's mentees, with every course where they are below the threshold. */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> mentees() {
        List<Map<String, Object>> rows = flag(db.sql(STATS_SQL.formatted("""
                 WHERE r.student_id IN (SELECT student_id FROM mentor_assignment
                                        WHERE mentor_id = (SELECT id FROM app_user WHERE username = ?))""") + " ORDER BY sp.roll_no, c.code").param(CurrentUser.username()).query().listOfRows());
        Map<Object, Map<String, Object>> byStudent = new LinkedHashMap<>();
        for (var r : rows) {
            var s = byStudent.computeIfAbsent(r.get("studentId"), k -> new LinkedHashMap<>(Map.of(
                    "studentId", r.get("studentId"), "rollNo", r.get("rollNo"), "fullName", r.get("fullName"), "flagged", new ArrayList<>())));
            if (Boolean.TRUE.equals(r.get("belowThreshold")))
                ((List<Object>) s.get("flagged")).add(Map.of("courseCode", r.get("courseCode"), "percentage", r.get("percentage")));
        }
        return new ArrayList<>(byStudent.values());
    }

    @Transactional
    public Map<String, Object> assignMentor(AttendanceRequests.Mentor req) {
        if (db.sql("SELECT count(*) FROM student_profile WHERE student_id = ?").param(req.studentId()).query(Long.class).single() == 0)
            throw new NotFoundException("Student record", req.studentId());
        if (db.sql("""
                SELECT count(*) FROM app_user u JOIN app_user_role ur ON ur.user_id = u.id JOIN app_role r ON r.id = ur.role_id
                WHERE u.id = ? AND u.active AND r.code = 'FACULTY'""").param(req.mentorId()).query(Long.class).single() == 0)
            throw new BusinessException("User " + req.mentorId() + " is not an active faculty member.");
        db.sql("""
                INSERT INTO mentor_assignment (student_id, mentor_id, assigned_by) VALUES (?, ?, ?)
                ON CONFLICT (student_id) DO UPDATE SET mentor_id = EXCLUDED.mentor_id, assigned_by = EXCLUDED.assigned_by, assigned_at = now()""")
                .params(req.studentId(), req.mentorId(), CurrentUser.username()).update();
        audit.record("ASSIGN_MENTOR", "STUDENT_PROFILE", req.studentId(), "mentor " + req.mentorId());
        return Map.of("studentId", req.studentId(), "mentorId", req.mentorId());
    }

    private List<Map<String, Object>> flag(List<Map<String, Object>> rows) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (var r : rows) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            long counted = ((Number) r.get("counted")).longValue(), attended = ((Number) r.get("attended")).longValue();
            BigDecimal pct = counted == 0 ? null : BigDecimal.valueOf(attended * 100).divide(BigDecimal.valueOf(counted), 2, RoundingMode.HALF_UP);
            m.put("percentage", pct);
            m.put("belowThreshold", pct != null && pct.compareTo(threshold) < 0);
            out.add(m);
        }
        return out;
    }

    private static final String STATS_SQL = """
            SELECT r.student_id AS "studentId", sp.roll_no AS "rollNo", u.full_name AS "fullName",
                   r.offering_id AS "offeringId", c.code AS "courseCode", c.title AS "courseTitle",
                   count(a.id) FILTER (WHERE a.status <> 'EXCUSED') AS counted,
                   count(a.id) FILTER (WHERE a.status IN ('PRESENT','LATE')) AS attended,
                   count(a.id) FILTER (WHERE a.status = 'ABSENT') AS absent,
                   mu.full_name AS "mentorName"
            FROM course_registration r JOIN student_profile sp ON sp.student_id = r.student_id JOIN app_user u ON u.id = r.student_id
            JOIN course_offering o ON o.id = r.offering_id JOIN course c ON c.id = o.course_id
            LEFT JOIN timetable_slot s ON s.offering_id = r.offering_id
            LEFT JOIN class_meeting m ON m.slot_id = s.id
            LEFT JOIN attendance_record a ON a.meeting_id = m.id AND a.student_id = r.student_id
            LEFT JOIN mentor_assignment ma ON ma.student_id = r.student_id LEFT JOIN app_user mu ON mu.id = ma.mentor_id
            %s GROUP BY r.student_id, sp.roll_no, u.full_name, r.offering_id, c.code, c.title, mu.full_name""";
}
