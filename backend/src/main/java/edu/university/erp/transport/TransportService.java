package edu.university.erp.transport;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import edu.university.erp.finance.FinanceService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * M20 Transport Management.
 * Contract: a route has ordered stops, a fee per semester and one vehicle; the vehicle's seats cap how many passes
 * the route can carry in a semester. An enrolled student applies for a route and stop; a student holds at most one
 * live pass per semester. When transport approves, M10 issues a separate TRANSPORT invoice for the route fee and the
 * pass is linked to it. The pass is ACTIVE only while that invoice is PAID; until then it is AWAITING_PAYMENT.
 * Cancelling a pass frees its seat (the invoice stays in M10; any refund is a finance decision).
 */
@Service
public class TransportService {
    private static final Set<String> DESK = Set.of("ADMIN", "TRANSPORT");
    private final JdbcClient db;
    private final AuditService audit;
    private final FinanceService finance;

    public TransportService(JdbcClient db, AuditService audit, FinanceService finance) {
        this.db = db;
        this.audit = audit;
        this.finance = finance;
    }

    // ---- vehicles and routes

    @Transactional
    public Map<String, Object> addVehicle(TransportRequests.Vehicle req) {
        String reg = req.regNo().replace(" ", "").toUpperCase();
        if (db.sql("SELECT count(*) FROM vehicle WHERE reg_no = ?").param(reg).query(Long.class).single() > 0)
            throw new BusinessException("Vehicle " + reg + " is already registered.");
        Long id = db.sql("INSERT INTO vehicle (reg_no, seats, driver) VALUES (?, ?, ?) RETURNING id").params(reg, req.seats(), req.driver()).query(Long.class).single();
        audit.record("CREATE", "VEHICLE", id, reg + ", " + req.seats() + " seats");
        return db.sql("SELECT id, reg_no AS \"regNo\", seats, driver, active FROM vehicle WHERE id = ?").param(id).query().singleRow();
    }

    public List<Map<String, Object>> vehicles() {
        return db.sql("SELECT id, reg_no AS \"regNo\", seats, driver, active FROM vehicle ORDER BY reg_no").query().listOfRows();
    }

    @Transactional
    public Map<String, Object> addRoute(TransportRequests.Route req) {
        String code = req.code().trim().toUpperCase();
        if (db.sql("SELECT count(*) FROM transport_route WHERE code = ?").param(code).query(Long.class).single() > 0)
            throw new BusinessException("Route " + code + " already exists.");
        Long id = db.sql("INSERT INTO transport_route (code, name, fee_per_semester) VALUES (?, ?, ?) RETURNING id")
                .params(code, req.name().trim(), req.feePerSemester()).query(Long.class).single();
        audit.record("CREATE", "TRANSPORT_ROUTE", id, code + " " + req.name() + " fee " + req.feePerSemester());
        return route(id);
    }

    @Transactional
    public Map<String, Object> addStop(Long routeId, TransportRequests.Stop req) {
        route(routeId);
        if (db.sql("SELECT count(*) FROM route_stop WHERE route_id = ? AND (seq = ? OR lower(name) = lower(?))").params(routeId, req.seq(), req.name().trim()).query(Long.class).single() > 0)
            throw new BusinessException("The route already has stop " + req.seq() + " or a stop named " + req.name() + ".");
        // pickup times must run in stop order
        if (db.sql("""
                SELECT count(*) FROM route_stop WHERE route_id = ? AND ((seq < ? AND pickup_time >= ?) OR (seq > ? AND pickup_time <= ?))""")
                .params(routeId, req.seq(), req.pickupTime(), req.seq(), req.pickupTime()).query(Long.class).single() > 0)
            throw new BusinessException("Pickup times must get later along the route.");
        db.sql("INSERT INTO route_stop (route_id, seq, name, pickup_time) VALUES (?, ?, ?, ?)").params(routeId, req.seq(), req.name().trim(), req.pickupTime()).update();
        audit.record("ADD_STOP", "TRANSPORT_ROUTE", routeId, req.seq() + " " + req.name() + " " + req.pickupTime());
        return route(routeId);
    }

    @Transactional
    public Map<String, Object> assignVehicle(Long routeId, Long vehicleId) {
        route(routeId);
        var v = db.sql("SELECT reg_no, active FROM vehicle WHERE id = ?").param(vehicleId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Vehicle", vehicleId));
        if (!Boolean.TRUE.equals(v.get("active"))) throw new BusinessException(v.get("reg_no") + " is not in service.");
        db.sql("SELECT code FROM transport_route WHERE vehicle_id = ? AND active AND id <> ?").params(vehicleId, routeId).query(String.class).optional()
                .ifPresent(c -> { throw new BusinessException(v.get("reg_no") + " already runs route " + c + "."); });
        db.sql("UPDATE transport_route SET vehicle_id = ? WHERE id = ?").params(vehicleId, routeId).update();
        audit.record("ASSIGN_VEHICLE", "TRANSPORT_ROUTE", routeId, (String) v.get("reg_no"));
        return route(routeId);
    }

    public List<Map<String, Object>> routes() {
        return db.sql(ROUTE_SQL + "\nORDER BY r.code").query().listOfRows();
    }

    public Map<String, Object> route(Long id) {
        Map<String, Object> r = new LinkedHashMap<>(db.sql(ROUTE_SQL + "\nWHERE r.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Route", id)));
        r.put("stops", db.sql("SELECT id, seq, name, to_char(pickup_time, 'HH24:MI') AS \"pickupTime\" FROM route_stop WHERE route_id = ? ORDER BY seq").param(id).query().listOfRows());
        return r;
    }

    // ---- passes

    @Transactional
    public Map<String, Object> apply(TransportRequests.Apply req) {
        Long me = myId();
        String st = db.sql("SELECT status FROM student_profile WHERE student_id = ?").param(me).query(String.class).optional()
                .orElseThrow(() -> new BusinessException("Only enrolled students can apply for a transport pass."));
        if (!"ACTIVE".equals(st)) throw new BusinessException("Your student record is " + st + ".");
        Map<String, Object> r = route(req.routeId());
        if (!Boolean.TRUE.equals(r.get("active"))) throw new BusinessException("Route " + r.get("code") + " is not running.");
        if (db.sql("SELECT count(*) FROM route_stop WHERE id = ? AND route_id = ?").params(req.stopId(), req.routeId()).query(Long.class).single() == 0)
            throw new BusinessException("That stop is not on route " + r.get("code") + ".");
        if (db.sql("SELECT count(*) FROM academic_year WHERE id = ?").param(req.academicYearId()).query(Long.class).single() == 0)
            throw new NotFoundException("Academic year", req.academicYearId());
        if (db.sql("SELECT count(*) FROM transport_pass WHERE student_id = ? AND academic_year_id = ? AND semester = ? AND status IN ('APPLIED','APPROVED')")
                .params(me, req.academicYearId(), req.semester()).query(Long.class).single() > 0)
            throw new BusinessException("You already have a transport pass or application for that semester.");
        Long id = db.sql("SELECT nextval('transport_pass_id_seq')").query(Long.class).single();
        String no = "TP-%06d".formatted(id);
        db.sql("INSERT INTO transport_pass (id, pass_no, student_id, route_id, stop_id, academic_year_id, semester) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(id, no, me, req.routeId(), req.stopId(), req.academicYearId(), req.semester()).update();
        audit.record("APPLY", "TRANSPORT_PASS", id, no + " route " + r.get("code"));
        return pass(id);
    }

    @Transactional
    public Map<String, Object> approve(Long id) {
        Map<String, Object> p = lock(id);
        if (!"APPLIED".equals(p.get("stored"))) throw new BusinessException(p.get("passNo") + " is " + p.get("status") + ".");
        Long routeId = num(p.get("routeId"));
        db.sql("SELECT id FROM transport_route WHERE id = ? FOR UPDATE").param(routeId).query().listOfRows();
        Integer seats = db.sql("SELECT v.seats FROM transport_route r JOIN vehicle v ON v.id = r.vehicle_id WHERE r.id = ?").param(routeId).query(Integer.class).optional()
                .orElseThrow(() -> new BusinessException("Route " + p.get("routeCode") + " has no vehicle yet."));
        long taken = db.sql("SELECT count(*) FROM transport_pass WHERE route_id = ? AND academic_year_id = ? AND semester = ? AND status = 'APPROVED'")
                .params(routeId, p.get("academicYearId"), p.get("semester")).query(Long.class).single();
        if (taken >= seats) throw new BusinessException("Route " + p.get("routeCode") + " is full: all " + seats + " seats are taken for that semester.");
        BigDecimal fee = db.sql("SELECT fee_per_semester FROM transport_route WHERE id = ?").param(routeId).query(BigDecimal.class).single();
        Long inv = finance.issueSingle(num(p.get("studentId")), num(p.get("academicYearId")), ((Number) p.get("semester")).intValue(), "TRANSPORT",
                "TRANSPORT_" + p.get("routeCode"), fee);
        db.sql("UPDATE transport_pass SET status = 'APPROVED', invoice_id = ?, decided_by = ?, updated_at = now() WHERE id = ?")
                .params(inv, CurrentUser.username(), id).update();
        audit.record("APPROVE", "TRANSPORT_PASS", id, p.get("passNo") + ", invoice " + inv);
        return pass(id);
    }

    @Transactional
    public Map<String, Object> reject(Long id, String reason) {
        Map<String, Object> p = lock(id);
        if (!"APPLIED".equals(p.get("stored"))) throw new BusinessException(p.get("passNo") + " is " + p.get("status") + ".");
        db.sql("UPDATE transport_pass SET status = 'REJECTED', decided_by = ?, note = ?, updated_at = now() WHERE id = ?").params(CurrentUser.username(), reason, id).update();
        audit.record("REJECT", "TRANSPORT_PASS", id, p.get("passNo") + ": " + reason);
        return pass(id);
    }

    @Transactional
    public Map<String, Object> cancel(Long id, String reason) {
        Map<String, Object> p = lock(id);
        boolean desk = CurrentUser.roles().stream().anyMatch(DESK::contains);
        if (!desk && !Objects.equals(myId(), num(p.get("studentId")))) throw new AccessDeniedException("You can cancel only your own pass.");
        String s = (String) p.get("stored");
        if (!s.equals("APPLIED") && !s.equals("APPROVED")) throw new BusinessException(p.get("passNo") + " is " + p.get("status") + ".");
        db.sql("UPDATE transport_pass SET status = 'CANCELLED', note = ?, updated_at = now() WHERE id = ?").params(reason, id).update();
        audit.record("CANCEL", "TRANSPORT_PASS", id, p.get("passNo") + ": " + reason);
        return pass(id);
    }

    public List<Map<String, Object>> mine() {
        return db.sql(PASS_SQL + "\nWHERE p.student_id = ? ORDER BY p.id DESC").param(myId()).query().listOfRows();
    }

    public List<Map<String, Object>> passes(Long routeId, String status) {
        return db.sql("SELECT * FROM (" + PASS_SQL + "\nWHERE CAST(? AS BIGINT) IS NULL OR p.route_id = ?) x WHERE CAST(? AS VARCHAR) IS NULL OR x.status = ? ORDER BY x.id")
                .params(routeId, routeId, status, status).query().listOfRows();
    }

    public Map<String, Object> pass(Long id) {
        Map<String, Object> p = row(id);
        Set<String> roles = CurrentUser.roles();
        boolean staff = roles.stream().anyMatch(r -> DESK.contains(r) || r.equals("FINANCE") || r.equals("AUDITOR"));
        if (!staff && !Objects.equals(myId(), num(p.get("studentId")))) throw new AccessDeniedException("You can see only your own pass.");
        return p;
    }

    /** On-board check by pass number: valid only when the pass is ACTIVE (approved and paid). */
    public Map<String, Object> check(String passNo) {
        Long id = db.sql("SELECT id FROM transport_pass WHERE pass_no = ?").param(passNo.trim().toUpperCase()).query(Long.class).optional()
                .orElseThrow(() -> new NotFoundException("Pass", passNo));
        Map<String, Object> p = row(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("passNo", p.get("passNo"));
        out.put("valid", "ACTIVE".equals(p.get("status")));
        out.put("status", p.get("status"));
        out.put("rollNo", p.get("rollNo"));
        out.put("routeCode", p.get("routeCode"));
        out.put("stop", p.get("stopName"));
        return out;
    }

    // ---- helpers

    private Map<String, Object> lock(Long id) {
        db.sql("SELECT id FROM transport_pass WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        return row(id);
    }

    private Map<String, Object> row(Long id) {
        return db.sql(PASS_SQL + "\nWHERE p.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Pass", id));
    }

    private Long myId() {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single();
    }

    private static Long num(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static final String ROUTE_SQL = """
            SELECT r.id, r.code, r.name, r.fee_per_semester AS "feePerSemester", r.active, r.vehicle_id AS "vehicleId", v.reg_no AS "vehicleRegNo", v.seats
            FROM transport_route r LEFT JOIN vehicle v ON v.id = r.vehicle_id""";

    /** Invoice status is worked out as in M10: paid when total minus concessions minus payments is zero. */
    private static final String PASS_SQL = """
            SELECT p.id, p.pass_no AS "passNo", p.student_id AS "studentId", sp.roll_no AS "rollNo", p.route_id AS "routeId", r.code AS "routeCode",
                   p.stop_id AS "stopId", s.name AS "stopName", to_char(s.pickup_time, 'HH24:MI') AS "pickupTime",
                   p.academic_year_id AS "academicYearId", p.semester, p.status AS stored,
                   CASE WHEN p.status <> 'APPROVED' THEN p.status
                        WHEN f.total - coalesce((SELECT sum(amount) FROM fee_concession c WHERE c.invoice_id = f.id), 0)
                                     - coalesce((SELECT sum(amount) FROM fee_payment x WHERE x.invoice_id = f.id), 0) = 0 THEN 'ACTIVE'
                        ELSE 'AWAITING_PAYMENT' END AS status,
                   p.invoice_id AS "invoiceId", f.invoice_no AS "invoiceNo", f.total AS "fee", p.note, p.decided_by AS "decidedBy"
            FROM transport_pass p JOIN student_profile sp ON sp.student_id = p.student_id JOIN transport_route r ON r.id = p.route_id
            JOIN route_stop s ON s.id = p.stop_id LEFT JOIN fee_invoice f ON f.id = p.invoice_id""";
}
