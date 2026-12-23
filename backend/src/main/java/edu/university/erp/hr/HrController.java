package edu.university.erp.hr;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/hr/employees")
public class HrController {
    private static final String HR = "hasAnyRole('ADMIN','HR')";
    private final HrService service;

    public HrController(HrService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','HR','HOD','DEAN','AUDITOR')")
    public List<Map<String, Object>> list(@RequestParam(required = false) Long departmentId, @RequestParam(required = false) String status) {
        return service.list(departmentId, status);
    }

    @GetMapping("/candidates")
    @PreAuthorize(HR)
    public List<Map<String, Object>> candidates() { return service.candidates(); }

    @GetMapping("/me")
    public Map<String, Object> me() { return service.mine(); }

    @GetMapping("/{userId}")
    @PreAuthorize("hasAnyRole('ADMIN','HR','HOD','DEAN','AUDITOR')")
    public Map<String, Object> get(@PathVariable Long userId) { return service.record(userId); }

    @PostMapping
    @PreAuthorize(HR)
    public Map<String, Object> create(@Valid @RequestBody HrRequests.Create req) { return service.create(req); }

    @PostMapping("/{userId}/status")
    @PreAuthorize(HR)
    public Map<String, Object> status(@PathVariable Long userId, @Valid @RequestBody HrRequests.Status req) { return service.setStatus(userId, req.status()); }

    @PostMapping("/{userId}/exit")
    @PreAuthorize(HR)
    public Map<String, Object> exit(@PathVariable Long userId, @Valid @RequestBody HrRequests.Exit req) { return service.exit(userId, req); }
}
