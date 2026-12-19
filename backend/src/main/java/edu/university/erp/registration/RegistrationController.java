package edu.university.erp.registration;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/registration")
public class RegistrationController {
    private static final String MANAGE = "hasAnyRole('ADMIN','REGISTRAR','HOD')";
    private static final String READ = "hasAnyRole('ADMIN','REGISTRAR','HOD','DEAN','FACULTY','AUDITOR','COE')";
    private final RegistrationService service;

    public RegistrationController(RegistrationService service) {
        this.service = service;
    }

    @GetMapping("/offerings")
    @PreAuthorize(READ)
    public List<Map<String, Object>> offerings(@RequestParam(required = false) Long academicYearId) {
        return service.offerings(academicYearId);
    }

    @PostMapping("/offerings")
    @PreAuthorize(MANAGE)
    public Map<String, Object> create(@Valid @RequestBody RegistrationRequests.Offering req) {
        return service.createOffering(req);
    }

    @PostMapping("/cohort")
    @PreAuthorize(MANAGE)
    public Map<String, Object> cohort(@Valid @RequestBody RegistrationRequests.Cohort req) {
        return service.registerCohort(req);
    }

    @PostMapping("/offerings/{id}/publish")
    @PreAuthorize(MANAGE)
    public Map<String, Object> publish(@PathVariable Long id) {
        return service.publish(id);
    }

    @GetMapping("/offerings/{id}/roster")
    @PreAuthorize(READ)
    public Map<String, Object> roster(@PathVariable Long id) {
        return service.roster(id);
    }
}
