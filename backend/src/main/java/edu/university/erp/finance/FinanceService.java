package edu.university.erp.finance;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * M10 Fees, Scholarships and Finance.
 * Contract: one invoice per student, academic year and semester, copied from the program's fee structure when it is
 * generated (later structure changes do not alter issued invoices). Invoices, lines, concessions and payments are
 * append-only. Balance = total - concessions - payments; a payment or concession may not exceed it, and a payment
 * reference is used once. Status is derived: UNPAID, PARTIAL or PAID.
 */
@Service
public class FinanceService {
    private final JdbcClient db;
    private final AuditService audit;

    public FinanceService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    @Transactional
    public List<Map<String, Object>> addStructureItem(FinanceRequests.StructureItem req) {
        String comp = req.component().trim().toUpperCase().replace(' ', '_');
        if (db.sql("SELECT count(*) FROM fee_structure_item WHERE program_id = ? AND academic_year_id = ? AND semester = ? AND component = ?")
                .params(req.programId(), req.academicYearId(), req.semester(), comp).query(Long.class).single() > 0)
            throw new BusinessException("Fee component " + comp + " is already set for that program, year and semester.");
        Long id = db.sql("INSERT INTO fee_structure_item (program_id, academic_year_id, semester, component, amount) VALUES (?, ?, ?, ?, ?) RETURNING id")
                .params(req.programId(), req.academicYearId(), req.semester(), comp, req.amount()).query(Long.class).single();
        audit.record("CREATE", "FEE_STRUCTURE", id, "program " + req.programId() + ", semester " + req.semester() + ": " + comp + " " + req.amount());
        return structure(req.programId(), req.academicYearId(), req.semester());
    }

    public List<Map<String, Object>> structure(Long programId, Long yearId, Integer semester) {
        return db.sql("""
                SELECT id, component, amount FROM fee_structure_item
                WHERE program_id = ? AND academic_year_id = ? AND semester = ? ORDER BY component""")
                .params(programId, yearId, semester).query().listOfRows();
    }

    /** Issues invoices to every ACTIVE student of the program in that semester who does not have one yet. */
    @Transactional
    public Map<String, Object> generate(FinanceRequests.Generate req) {
        List<Map<String, Object>> items = structure(req.programId(), req.academicYearId(), req.semester());
        if (items.isEmpty()) throw new BusinessException("No fee structure is set for that program, year and semester.");
        BigDecimal total = items.stream().map(i -> (BigDecimal) i.get("amount")).reduce(BigDecimal.ZERO, BigDecimal::add);
        String year = db.sql("SELECT code FROM academic_year WHERE id = ?").param(req.academicYearId()).query(String.class).single();
        db.sql("SELECT pg_advisory_xact_lock(hashtext('fee_invoice_no'))").query().listOfRows();
        List<Map<String, Object>> students = db.sql("""
                SELECT s.student_id AS id, s.roll_no AS "rollNo" FROM student_profile s
                WHERE s.program_id = ? AND s.current_semester = ? AND s.status = 'ACTIVE'
                  AND NOT EXISTS (SELECT 1 FROM fee_invoice f WHERE f.student_id = s.student_id AND f.academic_year_id = ? AND f.semester = ? AND f.purpose = 'TUITION')
                ORDER BY s.roll_no""").params(req.programId(), req.semester(), req.academicYearId(), req.semester()).query().listOfRows();
        long seq = db.sql("SELECT count(*) FROM fee_invoice WHERE academic_year_id = ?").param(req.academicYearId()).query(Long.class).single();
        int issued = 0;
        for (var s : students) {
            String no = "INV-" + year + "-" + String.format("%06d", ++seq);
            Long inv = db.sql("""
                    INSERT INTO fee_invoice (invoice_no, student_id, academic_year_id, semester, total, created_by)
                    VALUES (?, ?, ?, ?, ?, ?) RETURNING id""")
                    .params(no, s.get("id"), req.academicYearId(), req.semester(), total, CurrentUser.username()).query(Long.class).single();
            for (var i : items)
                db.sql("INSERT INTO fee_invoice_line (invoice_id, component, amount) VALUES (?, ?, ?)").params(inv, i.get("component"), i.get("amount")).update();
            audit.record("ISSUE", "FEE_INVOICE", inv, no + " to " + s.get("rollNo") + " for " + total);
            issued++;
        }
        long already = db.sql("""
                SELECT count(*) FROM fee_invoice f JOIN student_profile s ON s.student_id = f.student_id
                WHERE s.program_id = ? AND f.academic_year_id = ? AND f.semester = ? AND f.purpose = 'TUITION'""")
                .params(req.programId(), req.academicYearId(), req.semester()).query(Long.class).single() - issued;
        return Map.of("issued", issued, "alreadyInvoiced", already, "invoiceTotal", total);
    }

    @Transactional
    public Map<String, Object> pay(Long invoiceId, FinanceRequests.Payment req) {
        Map<String, Object> inv = lockForMoney(invoiceId);
        String ref = req.reference().trim();
        if (db.sql("SELECT count(*) FROM fee_payment WHERE reference = ?").param(ref).query(Long.class).single() > 0)
            throw new BusinessException("Payment reference " + ref + " has already been recorded.");
        BigDecimal balance = (BigDecimal) inv.get("balance");
        if (req.amount().compareTo(balance) > 0)
            throw new BusinessException("Payment " + req.amount() + " is more than the balance " + balance + " of " + inv.get("invoiceNo") + ".");
        long n = db.sql("SELECT count(*) FROM fee_payment").query(Long.class).single();
        String receipt = "RCT-" + String.format("%07d", n + 1);
        db.sql("INSERT INTO fee_payment (invoice_id, amount, mode, reference, receipt_no, received_by) VALUES (?, ?, ?, ?, ?, ?)")
                .params(invoiceId, req.amount(), req.mode(), ref, receipt, CurrentUser.username()).update();
        audit.record("PAYMENT", "FEE_INVOICE", invoiceId, receipt + " " + req.amount() + " by " + req.mode() + " ref " + ref);
        Map<String, Object> out = new LinkedHashMap<>(invoice(invoiceId));
        out.put("receiptNo", receipt);
        return out;
    }

    @Transactional
    public Map<String, Object> concede(Long invoiceId, FinanceRequests.Concession req) {
        Map<String, Object> inv = lockForMoney(invoiceId);
        BigDecimal balance = (BigDecimal) inv.get("balance");
        if (req.amount().compareTo(balance) > 0)
            throw new BusinessException("Concession " + req.amount() + " is more than the balance " + balance + " of " + inv.get("invoiceNo") + ".");
        db.sql("INSERT INTO fee_concession (invoice_id, amount, reason, approved_by) VALUES (?, ?, ?, ?)")
                .params(invoiceId, req.amount(), req.reason(), CurrentUser.username()).update();
        audit.record("CONCESSION", "FEE_INVOICE", invoiceId, req.amount() + ": " + req.reason());
        return invoice(invoiceId);
    }

    /**
     * Issues one invoice with a single line for another module (M20 transport). Numbered in the same series as
     * tuition invoices; at most one invoice per student, year, semester and purpose.
     */
    @Transactional
    public Long issueSingle(Long studentId, Long academicYearId, int semester, String purpose, String component, BigDecimal amount) {
        String year = db.sql("SELECT code FROM academic_year WHERE id = ?").param(academicYearId).query(String.class).single();
        db.sql("SELECT pg_advisory_xact_lock(hashtext('fee_invoice_no'))").query().listOfRows();
        if (db.sql("SELECT count(*) FROM fee_invoice WHERE student_id = ? AND academic_year_id = ? AND semester = ? AND purpose = ?")
                .params(studentId, academicYearId, semester, purpose).query(Long.class).single() > 0)
            throw new BusinessException("The student already has a " + purpose.toLowerCase() + " invoice for that semester.");
        long seq = db.sql("SELECT count(*) FROM fee_invoice WHERE academic_year_id = ?").param(academicYearId).query(Long.class).single();
        String no = "INV-" + year + "-" + String.format("%06d", seq + 1);
        Long inv = db.sql("""
                INSERT INTO fee_invoice (invoice_no, student_id, academic_year_id, semester, total, created_by, purpose)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(no, studentId, academicYearId, semester, amount, CurrentUser.username(), purpose).query(Long.class).single();
        db.sql("INSERT INTO fee_invoice_line (invoice_id, component, amount) VALUES (?, ?, ?)").params(inv, component, amount).update();
        audit.record("ISSUE", "FEE_INVOICE", inv, no + " (" + purpose + ") to student " + studentId + " for " + amount);
        return inv;
    }

    public Map<String, Object> invoice(Long id) {
        Map<String, Object> inv = db.sql(INVOICE_SQL + " WHERE f.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Invoice", id));
        Map<String, Object> out = new LinkedHashMap<>(inv);
        out.put("lines", db.sql("SELECT component, amount FROM fee_invoice_line WHERE invoice_id = ? ORDER BY component").param(id).query().listOfRows());
        out.put("concessions", db.sql("SELECT amount, reason, approved_by AS \"approvedBy\", approved_at AS \"approvedAt\" FROM fee_concession WHERE invoice_id = ? ORDER BY id").param(id).query().listOfRows());
        out.put("payments", db.sql("""
                SELECT receipt_no AS "receiptNo", amount, mode, reference, received_by AS "receivedBy", received_at AS "receivedAt"
                FROM fee_payment WHERE invoice_id = ? ORDER BY id""").param(id).query().listOfRows());
        return out;
    }

    public List<Map<String, Object>> invoices(Long programId, Long yearId, String status) {
        return db.sql("SELECT * FROM (" + INVOICE_SQL + "\n" + """
                 WHERE (CAST(? AS BIGINT) IS NULL OR s.program_id = ?) AND (CAST(? AS BIGINT) IS NULL OR f.academic_year_id = ?)) x
                WHERE (CAST(? AS VARCHAR) IS NULL OR x.status = ?) ORDER BY x."invoiceNo\"""")
                .params(programId, programId, yearId, yearId, status, status).query().listOfRows();
    }

    public Long studentIdOfInvoice(Long id) {
        return db.sql("SELECT student_id FROM fee_invoice WHERE id = ?").param(id).query(Long.class).optional()
                .orElseThrow(() -> new NotFoundException("Invoice", id));
    }

    public List<Map<String, Object>> mine() {
        return db.sql(INVOICE_SQL + " WHERE f.student_id = (SELECT id FROM app_user WHERE username = ?) ORDER BY f.id")
                .param(CurrentUser.username()).query().listOfRows();
    }

    public Long userIdOf(String username) {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(username).query(Long.class).single();
    }

    private Map<String, Object> lockForMoney(Long invoiceId) {
        db.sql("SELECT id FROM fee_invoice WHERE id = ? FOR UPDATE").param(invoiceId).query().listOfRows();
        return invoice(invoiceId);
    }

    private static final String INVOICE_SQL = """
            SELECT f.id, f.invoice_no AS "invoiceNo", f.student_id AS "studentId", s.roll_no AS "rollNo", u.full_name AS "fullName",
                   y.code AS "academicYear", f.semester, f.purpose, f.total,
                   coalesce((SELECT sum(amount) FROM fee_concession c WHERE c.invoice_id = f.id), 0) AS concessions,
                   coalesce((SELECT sum(amount) FROM fee_payment p WHERE p.invoice_id = f.id), 0) AS paid,
                   f.total - coalesce((SELECT sum(amount) FROM fee_concession c WHERE c.invoice_id = f.id), 0)
                           - coalesce((SELECT sum(amount) FROM fee_payment p WHERE p.invoice_id = f.id), 0) AS balance,
                   CASE WHEN f.total - coalesce((SELECT sum(amount) FROM fee_concession c WHERE c.invoice_id = f.id), 0)
                                     - coalesce((SELECT sum(amount) FROM fee_payment p WHERE p.invoice_id = f.id), 0) = 0 THEN 'PAID'
                        WHEN coalesce((SELECT sum(amount) FROM fee_payment p WHERE p.invoice_id = f.id), 0) > 0 THEN 'PARTIAL'
                        ELSE 'UNPAID' END AS status,
                   f.created_at AS "createdAt"
            FROM fee_invoice f JOIN student_profile s ON s.student_id = f.student_id JOIN app_user u ON u.id = f.student_id
            JOIN academic_year y ON y.id = f.academic_year_id""";
}
