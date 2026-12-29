package edu.university.erp.placement;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/placement")
public class PlacementController {
    private static final String DESK = "hasAnyRole('ADMIN','PLACEMENT')";
    private static final String READ = "hasAnyRole('ADMIN','PLACEMENT','DEAN','HOD','IQAC','AUDITOR')";
    private final PlacementService service;

    public PlacementController(PlacementService service) {
        this.service = service;
    }

    @GetMapping("/companies") @PreAuthorize(READ)
    public List<Map<String, Object>> companies() { return service.companies(); }

    @PostMapping("/companies") @PreAuthorize(DESK)
    public Map<String, Object> company(@Valid @RequestBody PlacementRequests.Company req) { return service.addCompany(req); }

    @GetMapping("/drives")
    public List<Map<String, Object>> drives(@RequestParam(required = false) String status) { return service.drives(status); }

    @GetMapping("/drives/{id}")
    public Map<String, Object> drive(@PathVariable Long id) { return service.drive(id); }

    @PostMapping("/drives") @PreAuthorize(DESK)
    public Map<String, Object> addDrive(@Valid @RequestBody PlacementRequests.Drive req) { return service.addDrive(req); }

    @PostMapping("/drives/{id}/close") @PreAuthorize(DESK)
    public Map<String, Object> close(@PathVariable Long id) { return service.setDriveStatus(id, "CLOSED"); }

    @PostMapping("/drives/{id}/complete") @PreAuthorize(DESK)
    public Map<String, Object> complete(@PathVariable Long id) { return service.setDriveStatus(id, "COMPLETED"); }

    @GetMapping("/drives/{id}/applications") @PreAuthorize(READ)
    public List<Map<String, Object>> applicants(@PathVariable Long id) { return service.applications(id); }

    @GetMapping("/eligibility/me") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> myStanding() { return service.myStanding(); }

    @PostMapping("/drives/{id}/apply") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> apply(@PathVariable Long id) { return service.apply(id); }

    @GetMapping("/applications/mine") @PreAuthorize("hasRole('STUDENT')")
    public List<Map<String, Object>> mine() { return service.mine(); }

    @PostMapping("/applications/{id}/advance") @PreAuthorize(DESK)
    public Map<String, Object> advance(@PathVariable Long id) { return service.advance(id); }

    @PostMapping("/applications/{id}/reject") @PreAuthorize(DESK)
    public Map<String, Object> reject(@PathVariable Long id, @Valid @RequestBody PlacementRequests.Note req) { return service.reject(id, req.note()); }

    @PostMapping("/applications/{id}/offer") @PreAuthorize(DESK)
    public Map<String, Object> offer(@PathVariable Long id) { return service.offer(id); }

    @PostMapping("/applications/{id}/accept") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> accept(@PathVariable Long id) { return service.respond(id, true); }

    @PostMapping("/applications/{id}/decline") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> decline(@PathVariable Long id) { return service.respond(id, false); }

    @PostMapping("/applications/{id}/withdraw") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> withdraw(@PathVariable Long id) { return service.withdraw(id); }

    @PostMapping("/internships") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> internship(@Valid @RequestBody PlacementRequests.Internship req) { return service.addInternship(req); }

    @GetMapping("/internships")
    public List<Map<String, Object>> internships() { return service.internships(); }

    @PostMapping("/internships/{id}/complete") @PreAuthorize("hasAnyRole('FACULTY','HOD')")
    public Map<String, Object> completeInternship(@PathVariable Long id, @Valid @RequestBody PlacementRequests.Complete req) { return service.completeInternship(id, req); }

    @GetMapping("/report") @PreAuthorize(READ)
    public Map<String, Object> report() { return service.report(); }
}
