package edu.university.erp.admissions;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admissions/applications")
public class AdmissionController {
    private static final String OFFICER = "hasAnyRole('ADMIN','REGISTRAR','ADMISSIONS')";
    private static final String READ = "hasAnyRole('ADMIN','REGISTRAR','ADMISSIONS','DEAN','HOD','AUDITOR')";
    private final AdmissionService service;

    public AdmissionController(AdmissionService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize(READ)
    public List<Map<String, Object>> list(@RequestParam(required = false) String status) {
        return service.list(status);
    }

    @GetMapping("/{id}")
    @PreAuthorize(READ)
    public Map<String, Object> get(@PathVariable Long id) {
        return service.application(id);
    }

    @PostMapping
    @PreAuthorize(OFFICER)
    public Map<String, Object> apply(@Valid @RequestBody AdmissionRequests.Apply req) {
        return service.apply(req);
    }

    @PostMapping("/{id}/admit")
    @PreAuthorize(OFFICER)
    public Map<String, Object> admit(@PathVariable Long id, @Valid @RequestBody AdmissionRequests.Decision req) {
        return service.admit(id, req.reason());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize(OFFICER)
    public Map<String, Object> reject(@PathVariable Long id, @Valid @RequestBody AdmissionRequests.Decision req) {
        return service.reject(id, req.reason());
    }
}
