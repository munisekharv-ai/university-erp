package edu.university.erp.campus;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/**
 * M14 Campus Services.
 * Contract, service requests: anyone signed in raises a request with a category, priority and location, optionally
 * naming an asset tag from the M12 register (not a disposed one). The due time comes from the SLA for its priority.
 * Campus services assigns it to a member of campus staff; only that assignee resolves it, with a note. The person who
 * raised it confirms (closed) or reopens it with a reason (assigned again to the same person). Requests can be
 * cancelled by their raiser until resolved. Every step is an append-only event.
 * Contract, facilities: staff request a booking; it may not overlap another requested or approved booking of the
 * same facility, nor exceed its capacity. Campus services approves or rejects; the booker can cancel.
 */
@Service
public class CampusService {
    private static final Set<String> DESK = Set.of("ADMIN", "CAMPUS");
    private final JdbcClient db;
    private final AuditService audit;

    public CampusService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    // ---- service requests

    @Transactional
    public Map<String, Object> raise(CampusRequests.NewRequest req) {
        Long assetId = null;
        if (req.assetTag() != null && !req.assetTag().isBlank()) {
            String tag = req.assetTag().trim().toUpperCase();
            var a = db.sql("SELECT id, status FROM asset WHERE tag = ?").param(tag).query().listOfRows().stream().findFirst()
                    .orElseThrow(() -> new NotFoundException("Asset", tag));
            if ("DISPOSED".equals(a.get("status"))) throw new BusinessException(tag + " was disposed; raise a procurement request instead.");
            assetId = ((Number) a.get("id")).longValue();
        }
        Long id = db.sql("SELECT nextval('service_request_id_seq')").query(Long.class).single();
        String no = "SR-%06d".formatted(id);
        db.sql("""
                INSERT INTO service_request (id, request_no, category, priority, location, description, asset_id, raised_by, due_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, now() + make_interval(hours => (SELECT hours_to_fix FROM service_sla WHERE priority = ?)))""")
                .params(id, no, req.category(), req.priority(), req.location().trim(), req.description().trim(), assetId, myId(), req.priority()).update();
        event(id, "RAISED", req.category() + "/" + req.priority() + " at " + req.location());
        audit.record("CREATE", "SERVICE_REQUEST", id, no + " " + req.category() + " " + req.priority());
        return request(id);
    }

    @Transactional
    public Map<String, Object> assign(Long id, Long assigneeId) {
        Map<String, Object> r = lock(id);
        String s = (String) r.get("status");
        if (!s.equals("OPEN") && !s.equals("ASSIGNED")) throw new BusinessException(r.get("requestNo") + " is " + s + " and cannot be assigned.");
        var u = db.sql("""
                SELECT u.full_name, u.active, EXISTS (SELECT 1 FROM app_user_role ur JOIN app_role ro ON ro.id = ur.role_id
                                                       WHERE ur.user_id = u.id AND ro.code = 'CAMPUS') AS campus
                FROM app_user u WHERE u.id = ?""").param(assigneeId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("User", assigneeId));
        if (!Boolean.TRUE.equals(u.get("campus")) || !Boolean.TRUE.equals(u.get("active")))
            throw new BusinessException(u.get("full_name") + " is not active campus services staff.");
        db.sql("UPDATE service_request SET assigned_to = ?, status = 'ASSIGNED', updated_at = now() WHERE id = ?").params(assigneeId, id).update();
        event(id, "ASSIGNED", "to " + u.get("full_name"));
        audit.record("ASSIGN", "SERVICE_REQUEST", id, r.get("requestNo") + " to user " + assigneeId);
        return request(id);
    }

    @Transactional
    public Map<String, Object> resolve(Long id, String resolution) {
        Map<String, Object> r = lock(id);
        if (!"ASSIGNED".equals(r.get("status"))) throw new BusinessException(r.get("requestNo") + " is " + r.get("status") + "; only an assigned request can be resolved.");
        if (!Objects.equals(myId(), num(r.get("assignedTo"))))
            throw new AccessDeniedException("Only the person assigned to " + r.get("requestNo") + " can resolve it.");
        db.sql("UPDATE service_request SET status = 'RESOLVED', resolved_at = now(), resolution = ?, updated_at = now() WHERE id = ?").params(resolution, id).update();
        event(id, "RESOLVED", resolution);
        audit.record("RESOLVE", "SERVICE_REQUEST", id, r.get("requestNo") + ": " + resolution);
        return request(id);
    }

    @Transactional
    public Map<String, Object> confirm(Long id) {
        Map<String, Object> r = lock(id);
        mustBeRaiser(r);
        if (!"RESOLVED".equals(r.get("status"))) throw new BusinessException(r.get("requestNo") + " is " + r.get("status") + ", not resolved.");
        db.sql("UPDATE service_request SET status = 'CLOSED', updated_at = now() WHERE id = ?").param(id).update();
        event(id, "CLOSED", "confirmed by the requester");
        audit.record("CLOSE", "SERVICE_REQUEST", id, (String) r.get("requestNo"));
        return request(id);
    }

    @Transactional
    public Map<String, Object> reopen(Long id, String reason) {
        Map<String, Object> r = lock(id);
        mustBeRaiser(r);
        if (!"RESOLVED".equals(r.get("status"))) throw new BusinessException(r.get("requestNo") + " is " + r.get("status") + "; only a resolved request can be reopened.");
        db.sql("""
                UPDATE service_request SET status = 'ASSIGNED', resolved_at = NULL, resolution = NULL, reopen_count = reopen_count + 1,
                       due_at = now() + make_interval(hours => (SELECT hours_to_fix FROM service_sla WHERE priority = service_request.priority)), updated_at = now()
                WHERE id = ?""").param(id).update();
        event(id, "REOPENED", reason);
        audit.record("REOPEN", "SERVICE_REQUEST", id, r.get("requestNo") + ": " + reason);
        return request(id);
    }

    @Transactional
    public Map<String, Object> cancel(Long id, String reason) {
        Map<String, Object> r = lock(id);
        if (!isDesk()) mustBeRaiser(r);
        String s = (String) r.get("status");
        if (!s.equals("OPEN") && !s.equals("ASSIGNED")) throw new BusinessException(r.get("requestNo") + " is " + s + " and cannot be cancelled.");
        db.sql("UPDATE service_request SET status = 'CANCELLED', updated_at = now() WHERE id = ?").param(id).update();
        event(id, "CANCELLED", reason);
        audit.record("CANCEL", "SERVICE_REQUEST", id, r.get("requestNo") + ": " + reason);
        return request(id);
    }

    public List<Map<String, Object>> requests(String status, boolean overdue) {
        return db.sql(REQUEST_SQL + "\nWHERE (CAST(? AS VARCHAR) IS NULL OR r.status = ?) AND (NOT ? OR (r.status IN ('OPEN','ASSIGNED') AND r.due_at < now())) ORDER BY r.due_at")
                .params(status, status, overdue).query().listOfRows();
    }

    public List<Map<String, Object>> mine() {
        return db.sql(REQUEST_SQL + "\nWHERE r.raised_by = ? ORDER BY r.id DESC").param(myId()).query().listOfRows();
    }

    public List<Map<String, Object>> assignedToMe() {
        return db.sql(REQUEST_SQL + "\nWHERE r.assigned_to = ? AND r.status = 'ASSIGNED' ORDER BY r.due_at").param(myId()).query().listOfRows();
    }

    public Map<String, Object> request(Long id) {
        Map<String, Object> r = new LinkedHashMap<>(row(id));
        Long me = myId();
        if (!isDesk() && !CurrentUser.roles().contains("AUDITOR") && !Objects.equals(me, num(r.get("raisedBy"))))
            throw new AccessDeniedException("You can see only the requests you raised.");
        r.put("history", db.sql("SELECT event, detail, created_by AS \"createdBy\", created_at AS \"createdAt\" FROM service_request_event WHERE request_id = ? ORDER BY id")
                .param(id).query().listOfRows());
        return r;
    }

    /** Active campus services staff, with how many requests each holds now, for assignment. */
    public List<Map<String, Object>> staff() {
        return db.sql("""
                SELECT u.id, u.full_name AS "fullName", u.username,
                       (SELECT count(*) FROM service_request r WHERE r.assigned_to = u.id AND r.status = 'ASSIGNED') AS "openRequests"
                FROM app_user u JOIN app_user_role ur ON ur.user_id = u.id JOIN app_role ro ON ro.id = ur.role_id
                WHERE ro.code = 'CAMPUS' AND u.active ORDER BY u.full_name""").query().listOfRows();
    }

    // ---- facilities

    @Transactional
    public Map<String, Object> createFacility(CampusRequests.Facility req) {
        String code = req.code().trim().toUpperCase();
        if (db.sql("SELECT count(*) FROM facility WHERE code = ?").param(code).query(Long.class).single() > 0)
            throw new BusinessException("Facility code " + code + " is already used.");
        Long id = db.sql("INSERT INTO facility (code, name, kind, capacity) VALUES (?, ?, ?, ?) RETURNING id")
                .params(code, req.name().trim(), req.kind(), req.capacity()).query(Long.class).single();
        audit.record("CREATE", "FACILITY", id, code + " " + req.name());
        return db.sql("SELECT id, code, name, kind, capacity, active FROM facility WHERE id = ?").param(id).query().singleRow();
    }

    public List<Map<String, Object>> facilities() {
        return db.sql("SELECT id, code, name, kind, capacity, active FROM facility ORDER BY code").query().listOfRows();
    }

    public List<Map<String, Object>> schedule(Long facilityId, LocalDate from, LocalDate to) {
        return db.sql(BOOKING_SQL + "\nWHERE b.facility_id = ? AND b.status IN ('REQUESTED','APPROVED') AND b.starts_at < ? AND b.ends_at > ? ORDER BY b.starts_at")
                .params(facilityId, to.plusDays(1).atStartOfDay(), from.atStartOfDay()).query().listOfRows();
    }

    @Transactional
    public Map<String, Object> book(CampusRequests.Booking req) {
        var f = db.sql("SELECT code, capacity, active FROM facility WHERE id = ?").param(req.facilityId()).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Facility", req.facilityId()));
        if (!Boolean.TRUE.equals(f.get("active"))) throw new BusinessException(f.get("code") + " is not in use.");
        if (!req.endsAt().isAfter(req.startsAt())) throw new BusinessException("The booking must end after it starts.");
        if (req.attendees() > ((Number) f.get("capacity")).intValue())
            throw new BusinessException(f.get("code") + " seats " + f.get("capacity") + "; " + req.attendees() + " attendees will not fit.");
        db.sql("SELECT pg_advisory_xact_lock(?)").param(req.facilityId()).query().listOfRows();
        clash(req.facilityId(), -1L, req.startsAt(), req.endsAt());
        Long id = db.sql("""
                INSERT INTO facility_booking (facility_id, booked_by, purpose, attendees, starts_at, ends_at) VALUES (?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(req.facilityId(), myId(), req.purpose().trim(), req.attendees(), req.startsAt(), req.endsAt()).query(Long.class).single();
        audit.record("CREATE", "FACILITY_BOOKING", id, f.get("code") + " " + req.startsAt() + "–" + req.endsAt());
        return booking(id);
    }

    @Transactional
    public Map<String, Object> decide(Long id, boolean approve, String note) {
        Map<String, Object> b = lockBooking(id);
        if (!"REQUESTED".equals(b.get("status"))) throw new BusinessException("Booking " + id + " is already " + b.get("status") + ".");
        String status = approve ? "APPROVED" : "REJECTED";
        db.sql("UPDATE facility_booking SET status = ?, decided_by = ?, decision_note = ? WHERE id = ?").params(status, CurrentUser.username(), note, id).update();
        audit.record(approve ? "APPROVE" : "REJECT", "FACILITY_BOOKING", id, note == null ? "" : note);
        return booking(id);
    }

    @Transactional
    public Map<String, Object> cancelBooking(Long id) {
        Map<String, Object> b = lockBooking(id);
        if (!isDesk() && !Objects.equals(myId(), num(b.get("bookedBy")))) throw new AccessDeniedException("You can cancel only your own bookings.");
        String s = (String) b.get("status");
        if (!s.equals("REQUESTED") && !s.equals("APPROVED")) throw new BusinessException("Booking " + id + " is already " + s + ".");
        db.sql("UPDATE facility_booking SET status = 'CANCELLED' WHERE id = ?").param(id).update();
        audit.record("CANCEL", "FACILITY_BOOKING", id, "was " + s);
        return booking(id);
    }

    public List<Map<String, Object>> bookings(String status) {
        return db.sql(BOOKING_SQL + "\nWHERE CAST(? AS VARCHAR) IS NULL OR b.status = ? ORDER BY b.starts_at").params(status, status).query().listOfRows();
    }

    // ---- helpers

    private void clash(Long facilityId, Long exceptId, java.time.LocalDateTime start, java.time.LocalDateTime end) {
        db.sql("""
                SELECT to_char(b.starts_at, 'YYYY-MM-DD HH24:MI') || '–' || to_char(b.ends_at, 'HH24:MI') || ' (' || b.purpose || ', ' || b.status || ')'
                FROM facility_booking b WHERE b.facility_id = ? AND b.id <> ? AND b.status IN ('REQUESTED','APPROVED') AND b.starts_at < ? AND ? < b.ends_at
                ORDER BY b.starts_at LIMIT 1""").params(facilityId, exceptId, end, start).query(String.class).optional()
                .ifPresent(c -> { throw new BusinessException("Clash: the facility is already booked " + c + "."); });
    }

    private Map<String, Object> booking(Long id) {
        return db.sql(BOOKING_SQL + "\nWHERE b.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Booking", id));
    }

    private Map<String, Object> lockBooking(Long id) {
        db.sql("SELECT id FROM facility_booking WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return booking(id);
    }

    private Map<String, Object> lock(Long id) {
        db.sql("SELECT id FROM service_request WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return row(id);
    }

    private Map<String, Object> row(Long id) {
        return db.sql(REQUEST_SQL + "\nWHERE r.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Service request", id));
    }

    private void mustBeRaiser(Map<String, Object> r) {
        if (!Objects.equals(myId(), num(r.get("raisedBy")))) throw new AccessDeniedException("Only the person who raised " + r.get("requestNo") + " can do this.");
    }

    private void event(Long id, String event, String detail) {
        db.sql("INSERT INTO service_request_event (request_id, event, detail, created_by) VALUES (?, ?, ?, ?)").params(id, event, detail, CurrentUser.username()).update();
    }

    private Long myId() {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single();
    }

    private static Long num(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static boolean isDesk() {
        return CurrentUser.roles().stream().anyMatch(DESK::contains);
    }

    private static final String REQUEST_SQL = """
            SELECT r.id, r.request_no AS "requestNo", r.category, r.priority, r.location, r.description, r.asset_id AS "assetId", a.tag AS "assetTag",
                   r.raised_by AS "raisedBy", ru.full_name AS "raisedByName", r.assigned_to AS "assignedTo", au.full_name AS "assignedToName", r.status,
                   r.due_at AS "dueAt", round(extract(epoch FROM (r.due_at - r.created_at)) / 3600) AS "slaHours",
                   (r.status IN ('OPEN','ASSIGNED') AND r.due_at < now()) AS "overdue",
                   r.resolved_at AS "resolvedAt", r.resolution, r.reopen_count AS "reopenCount", r.created_at AS "createdAt"
            FROM service_request r JOIN app_user ru ON ru.id = r.raised_by LEFT JOIN app_user au ON au.id = r.assigned_to LEFT JOIN asset a ON a.id = r.asset_id""";

    private static final String BOOKING_SQL = """
            SELECT b.id, b.facility_id AS "facilityId", f.code AS "facilityCode", b.booked_by AS "bookedBy", u.full_name AS "bookedByName", b.purpose, b.attendees,
                   to_char(b.starts_at, 'YYYY-MM-DD"T"HH24:MI') AS "startsAt", to_char(b.ends_at, 'YYYY-MM-DD"T"HH24:MI') AS "endsAt",
                   b.status, b.decided_by AS "decidedBy", b.decision_note AS "decisionNote"
            FROM facility_booking b JOIN facility f ON f.id = b.facility_id JOIN app_user u ON u.id = b.booked_by""";
}
