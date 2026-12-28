package edu.university.erp.library;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/library")
public class LibraryController {
    private static final String DESK = "hasAnyRole('ADMIN','LIBRARIAN')";
    private static final String READ = "hasAnyRole('ADMIN','LIBRARIAN','AUDITOR')";
    private final LibraryService service;

    public LibraryController(LibraryService service) {
        this.service = service;
    }

    @GetMapping("/titles")
    public List<Map<String, Object>> titles(@RequestParam(required = false) String q) { return service.titles(q); }

    @GetMapping("/titles/{id}")
    public Map<String, Object> title(@PathVariable Long id) { return service.title(id); }

    @PostMapping("/titles") @PreAuthorize(DESK)
    public Map<String, Object> addTitle(@Valid @RequestBody LibraryRequests.Title req) { return service.addTitle(req); }

    @PostMapping("/titles/{id}/copies") @PreAuthorize(DESK)
    public Map<String, Object> addCopy(@PathVariable Long id, @Valid @RequestBody LibraryRequests.Copy req) { return service.addCopy(id, req); }

    @PostMapping("/copies/{id}/withdraw") @PreAuthorize(DESK)
    public Map<String, Object> withdraw(@PathVariable Long id) { return service.withdraw(id); }

    @GetMapping("/borrowers") @PreAuthorize(DESK)
    public List<Map<String, Object>> borrowers(@RequestParam String q) { return service.borrowers(q); }

    @GetMapping("/policy")
    public List<Map<String, Object>> policy() { return service.policy(); }

    @PostMapping("/loans") @PreAuthorize(DESK)
    public Map<String, Object> issue(@Valid @RequestBody LibraryRequests.Issue req) { return service.issue(req); }

    @GetMapping("/loans") @PreAuthorize(READ)
    public List<Map<String, Object>> loans(@RequestParam(required = false) Long userId, @RequestParam(defaultValue = "false") boolean open) {
        return service.loans(userId, open);
    }

    @GetMapping("/loans/me")
    public Map<String, Object> mine() { return service.mine(); }

    @PostMapping("/loans/{id}/return") @PreAuthorize(DESK)
    public Map<String, Object> giveBack(@PathVariable Long id, @Valid @RequestBody LibraryRequests.Return req) { return service.giveBack(id, req.returnedOn()); }

    @PostMapping("/loans/{id}/renew")
    public Map<String, Object> renew(@PathVariable Long id, @Valid @RequestBody LibraryRequests.Renew req) { return service.renew(id, req.renewedOn()); }

    @PostMapping("/loans/{id}/lost") @PreAuthorize(DESK)
    public Map<String, Object> lost(@PathVariable Long id, @Valid @RequestBody LibraryRequests.Lost req) { return service.lost(id, req); }

    @PostMapping("/holds")
    public Map<String, Object> hold(@Valid @RequestBody LibraryRequests.Hold req) { return service.hold(req.titleId()); }

    @PostMapping("/holds/{id}/cancel")
    public Map<String, Object> cancelHold(@PathVariable Long id) { return service.cancelHold(id); }

    @GetMapping("/fines") @PreAuthorize(READ)
    public List<Map<String, Object>> fines(@RequestParam(required = false) Long userId, @RequestParam(defaultValue = "false") boolean unpaid) {
        return service.fines(userId, unpaid);
    }

    @PostMapping("/fines/{id}/pay") @PreAuthorize(DESK)
    public Map<String, Object> pay(@PathVariable Long id) { return service.pay(id); }
}
