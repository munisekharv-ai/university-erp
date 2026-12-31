package edu.university.erp.accreditation;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accreditation")
public class AccreditationController {
    private static final String IQAC = "hasAnyRole('ADMIN','IQAC')";
    private static final String READ = "hasAnyRole('ADMIN','IQAC','DEAN','AUDITOR')";
    private final AccreditationService service;

    public AccreditationController(AccreditationService service) {
        this.service = service;
    }

    @GetMapping("/cycles") @PreAuthorize(READ)
    public List<Map<String, Object>> cycles() { return service.cycles(); }

    @PostMapping("/cycles") @PreAuthorize(IQAC)
    public Map<String, Object> create(@Valid @RequestBody AccreditationRequests.Cycle req) { return service.createCycle(req); }

    @GetMapping("/cycles/{id}") @PreAuthorize(READ)
    public Map<String, Object> cycle(@PathVariable Long id) { return service.cycle(id); }

    @PostMapping("/cycles/{id}/metrics") @PreAuthorize(IQAC)
    public Map<String, Object> metric(@PathVariable Long id, @Valid @RequestBody AccreditationRequests.Metric req) { return service.addMetric(id, req); }

    @PostMapping("/cycles/{id}/submit") @PreAuthorize(IQAC)
    public Map<String, Object> submit(@PathVariable Long id) { return service.submitCycle(id); }

    @GetMapping("/cycles/{id}/report") @PreAuthorize(READ)
    public Map<String, Object> report(@PathVariable Long id) { return service.report(id); }

    @GetMapping("/metrics/mine")
    public List<Map<String, Object>> mine() { return service.mine(); }

    @GetMapping("/metrics/{id}")
    public Map<String, Object> get(@PathVariable Long id) { return service.metric(id); }

    @PostMapping("/metrics/{id}/compute")
    public Map<String, Object> compute(@PathVariable Long id) { return service.compute(id); }

    @PutMapping("/metrics/{id}/value")
    public Map<String, Object> value(@PathVariable Long id, @Valid @RequestBody AccreditationRequests.Value req) { return service.enter(id, req); }

    @PostMapping("/metrics/{id}/evidence")
    public Map<String, Object> evidence(@PathVariable Long id, @Valid @RequestBody AccreditationRequests.Evidence req) { return service.addEvidence(id, req); }

    @PostMapping("/metrics/{id}/submit")
    public Map<String, Object> submitMetric(@PathVariable Long id) { return service.submitMetric(id); }

    @PostMapping("/metrics/{id}/review") @PreAuthorize(IQAC)
    public Map<String, Object> review(@PathVariable Long id, @Valid @RequestBody AccreditationRequests.Review req) { return service.review(id, req); }
}
