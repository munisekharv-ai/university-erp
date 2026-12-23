package edu.university.erp.hr;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M11 HR, Payroll and Faculty Management.
 * Contract: one employee record per FACULTY or STAFF account, with a unique employee number. An EXITED record is
 * final. M05 refuses to schedule a faculty member whose record is not ACTIVE; on exit, HR is told which classes
 * still name that person so they can be reassigned.
 */
@Service
public class HrService {
    private final JdbcClient db;
    private final AuditService audit;

    public HrService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    @Transactional
    public Map<String, Object> create(HrRequests.Create req) {
        String type = db.sql("SELECT user_type FROM app_user WHERE id = ?").param(req.userId()).query(String.class).optional()
                .orElseThrow(() -> new NotFoundException("User", req.userId()));
        if (!type.equals("FACULTY") && !type.equals("STAFF"))
            throw new BusinessException("Only faculty and staff accounts have employee records (user " + req.userId() + " is " + type + ").");
        if (db.sql("SELECT count(*) FROM employee_record WHERE user_id = ?").param(req.userId()).query(Long.class).single() > 0)
            throw new BusinessException("User " + req.userId() + " already has an employee record.");
        String no = req.employeeNo().trim().toUpperCase();
        if (db.sql("SELECT count(*) FROM employee_record WHERE employee_no = ?").param(no).query(Long.class).single() > 0)
            throw new BusinessException("Employee number " + no + " is already used.");
        db.sql("""
                INSERT INTO employee_record (user_id, employee_no, department_id, designation, employment_type, joined_on)
                VALUES (?, ?, ?, ?, ?, ?)""")
                .params(req.userId(), no, req.departmentId(), req.designation().trim(), req.employmentType(), req.joinedOn()).update();
        audit.record("CREATE", "EMPLOYEE_RECORD", req.userId(), no + " " + req.designation() + " (" + req.employmentType() + ")");
        return record(req.userId());
    }

    @Transactional
    public Map<String, Object> setStatus(Long userId, String status) {
        Map<String, Object> r = lock(userId);
        if ("EXITED".equals(r.get("status"))) throw new BusinessException("Employee " + r.get("employeeNo") + " has exited; the record is final.");
        db.sql("UPDATE employee_record SET status = ?, updated_at = now() WHERE user_id = ?").params(status, userId).update();
        audit.record("STATUS", "EMPLOYEE_RECORD", userId, r.get("status") + " -> " + status);
        return record(userId);
    }

    @Transactional
    public Map<String, Object> exit(Long userId, HrRequests.Exit req) {
        Map<String, Object> r = lock(userId);
        if ("EXITED".equals(r.get("status"))) throw new BusinessException("Employee " + r.get("employeeNo") + " has already exited.");
        java.time.LocalDate joined = db.sql("SELECT joined_on FROM employee_record WHERE user_id = ?").param(userId).query(java.time.LocalDate.class).single();
        if (req.exitedOn().isBefore(joined))
            throw new BusinessException("The exit date is before the joining date " + r.get("joinedOn") + ".");
        db.sql("UPDATE employee_record SET status = 'EXITED', exited_on = ?, exit_reason = ?, updated_at = now() WHERE user_id = ?")
                .params(req.exitedOn(), req.reason(), userId).update();
        audit.record("EXIT", "EMPLOYEE_RECORD", userId, r.get("employeeNo") + " on " + req.exitedOn() + ": " + req.reason());
        Map<String, Object> out = new LinkedHashMap<>(record(userId));
        out.put("classesToReassign", db.sql("""
                SELECT s.id AS "slotId", c.code AS "courseCode", o.section, s.day_of_week AS "dayOfWeek", to_char(s.start_time, 'HH24:MI') AS "startTime"
                FROM timetable_slot s JOIN course_offering o ON o.id = s.offering_id JOIN course c ON c.id = o.course_id
                WHERE s.faculty_id = ? ORDER BY s.day_of_week, s.start_time""").param(userId).query().listOfRows());
        return out;
    }

    public List<Map<String, Object>> list(Long departmentId, String status) {
        return db.sql(SQL + " WHERE (CAST(? AS BIGINT) IS NULL OR e.department_id = ?) AND (CAST(? AS VARCHAR) IS NULL OR e.status = ?) ORDER BY e.employee_no")
                .params(departmentId, departmentId, status, status).query().listOfRows();
    }

    /** Active FACULTY and STAFF accounts that do not have an employee record yet. */
    public List<Map<String, Object>> candidates() {
        return db.sql("""
                SELECT u.id, u.username, u.full_name AS "fullName", u.user_type AS "userType", u.department_id AS "departmentId"
                FROM app_user u WHERE u.active AND u.user_type IN ('FACULTY','STAFF')
                  AND NOT EXISTS (SELECT 1 FROM employee_record e WHERE e.user_id = u.id) ORDER BY u.full_name""").query().listOfRows();
    }

    public Map<String, Object> record(Long userId) {
        return db.sql(SQL + " WHERE e.user_id = ?").param(userId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Employee record", userId));
    }

    public Map<String, Object> mine() {
        return record(db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single());
    }

    private Map<String, Object> lock(Long userId) {
        db.sql("SELECT user_id FROM employee_record WHERE user_id = ? FOR UPDATE").param(userId).query().listOfRows();
        return record(userId);
    }

    private static final String SQL = """
            SELECT e.user_id AS "userId", e.employee_no AS "employeeNo", u.full_name AS "fullName", u.user_type AS "userType",
                   e.department_id AS "departmentId", d.code AS "departmentCode", e.designation, e.employment_type AS "employmentType",
                   e.joined_on AS "joinedOn", e.status, e.exited_on AS "exitedOn", e.exit_reason AS "exitReason"
            FROM employee_record e JOIN app_user u ON u.id = e.user_id JOIN department d ON d.id = e.department_id""";
}
