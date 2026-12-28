package edu.university.erp.library;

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
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * M13 Library Management.
 * Contract: each copy of a title has its own accession number. A borrower's type (student, faculty, staff) sets how
 * many books they may hold, for how many days, and the fine per late day. Unpaid fines, an inactive account or an
 * exited employee record block new loans. A loan can be renewed once, before it is due, and only if nobody is
 * waiting for the title. Borrowers queue a hold only when no copy is free; a returned copy is kept for the first
 * person in the queue and can be issued only to them. Fines and their payments are append-only.
 */
@Service
public class LibraryService {
    private static final Set<String> DESK = Set.of("ADMIN", "LIBRARIAN");
    private final JdbcClient db;
    private final AuditService audit;

    public LibraryService(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    // ---- catalogue

    @Transactional
    public Map<String, Object> addTitle(LibraryRequests.Title req) {
        String isbn = req.isbn().replace("-", "").trim();
        if (db.sql("SELECT count(*) FROM book_title WHERE isbn = ?").param(isbn).query(Long.class).single() > 0)
            throw new BusinessException("ISBN " + isbn + " is already catalogued.");
        Long id = db.sql("INSERT INTO book_title (isbn, title, authors, publisher, year) VALUES (?, ?, ?, ?, ?) RETURNING id")
                .params(isbn, req.title().trim(), req.authors().trim(), req.publisher(), req.year()).query(Long.class).single();
        audit.record("CREATE", "BOOK_TITLE", id, isbn + " " + req.title());
        return title(id);
    }

    @Transactional
    public Map<String, Object> addCopy(Long titleId, LibraryRequests.Copy req) {
        title(titleId);
        String acc = req.accessionNo().trim().toUpperCase();
        if (db.sql("SELECT count(*) FROM book_copy WHERE accession_no = ?").param(acc).query(Long.class).single() > 0)
            throw new BusinessException("Accession number " + acc + " is already used.");
        Long id = db.sql("INSERT INTO book_copy (accession_no, title_id, shelf) VALUES (?, ?, ?) RETURNING id").params(acc, titleId, req.shelf()).query(Long.class).single();
        audit.record("CREATE", "BOOK_COPY", id, acc + " of title " + titleId);
        // a new copy goes straight to the first person waiting, if any
        offerToQueue(id, titleId);
        return title(titleId);
    }

    @Transactional
    public Map<String, Object> withdraw(Long copyId) {
        Map<String, Object> c = lockCopy(copyId);
        if (!"AVAILABLE".equals(c.get("status"))) throw new BusinessException(c.get("accession_no") + " is " + c.get("status") + "; only an available copy can be withdrawn.");
        db.sql("UPDATE book_copy SET status = 'WITHDRAWN' WHERE id = ?").param(copyId).update();
        audit.record("WITHDRAW", "BOOK_COPY", copyId, (String) c.get("accession_no"));
        return title(((Number) c.get("title_id")).longValue());
    }

    public List<Map<String, Object>> titles(String q) {
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase() + "%";
        return db.sql(TITLE_SQL + "\nWHERE CAST(? AS VARCHAR) IS NULL OR lower(t.title) LIKE ? OR lower(t.authors) LIKE ? OR t.isbn LIKE ? ORDER BY t.title")
                .params(like, like, like, like).query().listOfRows();
    }

    public Map<String, Object> title(Long id) {
        Map<String, Object> t = new LinkedHashMap<>(db.sql(TITLE_SQL + "\nWHERE t.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Title", id)));
        t.put("copies", db.sql("SELECT id, accession_no AS \"accessionNo\", shelf, status FROM book_copy WHERE title_id = ? ORDER BY accession_no").param(id).query().listOfRows());
        return t;
    }

    /** Desk lookup: active students, faculty and staff whose name, username or roll number matches. */
    public List<Map<String, Object>> borrowers(String q) {
        String like = "%" + q.trim().toLowerCase() + "%";
        return db.sql("""
                SELECT u.id, u.username, u.full_name AS "fullName", u.user_type AS "userType", sp.roll_no AS "rollNo",
                       (SELECT count(*) FROM library_loan l WHERE l.user_id = u.id AND l.returned_on IS NULL) AS "openLoans"
                FROM app_user u LEFT JOIN student_profile sp ON sp.student_id = u.id
                WHERE u.active AND u.user_type IN ('STUDENT','FACULTY','STAFF')
                  AND (lower(u.full_name) LIKE ? OR lower(u.username) LIKE ? OR lower(COALESCE(sp.roll_no, '')) LIKE ?)
                ORDER BY u.full_name LIMIT 20""").params(like, like, like).query().listOfRows();
    }

    public List<Map<String, Object>> policy() {
        return db.sql("SELECT borrower_type AS \"borrowerType\", max_loans AS \"maxLoans\", loan_days AS \"loanDays\", fine_per_day AS \"finePerDay\" FROM library_policy ORDER BY borrower_type")
                .query().listOfRows();
    }

    // ---- loans

    @Transactional
    public Map<String, Object> issue(LibraryRequests.Issue req) {
        String acc = req.accessionNo().trim().toUpperCase();
        Long copyId = db.sql("SELECT id FROM book_copy WHERE accession_no = ?").param(acc).query(Long.class).optional()
                .orElseThrow(() -> new NotFoundException("Copy", acc));
        Map<String, Object> c = lockCopy(copyId);
        Map<String, Object> u = borrower(req.userId());
        db.sql("SELECT id FROM app_user WHERE id = ? FOR UPDATE").param(req.userId()).query().listOfRows();
        Long readyHold = null;
        if ("ON_HOLD".equals(c.get("status"))) {
            var h = db.sql("SELECT id, user_id FROM library_hold WHERE copy_id = ? AND status = 'READY'").param(copyId).query().singleRow();
            if (((Number) h.get("user_id")).longValue() != req.userId())
                throw new BusinessException(acc + " is kept for the next person in the hold queue.");
            readyHold = ((Number) h.get("id")).longValue();
        } else if (!"AVAILABLE".equals(c.get("status"))) {
            throw new BusinessException(acc + " is " + c.get("status") + ".");
        }
        BigDecimal unpaid = unpaidFines(req.userId());
        if (unpaid.signum() > 0) throw new BusinessException(u.get("full_name") + " has unpaid library fines of " + unpaid + "; settle them before borrowing.");
        int open = db.sql("SELECT count(*) FROM library_loan WHERE user_id = ? AND returned_on IS NULL").param(req.userId()).query(Integer.class).single();
        int max = ((Number) u.get("max_loans")).intValue();
        if (open >= max) throw new BusinessException(u.get("full_name") + " already has " + open + " books, the limit for " + u.get("user_type") + " borrowers.");
        LocalDate due = req.issuedOn().plusDays(((Number) u.get("loan_days")).intValue());
        Long id = db.sql("INSERT INTO library_loan (copy_id, user_id, issued_on, due_on, issued_by) VALUES (?, ?, ?, ?, ?) RETURNING id")
                .params(copyId, req.userId(), req.issuedOn(), due, CurrentUser.username()).query(Long.class).single();
        db.sql("UPDATE book_copy SET status = 'ON_LOAN' WHERE id = ?").param(copyId).update();
        if (readyHold != null) db.sql("UPDATE library_hold SET status = 'FULFILLED' WHERE id = ?").param(readyHold).update();
        audit.record("ISSUE", "LIBRARY_LOAN", id, acc + " to user " + req.userId() + ", due " + due);
        return loan(id);
    }

    @Transactional
    public Map<String, Object> giveBack(Long loanId, LocalDate returnedOn) {
        Map<String, Object> l = lockOpenLoan(loanId);
        LocalDate issued = date(l.get("issuedOn")), due = date(l.get("dueOn"));
        if (returnedOn.isBefore(issued)) throw new BusinessException("The return date is before the issue date " + issued + ".");
        db.sql("UPDATE library_loan SET returned_on = ? WHERE id = ?").params(returnedOn, loanId).update();
        long late = ChronoUnit.DAYS.between(due, returnedOn);
        if (late > 0) {
            BigDecimal perDay = db.sql("SELECT p.fine_per_day FROM library_policy p JOIN app_user u ON u.user_type = p.borrower_type WHERE u.id = ?")
                    .param(l.get("userId")).query(BigDecimal.class).single();
            BigDecimal amount = perDay.multiply(BigDecimal.valueOf(late));
            if (amount.signum() > 0) fine(loanId, ((Number) l.get("userId")).longValue(), amount, late + " day(s) late at " + perDay + " a day");
        }
        Long copyId = ((Number) l.get("copyId")).longValue();
        db.sql("UPDATE book_copy SET status = 'AVAILABLE' WHERE id = ?").param(copyId).update();
        offerToQueue(copyId, ((Number) l.get("titleId")).longValue());
        audit.record("RETURN", "LIBRARY_LOAN", loanId, l.get("accessionNo") + " on " + returnedOn + (late > 0 ? ", " + late + " day(s) late" : ""));
        return loan(loanId);
    }

    @Transactional
    public Map<String, Object> renew(Long loanId, LocalDate renewedOn) {
        Map<String, Object> l = lockOpenLoan(loanId);
        if (!isDesk() && !Objects.equals(myId(), ((Number) l.get("userId")).longValue()))
            throw new AccessDeniedException("You can renew only your own loans.");
        if (Boolean.TRUE.equals(l.get("renewed"))) throw new BusinessException("This loan was already renewed once.");
        LocalDate due = date(l.get("dueOn"));
        if (renewedOn.isAfter(due)) throw new BusinessException("The loan was due on " + due + "; an overdue book must be returned, not renewed.");
        long waiting = db.sql("SELECT count(*) FROM library_hold WHERE title_id = ? AND status = 'WAITING'").param(l.get("titleId")).query(Long.class).single();
        if (waiting > 0) throw new BusinessException(waiting + " person(s) are waiting for this title, so it cannot be renewed.");
        int days = db.sql("SELECT p.loan_days FROM library_policy p JOIN app_user u ON u.user_type = p.borrower_type WHERE u.id = ?")
                .param(l.get("userId")).query(Integer.class).single();
        LocalDate newDue = renewedOn.plusDays(days);
        db.sql("UPDATE library_loan SET due_on = ?, renewed = TRUE WHERE id = ?").params(newDue, loanId).update();
        audit.record("RENEW", "LIBRARY_LOAN", loanId, l.get("accessionNo") + " now due " + newDue);
        return loan(loanId);
    }

    @Transactional
    public Map<String, Object> lost(Long loanId, LibraryRequests.Lost req) {
        Map<String, Object> l = lockOpenLoan(loanId);
        if (req.reportedOn().isBefore(date(l.get("issuedOn")))) throw new BusinessException("The report date is before the issue date.");
        db.sql("UPDATE library_loan SET returned_on = ?, lost = TRUE WHERE id = ?").params(req.reportedOn(), loanId).update();
        db.sql("UPDATE book_copy SET status = 'LOST' WHERE id = ?").param(l.get("copyId")).update();
        fine(loanId, ((Number) l.get("userId")).longValue(), req.replacementCost(), "Lost copy " + l.get("accessionNo") + ", replacement cost");
        audit.record("LOST", "LIBRARY_LOAN", loanId, l.get("accessionNo") + " reported lost on " + req.reportedOn());
        return loan(loanId);
    }

    public List<Map<String, Object>> loans(Long userId, boolean open) {
        return db.sql(LOAN_SQL + "\nWHERE (CAST(? AS BIGINT) IS NULL OR l.user_id = ?) AND (NOT ? OR l.returned_on IS NULL) ORDER BY l.id DESC")
                .params(userId, userId, open).query().listOfRows();
    }

    public Map<String, Object> mine() {
        Long me = myId();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("loans", loans(me, false));
        out.put("holds", db.sql(HOLD_SQL + "\nWHERE h.user_id = ? AND h.status IN ('WAITING','READY') ORDER BY h.id").param(me).query().listOfRows());
        out.put("fines", fines(me, false));
        out.put("unpaidFines", unpaidFines(me));
        return out;
    }

    // ---- holds

    @Transactional
    public Map<String, Object> hold(Long titleId) {
        Map<String, Object> t = title(titleId);
        Long me = myId();
        borrower(me);
        db.sql("SELECT pg_advisory_xact_lock(?)").param(titleId).query().listOfRows();
        long free = db.sql("SELECT count(*) FROM book_copy WHERE title_id = ? AND status = 'AVAILABLE'").param(titleId).query(Long.class).single();
        if (free > 0) throw new BusinessException("A copy of \"" + t.get("title") + "\" is on the shelf; borrow it at the desk instead.");
        long lendable = db.sql("SELECT count(*) FROM book_copy WHERE title_id = ? AND status IN ('ON_LOAN','ON_HOLD')").param(titleId).query(Long.class).single();
        if (lendable == 0) throw new BusinessException("\"" + t.get("title") + "\" has no copies in circulation.");
        if (db.sql("SELECT count(*) FROM library_loan l JOIN book_copy c ON c.id = l.copy_id WHERE c.title_id = ? AND l.user_id = ? AND l.returned_on IS NULL")
                .params(titleId, me).query(Long.class).single() > 0)
            throw new BusinessException("You already have a copy of \"" + t.get("title") + "\".");
        if (db.sql("SELECT count(*) FROM library_hold WHERE title_id = ? AND user_id = ? AND status IN ('WAITING','READY')").params(titleId, me).query(Long.class).single() > 0)
            throw new BusinessException("You are already in the queue for \"" + t.get("title") + "\".");
        Long id = db.sql("INSERT INTO library_hold (title_id, user_id) VALUES (?, ?) RETURNING id").params(titleId, me).query(Long.class).single();
        audit.record("CREATE", "LIBRARY_HOLD", id, "title " + titleId);
        return holdRow(id);
    }

    @Transactional
    public Map<String, Object> cancelHold(Long id) {
        Map<String, Object> h = holdRow(id);
        if (!isDesk() && !Objects.equals(myId(), ((Number) h.get("userId")).longValue())) throw new AccessDeniedException("You can cancel only your own holds.");
        String status = (String) h.get("status");
        if (!status.equals("WAITING") && !status.equals("READY")) throw new BusinessException("This hold is already " + status + ".");
        db.sql("UPDATE library_hold SET status = 'CANCELLED' WHERE id = ?").param(id).update();
        if (status.equals("READY")) {
            Long copyId = ((Number) h.get("copyId")).longValue();
            db.sql("UPDATE book_copy SET status = 'AVAILABLE' WHERE id = ?").param(copyId).update();
            offerToQueue(copyId, ((Number) h.get("titleId")).longValue());
        }
        audit.record("CANCEL", "LIBRARY_HOLD", id, "was " + status);
        return holdRow(id);
    }

    // ---- fines

    public List<Map<String, Object>> fines(Long userId, boolean unpaid) {
        return db.sql(FINE_SQL + "\nWHERE (CAST(? AS BIGINT) IS NULL OR f.user_id = ?) AND (NOT ? OR p.id IS NULL) ORDER BY f.id DESC")
                .params(userId, userId, unpaid).query().listOfRows();
    }

    @Transactional
    public Map<String, Object> pay(Long fineId) {
        db.sql("SELECT id FROM library_fine WHERE id = ? FOR UPDATE").param(fineId).query().listOfRows();
        Map<String, Object> f = db.sql(FINE_SQL + "\nWHERE f.id = ?").param(fineId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Fine", fineId));
        if (f.get("receiptNo") != null) throw new BusinessException("This fine was already paid (receipt " + f.get("receiptNo") + ").");
        Long pid = db.sql("SELECT nextval('library_fine_payment_id_seq')").query(Long.class).single();
        String receipt = "LIB-%06d".formatted(pid);
        db.sql("INSERT INTO library_fine_payment (id, fine_id, receipt_no, amount, received_by) VALUES (?, ?, ?, ?, ?)")
                .params(pid, fineId, receipt, f.get("amount"), CurrentUser.username()).update();
        audit.record("PAY", "LIBRARY_FINE", fineId, receipt + " " + f.get("amount"));
        return db.sql(FINE_SQL + "\nWHERE f.id = ?").param(fineId).query().singleRow();
    }

    // ---- helpers

    /** Keep a copy that just became free for the first person waiting for its title. */
    private void offerToQueue(Long copyId, Long titleId) {
        db.sql("""
                SELECT id FROM library_hold WHERE title_id = ? AND status = 'WAITING' ORDER BY id LIMIT 1 FOR UPDATE""")
                .param(titleId).query(Long.class).optional().ifPresent(holdId -> {
                    db.sql("UPDATE library_hold SET status = 'READY', copy_id = ? WHERE id = ?").params(copyId, holdId).update();
                    db.sql("UPDATE book_copy SET status = 'ON_HOLD' WHERE id = ?").param(copyId).update();
                });
    }

    private void fine(Long loanId, Long userId, BigDecimal amount, String reason) {
        Long id = db.sql("INSERT INTO library_fine (loan_id, user_id, amount, reason) VALUES (?, ?, ?, ?) RETURNING id")
                .params(loanId, userId, amount, reason).query(Long.class).single();
        audit.record("CREATE", "LIBRARY_FINE", id, amount + " for loan " + loanId + ": " + reason);
    }

    private BigDecimal unpaidFines(Long userId) {
        return db.sql("SELECT COALESCE(SUM(f.amount), 0) FROM library_fine f LEFT JOIN library_fine_payment p ON p.fine_id = f.id WHERE f.user_id = ? AND p.id IS NULL")
                .param(userId).query(BigDecimal.class).single();
    }

    private Map<String, Object> borrower(Long userId) {
        Map<String, Object> u = db.sql("""
                SELECT u.full_name, u.user_type, u.active, p.max_loans, p.loan_days, e.status AS employee_status
                FROM app_user u LEFT JOIN library_policy p ON p.borrower_type = u.user_type LEFT JOIN employee_record e ON e.user_id = u.id
                WHERE u.id = ?""").param(userId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("User", userId));
        if (!Boolean.TRUE.equals(u.get("active"))) throw new BusinessException(u.get("full_name") + "'s account is inactive.");
        if (u.get("max_loans") == null) throw new BusinessException(u.get("user_type") + " accounts cannot borrow from the library.");
        if ("EXITED".equals(u.get("employee_status"))) throw new BusinessException(u.get("full_name") + " has left the university and cannot borrow.");
        return u;
    }

    private Map<String, Object> lockCopy(Long copyId) {
        return db.sql("SELECT id, accession_no, title_id, status FROM book_copy WHERE id = ? FOR UPDATE").param(copyId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Copy", copyId));
    }

    private Map<String, Object> lockOpenLoan(Long loanId) {
        db.sql("SELECT id FROM library_loan WHERE id = ? FOR UPDATE").param(loanId).query().listOfRows();
        Map<String, Object> l = loan(loanId);
        if (l.get("returnedOn") != null) throw new BusinessException("This loan is already closed.");
        return l;
    }

    private Map<String, Object> loan(Long id) {
        Map<String, Object> l = new LinkedHashMap<>(db.sql(LOAN_SQL + "\nWHERE l.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Loan", id)));
        l.put("fine", db.sql(FINE_SQL + "\nWHERE f.loan_id = ?").param(id).query().listOfRows().stream().findFirst().orElse(null));
        l.put("copyStatus", db.sql("SELECT status FROM book_copy WHERE id = ?").param(l.get("copyId")).query(String.class).single());
        return l;
    }

    private Map<String, Object> holdRow(Long id) {
        return db.sql(HOLD_SQL + "\nWHERE h.id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new NotFoundException("Hold", id));
    }

    private Long myId() {
        return db.sql("SELECT id FROM app_user WHERE username = ?").param(CurrentUser.username()).query(Long.class).single();
    }

    private static boolean isDesk() {
        return CurrentUser.roles().stream().anyMatch(DESK::contains);
    }

    private static LocalDate date(Object o) {
        return LocalDate.parse(o.toString());
    }

    private static final String TITLE_SQL = """
            SELECT t.id, t.isbn, t.title, t.authors, t.publisher, t.year,
                   (SELECT count(*) FROM book_copy c WHERE c.title_id = t.id AND c.status = 'AVAILABLE') AS "available",
                   (SELECT count(*) FROM book_copy c WHERE c.title_id = t.id AND c.status NOT IN ('LOST','WITHDRAWN')) AS "inCirculation",
                   (SELECT count(*) FROM library_hold h WHERE h.title_id = t.id AND h.status = 'WAITING') AS "waiting"
            FROM book_title t""";

    private static final String LOAN_SQL = """
            SELECT l.id, l.copy_id AS "copyId", c.accession_no AS "accessionNo", c.title_id AS "titleId", t.title, l.user_id AS "userId", u.full_name AS "borrower",
                   to_char(l.issued_on, 'YYYY-MM-DD') AS "issuedOn", to_char(l.due_on, 'YYYY-MM-DD') AS "dueOn", l.renewed, to_char(l.returned_on, 'YYYY-MM-DD') AS "returnedOn", l.lost
            FROM library_loan l JOIN book_copy c ON c.id = l.copy_id JOIN book_title t ON t.id = c.title_id JOIN app_user u ON u.id = l.user_id""";

    private static final String HOLD_SQL = """
            SELECT h.id, h.title_id AS "titleId", t.title, h.user_id AS "userId", h.status, h.copy_id AS "copyId", c.accession_no AS "accessionNo",
                   (SELECT count(*) FROM library_hold q WHERE q.title_id = h.title_id AND q.status = 'WAITING' AND q.id <= h.id) AS "position"
            FROM library_hold h JOIN book_title t ON t.id = h.title_id LEFT JOIN book_copy c ON c.id = h.copy_id""";

    private static final String FINE_SQL = """
            SELECT f.id, f.loan_id AS "loanId", f.user_id AS "userId", fu.full_name AS "borrower", f.amount, f.reason, p.receipt_no AS "receiptNo", p.paid_at AS "paidAt"
            FROM library_fine f JOIN app_user fu ON fu.id = f.user_id LEFT JOIN library_fine_payment p ON p.fine_id = f.id""";
}
