package edu.university.erp.campus;

import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/campus")
public class CampusController {
    private static final String DESK = "hasAnyRole('ADMIN','CAMPUS')";
    private final CampusService service;

    public CampusController(CampusService service) {
        this.service = service;
    }

    // service requests
    @PostMapping("/requests")
    public Map<String, Object> raise(@Valid @RequestBody CampusRequests.NewRequest req) { return service.raise(req); }

    @GetMapping("/requests") @PreAuthorize(DESK + " or hasRole('AUDITOR')")
    public List<Map<String, Object>> requests(@RequestParam(required = false) String status, @RequestParam(defaultValue = "false") boolean overdue) {
        return service.requests(status, overdue);
    }

    @GetMapping("/requests/mine")
    public List<Map<String, Object>> mine() { return service.mine(); }

    @GetMapping("/requests/assigned") @PreAuthorize(DESK)
    public List<Map<String, Object>> assigned() { return service.assignedToMe(); }

    @GetMapping("/requests/{id}")
    public Map<String, Object> request(@PathVariable Long id) { return service.request(id); }

    @PostMapping("/requests/{id}/assign") @PreAuthorize(DESK)
    public Map<String, Object> assign(@PathVariable Long id, @Valid @RequestBody CampusRequests.Assign req) { return service.assign(id, req.assigneeId()); }

    @PostMapping("/requests/{id}/resolve") @PreAuthorize(DESK)
    public Map<String, Object> resolve(@PathVariable Long id, @Valid @RequestBody CampusRequests.Resolve req) { return service.resolve(id, req.resolution()); }

    @PostMapping("/requests/{id}/confirm")
    public Map<String, Object> confirm(@PathVariable Long id) { return service.confirm(id); }

    @PostMapping("/requests/{id}/reopen")
    public Map<String, Object> reopen(@PathVariable Long id, @Valid @RequestBody CampusRequests.Reason req) { return service.reopen(id, req.reason()); }

    @PostMapping("/requests/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id, @Valid @RequestBody CampusRequests.Reason req) { return service.cancel(id, req.reason()); }

    @GetMapping("/staff") @PreAuthorize(DESK)
    public List<Map<String, Object>> staff() { return service.staff(); }

    // facilities and bookings
    @GetMapping("/facilities")
    public List<Map<String, Object>> facilities() { return service.facilities(); }

    @PostMapping("/facilities") @PreAuthorize(DESK)
    public Map<String, Object> facility(@Valid @RequestBody CampusRequests.Facility req) { return service.createFacility(req); }

    @GetMapping("/facilities/{id}/bookings")
    public List<Map<String, Object>> schedule(@PathVariable Long id, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.schedule(id, from, to);
    }

    @PostMapping("/bookings") @PreAuthorize("hasAnyRole('ADMIN','CAMPUS','FACULTY','HOD','DEAN','REGISTRAR','STORES','LIBRARIAN','HR','FINANCE')")
    public Map<String, Object> book(@Valid @RequestBody CampusRequests.Booking req) { return service.book(req); }

    @GetMapping("/bookings") @PreAuthorize(DESK + " or hasRole('AUDITOR')")
    public List<Map<String, Object>> bookings(@RequestParam(required = false) String status) { return service.bookings(status); }

    @PostMapping("/bookings/{id}/approve") @PreAuthorize(DESK)
    public Map<String, Object> approve(@PathVariable Long id, @Valid @RequestBody(required = false) CampusRequests.Decision req) {
        return service.decide(id, true, req == null ? null : req.note());
    }

    @PostMapping("/bookings/{id}/reject") @PreAuthorize(DESK)
    public Map<String, Object> reject(@PathVariable Long id, @Valid @RequestBody CampusRequests.Reason req) { return service.decide(id, false, req.reason()); }

    @PostMapping("/bookings/{id}/cancel")
    public Map<String, Object> cancelBooking(@PathVariable Long id) { return service.cancelBooking(id); }
}
