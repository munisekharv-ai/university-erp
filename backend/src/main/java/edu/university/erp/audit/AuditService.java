package edu.university.erp.audit;

import edu.university.erp.common.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Writes append-only audit rows. Runs inside the caller's transaction so a rolled-back change leaves no audit row. */
@Service
public class AuditService {
    private final AuditLogRepository repo;

    public AuditService(AuditLogRepository repo) {
        this.repo = repo;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String action, String entityType, Object entityId, String details) {
        repo.save(new AuditLog(CurrentUser.username(), action, entityType,
                entityId == null ? null : entityId.toString(), details, clientIp()));
    }

    /** For events outside a business transaction, such as logins. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordStandalone(String actor, String action, String entityType, Object entityId, String details) {
        repo.save(new AuditLog(actor, action, entityType,
                entityId == null ? null : entityId.toString(), details, clientIp()));
    }

    private static String clientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes sra) {
            HttpServletRequest req = sra.getRequest();
            String fwd = req.getHeader("X-Forwarded-For");
            return fwd != null ? fwd.split(",")[0].trim() : req.getRemoteAddr();
        }
        return null;
    }
}
