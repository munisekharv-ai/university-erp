package edu.university.erp.result;

import edu.university.erp.common.BusinessException;
import edu.university.erp.common.CurrentUser;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/results")
public class ResultController {
    private static final String STAFF = "hasAnyRole('ADMIN','COE','REGISTRAR','AUDITOR','HOD','DEAN')";
    private final ResultService service;
    private final FaultInjector faults;

    public ResultController(ResultService service, FaultInjector faults) {
        this.service = service;
        this.faults = faults;
    }

    @GetMapping
    @PreAuthorize(STAFF)
    public List<Map<String, Object>> byExam(@RequestParam Long examId, @RequestParam(defaultValue = "false") boolean includeSuperseded) {
        return service.results(examId, includeSuperseded);
    }

    @GetMapping("/summary")
    @PreAuthorize(STAFF)
    public Map<String, Object> summary(@RequestParam Long examId) {
        return service.summary(examId);
    }

    @GetMapping("/{id}/trace")
    public Map<String, Object> trace(@PathVariable Long id) {
        requireStaffOrSelf(service.studentIdOf(id));
        return service.trace(id);
    }

    @GetMapping("/students/{studentId}")
    public Map<String, Object> student(@PathVariable Long studentId) {
        requireStaffOrSelf(studentId);
        return service.studentRecord(studentId);
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        return service.studentRecord(service.userIdOf(CurrentUser.username()));
    }

    @GetMapping("/releases")
    @PreAuthorize(STAFF)
    public List<Map<String, Object>> releases() {
        return service.inboxAll();
    }

    /** Replays a release. Idempotent: already-created results are left as they are. */
    @PostMapping("/releases/{releaseId}/process")
    @PreAuthorize("hasAnyRole('ADMIN','COE')")
    public Map<String, Object> process(@PathVariable Long releaseId) {
        return service.process(releaseId);
    }

    /** Policy exception: grants a FAILED release a new set of attempts. Human approver only. */
    @PostMapping("/releases/{releaseId}/reset-attempts")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> reset(@PathVariable Long releaseId) {
        return service.resetAttempts(releaseId);
    }

    public record Fault(Long studentId, int times) {}

    @PostMapping("/fault-injection")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<Long, Integer> inject(@RequestBody Fault f) {
        if (!faults.enabled()) throw new BusinessException("Fault injection is off. Start the backend with ERP_FAULT_INJECTION=true (staging only).");
        faults.failStudent(f.studentId(), f.times());
        return faults.pending();
    }

    private void requireStaffOrSelf(Long studentId) {
        var roles = CurrentUser.roles();
        boolean staff = roles.stream().anyMatch(r -> List.of("ADMIN", "COE", "REGISTRAR", "AUDITOR", "HOD", "DEAN").contains(r));
        if (!staff && !studentId.equals(service.userIdOf(CurrentUser.username())))
            throw new AccessDeniedException("not your record");
    }
}
