package edu.university.erp.support;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/support")
public class SupportController {
    private static final String HANDLERS = "hasAnyRole('HOD','COE','FINANCE','CAMPUS','GRIEVANCE','ADMIN','AUDITOR')";
    private final SupportService service;

    public SupportController(SupportService service) {
        this.service = service;
    }

    @PostMapping("/grievances") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> raise(@Valid @RequestBody SupportRequests.NewGrievance req) { return service.raise(req); }

    @GetMapping("/grievances/mine") @PreAuthorize("hasRole('STUDENT')")
    public List<Map<String, Object>> mine() { return service.mine(); }

    @GetMapping("/grievances") @PreAuthorize(HANDLERS)
    public List<Map<String, Object>> queue(@RequestParam(required = false) String status, @RequestParam(defaultValue = "false") boolean overdue) {
        return service.queue(status, overdue);
    }

    @GetMapping("/grievances/{id}")
    public Map<String, Object> grievance(@PathVariable Long id) { return service.grievance(id); }

    @PostMapping("/grievances/{id}/take") @PreAuthorize(HANDLERS)
    public Map<String, Object> take(@PathVariable Long id) { return service.take(id); }

    @PostMapping("/grievances/{id}/resolve") @PreAuthorize(HANDLERS)
    public Map<String, Object> resolve(@PathVariable Long id, @Valid @RequestBody SupportRequests.Text req) { return service.resolve(id, req.text()); }

    @PostMapping("/grievances/{id}/accept") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> accept(@PathVariable Long id) { return service.accept(id); }

    @PostMapping("/grievances/{id}/appeal") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> appeal(@PathVariable Long id, @Valid @RequestBody SupportRequests.Text req) { return service.appeal(id, req.text()); }

    @PostMapping("/grievances/{id}/decide") @PreAuthorize("hasRole('GRIEVANCE')")
    public Map<String, Object> decide(@PathVariable Long id, @Valid @RequestBody SupportRequests.Text req) { return service.decide(id, req.text()); }

    @PostMapping("/grievances/{id}/withdraw") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> withdraw(@PathVariable Long id, @Valid @RequestBody SupportRequests.Text req) { return service.withdraw(id, req.text()); }

    @PostMapping("/counselling/slots") @PreAuthorize("hasRole('COUNSELLOR')")
    public Map<String, Object> slot(@Valid @RequestBody SupportRequests.Slot req) { return service.addSlot(req); }

    @GetMapping("/counselling/slots")
    public List<Map<String, Object>> openSlots() { return service.openSlots(); }

    @PostMapping("/counselling/appointments") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> book(@Valid @RequestBody SupportRequests.Book req) { return service.book(req); }

    @GetMapping("/counselling/appointments/mine")
    public List<Map<String, Object>> myAppointments() { return service.myAppointments(); }

    @PostMapping("/counselling/appointments/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id) { return service.cancelAppointment(id); }

    @PostMapping("/counselling/appointments/{id}/complete") @PreAuthorize("hasRole('COUNSELLOR')")
    public Map<String, Object> complete(@PathVariable Long id, @Valid @RequestBody SupportRequests.Complete req) { return service.complete(id, req); }

    @GetMapping("/counselling/appointments/{id}/note") @PreAuthorize("hasRole('COUNSELLOR')")
    public Map<String, Object> note(@PathVariable Long id) { return service.note(id); }
}
