package edu.university.erp.lms;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * M07 Learning Management Integration. The LMS is simulated in staging by the lms_* tables.
 * Contract: for a published roster (M04), the LMS course holds exactly the roster students as STUDENT and the
 * faculty scheduled to teach it (M05) as INSTRUCTOR. Sync adds, reactivates or drops enrolments to match,
 * never deletes them, logs every run, and changes nothing when run again.
 */
@Service
public class LmsService {
    private final JdbcClient db;
    private final AuditService audit;

    public LmsService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    @Transactional
    public Map<String, Object> sync(Long offeringId) {
        Map<String, Object> off = db.sql("""
                SELECT o.id, o.status, o.section, c.code AS "courseCode", y.code AS year
                FROM course_offering o JOIN course c ON c.id = o.course_id JOIN academic_year y ON y.id = o.academic_year_id WHERE o.id = ?""")
                .param(offeringId).query().listOfRows().stream().findFirst().orElseThrow(() -> new NotFoundException("Offering", offeringId));
        if (!"PUBLISHED".equals(off.get("status")))
            throw new BusinessException("Only a published roster is synced to the LMS; " + off.get("courseCode") + " section " + off.get("section") + " is still open.");
        db.sql("SELECT pg_advisory_xact_lock(hashtext('lms_sync'), ?::int)").param(offeringId.intValue()).query().listOfRows();
        String ref = "LMS-" + off.get("courseCode") + "-" + off.get("year") + "-" + off.get("section");
        Long course = db.sql("""
                INSERT INTO lms_course (offering_id, external_ref) VALUES (?, ?)
                ON CONFLICT (offering_id) DO UPDATE SET external_ref = lms_course.external_ref RETURNING id""")
                .params(offeringId, ref).query(Long.class).single();

        Set<String> desired = new HashSet<>();
        db.sql("SELECT student_id FROM course_registration WHERE offering_id = ?").param(offeringId).query(Long.class).list()
                .forEach(id -> desired.add(id + ":STUDENT"));
        db.sql("SELECT DISTINCT faculty_id FROM timetable_slot WHERE offering_id = ?").param(offeringId).query(Long.class).list()
                .forEach(id -> desired.add(id + ":INSTRUCTOR"));
        Map<String, String> current = new HashMap<>();
        for (var e : db.sql("SELECT user_id, lms_role, status FROM lms_enrollment WHERE lms_course_id = ?").param(course).query().listOfRows())
            current.put(e.get("user_id") + ":" + e.get("lms_role"), (String) e.get("status"));

        int added = 0, reactivated = 0, dropped = 0, unchanged = 0;
        for (String key : desired) {
            String[] k = key.split(":");
            String st = current.get(key);
            if (st == null) {
                db.sql("INSERT INTO lms_enrollment (lms_course_id, user_id, lms_role) VALUES (?, ?, ?)").params(course, Long.valueOf(k[0]), k[1]).update();
                added++;
            } else if ("DROPPED".equals(st)) {
                setStatus(course, k, "ACTIVE");
                reactivated++;
            } else unchanged++;
        }
        for (var e : current.entrySet())
            if (!desired.contains(e.getKey()) && "ACTIVE".equals(e.getValue())) {
                setStatus(course, e.getKey().split(":"), "DROPPED");
                dropped++;
            }
        db.sql("INSERT INTO lms_sync_run (lms_course_id, added, reactivated, dropped, unchanged, run_by) VALUES (?, ?, ?, ?, ?, ?)")
                .params(course, added, reactivated, dropped, unchanged, CurrentUser.username()).update();
        audit.record("SYNC", "LMS_COURSE", course, ref + ": +" + added + " ~" + reactivated + " -" + dropped + " =" + unchanged);
        Map<String, Object> out = new LinkedHashMap<>(course(offeringId));
        out.put("lastRun", Map.of("added", added, "reactivated", reactivated, "dropped", dropped, "unchanged", unchanged));
        return out;
    }

    public Map<String, Object> course(Long offeringId) {
        Map<String, Object> c = db.sql("SELECT id, offering_id AS \"offeringId\", external_ref AS \"externalRef\" FROM lms_course WHERE offering_id = ?")
                .param(offeringId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new BusinessException("Offering " + offeringId + " has not been synced to the LMS yet."));
        Map<String, Object> out = new LinkedHashMap<>(c);
        out.put("enrollments", db.sql("""
                SELECT e.user_id AS "userId", u.username, u.full_name AS "fullName", e.lms_role AS "role", e.status, e.updated_at AS "updatedAt"
                FROM lms_enrollment e JOIN app_user u ON u.id = e.user_id WHERE e.lms_course_id = ? ORDER BY e.lms_role, u.username""")
                .param(c.get("id")).query().listOfRows());
        out.put("runs", db.sql("""
                SELECT added, reactivated, dropped, unchanged, run_by AS "runBy", run_at AS "runAt"
                FROM lms_sync_run WHERE lms_course_id = ? ORDER BY id DESC LIMIT 10""").param(c.get("id")).query().listOfRows());
        return out;
    }

    private void setStatus(Long course, String[] key, String status) {
        db.sql("UPDATE lms_enrollment SET status = ?, updated_at = now() WHERE lms_course_id = ? AND user_id = ? AND lms_role = ?")
                .params(status, course, Long.valueOf(key[0]), key[1]).update();
    }
}
