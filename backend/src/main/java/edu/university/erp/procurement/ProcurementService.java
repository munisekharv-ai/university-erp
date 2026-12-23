package edu.university.erp.procurement;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * M12 Procurement, Inventory and Assets.
 * Contract: a department raises a purchase request; the HOD of that department (or an admin) approves it, and the
 * requester can never decide their own request. Stores places one purchase order per approved request, for items on
 * the request and within the requested quantities. Goods are received against the order up to the outstanding
 * quantity: consumables enter stock, and each unit of an asset item gets its own tag in the asset register, owned
 * by the requesting department. Stock moves are append-only and the balance never goes below zero. A disposed asset
 * is final.
 */
@Service
public class ProcurementService {
    private static final Set<String> SEE_ALL = Set.of("ADMIN", "STORES", "DEAN", "FINANCE", "AUDITOR");
    private final JdbcClient db;
    private final AuditService audit;

    public ProcurementService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    // ---- vendors and items

    @Transactional
    public Map<String, Object> createVendor(ProcurementRequests.Vendor req) {
        String code = req.code().trim().toUpperCase();
        if (count("SELECT count(*) FROM vendor WHERE code = ?", code) > 0) throw new BusinessException("Vendor code " + code + " is already used.");
        Long id = db.sql("INSERT INTO vendor (code, name, gstin) VALUES (?, ?, ?) RETURNING id").params(code, req.name().trim(), req.gstin()).query(Long.class).single();
        audit.record("CREATE", "VENDOR", id, code + " " + req.name());
        return db.sql("SELECT id, code, name, gstin, active FROM vendor WHERE id = ?").param(id).query().singleRow();
    }

    public List<Map<String, Object>> vendors() {
        return db.sql("SELECT id, code, name, gstin, active FROM vendor ORDER BY code").query().listOfRows();
    }

    @Transactional
    public Map<String, Object> createItem(ProcurementRequests.Item req) {
        String code = req.code().trim().toUpperCase();
        if (count("SELECT count(*) FROM inventory_item WHERE code = ?", code) > 0) throw new BusinessException("Item code " + code + " is already used.");
        Long id = db.sql("INSERT INTO inventory_item (code, name, unit, kind) VALUES (?, ?, ?, ?) RETURNING id")
                .params(code, req.name().trim(), req.unit().trim(), req.kind()).query(Long.class).single();
        audit.record("CREATE", "INVENTORY_ITEM", id, code + " " + req.name() + " (" + req.kind() + ")");
        return item(id);
    }

    public List<Map<String, Object>> items() {
        return db.sql(ITEM_SQL + "\nORDER BY i.code").query().listOfRows();
    }

    public Map<String, Object> item(Long id) {
        return db.sql(ITEM_SQL + "\nWHERE i.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Item", id));
    }

    public List<Map<String, Object>> movements(Long itemId) {
        item(itemId);
        return db.sql("""
                SELECT m.id, m.kind, m.quantity, g.grn_no AS "grnNo", d.code AS "departmentCode", m.note, m.created_by AS "createdBy", m.created_at AS "createdAt"
                FROM stock_movement m LEFT JOIN goods_receipt g ON g.id = m.receipt_id LEFT JOIN department d ON d.id = m.department_id
                WHERE m.item_id = ? ORDER BY m.id""").param(itemId).query().listOfRows();
    }

    @Transactional
    public Map<String, Object> issue(Long itemId, ProcurementRequests.Issue req) {
        Map<String, Object> it = item(itemId);
        if (!"CONSUMABLE".equals(it.get("kind")))
            throw new BusinessException(it.get("code") + " is an asset item; assets are transferred one by one, not issued from stock.");
        department(req.departmentId());
        db.sql("SELECT pg_advisory_xact_lock(?)").param(itemId).query().listOfRows();
        int balance = balance(itemId);
        if (req.quantity() > balance)
            throw new BusinessException("Only " + balance + " " + it.get("unit") + " of " + it.get("code") + " in stock; cannot issue " + req.quantity() + ".");
        db.sql("INSERT INTO stock_movement (item_id, quantity, kind, department_id, note, created_by) VALUES (?, ?, 'ISSUE', ?, ?, ?)")
                .params(itemId, -req.quantity(), req.departmentId(), req.note(), CurrentUser.username()).update();
        audit.record("ISSUE", "INVENTORY_ITEM", itemId, req.quantity() + " to department " + req.departmentId() + ": " + req.note());
        return item(itemId);
    }

    // ---- purchase requests

    @Transactional
    public Map<String, Object> raise(ProcurementRequests.NewRequest req) {
        Long dept = db.sql("SELECT department_id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).optional().orElse(null);
        if (dept == null) throw new BusinessException("Your account has no department, so it cannot raise a purchase request.");
        Set<Long> seen = new HashSet<>();
        for (var l : req.lines()) {
            item(l.itemId());
            if (!seen.add(l.itemId())) throw new BusinessException("Item " + l.itemId() + " appears twice on the request.");
        }
        Long id = db.sql("SELECT nextval('purchase_request_id_seq')").query(Long.class).single();
        String no = "PR-%06d".formatted(id);
        db.sql("INSERT INTO purchase_request (id, request_no, department_id, purpose, requested_by) VALUES (?, ?, ?, ?, ?)")
                .params(id, no, dept, req.purpose().trim(), CurrentUser.username()).update();
        for (var l : req.lines())
            db.sql("INSERT INTO purchase_request_line (request_id, item_id, quantity, estimated_unit_cost) VALUES (?, ?, ?, ?)")
                    .params(id, l.itemId(), l.quantity(), l.estimatedUnitCost()).update();
        audit.record("CREATE", "PURCHASE_REQUEST", id, no + " " + req.purpose());
        return request(id);
    }

    @Transactional
    public Map<String, Object> decide(Long id, boolean approve, String note) {
        db.sql("SELECT id FROM purchase_request WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        Map<String, Object> r = request(id);
        if (!"SUBMITTED".equals(r.get("status"))) throw new BusinessException(r.get("requestNo") + " is already " + r.get("status") + ".");
        String me = CurrentUser.username();
        if (me.equals(r.get("requestedBy"))) throw new BusinessException("You raised " + r.get("requestNo") + ", so someone else must decide it.");
        if (!CurrentUser.roles().contains("ADMIN") && !Objects.equals(myDepartment(), r.get("departmentId")))
            throw new AccessDeniedException("Only the HOD of " + r.get("departmentCode") + " can decide " + r.get("requestNo") + ".");
        String status = approve ? "APPROVED" : "REJECTED";
        db.sql("UPDATE purchase_request SET status = ?, decided_by = ?, decided_at = now(), decision_note = ? WHERE id = ?")
                .params(status, me, note, id).update();
        audit.record(approve ? "APPROVE" : "REJECT", "PURCHASE_REQUEST", id, r.get("requestNo") + (note == null ? "" : ": " + note));
        return request(id);
    }

    public List<Map<String, Object>> requests(String status) {
        Set<String> roles = CurrentUser.roles();
        String scope; Object scopeArg;
        if (roles.stream().anyMatch(SEE_ALL::contains)) { scope = "CAST(? AS VARCHAR) IS NULL"; scopeArg = null; }
        else if (roles.contains("HOD")) { scope = "r.department_id = ?"; scopeArg = myDepartment(); }
        else { scope = "r.requested_by = ?"; scopeArg = CurrentUser.username(); }
        return db.sql(REQUEST_SQL + "\nWHERE (" + scope + ") AND (CAST(? AS VARCHAR) IS NULL OR r.status = ?) ORDER BY r.id DESC")
                .params(scopeArg, status, status).query().listOfRows();
    }

    public Map<String, Object> request(Long id) {
        Map<String, Object> r = new LinkedHashMap<>(db.sql(REQUEST_SQL + "\nWHERE r.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Purchase request", id)));
        r.put("lines", db.sql("""
                SELECT l.item_id AS "itemId", i.code AS "itemCode", i.name AS "itemName", i.kind, l.quantity, l.estimated_unit_cost AS "estimatedUnitCost"
                FROM purchase_request_line l JOIN inventory_item i ON i.id = l.item_id WHERE l.request_id = ? ORDER BY i.code""").param(id).query().listOfRows());
        return r;
    }

    // ---- purchase orders and receipts

    @Transactional
    public Map<String, Object> placeOrder(ProcurementRequests.NewOrder req) {
        db.sql("SELECT id FROM purchase_request WHERE id = ? FOR UPDATE").param(req.requestId()).query().listOfRows();
        Map<String, Object> r = request(req.requestId());
        if (!"APPROVED".equals(r.get("status")))
            throw new BusinessException(r.get("requestNo") + " is " + r.get("status") + "; only an approved request can be ordered.");
        Boolean active = db.sql("SELECT active FROM vendor WHERE id = ?").param(req.vendorId()).query(Boolean.class).optional()
                .orElseThrow(() -> new NotFoundException("Vendor", req.vendorId()));
        if (!active) throw new BusinessException("Vendor " + req.vendorId() + " is inactive.");
        Map<Long, Integer> asked = new HashMap<>();
        for (var l : (List<Map<String, Object>>) r.get("lines")) asked.put(((Number) l.get("itemId")).longValue(), ((Number) l.get("quantity")).intValue());
        BigDecimal total = BigDecimal.ZERO;
        Set<Long> seen = new HashSet<>();
        for (var l : req.lines()) {
            Integer q = asked.get(l.itemId());
            if (q == null) throw new BusinessException("Item " + l.itemId() + " is not on " + r.get("requestNo") + ".");
            if (!seen.add(l.itemId())) throw new BusinessException("Item " + l.itemId() + " appears twice on the order.");
            if (l.quantity() > q) throw new BusinessException("The order asks for " + l.quantity() + " of item " + l.itemId() + " but " + r.get("requestNo") + " approved " + q + ".");
            total = total.add(l.unitPrice().multiply(BigDecimal.valueOf(l.quantity())));
        }
        Long id = db.sql("SELECT nextval('purchase_order_id_seq')").query(Long.class).single();
        String no = "PO-%06d".formatted(id);
        db.sql("INSERT INTO purchase_order (id, po_no, request_id, vendor_id, total, created_by) VALUES (?, ?, ?, ?, ?, ?)")
                .params(id, no, req.requestId(), req.vendorId(), total, CurrentUser.username()).update();
        for (var l : req.lines())
            db.sql("INSERT INTO purchase_order_line (order_id, item_id, quantity, unit_price) VALUES (?, ?, ?, ?)")
                    .params(id, l.itemId(), l.quantity(), l.unitPrice()).update();
        db.sql("UPDATE purchase_request SET status = 'ORDERED' WHERE id = ?").param(req.requestId()).update();
        audit.record("CREATE", "PURCHASE_ORDER", id, no + " for " + r.get("requestNo") + ", total " + total);
        return order(id);
    }

    @Transactional
    public Map<String, Object> receive(Long orderId, ProcurementRequests.NewReceipt req) {
        db.sql("SELECT id FROM purchase_order WHERE id = ? FOR UPDATE").param(orderId).query().listOfRows();
        Map<String, Object> po = order(orderId);
        if ("RECEIVED".equals(po.get("status"))) throw new BusinessException(po.get("poNo") + " is fully received.");
        Map<Long, Map<String, Object>> lines = new HashMap<>();
        for (var l : (List<Map<String, Object>>) po.get("lines")) lines.put(((Number) l.get("itemId")).longValue(), l);
        Set<Long> seen = new HashSet<>();
        for (var l : req.lines()) {
            var pl = lines.get(l.itemId());
            if (pl == null) throw new BusinessException("Item " + l.itemId() + " is not on " + po.get("poNo") + ".");
            if (!seen.add(l.itemId())) throw new BusinessException("Item " + l.itemId() + " appears twice on the receipt.");
            int outstanding = ((Number) pl.get("quantity")).intValue() - ((Number) pl.get("received")).intValue();
            if (l.quantity() > outstanding)
                throw new BusinessException("Only " + outstanding + " of " + pl.get("itemCode") + " are still due on " + po.get("poNo") + "; cannot receive " + l.quantity() + ".");
        }
        Long dept = ((Number) po.get("departmentId")).longValue();
        String me = CurrentUser.username();
        Long grnId = db.sql("SELECT nextval('goods_receipt_id_seq')").query(Long.class).single();
        String grn = "GRN-%06d".formatted(grnId);
        db.sql("INSERT INTO goods_receipt (id, grn_no, order_id, received_on, received_by) VALUES (?, ?, ?, ?, ?)")
                .params(grnId, grn, orderId, req.receivedOn(), me).update();
        List<String> tags = new ArrayList<>();
        for (var l : req.lines()) {
            var pl = lines.get(l.itemId());
            Long lineId = ((Number) pl.get("lineId")).longValue();
            db.sql("INSERT INTO goods_receipt_line (receipt_id, order_line_id, quantity) VALUES (?, ?, ?)").params(grnId, lineId, l.quantity()).update();
            db.sql("UPDATE purchase_order_line SET received = received + ? WHERE id = ?").params(l.quantity(), lineId).update();
            if ("CONSUMABLE".equals(pl.get("kind"))) {
                db.sql("INSERT INTO stock_movement (item_id, quantity, kind, receipt_id, note, created_by) VALUES (?, ?, 'RECEIPT', ?, ?, ?)")
                        .params(l.itemId(), l.quantity(), grnId, grn, me).update();
            } else {
                for (int u = 0; u < l.quantity(); u++) {
                    Long aid = db.sql("SELECT nextval('asset_id_seq')").query(Long.class).single();
                    String tag = "AST-%06d".formatted(aid);
                    db.sql("INSERT INTO asset (id, tag, item_id, receipt_id, cost, department_id) VALUES (?, ?, ?, ?, ?, ?)")
                            .params(aid, tag, l.itemId(), grnId, pl.get("unitPrice"), dept).update();
                    event(aid, "RECEIVED", grn + " against " + po.get("poNo"));
                    tags.add(tag);
                }
            }
        }
        String status = db.sql("SELECT CASE WHEN bool_and(received = quantity) THEN 'RECEIVED' ELSE 'PARTLY_RECEIVED' END FROM purchase_order_line WHERE order_id = ?")
                .param(orderId).query(String.class).single();
        db.sql("UPDATE purchase_order SET status = ? WHERE id = ?").params(status, orderId).update();
        audit.record("RECEIVE", "PURCHASE_ORDER", orderId, grn + " on " + req.receivedOn() + (tags.isEmpty() ? "" : ", assets " + String.join(", ", tags)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("grnNo", grn);
        out.put("receivedOn", req.receivedOn());
        out.put("assetTags", tags);
        out.put("order", order(orderId));
        return out;
    }

    public List<Map<String, Object>> orders() {
        return db.sql(ORDER_SQL + "\nORDER BY o.id DESC").query().listOfRows();
    }

    public Map<String, Object> order(Long id) {
        Map<String, Object> o = new LinkedHashMap<>(db.sql(ORDER_SQL + "\nWHERE o.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Purchase order", id)));
        o.put("lines", db.sql("""
                SELECT l.id AS "lineId", l.item_id AS "itemId", i.code AS "itemCode", i.name AS "itemName", i.kind, l.quantity, l.unit_price AS "unitPrice", l.received
                FROM purchase_order_line l JOIN inventory_item i ON i.id = l.item_id WHERE l.order_id = ? ORDER BY i.code""").param(id).query().listOfRows());
        o.put("receipts", db.sql("SELECT grn_no AS \"grnNo\", received_on AS \"receivedOn\", received_by AS \"receivedBy\" FROM goods_receipt WHERE order_id = ? ORDER BY id")
                .param(id).query().listOfRows());
        return o;
    }

    // ---- asset register

    public List<Map<String, Object>> assets(Long departmentId, String status) {
        return db.sql(ASSET_SQL + "\nWHERE (CAST(? AS BIGINT) IS NULL OR a.department_id = ?) AND (CAST(? AS VARCHAR) IS NULL OR a.status = ?) ORDER BY a.tag")
                .params(departmentId, departmentId, status, status).query().listOfRows();
    }

    public List<Map<String, Object>> myAssets() {
        return db.sql(ASSET_SQL + "\nWHERE cu.username = ? ORDER BY a.tag").param(CurrentUser.username()).query().listOfRows();
    }

    public Map<String, Object> asset(Long id) {
        Map<String, Object> a = new LinkedHashMap<>(assetRow(id));
        a.put("history", db.sql("SELECT event, detail, created_by AS \"createdBy\", created_at AS \"createdAt\" FROM asset_event WHERE asset_id = ? ORDER BY id")
                .param(id).query().listOfRows());
        return a;
    }

    @Transactional
    public Map<String, Object> transfer(Long id, ProcurementRequests.Transfer req) {
        Map<String, Object> a = lockAsset(id);
        String dcode = department(req.departmentId());
        String who = null;
        if (req.custodianId() != null) {
            var u = db.sql("SELECT full_name, active, department_id FROM app_user WHERE id = ?").param(req.custodianId()).query().listOfRows().stream().findFirst()
                    .orElseThrow(() -> new NotFoundException("User", req.custodianId()));
            if (!Boolean.TRUE.equals(u.get("active"))) throw new BusinessException("User " + req.custodianId() + " is inactive and cannot hold assets.");
            who = (String) u.get("full_name");
        }
        db.sql("UPDATE asset SET department_id = ?, custodian_id = ?, location = ?, updated_at = now() WHERE id = ?")
                .params(req.departmentId(), req.custodianId(), req.location(), id).update();
        String detail = "to " + dcode + (who == null ? "" : ", custodian " + who) + (req.location() == null ? "" : ", " + req.location());
        event(id, "TRANSFERRED", detail);
        audit.record("TRANSFER", "ASSET", id, a.get("tag") + " " + detail);
        return asset(id);
    }

    @Transactional
    public Map<String, Object> repair(Long id, boolean out, String note) {
        Map<String, Object> a = lockAsset(id);
        String from = out ? "IN_USE" : "UNDER_REPAIR", to = out ? "UNDER_REPAIR" : "IN_USE";
        if (!from.equals(a.get("status"))) throw new BusinessException(a.get("tag") + " is " + a.get("status") + ", not " + from + ".");
        db.sql("UPDATE asset SET status = ?, updated_at = now() WHERE id = ?").params(to, id).update();
        event(id, out ? "REPAIR" : "RETURNED", note);
        audit.record(out ? "REPAIR" : "RETURN", "ASSET", id, a.get("tag") + ": " + note);
        return asset(id);
    }

    @Transactional
    public Map<String, Object> dispose(Long id, ProcurementRequests.Dispose req) {
        Map<String, Object> a = lockAsset(id);
        java.time.LocalDate received = db.sql("SELECT g.received_on FROM asset a JOIN goods_receipt g ON g.id = a.receipt_id WHERE a.id = ?")
                .param(id).query(java.time.LocalDate.class).single();
        if (req.disposedOn().isBefore(received)) throw new BusinessException("The disposal date is before the asset was received (" + received + ").");
        db.sql("UPDATE asset SET status = 'DISPOSED', disposed_on = ?, disposal_reason = ?, custodian_id = NULL, updated_at = now() WHERE id = ?")
                .params(req.disposedOn(), req.reason(), id).update();
        event(id, "DISPOSED", req.disposedOn() + ": " + req.reason());
        audit.record("DISPOSE", "ASSET", id, a.get("tag") + " on " + req.disposedOn() + ": " + req.reason());
        return asset(id);
    }

    // ---- helpers

    private Map<String, Object> lockAsset(Long id) {
        db.sql("SELECT id FROM asset WHERE id = ? FOR UPDATE").param(id).query().listOfRows();
        Map<String, Object> a = assetRow(id);
        if ("DISPOSED".equals(a.get("status"))) throw new BusinessException(a.get("tag") + " was disposed; the record is final.");
        return a;
    }

    private Map<String, Object> assetRow(Long id) {
        return db.sql(ASSET_SQL + "\nWHERE a.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Asset", id));
    }

    private void event(Long assetId, String event, String detail) {
        db.sql("INSERT INTO asset_event (asset_id, event, detail, created_by) VALUES (?, ?, ?, ?)").params(assetId, event, detail, CurrentUser.username()).update();
    }

    private String department(Long id) {
        return db.sql("SELECT code FROM department WHERE id = ?").param(id).query(String.class).optional()
                .orElseThrow(() -> new NotFoundException("Department", id));
    }

    private Long myDepartment() {
        return db.sql("SELECT department_id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).optional().orElse(null);
    }

    private int balance(Long itemId) {
        return db.sql("SELECT COALESCE(SUM(quantity), 0) FROM stock_movement WHERE item_id = ?").param(itemId).query(Integer.class).single();
    }

    private long count(String sql, Object arg) {
        return db.sql(sql).param(arg).query(Long.class).single();
    }

    private static final String ITEM_SQL = """
            SELECT i.id, i.code, i.name, i.unit, i.kind,
                   CASE WHEN i.kind = 'CONSUMABLE' THEN COALESCE((SELECT SUM(m.quantity) FROM stock_movement m WHERE m.item_id = i.id), 0) END AS "inStock",
                   CASE WHEN i.kind = 'ASSET' THEN (SELECT count(*) FROM asset a WHERE a.item_id = i.id AND a.status <> 'DISPOSED') END AS "assetsInService"
            FROM inventory_item i""";

    private static final String REQUEST_SQL = """
            SELECT r.id, r.request_no AS "requestNo", r.department_id AS "departmentId", d.code AS "departmentCode", r.purpose, r.status,
                   r.requested_by AS "requestedBy", r.decided_by AS "decidedBy", r.decided_at AS "decidedAt", r.decision_note AS "decisionNote",
                   (SELECT COALESCE(SUM(l.quantity * l.estimated_unit_cost), 0) FROM purchase_request_line l WHERE l.request_id = r.id) AS "estimatedTotal",
                   r.created_at AS "createdAt"
            FROM purchase_request r JOIN department d ON d.id = r.department_id""";

    private static final String ORDER_SQL = """
            SELECT o.id, o.po_no AS "poNo", o.request_id AS "requestId", r.request_no AS "requestNo", r.department_id AS "departmentId", d.code AS "departmentCode",
                   o.vendor_id AS "vendorId", v.name AS "vendorName", o.status, o.total, o.created_by AS "createdBy", o.created_at AS "createdAt"
            FROM purchase_order o JOIN purchase_request r ON r.id = o.request_id JOIN department d ON d.id = r.department_id JOIN vendor v ON v.id = o.vendor_id""";

    private static final String ASSET_SQL = """
            SELECT a.id, a.tag, a.item_id AS "itemId", i.code AS "itemCode", i.name AS "itemName", a.cost, a.department_id AS "departmentId", d.code AS "departmentCode",
                   a.custodian_id AS "custodianId", cu.full_name AS "custodianName", a.location, a.status, g.grn_no AS "grnNo", g.received_on AS "receivedOn",
                   a.disposed_on AS "disposedOn", a.disposal_reason AS "disposalReason"
            FROM asset a JOIN inventory_item i ON i.id = a.item_id JOIN department d ON d.id = a.department_id JOIN goods_receipt g ON g.id = a.receipt_id
            LEFT JOIN app_user cu ON cu.id = a.custodian_id""";
}
