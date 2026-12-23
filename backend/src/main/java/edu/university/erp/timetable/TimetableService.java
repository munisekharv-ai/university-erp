package edu.university.erp.timetable;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * M05 Timetable and Resource Scheduling.
 * Contract: a class is scheduled only for a published roster (M04), taught by an active FACULTY user, in an active
 * room large enough for the roster. Within an academic year and term (odd or even semesters) no faculty member
 * or room is booked twice at overlapping times (checked here, with a database trigger as backstop).
 */
@Service
public class TimetableService {
    private final JdbcClient db;
    private final AuditService audit;

    public TimetableService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    @Transactional
    public Map<String, Object> createRoom(TimetableRequests.Room req) {
        String code = req.code().trim().toUpperCase();
        if (db.sql("SELECT count(*) FROM room WHERE code = ?").param(code).query(Long.class).single() > 0)
            throw new BusinessException("Room " + code + " already exists.");
        Long id = db.sql("INSERT INTO room (code, name, capacity) VALUES (?, ?, ?) RETURNING id")
                .params(code, req.name().trim(), req.capacity()).query(Long.class).single();
        audit.record("CREATE", "ROOM", id, code + " capacity " + req.capacity());
        return db.sql("SELECT id, code, name, capacity, active FROM room WHERE id = ?").param(id).query().singleRow();
    }

    public List<Map<String, Object>> rooms() {
        return db.sql("SELECT id, code, name, capacity, active FROM room ORDER BY code").query().listOfRows();
    }

    @Transactional
    public Map<String, Object> schedule(TimetableRequests.Slot req) {
        Map<String, Object> off = db.sql("""
                SELECT o.id, o.status, o.academic_year_id AS "yearId", o.semester, c.code AS "courseCode",
                       (SELECT count(*) FROM course_registration r WHERE r.offering_id = o.id) AS registered
                FROM course_offering o JOIN course c ON c.id = o.course_id WHERE o.id = ?""")
                .param(req.offeringId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Offering", req.offeringId()));
        if (!"PUBLISHED".equals(off.get("status")))
            throw new BusinessException("Publish the roster of " + off.get("courseCode") + " before scheduling it.");
        if (db.sql("""
                SELECT count(*) FROM app_user u JOIN app_user_role ur ON ur.user_id = u.id JOIN app_role r ON r.id = ur.role_id
                WHERE u.id = ? AND u.active AND r.code = 'FACULTY'""").param(req.facultyId()).query(Long.class).single() == 0)
            throw new BusinessException("User " + req.facultyId() + " is not an active faculty member.");
        // M11 contract: a faculty member with an employee record must be ACTIVE to be scheduled.
        db.sql("SELECT status FROM employee_record WHERE user_id = ?").param(req.facultyId()).query(String.class).optional()
                .filter(st -> !"ACTIVE".equals(st))
                .ifPresent(st -> { throw new BusinessException("Faculty member " + req.facultyId() + " is " + st + " in HR records and cannot be scheduled."); });
        Map<String, Object> room = db.sql("SELECT code, capacity, active FROM room WHERE id = ?").param(req.roomId())
                .query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Room", req.roomId()));
        if (!Boolean.TRUE.equals(room.get("active"))) throw new BusinessException("Room " + room.get("code") + " is inactive.");
        long registered = ((Number) off.get("registered")).longValue();
        if (((Number) room.get("capacity")).longValue() < registered)
            throw new BusinessException("Room " + room.get("code") + " seats " + room.get("capacity") + " but the roster has " + registered + " students.");
        if (!req.endTime().isAfter(req.startTime())) throw new BusinessException("The class must end after it starts.");

        db.sql("SELECT pg_advisory_xact_lock(hashtext('timetable'))").query().listOfRows();
        db.sql("""
                SELECT s.id, c.code AS "courseCode", to_char(s.start_time, 'HH24:MI') AS start_time, to_char(s.end_time, 'HH24:MI') AS end_time,
                       CASE WHEN s.faculty_id = ? THEN 'faculty member' ELSE 'room' END AS what
                FROM timetable_slot s JOIN course_offering o ON o.id = s.offering_id JOIN course c ON c.id = o.course_id
                WHERE s.day_of_week = ? AND o.academic_year_id = ? AND o.semester % 2 = ? % 2
                  AND (s.faculty_id = ? OR s.room_id = ?) AND s.start_time < ? AND ? < s.end_time LIMIT 1""")
                .params(req.facultyId(), req.dayOfWeek(), off.get("yearId"), off.get("semester"), req.facultyId(), req.roomId(),
                        req.endTime(), req.startTime())
                .query().listOfRows().stream().findFirst().ifPresent(c -> {
                    throw new BusinessException("Clash: the " + c.get("what") + " is already booked for " + c.get("courseCode")
                            + " " + c.get("start_time") + "–" + c.get("end_time") + " that day.");
                });
        Long id = db.sql("""
                INSERT INTO timetable_slot (offering_id, faculty_id, room_id, day_of_week, start_time, end_time, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(req.offeringId(), req.facultyId(), req.roomId(), req.dayOfWeek(), req.startTime(), req.endTime(), CurrentUser.username())
                .query(Long.class).single();
        audit.record("CREATE", "TIMETABLE_SLOT", id, off.get("courseCode") + " day " + req.dayOfWeek() + " " + req.startTime() + "-" + req.endTime()
                + ", faculty " + req.facultyId() + ", room " + room.get("code"));
        return slot(id);
    }

    /** Active FACULTY users with their HR status (null when they have no employee record yet). */
    public List<Map<String, Object>> faculty() {
        return db.sql("""
                SELECT u.id, u.username, u.full_name AS "fullName", e.employee_no AS "employeeNo", e.status AS "hrStatus"
                FROM app_user u JOIN app_user_role ur ON ur.user_id = u.id JOIN app_role r ON r.id = ur.role_id
                LEFT JOIN employee_record e ON e.user_id = u.id
                WHERE r.code = 'FACULTY' AND u.active ORDER BY u.full_name""").query().listOfRows();
    }

    @Transactional
    public void remove(Long id) {
        Map<String, Object> s = slot(id);
        if (db.sql("SELECT count(*) FROM class_meeting WHERE slot_id = ?").param(id).query(Long.class).single() > 0)
            throw new BusinessException("Attendance has been taken for this class; it cannot be removed.");
        db.sql("DELETE FROM timetable_slot WHERE id = ?").param(id).update();
        audit.record("DELETE", "TIMETABLE_SLOT", id, s.get("courseCode") + " day " + s.get("dayOfWeek"));
    }

    public Map<String, Object> slot(Long id) {
        return db.sql(SLOT_SQL + " WHERE s.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Timetable slot", id));
    }

    public List<Map<String, Object>> slots(Long offeringId, Long facultyId) {
        return db.sql(SLOT_SQL + "\n" + """
                 WHERE (CAST(? AS BIGINT) IS NULL OR s.offering_id = ?) AND (CAST(? AS BIGINT) IS NULL OR s.faculty_id = ?)
                 ORDER BY s.day_of_week, s.start_time""")
                .params(offeringId, offeringId, facultyId, facultyId).query().listOfRows();
    }

    /** Faculty: classes they teach. Students: classes of the offerings they are registered in. */
    public List<Map<String, Object>> mine() {
        Long me = db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single();
        return db.sql(SLOT_SQL + "\n" + """
                 WHERE s.faculty_id = ? OR s.offering_id IN (SELECT offering_id FROM course_registration WHERE student_id = ?)
                 ORDER BY s.day_of_week, s.start_time""").params(me, me).query().listOfRows();
    }

    static final String SLOT_SQL = """
            SELECT s.id, s.offering_id AS "offeringId", c.code AS "courseCode", c.title AS "courseTitle", o.section, o.semester,
                   y.code AS "academicYear", s.faculty_id AS "facultyId", f.full_name AS "facultyName",
                   s.room_id AS "roomId", rm.code AS "roomCode", s.day_of_week AS "dayOfWeek",
                   to_char(s.start_time, 'HH24:MI') AS "startTime", to_char(s.end_time, 'HH24:MI') AS "endTime",
                   (SELECT count(*) FROM course_registration r WHERE r.offering_id = o.id) AS students
            FROM timetable_slot s JOIN course_offering o ON o.id = s.offering_id JOIN course c ON c.id = o.course_id
            JOIN academic_year y ON y.id = o.academic_year_id JOIN app_user f ON f.id = s.faculty_id JOIN room rm ON rm.id = s.room_id""";
}
