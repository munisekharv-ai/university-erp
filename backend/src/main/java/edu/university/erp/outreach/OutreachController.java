package edu.university.erp.outreach;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/outreach")
public class OutreachController {
    private static final String COORDINATOR = "hasAnyRole('ADMIN','OUTREACH')";
    private static final String ORGANISER = "isAuthenticated()";   // the service allows faculty and staff, and only the organiser for their own activity
    private final OutreachService service;

    public OutreachController(OutreachService service) {
        this.service = service;
    }

    @GetMapping("/activities")
    public List<Map<String, Object>> list(@RequestParam(required = false) String status) { return service.activities(status); }

    @GetMapping("/activities/{id}")
    public Map<String, Object> get(@PathVariable Long id) { return service.activity(id); }

    @PostMapping("/activities") @PreAuthorize(ORGANISER)
    public Map<String, Object> propose(@Valid @RequestBody OutreachRequests.Activity req) { return service.propose(req); }

    @PostMapping("/activities/{id}/decision") @PreAuthorize(COORDINATOR)
    public Map<String, Object> decide(@PathVariable Long id, @Valid @RequestBody OutreachRequests.Decision req) { return service.decide(id, req); }

    @PutMapping("/activities/{id}/participants") @PreAuthorize(ORGANISER)
    public Map<String, Object> participants(@PathVariable Long id, @Valid @RequestBody OutreachRequests.Participants req) { return service.setParticipants(id, req); }

    @PostMapping("/activities/{id}/evidence") @PreAuthorize(ORGANISER)
    public Map<String, Object> evidence(@PathVariable Long id, @Valid @RequestBody OutreachRequests.Evidence req) { return service.addEvidence(id, req); }

    @PostMapping("/activities/{id}/complete") @PreAuthorize(ORGANISER)
    public Map<String, Object> complete(@PathVariable Long id, @Valid @RequestBody OutreachRequests.Report req) { return service.complete(id, req.report()); }

    @PostMapping("/activities/{id}/verify") @PreAuthorize(COORDINATOR)
    public Map<String, Object> verify(@PathVariable Long id, @Valid @RequestBody OutreachRequests.Decision req) { return service.verify(id, req); }

    @GetMapping("/me") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> me() { return service.myRecord(); }

    @GetMapping("/report") @PreAuthorize("hasAnyRole('ADMIN','OUTREACH','IQAC','DEAN','AUDITOR')")
    public Map<String, Object> report() { return service.report(); }
}
